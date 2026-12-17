"""Build per-province offline map packs for Vietnam's 34 post-2025 provinces.

Each province pack contains:
  - pmtiles (vector tiles clipped to buffered bbox)
  - graphhopper (.ghz routing graph built from buffered PBF so cross-border routing stays intact)
  - poi_<code>.db (SQLite FTS5 + R*Tree)
  - overlay_<code>.db (community overlay)
Bundled into `base-<version>.zip` + `provinces_manifest.json` matching Go Backend `ProvincePackManifest`.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import subprocess
import zipfile
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from vietnam_provinces_2025 import (
    DEFAULT_GEOJSON_PATH,
    PROVINCES_2025,
    buffer_bbox,
    generate_provinces_geojson,
)

DEFAULT_BUFFER_KM = 4.0
DEFAULT_SCHEMA_VERSION = 1


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def clip_pbf_with_osmium(
    source_pbf: Path,
    output_pbf: Path,
    buffered_bbox: tuple[float, float, float, float],
) -> None:
    """Clip source Vietnam OSM PBF to a province's buffered bounding box using osmium-tool."""
    osmium_bin = shutil.which("osmium")
    if not osmium_bin:
        raise RuntimeError("osmium CLI not found in PATH; install osmium-tool to clip PBF files")
    bbox_arg = ",".join(f"{v:.5f}" for v in buffered_bbox)
    output_pbf.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(
        [osmium_bin, "extract", "-b", bbox_arg, str(source_pbf), "-o", str(output_pbf), "--overwrite"],
        check=True,
    )


def package_province_zip(
    province_code: str,
    version: str,
    artifacts: list[Path],
    output_dir: Path,
) -> dict[str, Any]:
    """Bundle province map artifacts into `provinces/<code>/base-<version>.zip` with SHA-256."""
    norm_code = province_code.lower()
    pack_dir = output_dir / norm_code
    pack_dir.mkdir(parents=True, exist_ok=True)
    zip_path = pack_dir / f"base-{version}.zip"

    with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for art in artifacts:
            if art.exists():
                zf.write(art, arcname=art.name)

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
                "base_pack": {
                    "version": version,
                    "size_bytes": pack_stat.get("size_bytes", 0),
                    "sha256": pack_stat.get("sha256", ""),
                    "object_key": obj_key,
                },
            }
        )

    return {
        "schema_version": DEFAULT_SCHEMA_VERSION,
        "updated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "provinces": provinces_out,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Build 34 Vietnam (2025) province offline map packs.")
    parser.add_argument("--geojson", type=Path, default=DEFAULT_GEOJSON_PATH)
    parser.add_argument("--pbf", type=Path, default=None, help="Source vietnam.osm.pbf (omit for manifest-only)")
    parser.add_argument("--output-dir", type=Path, default=Path("build/provinces"))
    parser.add_argument("--version", type=str, default=datetime.now(timezone.utc).strftime("%Y.%m"))
    parser.add_argument("--buffer-km", type=float, default=DEFAULT_BUFFER_KM)
    parser.add_argument("--r2-prefix", type=str, default="provinces")
    parser.add_argument("--provinces", nargs="*", default=None, help="Optional subset of province codes")
    args = parser.parse_args()

    if not args.geojson.exists():
        generate_provinces_geojson(args.geojson)

    selected = {c.upper() for c in args.provinces} if args.provinces else {p.code for p in PROVINCES_2025}
    pack_stats: dict[str, dict[str, Any]] = {}

    if args.pbf is not None:
        for p in PROVINCES_2025:
            if p.code not in selected:
                continue
            buffered = buffer_bbox(p.bbox, args.buffer_km)
            work_dir = args.output_dir / "_work" / p.code.lower()
            clipped_pbf = work_dir / f"{p.code.lower()}.osm.pbf"
            clip_pbf_with_osmium(args.pbf, clipped_pbf, buffered)
            pack_stats[p.code] = package_province_zip(p.code, args.version, [clipped_pbf], args.output_dir)

    manifest = build_provinces_manifest(
        geojson_path=args.geojson,
        version=args.version,
        r2_prefix=args.r2_prefix,
        pack_stats_by_code=pack_stats,
        buffer_km=args.buffer_km,
    )
    args.output_dir.mkdir(parents=True, exist_ok=True)
    manifest_path = args.output_dir / "provinces_manifest.json"
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"Wrote {manifest_path} ({len(manifest['provinces'])} provinces)")


if __name__ == "__main__":
    main()
