"""Building-aware interpolation for enriched S-Map province databases."""
import argparse
from collections import Counter, defaultdict
from contextlib import closing
import gzip
import math
from pathlib import Path
import re
import sqlite3

import numpy as np
import shapely
from address_normalizer import normalize

METRES = 111195
FRONTAGE = 25
OFFSET = 7
END_LIMIT = 30
MAX_GAP = 250
MAX_STEPS = 41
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


def ranges(anchors, length):
    if len(anchors) < 2:
        return
    pairs = list(zip(anchors, anchors[1:]))
    deltas = [b[1] - a[1] for a, b in pairs]
    slope = sum((d > 0) - (d < 0) for d in deltas)
    if slope == 0:
        return
    direction = 1 if slope > 0 else -1
    step = 2 if len({n % 2 for _, n, _ in anchors}) == 1 else 1
    for (start, low, legacy), (end, high, other_legacy) in pairs:
        count = direction * (high - low) // step
        if not (1 < count <= MAX_STEPS and 2 < end - start <= MAX_GAP):
            continue
        yield start, end, [(low + direction * step * i, start + (end - start) * i / count)
                           for i in range(1, count)], legacy if legacy == other_legacy else None, False
    if not all(direction * delta > 0 for delta in deltas):
        return
    for a, b, sign, edge in ((anchors[0], anchors[1], -1, 0), (anchors[-1], anchors[-2], 1, length)):
        d, n, legacy = a
        gap = abs(b[0] - d)
        if abs(edge - d) > END_LIMIT or not 2 < gap <= MAX_GAP:
            continue
        spacing = gap * step / abs(b[1] - n)
        if not 2 <= spacing <= END_LIMIT:
            continue
        targets = [(n + sign * direction * step * i, d + sign * spacing * i) for i in range(1, 4)
                   if 0 < d + sign * spacing * i < length and n + sign * direction * step * i > 0]
        yield min(edge, d), max(edge, d), sorted(targets, key=lambda item: item[1]), legacy, True


def propose(db, tiles, boundary):
    stats = Counter(streets=0, building=0, fallback=0, extrapolated=0)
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
    groups = defaultdict(list)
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
                groups[group, road, side].append((d, n, legacy))
    results = []
    handled = set()
    for (group, road, side), points in groups.items():
        if len(points) < 2:
            continue
        line = lines[road]
        points.sort(key=lambda anchor: (anchor[0], anchor[1]))
        anchors = [a for i, a in enumerate(points) if i == 0 or a[1] != points[i - 1][1]]
        handled.add(group)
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
        for start, end, targets, legacy, edge in ranges(anchors, line.length):
            for j, (n, d) in enumerate(targets):
                if n in known[group]:
                    continue
                low = start if j == 0 else (targets[j - 1][1] + d) / 2
                high = end if j == len(targets) - 1 else (targets[j + 1][1] + d) / 2
                hit = min(((abs(m - d), i, p) for m, i, p in candidates
                           if low <= m < high and i not in occupied), default=None)
                if hit:
                    _, i, p = hit
                    method, confidence = "building", 0.65 if edge else 0.8
                elif edge:
                    continue
                else:
                    p = line.interpolate(d)
                    dx, dy = tangent(line, d)
                    norm = math.hypot(dx, dy)
                    if not norm:
                        continue
                    p = shapely.Point(p.x - dy * side * OFFSET / norm, p.y + dx * side * OFFSET / norm)
                    method, confidence = "fallback", 0.45
                lat, lon = p.y / METRES, p.x / sx
                if boundary is not None and not shapely.intersects_xy(boundary, lon, lat):
                    continue
                if hit:
                    occupied.add(i)
                known[group].add(n)
                results.append((group, n, lat, lon, legacy, method, confidence))
                stats[method] += 1
                stats["extrapolated"] += int(edge)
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
