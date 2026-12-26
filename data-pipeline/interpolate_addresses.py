"""Building-aware interpolation for enriched S-Map province databases."""
import argparse
from collections import Counter, defaultdict
from contextlib import closing
import gzip
import math
from pathlib import Path
import re
import sqlite3
from statistics import median

import numpy as np
import shapely
from address_normalizer import normalize

METRES = 111195
FRONTAGE = 25
OFFSET = 7
EXTRAPOLATE_LIMIT = 80
EXTRAPOLATE_FALLBACK_LIMIT = 40
MAX_EXTRAPOLATE_STEPS = 8
MAX_GAP = 400
MAX_STEPS = 61
MIN_SPACING = 2.0
MAX_SPACING = 35.0
PARITY_DOMINANCE = 0.75
NUMBER = re.compile(r"([0-9]{1,6})[a-z]?", re.I)
KEY = "interpolated-address:"


def footprints(path, sx):
    from mapbox_vector_tile import decode
    from mapbox_vector_tile.Mapbox import vector_tile_pb2
    from pmtiles.reader import MmapSource, Reader, all_tiles
    from pmtiles.tile import Compression

    with path.open("rb") as stream:
        read = MmapSource(stream)
        header = Reader(read).header()
        compression = header["tile_compression"]
        if compression not in (Compression.GZIP, Compression.NONE):
            raise ValueError("Expected gzip or uncompressed vector tiles")
        zoom = header["max_zoom"]
        scale = 2 ** zoom
        for (z, x, y), data in all_tiles(read):
            if z != zoom:
                continue
            tile = vector_tile_pb2.tile.FromString(gzip.decompress(data) if compression == Compression.GZIP else data)
            layer = next((part for part in tile.layers if part.name == "building"), None)
            if layer is None:
                continue
            only = vector_tile_pb2.tile()
            only.layers.add().CopyFrom(layer)

            def project(coords):
                lon = ((x + coords[:, 0] / layer.extent) / scale * 360 - 180) * sx
                rows = y + 1 - coords[:, 1] / layer.extent
                lat = np.degrees(np.arctan(np.sinh(np.pi * (1 - 2 * rows / scale)))) * METRES
                return np.column_stack((lon, lat))

            for feature in decode(only.SerializeToString())["building"]["features"]:
                geom = shapely.transform(shapely.geometry.shape(feature["geometry"]), project)
                if geom.is_valid and geom.area > 0:
                    yield geom


def tangent(line, d):
    a, b = line.interpolate(max(0, d - 1)), line.interpolate(min(line.length, d + 1))
    return b.x - a.x, b.y - a.y


def position(line, point):
    d = line.project(point)
    dx, dy = tangent(line, d)
    centre = line.interpolate(d)
    cross = dx * (point.y - centre.y) - dy * (point.x - centre.x)
    side = (1 if cross > 0 else -1) if cross and centre.distance(point) >= 1 else 0
    return d, side


def clean_side_anchors(points):
    """Sort anchors along the street, deduplicate, and drop stray wrong-parity outliers."""
    ordered = sorted(points, key=lambda anchor: (anchor[0], anchor[1]))
    deduped = [a for i, a in enumerate(ordered) if i == 0 or a[1] != ordered[i - 1][1]]
    if len(deduped) < 2:
        return deduped, 2
    parities = Counter(n % 2 for _, n, _ in deduped)
    dominant_parity, dominant_count = parities.most_common(1)[0]
    if len(parities) == 1:
        return deduped, 2
    if dominant_count >= 2 and dominant_count / len(deduped) >= PARITY_DOMINANCE:
        filtered = [a for a in deduped if a[1] % 2 == dominant_parity]
        return filtered, 2
    return deduped, 1


def _side_model(anchors, step):
    """Estimate (direction, median_spacing_per_step, dominant_parity) from anchors on one side."""
    if len(anchors) < 2:
        return None
    pairs = list(zip(anchors, anchors[1:]))
    deltas = [b[1] - a[1] for a, b in pairs]
    slope = sum((d > 0) - (d < 0) for d in deltas)
    if slope == 0:
        return None
    direction = 1 if slope > 0 else -1
    spacings = []
    for (start, low, _), (end, high, _) in pairs:
        diff = direction * (high - low)
        gap = end - start
        if diff > 0 and 2 < gap <= MAX_GAP:
            sp = gap * step / diff
            if MIN_SPACING <= sp <= MAX_SPACING:
                spacings.append(sp)
    if not spacings:
        return None
    parity = anchors[0][1] % 2 if step == 2 else None
    return direction, median(spacings), parity


def ranges(anchors, length, step=None):
    if len(anchors) < 2:
        return
    if step is None:
        anchors, step = clean_side_anchors(anchors)
        if len(anchors) < 2:
            return
    pairs = list(zip(anchors, anchors[1:]))
    deltas = [b[1] - a[1] for a, b in pairs]
    slope = sum((d > 0) - (d < 0) for d in deltas)
    if slope == 0:
        return
    direction = 1 if slope > 0 else -1
    for (start, low, legacy), (end, high, other_legacy) in pairs:
        raw_diff = direction * (high - low)
        if raw_diff <= 0 or raw_diff % step != 0:
            continue
        count = raw_diff // step
        gap = end - start
        if not (1 < count <= MAX_STEPS and 2 < gap <= MAX_GAP):
            continue
        spacing = gap / count
        if not (MIN_SPACING <= spacing <= MAX_SPACING):
            continue
        chosen_legacy = legacy if legacy == other_legacy else (legacy or other_legacy)
        yield start, end, [(low + direction * step * i, start + gap * i / count)
                           for i in range(1, count)], chosen_legacy, False

    # Bounded extrapolation at each end using local monotonicity (not aborted by distant noise).
    for a, b, sign, edge in ((anchors[0], anchors[1], -1, 0.0), (anchors[-1], anchors[-2], 1, float(length))):
        d, n, legacy = a
        # Local monotonicity: moving from a toward b (in direction -sign) must follow `direction`.
        if (-sign) * direction * (b[1] - n) <= 0:
            continue
        gap = abs(b[0] - d)
        num_diff = abs(b[1] - n)
        if not (2 < gap <= MAX_GAP) or num_diff == 0:
            continue
        spacing = gap * step / num_diff
        if not (MIN_SPACING <= spacing <= MAX_SPACING):
            continue
        targets = []
        for i in range(1, MAX_EXTRAPOLATE_STEPS + 1):
            offset_d = spacing * i
            if offset_d > EXTRAPOLATE_LIMIT:
                break
            target_d = d + sign * offset_d
            target_n = n + sign * direction * step * i
            if not (0 < target_d < length) or target_n <= 0:
                break
            targets.append((target_n, target_d))
        if not targets:
            continue
        span_end = max(0.0, d - EXTRAPOLATE_LIMIT) if sign < 0 else min(float(length), d + EXTRAPOLATE_LIMIT)
        yield min(span_end, d), max(span_end, d), sorted(targets, key=lambda item: item[1]), legacy, True


def opposite_side_ranges(primary_anchors, primary_step, opposite_anchors, length):
    """Infer house numbers on the opposite side of the street when it has < 2 anchors."""
    if primary_step != 2 or len(primary_anchors) < 2:
        return
    model = _side_model(primary_anchors, primary_step)
    if model is None:
        return
    direction, spacing, primary_parity = model
    opp_parity = 1 - primary_parity

    # Case 1: opposite side has 1 known anchor -> extrapolate in both directions along the road.
    if len(opposite_anchors) == 1:
        d0, n0, legacy = opposite_anchors[0]
        if n0 % 2 != opp_parity:
            return
        for sign in (-1, 1):
            targets = []
            for i in range(1, MAX_EXTRAPOLATE_STEPS + 1):
                offset_d = spacing * i
                if offset_d > EXTRAPOLATE_LIMIT:
                    break
                target_d = d0 + sign * offset_d
                target_n = n0 + sign * direction * 2 * i
                if not (0 < target_d < length) or target_n <= 0:
                    break
                targets.append((target_n, target_d))
            if targets:
                span_end = max(0.0, d0 - EXTRAPOLATE_LIMIT) if sign < 0 else min(float(length), d0 + EXTRAPOLATE_LIMIT)
                yield min(span_end, d0), max(span_end, d0), sorted(targets, key=lambda item: item[1]), legacy, True
        return

    # Case 2: opposite side has 0 anchors -> mirror primary interior ranges across the road.
    if not opposite_anchors:
        for start, end, targets, legacy, edge in ranges(primary_anchors, length, step=2):
            if edge:
                continue
            # Shift each primary number by -1 (if odd->even or even->odd) keeping positive numbers.
            mirrored = [(n - 1 if n > 1 else n + 1, d) for n, d in targets]
            mirrored = [(n, d) for n, d in mirrored if n > 0 and n % 2 == opp_parity]
            if mirrored:
                yield start, end, mirrored, legacy, False


def _building_candidates(line, road, side, buildings, occupied, roads, road_ids):
    candidates = []
    for i in buildings.query(line.buffer(FRONTAGE), predicate="intersects"):
        if i in occupied:
            continue
        geom = buildings.geometries[i]
        p = geom.centroid
        if not geom.covers(p):
            p = geom.representative_point()
        d, direction = position(line, p)
        if direction != side or line.distance(p) > FRONTAGE:
            continue
        nearest = roads.query_nearest(p)
        if len(nearest) == 1 and road_ids[nearest[0]] == road:
            candidates.append((d, int(i), p))
    return candidates


def _emit_targets(
    group, line, side, targets, start, end, legacy, edge, *,
    candidates, occupied, known, boundary, sx, results, stats, cross_side=False, anchor_d=None
):
    for j, (n, d) in enumerate(targets):
        if n in known[group]:
            continue
        low = start if j == 0 else (targets[j - 1][1] + d) / 2
        high = end if j == len(targets) - 1 else (targets[j + 1][1] + d) / 2
        hit = min(((abs(m - d), i, p) for m, i, p in candidates
                   if low <= m < high and i not in occupied), default=None)
        if hit:
            _, i, p = hit
            method = "building"
            if cross_side:
                confidence = 0.55 if edge else 0.65
            else:
                confidence = 0.65 if edge else 0.8
        elif edge and (anchor_d is None or abs(d - anchor_d) > EXTRAPOLATE_FALLBACK_LIMIT):
            continue
        else:
            p = line.interpolate(d)
            dx, dy = tangent(line, d)
            norm = math.hypot(dx, dy)
            if not norm:
                continue
            p = shapely.Point(p.x - dy * side * OFFSET / norm, p.y + dx * side * OFFSET / norm)
            method = "fallback"
            confidence = 0.35 if (edge or cross_side) else 0.45
        lat, lon = p.y / METRES, p.x / sx
        if boundary is not None and not shapely.intersects_xy(boundary, lon, lat):
            continue
        if hit:
            occupied.add(i)
        known[group].add(n)
        results.append((group, n, lat, lon, legacy, method, confidence))
        stats[method] += 1
        stats["extrapolated"] += int(edge)
        if cross_side:
            stats["cross_side"] += 1


def propose(db, tiles, boundary):
    stats = Counter(streets=0, building=0, fallback=0, extrapolated=0, cross_side=0)
    latitude = db.execute("SELECT avg(lat) FROM address_line").fetchone()[0]
    if latitude is None:
        return [], stats
    sx = METRES * math.cos(math.radians(latitude))
    vertices = defaultdict(list)
    for idx, lon, lat, scale, x, y in db.execute("""
        SELECT l.id,l.lon,l.lat,l.sx,v.x,v.y FROM address_line l
        JOIN address_vertex v ON v.line=l.id ORDER BY l.id,v.m
    """):
        vertices[idx].append(((lon + x / scale) * sx, lat * METRES + y))
    lines = {idx: shapely.LineString(points) for idx, points in vertices.items() if len(set(points)) >= 2}
    road_ids = list(lines)
    roads = shapely.STRtree(list(lines.values()))
    buildings = shapely.STRtree(list(footprints(tiles, sx)))
    occupied = set()
    known = defaultdict(set)
    by_road = defaultdict(lambda: {1: [], -1: []})
    for group, label, lat, lon, road, legacy in db.execute(
        "SELECT group_id,number,lat,lon,line,legacy_id FROM house_points ORDER BY id"
    ):
        if lat is None or lon is None:
            continue
        p = shapely.Point(lon * sx, lat * METRES)
        occupied.update(buildings.query(p.buffer(2), predicate="intersects"))
        number = NUMBER.fullmatch(label.strip())
        if number is None or int(number[1]) == 0:
            continue
        n = int(number[1])
        known[group].add(n)
        if road in lines:
            d, side = position(lines[road], p)
            if side and 0 <= d <= lines[road].length:
                by_road[group, road][side].append((d, n, legacy))

    results = []
    handled = set()
    for (group, road), sides in by_road.items():
        line = lines[road]
        cleaned = {}
        steps = {}
        for side in (1, -1):
            anchors, step = clean_side_anchors(sides[side])
            cleaned[side] = anchors
            steps[side] = step

        # Pass 1: direct interpolation & bounded extrapolation on sides with >= 2 anchors.
        for side in (1, -1):
            anchors = cleaned[side]
            if len(anchors) < 2:
                continue
            handled.add(group)
            candidates = _building_candidates(line, road, side, buildings, occupied, roads, road_ids)
            for start, end, targets, legacy, edge in ranges(anchors, line.length, step=steps[side]):
                anchor_d = None
                if edge:
                    anchor_d = anchors[0][0] if end == anchors[0][0] else anchors[-1][0]
                _emit_targets(
                    group, line, side, targets, start, end, legacy, edge,
                    candidates=candidates, occupied=occupied, known=known,
                    boundary=boundary, sx=sx, results=results, stats=stats,
                    anchor_d=anchor_d,
                )

        # Pass 2: cross-side inference when one side has >= 2 anchors and the opposite has < 2.
        for side in (1, -1):
            opp = -side
            if len(cleaned[side]) >= 2 and len(cleaned[opp]) < 2:
                handled.add(group)
                candidates = _building_candidates(line, road, opp, buildings, occupied, roads, road_ids)
                opp_anchor_d = cleaned[opp][0][0] if len(cleaned[opp]) == 1 else None
                for start, end, targets, legacy, edge in opposite_side_ranges(
                    cleaned[side], steps[side], cleaned[opp], line.length
                ):
                    _emit_targets(
                        group, line, opp, targets, start, end, legacy, edge,
                        candidates=candidates, occupied=occupied, known=known,
                        boundary=boundary, sx=sx, results=results, stats=stats,
                        cross_side=True, anchor_d=opp_anchor_d if edge else None,
                    )

    stats["streets"] = len(handled)
    return results, stats


def populate(db, tiles, boundary=None):
    rows, stats = propose(db, tiles, boundary)
    db.execute("""
        CREATE TABLE IF NOT EXISTS address_interpolation (
            group_id INTEGER NOT NULL, number TEXT NOT NULL, poi_id INTEGER NOT NULL UNIQUE,
            legacy_id INTEGER, source TEXT NOT NULL CHECK(source='interpolated'),
            method TEXT NOT NULL, confidence REAL NOT NULL, PRIMARY KEY(group_id,number))
    """)
    db.execute("DELETE FROM pois WHERE id IN (SELECT poi_id FROM address_interpolation) "
               "AND substr(osm_id,1,?)=?", (len(KEY), KEY))
    db.execute("DELETE FROM address_interpolation")
    admins = {row[0]: row[1:] for row in db.execute(
        "SELECT id,street,ward_id,district_id,province_id FROM address_group"
    )}
    for group, number, lat, lon, legacy, method, confidence in rows:
        street, ward, district, province = admins[group]
        title = f"{number} {street}"
        poi = db.execute("""
            INSERT INTO pois(osm_id,name,name_ascii,category,lat,lon,street,housenumber,house_no,
                house_no_main,address,address_ascii,prominence,ward_id,district_id,province_id,legacy_id)
            VALUES(?,?,?,'address',?,?,?,?,?,?,?,?,0,?,?,?,?)
        """, (f"{KEY}{group}:{number}", title, normalize(title), lat, lon, street, str(number),
              str(number), number, title, normalize(title), ward, district, province, legacy)).lastrowid
        db.execute("INSERT INTO address_interpolation VALUES(?,?,?,?,'interpolated',?,?)",
                   (group, str(number), poi, legacy, method, confidence))
    print("Address interpolation:", dict(stats), flush=True)
    return stats


def retrofit(database, tiles):
    if not database.is_file() or not tiles.is_file():
        raise FileNotFoundError(f"Expected existing database and tiles: {database}, {tiles}")
    with closing(sqlite3.connect(database)) as db, db:
        db.execute("BEGIN IMMEDIATE")
        db.execute("CREATE TEMP TABLE old_predictions(id INTEGER PRIMARY KEY)")
        if db.execute("SELECT 1 FROM sqlite_master WHERE name='address_interpolation'").fetchone():
            db.execute("INSERT INTO old_predictions SELECT poi_id FROM address_interpolation")
        populate(db, tiles)
        db.execute("DELETE FROM poi_rtree WHERE id IN (SELECT id FROM old_predictions)")
        db.execute("""INSERT OR REPLACE INTO poi_rtree
            SELECT p.id,p.lat,p.lat,p.lon,p.lon FROM pois p JOIN address_interpolation a ON a.poi_id=p.id""")
        db.execute("INSERT INTO poi_fts(poi_fts) VALUES('rebuild')")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("database", type=Path)
    parser.add_argument("tiles", type=Path)
    args = parser.parse_args()
    retrofit(args.database, args.tiles)
