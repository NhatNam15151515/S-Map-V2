#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Rebuild a province pack's poi.db with fresh Overture Places (2026-12-16.0+) and v1.2.2 quality gates,
reusing existing graph.ghz, tiles.pmtiles, and overlay.db unchanged."""

import argparse
import hashlib
import json
import math
import shutil
import sqlite3
import sys
import tempfile
import zipfile
from collections import Counter, defaultdict
from pathlib import Path

if sys.platform == "win32":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.stderr.reconfigure(encoding="utf-8")

PIPELINE_DIR = Path(__file__).parent
sys.path.insert(0, str(PIPELINE_DIR))

from address_normalizer import _parse_house_street, clean_address_text, is_date_street_name, normalize
from address_sources import RoadLookup, street_key
from build_poi_database import (
    OVERTURE_CATEGORY_MAP,
    _has_contact_info,
    _overture_category,
    _overture_update_time,
    calculate_prominence,
    evaluate_overture_place,
    remove_vietnamese_accents,
)
from config import OVERTURE_QUALITY_CONFIG, OVERTURE_RELEASE
from province_addresses import filter_monotonic_anchors

METERS_PER_DEG_LAT = 111195.0


def _build_road_lookup(cur: sqlite3.Cursor) -> RoadLookup:
    line_origins = {
        lid: (lat, lon, sx)
        for lid, lon, lat, sx in cur.execute("SELECT id, lon, lat, sx FROM address_line")
    }
    line_coords = defaultdict(list)
    for lid, m, x, y in cur.execute("SELECT line, m, x, y FROM address_vertex ORDER BY line, m"):
        orig = line_origins.get(lid)
        if orig and orig[2]:
            olat, olon, sx = orig
            line_coords[lid].append((olon + x / sx, olat + y / METERS_PER_DEG_LAT))

    line_votes = defaultdict(lambda: defaultdict(int))
    for lid, gkey, gstreet in cur.execute(
        "SELECT a.line, g.street_key, g.street FROM address_anchor a "
        "JOIN observation o ON o.id = a.id JOIN address_group g ON g.id = o.street_id "
        "WHERE a.line IS NOT NULL"
    ):
        k = street_key(gstreet or gkey or "")
        if k:
            line_votes[lid][k] += 1

    roads_dict = defaultdict(list)
    for lid, coords in line_coords.items():
        if len(coords) >= 2 and lid in line_votes:
            k = max(line_votes[lid].items(), key=lambda kv: kv[1])[0]
            roads_dict[k].append(coords)
    return RoadLookup(roads_dict)


def _load_fresh_overture_metadata(s3_index: Path, bbox: tuple[float, float, float, float]) -> dict[str, dict]:
    """Fetch fresh Overture Places attributes (operating_status, confidence, phones, websites, sources, addresses)
    for the given bbox directly from Overture S3 Parquet."""
    import pyarrow.compute as pc
    import pyarrow.fs as pafs
    import pyarrow.parquet as pq

    west, south, east, north = bbox
    bbox_col = pc.field("bbox")
    overlap = (
        (pc.struct_field(bbox_col, "xmax") >= west)
        & (pc.struct_field(bbox_col, "xmin") <= east)
        & (pc.struct_field(bbox_col, "ymax") >= south)
        & (pc.struct_field(bbox_col, "ymin") <= north)
    )
    assets = pq.read_table(
        s3_index,
        columns=["assets"],
        filters=overlap & (pc.field("collection") == "place") & (pc.field("type") == "Feature"),
    )["assets"]
    place_files = sorted({
        asset["aws"]["alternate"]["s3"]["href"].removeprefix("s3://")
        for asset in assets.to_pylist()
    })
    print(f"[S3] Reading {len(place_files)} Overture Places Parquet file(s) for bbox={bbox} ...", flush=True)
    s3 = pafs.S3FileSystem(anonymous=True, region="us-west-2", connect_timeout=15, request_timeout=90)
    cols = ["id", "operating_status", "confidence", "phones", "websites", "sources", "addresses", "categories", "bbox"]
    fresh: dict[str, dict] = {}
    for s3_path in place_files:
        print(f"  -> {s3_path}", flush=True)
        pf = pq.ParquetFile(s3_path, filesystem=s3)
        avail = [c for c in cols if c in pf.schema_arrow.names]
        table = pq.read_table(s3_path, filesystem=s3, columns=avail, filters=overlap)
        for rec in table.to_pylist():
            oid = rec.get("id")
            if not oid:
                continue
            addrs = rec.get("addresses") or []
            first_addr = addrs[0] if isinstance(addrs, list) and addrs else {}
            if not isinstance(first_addr, dict):
                first_addr = {}
            fresh[f"overture:{oid}"] = {
                "operating_status": (rec.get("operating_status") or "").strip().lower(),
                "confidence": rec.get("confidence"),
                "has_contact": 1 if _has_contact_info(rec, OVERTURE_QUALITY_CONFIG) else 0,
                "source_updated_at": _overture_update_time(rec),
                "freeform": (first_addr.get("freeform") or "").strip(),
            }
    print(f"[S3] Loaded {len(fresh):,} fresh Overture Places records ({OVERTURE_RELEASE}).", flush=True)
    return fresh


def upgrade_pack(src_zip: Path, out_zip: Path, s3_index: Path, version: str = "1.2.2"):
    out_zip.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="smap_v122_") as tmp:
        tmp_dir = Path(tmp)
        with zipfile.ZipFile(src_zip, "r") as zf:
            zf.extractall(tmp_dir)

        poi_db = next(tmp_dir.rglob("poi.db"), None)
        if poi_db is None:
            raise FileNotFoundError(f"poi.db not found in {src_zip}")

        before_size = poi_db.stat().st_size
        con = sqlite3.connect(str(poi_db))
        cur = con.cursor()

        # Compute exact bbox of existing province pois
        min_lat, max_lat, min_lon, max_lon = cur.execute(
            "SELECT MIN(lat), MAX(lat), MIN(lon), MAX(lon) FROM pois"
        ).fetchone()
        bbox = (min_lon - 0.01, min_lat - 0.01, max_lon + 0.01, max_lat + 0.01)

        road_lookup = _build_road_lookup(cur)
        fresh_overture = _load_fresh_overture_metadata(s3_index, bbox)

        # Add v1.2.2 metadata columns if missing
        existing_cols = {r[1] for r in cur.execute("PRAGMA table_info(pois)")}
        for col_ddl in (
            "confidence REAL",
            "source_updated_at TEXT",
            "has_contact INTEGER NOT NULL DEFAULT 0",
            "source_tier INTEGER NOT NULL DEFAULT 1",
        ):
            if col_ddl.split()[0] not in existing_cols:
                cur.execute(f"ALTER TABLE pois ADD COLUMN {col_ddl}")

        cur.execute("UPDATE pois SET source_tier = 0 WHERE osm_id LIKE 'interpolated%'")

        drop_ids = []
        poi_updates = []
        date_street_fixed = 0
        addr_cleaned = 0
        drop_reasons = Counter()

        rows = cur.execute(
            "SELECT id, osm_id, name, address, street, street_core, housenumber, house_no, "
            "lat, lon, category, sub_category, prominence FROM pois"
        ).fetchall()

        for pid, osm_id, name, addr, st, st_core, hnum, hno, lat, lon, cat, sub_cat, prom in rows:
            raw_addr = addr or ""
            eff_addr = clean_address_text(raw_addr)
            eff_st_core = st_core or ""
            eff_hnum = hnum or ""
            eff_hno = hno or ""

            # Fix date-based street names like "3 Tháng 2" that older normalizer split into house=3, street_core="thang 2"
            first_clause = normalize(eff_addr.split(",")[0]) if eff_addr else ""
            if eff_st_core in ("thang 2", "thang 4", "thang 9", "thang 5", "thang 3", "thang 10", "thang 12"):
                # Try to recover full date street from address clause
                m_clause = first_clause
                if is_date_street_name(m_clause):
                    eff_st_core = m_clause
                    eff_hnum = ""
                    eff_hno = ""
                    date_street_fixed += 1
                else:
                    # e.g. "296 duong 3 thang 2" or "186 3 thang 2"
                    parts = m_clause.split()
                    for idx in range(max(0, len(parts) - 3)):
                        cand = " ".join(parts[idx : idx + 3])
                        if is_date_street_name(cand):
                            eff_st_core = cand
                            date_street_fixed += 1
                            break

            if not (osm_id and osm_id.startswith("overture:")):
                if eff_addr != raw_addr or eff_st_core != (st_core or ""):
                    if eff_addr != raw_addr:
                        addr_cleaned += 1
                    poi_updates.append((
                        eff_addr,
                        remove_vietnamese_accents(eff_addr),
                        eff_st_core,
                        eff_hnum,
                        eff_hno,
                        prom,
                        None,
                        None,
                        0,
                        0 if (osm_id and osm_id.startswith("interpolated")) else 1,
                        pid,
                    ))
                continue

            meta = fresh_overture.get(osm_id)
            if meta is None:
                # Disappeared from Overture 2026-12-16.0 release -> dropped as dead/closed POI
                drop_ids.append((pid,))
                drop_reasons["overture:removed_in_latest_release"] += 1
                continue

            # Prefer fresh cleaned freeform address if present
            if meta["freeform"]:
                fresh_clean = clean_address_text(meta["freeform"])
                if fresh_clean:
                    eff_addr = fresh_clean
            if eff_addr != raw_addr:
                addr_cleaned += 1

            conf_val = meta["confidence"]
            has_contact = meta["has_contact"]
            updated_at = meta["source_updated_at"]
            base_prom = calculate_prominence({"_confidence": conf_val}, cat or "other", sub_cat or "general")

            rec = {
                "lat": lat,
                "lon": lon,
                "street": st or eff_st_core or "",
                "housenumber": eff_hnum or eff_hno or "",
                "house_no": eff_hno or eff_hnum or "",
                "address": eff_addr,
                "category": cat or "",
                "sub_category": sub_cat or "",
                "operating_status": meta["operating_status"],
                "confidence": conf_val,
                "has_contact": has_contact,
                "source_updated_at": updated_at,
                "prominence": base_prom,
            }
            decision = evaluate_overture_place(
                rec,
                config=OVERTURE_QUALITY_CONFIG,
                road_lookup=road_lookup,
                now_year=2026,
            )
            if not decision["keep"]:
                drop_ids.append((pid,))
                drop_reasons[decision["reason"]] += 1
                continue

            poi_updates.append((
                eff_addr,
                remove_vietnamese_accents(eff_addr),
                eff_st_core,
                eff_hnum,
                eff_hno,
                decision["prominence"],
                conf_val,
                updated_at or None,
                has_contact,
                decision["source_tier"],
                pid,
            ))

        print(f"[FILTER] Overture dropped: {len(drop_ids):,} | breakdown: {dict(drop_reasons)}", flush=True)
        print(f"[CLEAN] Addresses cleaned: {addr_cleaned:,} | Date-streets fixed: {date_street_fixed:,}", flush=True)

        cur.executemany(
            "UPDATE pois SET address=?, address_ascii=?, street_core=?, housenumber=?, house_no=?, "
            "prominence=?, confidence=?, source_updated_at=?, has_contact=?, source_tier=? WHERE id=?",
            poi_updates,
        )
        cur.executemany("DELETE FROM pois WHERE id = ?", drop_ids)

        # Clean address_anchor with monotonicity guard
        by_line_side = defaultdict(list)
        for aid, lid, side, chainage, offset_m, hmain in cur.execute(
            "SELECT a.id, a.line, a.side, a.chainage_m, a.offset_m, o.house_no_main "
            "FROM address_anchor a JOIN observation o ON o.id = a.id WHERE a.line IS NOT NULL"
        ).fetchall():
            by_line_side[(lid, side)].append((aid, chainage, hmain, offset_m))

        keep_anchors = {
            a[0]
            for items in by_line_side.values()
            for a in filter_monotonic_anchors(items, max_offset_m=45)
        }
        all_anchors = {r[0] for r in cur.execute("SELECT id FROM address_anchor").fetchall()}
        drop_anchors = [(aid,) for aid in (all_anchors - keep_anchors)]
        cur.executemany("DELETE FROM address_anchor WHERE id = ?", drop_anchors)
        print(f"[ANCHOR] Kept {len(keep_anchors):,} / {len(all_anchors):,} monotonic anchors.", flush=True)

        # Update db_meta
        cur.execute("INSERT OR REPLACE INTO db_meta(key, value) VALUES('overture_places_release', ?)", (OVERTURE_RELEASE,))
        cur.execute("INSERT OR REPLACE INTO db_meta(key, value) VALUES('pack_version', ?)", (version,))

        # Rebuild FTS5 & R*Tree
        cur.execute("INSERT INTO poi_fts(poi_fts) VALUES('rebuild')")
        cur.execute("DELETE FROM poi_rtree")
        cur.execute("INSERT INTO poi_rtree(id, min_lat, max_lat, min_lon, max_lon) SELECT id, lat, lat, lon, lon FROM pois")
        con.commit()
        cur.execute("VACUUM")
        con.close()

        after_size = poi_db.stat().st_size
        print(f"[SIZE] poi.db: {before_size / 1e6:.2f} MB -> {after_size / 1e6:.2f} MB ({(after_size - before_size) * 100.0 / before_size:+.2f}%)")

        # Repack zip reusing untouched graph.ghz, tiles.pmtiles, overlay.db
        if out_zip.exists():
            out_zip.unlink()
        with zipfile.ZipFile(out_zip, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zout:
            for file_path in sorted(tmp_dir.rglob("*")):
                if file_path.is_file():
                    arcname = file_path.relative_to(tmp_dir).as_posix()
                    zout.write(file_path, arcname)

        sha = hashlib.sha256(out_zip.read_bytes()).hexdigest()
        print(f"[PACK] Built {out_zip} ({out_zip.stat().st_size / 1e6:.2f} MB, sha256={sha[:12]}...)", flush=True)


def main():
    parser = argparse.ArgumentParser(description="Upgrade province pack poi.db to v1.2.2 Overture quality filters.")
    parser.add_argument("--src-zip", type=Path, required=True)
    parser.add_argument("--out-zip", type=Path, required=True)
    parser.add_argument("--s3-index", type=Path, required=True)
    parser.add_argument("--version", default="1.2.2")
    args = parser.parse_args()
    upgrade_pack(args.src_zip, args.out_zip, args.s3_index, version=args.version)


if __name__ == "__main__":
    main()
