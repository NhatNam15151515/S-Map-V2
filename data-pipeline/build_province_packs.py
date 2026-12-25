"""Build Android-ready province packs and a manifest for GitHub Releases or R2."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import zipfile
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from province_extract import buffered_polygon, build_graph, compile_importer, split_pois, split_roads, split_tiles
from vietnam_provinces_2025 import PROVINCES_2025, buffer_bbox

BOUNDARIES = (Path(__file__).resolve().parents[1] / "android/feature/settings/src/main/assets"
              / "boundaries/vietnam_provinces_2025_hdx.geojson")
REQUIRED_FILES = ("tiles.pmtiles", "graph.ghz", "poi.db")
DEFAULT_BUFFER_KM = 4.0
DEFAULT_SCHEMA_VERSION = 1


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def package_province_zip(
    province_code: str,
    version: str,
    artifacts: list[Path],
    output_dir: Path,
) -> dict[str, Any]:
    """Bundle province map artifacts into `provinces/<code>/base-<version>.zip` with SHA-256."""
    if (len(artifacts) != len(REQUIRED_FILES) or {p.name for p in artifacts} != set(REQUIRED_FILES)
            or not all(p.is_file() and p.stat().st_size for p in artifacts)):
        raise ValueError(f"Incomplete base pack for {province_code}")
    norm_code = province_code.lower()
    pack_dir = output_dir / norm_code
    pack_dir.mkdir(parents=True, exist_ok=True)
    zip_path = pack_dir / f"base-{version}.zip"

    with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for art in artifacts:
            compression = zipfile.ZIP_DEFLATED if art.name == "poi.db" else zipfile.ZIP_STORED
            zf.write(art, arcname=art.name, compress_type=compression)

    return {
        "version": version,
        "size_bytes": zip_path.stat().st_size,
        "sha256": sha256_file(zip_path),
        "local_path": str(zip_path),
    }


def build_provinces_manifest(
    geojson_path: Path,
    version: str,
    r2_prefix: str = "provinces",
    pack_stats_by_code: dict[str, dict[str, Any]] | None = None,
    buffer_km: float = DEFAULT_BUFFER_KM,
    release_url: str = "",
) -> dict[str, Any]:
    """Generate `provinces_manifest.json` matching Go Backend `ProvincePackManifest` contract."""
    geo = json.loads(geojson_path.read_text(encoding="utf-8"))
    stats_map = pack_stats_by_code or {}
    prefix = r2_prefix.strip("/")
    provinces_out: list[dict[str, Any]] = []

    for feat in geo.get("features", []):
        props = feat.get("properties", {})
        if props.get("feature_type", "province") != "province":
            continue
        code = props["province_code"]
        norm_code = code.lower()
        bbox = tuple(props["bbox"])
        pack_stat = stats_map.get(code, {})
        obj_key = f"{prefix}/{norm_code}/base-{version}.zip"

        provinces_out.append(
            {
                "code": code,
                "name": props["name"],
                "region": props.get("region", ""),
                "color_slot": props["color_slot"],
                "merged_from": props.get("merged_from", []),
                "bbox": list(bbox),
                "buffered_bbox": list(buffer_bbox(bbox, buffer_km)),
            }
        )
        if pack_stat:
            base = {"version": version, "size_bytes": pack_stat["size_bytes"],
                    "sha256": pack_stat["sha256"], "object_key": obj_key}
            if release_url:
                base["url"] = f"{release_url.rstrip('/')}/{norm_code}-base-{version}.zip"
            provinces_out[-1]["base_pack"] = base

    return {
        "schema_version": DEFAULT_SCHEMA_VERSION,
        "updated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "provinces": provinces_out,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--geojson", type=Path, default=BOUNDARIES)
    parser.add_argument("--pbf", type=Path, required=True)
    parser.add_argument("--legacy-pbf", type=Path, required=True, help="Vietnam before July 2025")
    parser.add_argument("--crosswalk", type=Path, required=True, help="2025 xa-cu-moi.csv")
    parser.add_argument("--interpolate-addresses", action="store_true",
                        help="Add predicted addresses from the province PMTiles building layer")
    parser.add_argument("--overture-dir", type=Path, help="Optional per-province GeoParquet samples")
    parser.add_argument("--hdx", type=Path, required=True, help="Full HDX vnm_admin_boundaries.geojson.zip")
    parser.add_argument("--tiles", type=Path, required=True)
    parser.add_argument("--poi", type=Path, required=True)
    parser.add_argument("--jar", type=Path, required=True)
    parser.add_argument("--output-dir", type=Path, default=Path("build/provinces"))
    parser.add_argument("--version", required=True)
    parser.add_argument("--buffer-km", type=float, default=DEFAULT_BUFFER_KM)
    parser.add_argument("--r2-prefix", default="provinces")
    parser.add_argument("--release-url", default="", help="GitHub release download URL without asset name")
    parser.add_argument("--provinces", nargs="+", choices=[p.code for p in PROVINCES_2025])
    args = parser.parse_args()
    if not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9._-]*", args.version):
        parser.error("Invalid version")
    selected = set(args.provinces or [p.code for p in PROVINCES_2025])
    work = args.output_dir / "_work"
    regions = {}
    for feat in json.loads(args.geojson.read_text(encoding="utf-8"))["features"]:
        code = feat["properties"]["province_code"]
        if code in selected and feat["properties"]["feature_type"] == "province":
            folder = work / code.lower()
            folder.mkdir(parents=True, exist_ok=True)
            regions[folder] = buffered_polygon(feat["geometry"], args.buffer_km)
    if len(regions) != len(selected):
        parser.error("Incomplete province boundaries")
    from admin_boundaries import AdminBoundaries
    boundaries = AdminBoundaries.from_sources(args.pbf, args.legacy_pbf, args.hdx, args.crosswalk)
    compile_importer(args.jar, work)
    split_tiles(args.tiles, regions)
    split_roads(args.pbf, regions)
    stats = {}
    for folder, polygon in regions.items():
        code = folder.name.upper()
        print(f"Building {code}", flush=True)
        files = sorted(args.overture_dir.glob(f"{folder.name}-*.parquet")) if args.overture_dir else []
        split_pois(args.poi, folder, polygon, boundaries, folder / "roads.osm.pbf", overture=files,
                   interpolate_addresses=args.interpolate_addresses)
        build_graph(args.jar, folder)
        stats[code] = package_province_zip(code, args.version, [folder / p for p in REQUIRED_FILES],
                                           args.output_dir)
        if args.release_url:
            local = Path(stats[code]["local_path"])
            local.replace(args.output_dir / f"{folder.name}-{local.name}")
    manifest = build_provinces_manifest(args.geojson, args.version, args.r2_prefix, stats,
                                        args.buffer_km, args.release_url)
    path = args.output_dir / "provinces_manifest.json"
    path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"Wrote {path} with {len(stats)} packs")


if __name__ == "__main__":
    main()
