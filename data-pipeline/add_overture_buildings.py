"""Build an experimental PMTiles archive with Overture footprints at zoom 14.

Requires pmtiles 3.8.2, shapely 2.1+, pyarrow and mapbox-vector-tile 2.x.
Use the Overture collections GeoParquet index for a specific release. This
reuses the original tile coverage and keeps every other vector layer intact.
"""

import argparse
import gzip
import math
from pathlib import Path

import mapbox_vector_tile
import pyarrow.compute as pc
import pyarrow.parquet as pq
from mapbox_vector_tile.Mapbox import vector_tile_pb2
from pmtiles.reader import Reader, MmapSource, all_tiles
from pmtiles.tile import Compression, TileType, zxy_to_tileid
from pmtiles.writer import write
from pyarrow import fs
from shapely import STRtree, box, from_wkb

ZOOM = 14
ATTRIBUTION = "Overture Maps Foundation (Buildings, ODbL)"


def tile_bounds(x, y):
    scale = 2 ** ZOOM

    def latitude(row):
        return math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * row / scale))))

    return (x / scale * 360 - 180, latitude(y + 1),
            (x + 1) / scale * 360 - 180, latitude(y))


def overture_geometries(index, bounds, allow_empty=False):
    west, south, east, north = bounds
    overlap = ((pc.field("bbox", "xmin") < east) & (pc.field("bbox", "xmax") > west)
               & (pc.field("bbox", "ymin") < north) & (pc.field("bbox", "ymax") > south))
    assets = pq.read_table(index).filter(
        overlap & (pc.field("collection") == "building") & (pc.field("type") == "Feature")
    )["assets"]
    s3 = fs.S3FileSystem(anonymous=True, region="us-west-2", connect_timeout=15, request_timeout=60)
    geometries = []
    paths = {asset["aws"]["alternate"]["s3"]["href"].removeprefix("s3://")
             for asset in assets.to_pylist()}
    for path in sorted(paths):
        print(f"Reading {path}", flush=True)
        rows = pq.read_table(path, filesystem=s3, columns=["geometry"], filters=overlap)
        geometries.extend(from_wkb(rows["geometry"].to_numpy()))
    if not geometries and not allow_empty:
        raise ValueError("No Overture buildings overlap the archive")
    return STRtree([geom for geom in geometries if geom is not None and geom.is_valid])


def replace_buildings(data, tree, bounds):
    area = box(*bounds)
    candidates = tree.query(area, predicate="intersects")
    features = []
    for index in sorted(candidates):
        clipped = tree.geometries[index].intersection(area)
        if clipped.geom_type in ("Polygon", "MultiPolygon") and not clipped.is_empty:
            features.append({"geometry": clipped})
    if not features:
        return data, 0

    encoded = mapbox_vector_tile.encode(
        {"name": "building", "features": features},
        default_options={"quantize_bounds": bounds, "extents": 4096},
    )
    replacement = vector_tile_pb2.tile.FromString(encoded).layers[0]
    if not replacement.features:
        return data, 0
    tile = vector_tile_pb2.tile.FromString(gzip.decompress(data))
    for layer in tile.layers:
        if layer.name == "building":
            layer.CopyFrom(replacement)
            break
    else:
        tile.layers.add().CopyFrom(replacement)
    return gzip.compress(tile.SerializeToString(), mtime=0), len(replacement.features)


def build(base, index, output, tile=None, *, allow_empty=False, microsoft_index=None, cache=None):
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
        tree = overture_geometries(index, area_bounds, allow_empty or microsoft_index is not None)
        credits = [ATTRIBUTION]
        if microsoft_index is not None:
            from microsoft_building_footprints import ATTRIBUTION as MICROSOFT_ATTRIBUTION, geometries, merge
            tree = merge(tree, geometries(microsoft_index, cache, area_bounds))
            credits.append(MICROSOFT_ATTRIBUTION)
        metadata = reader.metadata()
        attribution = metadata.get("attribution")
        metadata["attribution"] = " | ".join(filter(None, (attribution, *credits)))
        updated = 0
        try:
            with write(partial) as writer:
                for (zoom, x, y), data in all_tiles(read):
                    if zoom == ZOOM and (tile is None or tile == (x, y)):
                        data, count = replace_buildings(data, tree, tile_bounds(x, y))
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
