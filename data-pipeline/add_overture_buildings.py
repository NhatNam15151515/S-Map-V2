"""Build an experimental PMTiles archive with road-aligned Overture footprints at zoom 14.

Requires pmtiles 3.8.2, shapely 2.1+, pyarrow and mapbox-vector-tile 2.x.
Use the Overture collections GeoParquet index for a specific release. This
reuses the original tile coverage, preserves existing OSM buildings, clips or
filters ML footprints that collide with roads, and keeps every other vector
layer intact.
"""

import argparse
import gzip
import math
from pathlib import Path

import mapbox_vector_tile
import numpy as np
import shapely
from mapbox_vector_tile.Mapbox import vector_tile_pb2
from shapely import STRtree, box, from_wkb, unary_union
from shapely.geometry import shape

ZOOM = 14
EXTENT = 4096
TILE_BUFFER = 64
ATTRIBUTION = "Overture Maps Foundation (Buildings, ODbL)"

# Source priority tiers (lower = higher trust / better alignment with OSM roads)
TIER_OSM = 0
TIER_OVERTURE_OSM = 1
TIER_OVERTURE_ML = 2
TIER_MICROSOFT = 3

# Half-width (in metres) of drivable road classes in OpenMapTiles `transportation` layer.
ROAD_HALF_WIDTH_M = {
    "motorway": 6.0,
    "trunk": 5.5,
    "primary": 4.5,
    "secondary": 4.0,
    "tertiary": 3.2,
    "minor": 2.6,
    "residential": 2.4,
    "living_street": 2.0,
    "unclassified": 2.4,
    "service": 1.8,
    "track": 1.6,
}
MAX_ROAD_OVERLAP_RATIO = 0.25
MIN_BUILDING_OVERLAP_RATIO = 0.05
MIN_BUILDING_AREA_PX = 12.0  # ~4 m^2 at zoom 14 in Vietnam


def tile_bounds(x, y, zoom=ZOOM):
    scale = 2 ** zoom

    def latitude(row):
        return math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * row / scale))))

    return (x / scale * 360 - 180, latitude(y + 1),
            (x + 1) / scale * 360 - 180, latitude(y))


def _project_lonlat_to_tile(geom, x, y, zoom=ZOOM, extent=EXTENT):
    """Project WGS84 (lon, lat) geometry directly to Web Mercator MVT tile coordinates (bottom-up)."""
    scale = 2 ** zoom

    def _transform(coords):
        lon = coords[:, 0]
        lat = np.clip(coords[:, 1], -85.05112878, 85.05112878)
        tx = ((lon + 180.0) / 360.0 * scale - x) * extent
        lat_rad = np.radians(lat)
        ty_top_down = ((1.0 - np.arcsinh(np.tan(lat_rad)) / math.pi) / 2.0 * scale - y) * extent
        ty_bottom_up = extent - ty_top_down
        return np.column_stack((tx, ty_bottom_up))

    return shapely.transform(geom, _transform)


def _source_tier(sources):
    """Classify an Overture building's primary provenance into a priority tier."""
    if not sources:
        return TIER_OVERTURE_ML
    datasets = []
    for entry in sources:
        if isinstance(entry, dict):
            ds = (entry.get("dataset") or "").lower()
            if ds:
                datasets.append(ds)
    if any("openstreetmap" in ds or ds == "osm" for ds in datasets):
        return TIER_OVERTURE_OSM
    if any("microsoft" in ds for ds in datasets):
        return TIER_MICROSOFT
    return TIER_OVERTURE_ML


def overture_geometries(index, bounds, allow_empty=False):
    """Load Overture buildings with provenance tiers into a (STRtree, tiers) tuple."""
    import pyarrow.compute as pc
    import pyarrow.parquet as pq
    from pyarrow import fs

    west, south, east, north = bounds
    overlap = ((pc.field("bbox", "xmin") < east) & (pc.field("bbox", "xmax") > west)
               & (pc.field("bbox", "ymin") < north) & (pc.field("bbox", "ymax") > south))
    assets = pq.read_table(index).filter(
        overlap & (pc.field("collection") == "building") & (pc.field("type") == "Feature")
    )["assets"]
    s3 = fs.S3FileSystem(anonymous=True, region="us-west-2", connect_timeout=15, request_timeout=60)
    geometries = []
    tiers = []
    paths = {asset["aws"]["alternate"]["s3"]["href"].removeprefix("s3://")
             for asset in assets.to_pylist()}
    for path in sorted(paths):
        print(f"Reading {path}", flush=True)
        schema = pq.read_schema(path, filesystem=s3)
        cols = ["geometry", "sources"] if "sources" in schema.names else ["geometry"]
        rows = pq.read_table(path, filesystem=s3, columns=cols, filters=overlap)
        raw_geoms = from_wkb(rows["geometry"].to_numpy())
        raw_sources = rows["sources"].to_pylist() if "sources" in cols else [None] * len(raw_geoms)
        for geom, src in zip(raw_geoms, raw_sources):
            if geom is not None and geom.is_valid and not geom.is_empty:
                geometries.append(geom)
                tiers.append(_source_tier(src))
    if not geometries and not allow_empty:
        raise ValueError("No Overture buildings overlap the archive")
    return STRtree(geometries), tiers


def _decode_layer_geometries(tile, layer_name, extent=EXTENT):
    """Decode a single MVT layer into (geometry, properties) pairs scaled to `extent`."""
    layer = next((part for part in tile.layers if part.name == layer_name), None)
    if layer is None:
        return []
    only = vector_tile_pb2.tile()
    only.layers.add().CopyFrom(layer)
    decoded = mapbox_vector_tile.decode(only.SerializeToString()).get(layer_name, {})
    scale = extent / (layer.extent or extent)
    results = []
    for feat in decoded.get("features", []):
        geom = shape(feat["geometry"])
        if scale != 1.0:
            geom = shapely.transform(geom, lambda c: c * scale)
        if not geom.is_valid:
            geom = shapely.make_valid(geom)
        if not geom.is_empty:
            results.append((geom, feat.get("properties") or {}))
    return results


def _extract_road_mask(tile, center_lat, zoom=ZOOM, extent=EXTENT):
    """Build a buffered union of drivable roads in tile-pixel coordinates."""
    tile_width_m = 40075016.686 * math.cos(math.radians(center_lat)) / (2 ** zoom)
    px_per_m = extent / max(tile_width_m, 1.0)
    buffers = []
    for geom, props in _decode_layer_geometries(tile, "transportation", extent=extent):
        if props.get("brunnel") == "tunnel":
            continue
        road_class = (props.get("class") or "").lower()
        half_w = ROAD_HALF_WIDTH_M.get(road_class)
        if not half_w:
            continue
        buffered = geom.buffer(half_w * px_per_m, cap_style="flat", join_style="mitre")
        if not buffered.is_empty:
            buffers.append(buffered)
    if not buffers:
        return None
    return unary_union(buffers)


def _extract_polygon_parts(geom):
    """Yield valid Polygon parts with area >= MIN_BUILDING_AREA_PX."""
    if geom is None or geom.is_empty:
        return
    if geom.geom_type == "Polygon":
        if geom.is_valid and geom.area >= MIN_BUILDING_AREA_PX:
            yield geom
    elif geom.geom_type in ("MultiPolygon", "GeometryCollection"):
        for part in geom.geoms:
            yield from _extract_polygon_parts(part)


def _clean_ml_building(geom, road_mask):
    """Filter or clip an ML-derived building against the OSM road mask."""
    if road_mask is None or not geom.intersects(road_mask):
        return geom
    overlap_area = geom.intersection(road_mask).area
    if overlap_area <= 0:
        return geom
    if overlap_area / max(geom.area, 1e-6) > MAX_ROAD_OVERLAP_RATIO:
        return None
    if road_mask.covers(geom.representative_point()):
        return None
    clipped = geom.difference(road_mask)
    if not clipped.is_valid:
        clipped = shapely.make_valid(clipped)
    parts = list(_extract_polygon_parts(clipped))
    if not parts:
        return None
    return parts[0] if len(parts) == 1 else shapely.MultiPolygon(parts)


def _overlaps_accepted(candidate, accepted_geoms, accepted_tree):
    """Return True if candidate meaningfully overlaps any already-accepted higher-tier building."""
    if not accepted_geoms:
        return False
    for idx in accepted_tree.query(candidate, predicate="intersects"):
        existing = accepted_geoms[idx]
        overlap = candidate.intersection(existing).area
        if overlap >= MIN_BUILDING_OVERLAP_RATIO * min(candidate.area, existing.area):
            return True
    return False


def replace_buildings(data, tree, bounds, *, x=None, y=None, tiers=None, zoom=ZOOM):
    """Merge existing OSM buildings with road-cleared Overture/ML buildings into a zoom-14 tile."""
    tile = vector_tile_pb2.tile.FromString(gzip.decompress(data))
    west, south, east, north = bounds
    center_lat = (south + north) / 2.0

    # Infer tile (x, y) from bounds if not explicitly passed (preserves call compatibility).
    if x is None or y is None:
        scale = 2 ** zoom
        x = int(round((west + 180.0) / 360.0 * scale))
        lat_rad = math.radians(north)
        y = int(round((1.0 - math.asinh(math.tan(lat_rad)) / math.pi) / 2.0 * scale))

    clip_box = box(-TILE_BUFFER, -TILE_BUFFER, EXTENT + TILE_BUFFER, EXTENT + TILE_BUFFER)
    road_mask = _extract_road_mask(tile, center_lat, zoom=zoom, extent=EXTENT)

    # Tier 0: keep existing OSM buildings from the base tile (already aligned to OSM roads).
    accepted_geoms = []
    for geom, _ in _decode_layer_geometries(tile, "building", extent=EXTENT):
        clipped = geom.intersection(clip_box)
        for part in _extract_polygon_parts(clipped):
            accepted_geoms.append(part)

    # Expand WGS84 query bounds slightly to match TILE_BUFFER.
    pad_lon = (east - west) * (TILE_BUFFER / EXTENT)
    pad_lat = (north - south) * (TILE_BUFFER / EXTENT)
    query_area = box(west - pad_lon, south - pad_lat, east + pad_lon, north + pad_lat)

    candidates = tree.query(query_area, predicate="intersects")
    # Sort candidates by priority tier (OSM first, then Overture ML, then Microsoft).
    ordered = sorted(
        candidates,
        key=lambda idx: (tiers[idx] if tiers is not None else TIER_OVERTURE_ML, int(idx)),
    )

    # Build spatial index incrementally in batches per tier for speed and strict priority.
    current_tier = None
    accepted_tree = STRtree(accepted_geoms) if accepted_geoms else None
    pending_tier_geoms = []

    for idx in ordered:
        tier = tiers[idx] if tiers is not None else TIER_OVERTURE_ML
        if current_tier is not None and tier != current_tier and pending_tier_geoms:
            accepted_geoms.extend(pending_tier_geoms)
            accepted_tree = STRtree(accepted_geoms)
            pending_tier_geoms = []
        current_tier = tier

        projected = _project_lonlat_to_tile(tree.geometries[idx], x, y, zoom=zoom, extent=EXTENT)
        if not projected.is_valid:
            projected = shapely.make_valid(projected)
        clipped = projected.intersection(clip_box)
        if clipped.is_empty:
            continue

        # Only apply road-clearance filtering to non-OSM (ML-generated) footprints.
        if tier >= TIER_OVERTURE_ML:
            clipped = _clean_ml_building(clipped, road_mask)
            if clipped is None or clipped.is_empty:
                continue

        for part in _extract_polygon_parts(clipped):
            if accepted_tree is not None and _overlaps_accepted(part, accepted_geoms, accepted_tree):
                continue
            pending_tier_geoms.append(part)

    if pending_tier_geoms:
        accepted_geoms.extend(pending_tier_geoms)

    if not accepted_geoms:
        return data, 0

    features = [{"geometry": geom} for geom in accepted_geoms]
    encoded = mapbox_vector_tile.encode(
        {"name": "building", "features": features},
        default_options={"extents": EXTENT},
    )
    replacement = vector_tile_pb2.tile.FromString(encoded).layers[0]
    if not replacement.features:
        return data, 0

    for layer in tile.layers:
        if layer.name == "building":
            layer.CopyFrom(replacement)
            break
    else:
        tile.layers.add().CopyFrom(replacement)
    return gzip.compress(tile.SerializeToString(), mtime=0), len(replacement.features)


def build(base, index, output, tile=None, *, allow_empty=False, microsoft_index=None, cache=None):
    from pmtiles.reader import Reader, MmapSource, all_tiles
    from pmtiles.tile import Compression, TileType, zxy_to_tileid
    from pmtiles.writer import write

    if base.resolve() == output.resolve() or output.exists():
        raise ValueError("Choose a new output path")
    partial = output.with_suffix(".partial")
    with base.open("rb") as source:
        read = MmapSource(source)
        reader = Reader(read)
        header = reader.header()
        if header["tile_type"] != TileType.MVT or header["tile_compression"] != Compression.GZIP:
            raise ValueError("Expected a gzip-compressed MVT archive")
        bounds = tuple(header[f"{key}_e7"] / 1e7 for key in
                       ("min_lon", "min_lat", "max_lon", "max_lat"))
        area_bounds = tile_bounds(*tile) if tile else bounds
        tree, tiers = overture_geometries(index, area_bounds, allow_empty or microsoft_index is not None)
        credits = [ATTRIBUTION]
        if microsoft_index is not None:
            from microsoft_building_footprints import ATTRIBUTION as MICROSOFT_ATTRIBUTION, geometries, merge
            prev_count = len(tree.geometries)
            tree = merge(tree, geometries(microsoft_index, cache, area_bounds))
            tiers.extend([TIER_MICROSOFT] * (len(tree.geometries) - prev_count))
            credits.append(MICROSOFT_ATTRIBUTION)
        metadata = reader.metadata()
        attribution = metadata.get("attribution")
        metadata["attribution"] = " | ".join(filter(None, (attribution, *credits)))
        updated = 0
        try:
            with write(partial) as writer:
                for (zoom, x, y), data in all_tiles(read):
                    if zoom == ZOOM and (tile is None or tile == (x, y)):
                        data, count = replace_buildings(
                            data, tree, tile_bounds(x, y), x=x, y=y, tiers=tiers, zoom=zoom
                        )
                        updated += bool(count)
                        if (x, y) == (13045, 7698):
                            print(f"14/{x}/{y}: {count:,} building features", flush=True)
                    writer.write_tile(zxy_to_tileid(zoom, x, y), data)
                if not updated and allow_empty:
                    return False
                if not updated:
                    raise ValueError("No zoom-14 tiles were updated")
                writer.finalize(header, metadata)
            partial.rename(output)
        finally:
            partial.unlink(missing_ok=True)
    print(f"{updated:,} updated tiles. {base.stat().st_size:,} -> {output.stat().st_size:,} bytes")
    return True


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", type=Path)
    parser.add_argument("index", type=Path, help="Overture collections GeoParquet index for the release")
    parser.add_argument("output", type=Path)
    parser.add_argument("--tile", nargs=2, type=int, metavar=("X", "Y"),
                        help="Only replace this zoom-14 tile for a local comparison")
    args = parser.parse_args()
    build(args.base, args.index, args.output, tuple(args.tile) if args.tile else None)
