"""Read Microsoft Vietnam building shards and select non-overlapping footprints."""

import csv
import gzip
import json
import math
import shutil
import tempfile
from pathlib import Path
from urllib.parse import urlparse
from urllib.request import urlopen

from shapely import STRtree, box
from shapely.geometry import shape

ATTRIBUTION = "Microsoft Global ML Building Footprints (CDLA Permissive 2.0)"
MIN_OVERLAP = 0.05
# ~2.5m proximity guard in degrees near Vietnam (~10-22 deg lat) to avoid
# ghost double-footprints when Bing imagery is shifted relative to OSM/Overture.
NEAR_DUPLICATE_DEG = 0.000025


def shard_bounds(key):
    x = y = 0
    for digit in key:
        value = int(digit)
        x = 2 * x + (value & 1)
        y = 2 * y + (value >> 1)
    scale = 2 ** len(key)

    def latitude(row):
        return math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * row / scale))))

    return box(x / scale * 360 - 180, latitude(y + 1), (x + 1) / scale * 360 - 180, latitude(y))


def download_shard(url, cache):
    parsed = urlparse(url)
    name = Path(parsed.path).name
    if (parsed.scheme != "https" or parsed.hostname not in
            ("bfppub.z5.web.core.windows.net", "bfppub.blob.core.windows.net")
            or not name.endswith(".csv.gz")):
        raise ValueError(f"Unexpected Microsoft shard URL: {url}")
    cached = cache / name
    if not cached.exists():
        cache.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=cache) as temporary:
            download = Path(temporary) / name
            print(f"Downloading Microsoft shard {name}", flush=True)
            with urlopen(url, timeout=90) as response, download.open("wb") as target:
                shutil.copyfileobj(response, target)
            download.replace(cached)
    return cached


def geometries(index, cache, bounds):
    area = box(*bounds)
    with index.open(encoding="utf-8-sig", newline="") as stream:
        for row in csv.DictReader(stream):
            if row["Location"] != "Vietnam" or not area.intersects(shard_bounds(row["QuadKey"])):
                continue
            with gzip.open(download_shard(row["Url"], cache), "rt", encoding="utf-8") as shard:
                for line in shard:
                    raw = json.loads(line)["geometry"]
                    rings = [raw["coordinates"][0]] if raw["type"] == "Polygon" else [
                        polygon[0] for polygon in raw["coordinates"]
                    ]
                    west, south, east, north = bounds
                    overlaps = any(
                        min(p[0] for p in ring) < east and max(p[0] for p in ring) > west
                        and min(p[1] for p in ring) < north and max(p[1] for p in ring) > south
                        for ring in rings
                    )
                    if overlaps:
                        geometry = shape(raw)
                        if geometry.is_valid and geometry.area > 0 and geometry.intersects(area):
                            yield geometry


def merge(primary, extras):
    """Keep the Overture geometry when differently shaped or slightly shifted footprints overlap."""
    additions = []
    for candidate in extras:
        if candidate.is_empty or candidate.area <= 0:
            continue
        search_area = candidate.buffer(NEAR_DUPLICATE_DEG)
        matches = primary.query(search_area, predicate="intersects")
        duplicate = False
        for i in matches:
            existing = primary.geometries[i]
            overlap = candidate.intersection(existing).area
            if overlap >= MIN_OVERLAP * min(candidate.area, existing.area):
                duplicate = True
                break
            # If centroids are within ~2.5m and areas are comparable, treat as a shifted duplicate.
            if (candidate.centroid.distance(existing.centroid) <= NEAR_DUPLICATE_DEG
                    and 0.3 <= (candidate.area / max(existing.area, 1e-12)) <= 3.3):
                duplicate = True
                break
        if not duplicate:
            additions.append(candidate)
    print(f"{len(additions):,} Microsoft footprints with limited Overture overlap", flush=True)
    if not additions:
        return primary
    return STRtree([*primary.geometries, *additions])
