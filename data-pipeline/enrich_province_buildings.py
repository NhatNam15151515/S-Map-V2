#!/usr/bin/env python3
"""Enrich existing province packs with buildings and optional predicted addresses."""

import argparse
from copy import copy
import json
import re
import shutil
import tempfile
from pathlib import Path
from zipfile import ZipFile

from add_overture_buildings import build
from build_province_packs import REQUIRED_FILES, sha256_file
from vietnam_provinces_2025 import PROVINCES_2025


def repack(source, output, index, work, previous_base, microsoft_index, cache, interpolate=False):
    with tempfile.TemporaryDirectory(dir=work) as staging:
        stage = Path(staging)
        original = stage / "original.pmtiles"
        upgraded = stage / "tiles.pmtiles"
        with ZipFile(source) as old:
            if sorted(old.namelist()) != sorted(REQUIRED_FILES):
                raise ValueError(f"Unexpected archive layout: {source}")
            with old.open("tiles.pmtiles") as tiles, original.open("wb") as target:
                shutil.copyfileobj(tiles, target)
            if not build(original, index, upgraded, allow_empty=True,
                         microsoft_index=microsoft_index, cache=cache):
                shutil.copyfile(original, upgraded)
            if interpolate:
                from interpolate_addresses import retrofit
                poi_db = stage / "poi.db"
                with old.open(poi_db.name) as content, poi_db.open("wb") as target:
                    shutil.copyfileobj(content, target)
                retrofit(poi_db, upgraded)
            package = stage / output.name
            with ZipFile(package, "w") as new:
                new.write(upgraded, "tiles.pmtiles", compress_type=old.getinfo("tiles.pmtiles").compress_type)
                for name in ("graph.ghz", "poi.db"):
                    if name == "poi.db" and interpolate:
                        new.write(poi_db, name, compress_type=old.getinfo(name).compress_type)
                    else:
                        with old.open(name) as content, new.open(copy(old.getinfo(name)), "w") as target:
                            shutil.copyfileobj(content, target)
        with ZipFile(package) as result:
            if result.testzip() is not None:
                raise ValueError(f"Corrupt ZIP: {package}")
        receipt = {
            "index_sha256": sha256_file(index),
            "microsoft_index_sha256": sha256_file(microsoft_index) if microsoft_index else None,
            "source_sha256": previous_base["sha256"],
            "interpolated_addresses": interpolate,
            "size_bytes": package.stat().st_size,
            "sha256": sha256_file(package),
        }
        package.replace(output)
        output.with_suffix(".json").write_text(json.dumps(receipt), encoding="utf-8")
        return receipt


def build_packs(source, output, index, version, selected, release_url, microsoft_index=None, interpolate=False):
    manifest = json.loads((source / "provinces_manifest.json").read_text(encoding="utf-8"))
    provinces = {entry["code"]: entry for entry in manifest["provinces"]}
    for code in selected:
        base = provinces.get(code, {}).get("base_pack")
        if not base:
            raise ValueError(f"Missing base pack for {code}")
        item = source / f"{code.lower()}-base-{base['version']}.zip"
        if not item.is_file():
            raise FileNotFoundError(item)

    output.mkdir(parents=True, exist_ok=True)
    index_hash = sha256_file(index)
    microsoft_hash = sha256_file(microsoft_index) if microsoft_index else None
    for code in selected:
        province = provinces[code]
        previous = province["base_pack"]
        prefix = code.lower()
        item = source / f"{prefix}-base-{previous['version']}.zip"
        if sha256_file(item) != previous["sha256"]:
            raise ValueError(f"Base ZIP differs from manifest: {item}")
        target = output / f"{prefix}-base-{version}.zip"
        receipt_path = target.with_suffix(".json")
        receipt = json.loads(receipt_path.read_text(encoding="utf-8")) if receipt_path.exists() else {}
        if (not target.exists() or receipt.get("index_sha256") != index_hash
                or receipt.get("microsoft_index_sha256") != microsoft_hash
                or receipt.get("source_sha256") != previous["sha256"]
                or receipt.get("interpolated_addresses", False) != interpolate
                or receipt.get("sha256") != sha256_file(target)):
            print(f"Building {code}", flush=True)
            cache = output / "_microsoft" / (microsoft_hash or "unused")
            receipt = repack(item, target, index, output, previous, microsoft_index, cache, interpolate)
        else:
            print(f"Reusing verified output for {code}", flush=True)
        new_base = {
            "version": version,
            "size_bytes": receipt["size_bytes"],
            "sha256": receipt["sha256"],
            "object_key": str(Path(previous["object_key"]).with_name(f"base-{version}.zip")).replace("\\", "/"),
        }
        if release_url:
            new_base["url"] = f"{release_url.rstrip('/')}/{target.name}"
        province["base_pack"] = new_base
        print(f"{code}: {previous['size_bytes']:,} -> {receipt['size_bytes']:,} bytes", flush=True)

    # Publish the manifest locally only when all requested packs exist and passed ZIP verification.
    pending = output / "provinces_manifest.json.tmp"
    pending.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    pending.replace(output / "provinces_manifest.json")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="Existing release directory with ZIPs and manifest")
    parser.add_argument("output", type=Path)
    parser.add_argument("index", type=Path, help="Overture collections GeoParquet index")
    parser.add_argument("--version", required=True)
    parser.add_argument("--provinces", nargs="+", choices=[province.code for province in PROVINCES_2025])
    parser.add_argument("--release-url", default="", help="Optional URL prefix for release ZIP assets")
    parser.add_argument("--microsoft-index", type=Path, help="Optional Microsoft dataset-links.csv snapshot")
    parser.add_argument("--interpolate-addresses", action="store_true",
                        help="Populate address estimates and rebuild FTS5 in the staged province database")
    args = parser.parse_args()
    if args.source.resolve() == args.output.resolve():
        parser.error("Choose a separate output directory")
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*", args.version):
        parser.error("Invalid version")
    build_packs(args.source, args.output, args.index, args.version,
                args.provinces or [province.code for province in PROVINCES_2025], args.release_url,
                args.microsoft_index, args.interpolate_addresses)
