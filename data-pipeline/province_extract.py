"""Spatial extracts for Android base packs. Work in WGS84 except for metric buffering."""

import json
import math
import os
import sqlite3
import subprocess
import tempfile
import zipfile
from contextlib import closing, ExitStack
from pathlib import Path

import shapely
from pmtiles.reader import MmapSource, Reader, all_tiles
from pmtiles.tile import zxy_to_tileid
from pmtiles.writer import Writer
from pyproj import Transformer
from shapely.geometry import mapping, shape
from shapely.ops import transform

HERE = Path(__file__).resolve().parent


def buffered_polygon(geometry, km):
    polygon = shape(geometry)
    if (polygon.geom_type not in ("Polygon", "MultiPolygon") or polygon.is_empty
            or not polygon.is_valid or not math.isfinite(km) or km < 0):
        raise ValueError("Expected a valid province polygon and nonnegative buffer")
    center = polygon.centroid
    local = f"+proj=aeqd +lat_0={center.y} +lon_0={center.x} +units=m +datum=WGS84"
    project = Transformer.from_crs("EPSG:4326", local, always_xy=True)
    metric = transform(project.transform, polygon)
    return transform(Transformer.from_crs(local, "EPSG:4326", always_xy=True).transform,
                     metric.buffer(km * 1000))


def split_roads(pbf, regions):
    # Keep complete ways across the cut, including nodes just outside the polygon.
    with tempfile.TemporaryDirectory() as tmp:
        # complete_ways allocates bitsets per province up to the largest OSM ID.
        # Compact the temporary routing input only. POI keys retain original IDs.
        dense = Path(tmp) / "dense.osm.pbf"
        subprocess.run(["osmium", "renumber", str(pbf), "-o", str(dense)], check=True)
        extracts = []
        for folder, polygon in regions.items():
            boundary = Path(tmp) / f"{folder.name}.geojson"
            boundary.write_text(json.dumps({"type": "Feature", "properties": {},
                                            "geometry": mapping(polygon)}), encoding="utf-8")
            extracts.append({"output": (folder / "roads.osm.pbf").resolve().as_posix(),
                             "polygon": {"file_name": boundary.resolve().as_posix(),
                                         "file_type": "geojson"}})
        config = Path(tmp) / "extracts.json"
        config.write_text(json.dumps({"extracts": extracts}), encoding="utf-8")
        subprocess.run(["osmium", "extract", "-s", "complete_ways", "-c", str(config),
                        "--overwrite", str(dense)], check=True)


def tile_bounds(z, x, y):
    n = 2 ** z

    def latitude(row):
        return math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * row / n))))

    return shapely.box(x / n * 360 - 180, latitude(y + 1),
                       (x + 1) / n * 360 - 180, latitude(y))


def split_tiles(source, regions):
    # Each edge tile is kept whole so MVT features retain their original tile coordinates.
    tree = shapely.STRtree(list(regions.values()))
    with ExitStack() as stack:
        get_bytes = MmapSource(stack.enter_context(source.open("rb")))
        reader = Reader(get_bytes)
        writers = [Writer(stack.enter_context((folder / "tiles.pmtiles").open("wb")))
                   for folder in regions]
        for zxy, data in all_tiles(get_bytes):
            tile_id = zxy_to_tileid(*zxy)
            for idx in tree.query(tile_bounds(*zxy), predicate="intersects"):
                writers[idx].write_tile(tile_id, data)
        for writer, (folder, polygon) in zip(writers, regions.items()):
            if not writer.addressed_tiles:
                raise ValueError(f"No tiles for {folder}")
            header = reader.header()
            for key, coord in zip(("min_lon", "min_lat", "max_lon", "max_lat"), polygon.bounds):
                header[key + "_e7"] = round(coord * 1e7)
            center = polygon.representative_point()
            header.update(center_lon_e7=round(center.x * 1e7), center_lat_e7=round(center.y * 1e7))
            writer.finalize(header, reader.metadata())


def split_pois(source, folder, polygon, boundaries=None, roads=None, *, interpolate_addresses=False, **options):
    """Keep national IDs and schema, plus the Android pack table names."""
    target = folder / "poi.db"
    target.unlink(missing_ok=True)
    shapely.prepare(polygon)
    with closing(sqlite3.connect(target, uri=True)) as db:
        db.execute("ATTACH DATABASE ? AS national", (source.resolve().as_uri() + "?mode=ro",))
        db.execute("CREATE TEMP TABLE selected(id INTEGER PRIMARY KEY)")
        west, south, east, north = polygon.bounds
        rows = db.execute("""
            SELECT p.id, p.lon, p.lat FROM national.poi_rtree r
            JOIN national.poi p ON p.id = r.id
            WHERE r.max_lon >= ? AND r.min_lon <= ? AND r.max_lat >= ? AND r.min_lat <= ?
        """, (west, east, south, north))
        while batch := rows.fetchmany(8192):
            ids, xs, ys = zip(*batch)
            inside = shapely.intersects_xy(polygon, xs, ys)
            db.executemany("INSERT INTO selected VALUES (?)",
                           ((i,) for i, keep in zip(ids, inside) if keep))
        from province_addresses import copy_selected, enrich
        copy_selected(db)
        if boundaries is not None:
            enrich(db, boundaries, roads, polygon, **options)
            if interpolate_addresses:
                from interpolate_addresses import populate
                populate(db, folder / "tiles.pmtiles", polygon)
        elif interpolate_addresses:
            raise ValueError("Building-aware interpolation requires address enrichment")
        content = "poi_display" if boundaries is not None else "pois"
        db.executescript(f"""
            CREATE INDEX poi_key ON pois(osm_id);
            CREATE INDEX poi_street ON pois(street, housenumber);
            CREATE VIRTUAL TABLE poi_fts USING fts5(name, name_ascii, category, address,
                address_ascii, admin_aliases, scope, content='{content}', content_rowid='id', detail=none, columnsize=0);
            INSERT INTO poi_fts(poi_fts) VALUES('rebuild');
            CREATE VIRTUAL TABLE poi_rtree USING rtree(id, min_lat, max_lat, min_lon, max_lon);
            INSERT INTO poi_rtree SELECT id, lat, lat, lon, lon FROM pois;
            INSERT INTO poi_fts(poi_fts) VALUES('optimize');
            VACUUM;
        """)
        if not db.execute("SELECT 1 FROM pois LIMIT 1").fetchone():
            raise ValueError(f"No POIs for {folder}")
        db.commit()


def compile_importer(jar, work):
    subprocess.run(["javac", "-encoding", "UTF-8", "-cp", str(jar), "-d", str(work),
                    str(HERE / "tools/GraphImporter.java")], check=True)


def build_graph(jar, folder):
    with tempfile.TemporaryDirectory(dir=folder) as tmp:
        graph = Path(tmp) / "graph"
        with (folder / "import.log").open("w") as log:
            subprocess.run(["java", "-Xmx2g", "-XX:ActiveProcessorCount=3", "-cp",
                            os.pathsep.join(map(str, (jar, folder.parent))), "GraphImporter",
                            "--pbf", str(folder / "roads.osm.pbf"), "--graph-dir", str(graph),
                            "--custom-model", str(HERE / "custom_model_moped.json")],
                           stdout=log, stderr=subprocess.STDOUT, check=True)
        if not all((graph / name).is_file() for name in ("properties", "edges", "nodes", "location_index")):
            raise ValueError(f"Incomplete routing graph for {folder}")
        with zipfile.ZipFile(folder / "graph.ghz", "w", zipfile.ZIP_DEFLATED) as archive:
            for item in sorted(graph.iterdir()):
                if item.is_file() and not item.name.endswith(".lock"):
                    archive.write(item, arcname=item.name)
