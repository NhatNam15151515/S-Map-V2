"""Optional GeoParquet inputs and conservative recovery of missing street numbers."""
import math
import re
from collections import defaultdict
from functools import lru_cache

import shapely

from address_normalizer import normalize

NUMBER_STREET = re.compile(
    r"^(?:số\s+|so\s+)?([0-9]{1,5}[a-z]?(?:/[0-9]{1,5}[a-z]?)*)[,\s]+([^,;]+)", re.I)
NOISE = re.compile(r"^(?:tang|lau|khu|lo|block|to|km|can|phong|chung cu|tel|dt|dien thoai|nam)\b")
MAX_DISTANCE_M = 45
TURN_LIMIT = 35


@lru_cache(maxsize=65536)
def street_key(name):
    return re.sub(r"^(duong|pho|hem|ngo|d) ", "", normalize(name))


def parse_observation(text, roads):
    match = NUMBER_STREET.match((text or "").strip())
    if not match:
        return None
    number, street = match.groups()
    key = street_key(street)
    if not key or NOISE.match(key) or key not in roads:
        return None
    if number.isdecimal() and (1900 <= int(number) <= 2099 or number.startswith("0")):
        return None
    return number, street.strip()


class RoadLookup:
    def __init__(self, roads):
        self.roads = roads
        self.index = {}

    def __contains__(self, key):
        return key in self.roads

    def nearby(self, key, coord):
        if key not in self.index:
            self.index[key] = shapely.STRtree([shapely.LineString(w) for w in self.roads[key]])
        tree = self.index[key]
        point = shapely.Point(coord)
        return tree.geometries[tree.nearest(point)].coords


def verified_observation(text, roads, coord):
    candidate = parse_observation(text, roads)
    if not candidate:
        return None
    x, y = coord
    sx = 111195 * math.cos(math.radians(y))
    way = roads.nearby(street_key(candidate[1]), coord)
    local = shapely.LineString([((lon-x)*sx, (lat-y)*111195) for lon,lat in way])
    if local.distance(shapely.Point(0, 0)) <= MAX_DISTANCE_M:
        return candidate
    return None


def overture_points(paths, polygon, roads, stats):
    import pyarrow.parquet as pq

    for path in paths:
        file = pq.ParquetFile(path)
        places = "addresses" in file.schema_arrow.names
        cols = ["geometry", "addresses"] if places else ["geometry", "number", "street"]
        for batch in file.iter_batches(batch_size=8192, columns=cols):
            points = shapely.from_wkb(batch.column("geometry").to_pylist())
            inside = shapely.covers(polygon, points)
            stats["places_bbox" if places else "addresses_bbox"] += len(points)
            rows = batch.column("addresses").to_pylist() if places else batch.to_pylist()
            for i in inside.nonzero()[0]:
                coord = (points[i].x, points[i].y)
                row = rows[i]
                lines = [r.get("freeform") for r in row or []] if places else [
                    f"{row['number']} {row['street']}"]
                for text in lines:
                    candidate = verified_observation(text, roads, coord)
                    if candidate:
                        stats["overture_valid"] += 1
                        yield (*candidate, coord)
                        break


def join_straight(lines):
    """Pair the straightest exits at a shared OSM endpoint. Do not join ambiguous ties."""
    segments = [list(line.coords) for line in lines if not line.is_ring]
    ends = defaultdict(list)
    for i, coords in enumerate(segments):
        for end in (0, -1):
            x, y = coords[end]
            dx, dy = coords[1 if end == 0 else -2]
            ends[x, y].append(((i, end), math.atan2(dy-y, dx-x)))
    links = {}
    for exits in ends.values():
        options = []
        for i, (a, theta) in enumerate(exits):
            for b, phi in exits[i+1:]:
                angle = abs(180 - abs(math.degrees(theta - phi)))
                if angle < TURN_LIMIT:
                    options.append((angle, a, b))
        if not options:
            continue
        options.sort()
        angle, a, b = options[0]
        if len(options) == 1 or not math.isclose(angle, options[1][0]):
            links[a], links[b] = b, a
    used = set()
    for i in range(len(segments)):
        for end in (0, -1):
            if i in used or (i, end) in links:
                continue
            path = []
            node = i, end
            while node and node[0] not in used:
                idx, side = node
                used.add(idx)
                coords = segments[idx] if side == 0 else segments[idx][::-1]
                path.extend(coords[1:] if path else coords)
                node = links.get((idx, -1-side))
            if path[0] != path[-1]:
                yield shapely.LineString(path)
