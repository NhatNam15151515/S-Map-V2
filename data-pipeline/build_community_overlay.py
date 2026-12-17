"""
Build goi du lieu bo sung sieu nhe `community_overlay.db` (~2-5 MB)
de cap nhat camera toc do, duong sat, bien toc do Mapillary & POI cong dong
ma KHONG can build hay tai lai goi nen `vietnam.zip` (~964 MB).

Schema `community_overlay.db`:
  - `overlay_meta`: version, built_at, hazards_count, speed_signs_count, pois_count
  - `traffic_hazards` + `traffic_hazards_rtree`
  - `speed_limit_signs` + `speed_limit_signs_rtree`
  - `overlay_pois` + `overlay_pois_rtree`
"""

from __future__ import annotations

import argparse
import json
import sqlite3
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence

from aggregate_community_pois import (
    ConsensusPoiRecord,
    aggregate_poi_reports,
    parse_poi_report,
)
from aggregate_community_speed_limits import (
    ConsensusSpeedLimitSign,
    aggregate_reports as aggregate_speed_reports,
    parse_report as parse_speed_report,
)


def init_overlay_schema(conn: sqlite3.Connection) -> None:
    cur = conn.cursor()
    cur.executescript(
        """
        CREATE TABLE IF NOT EXISTS overlay_meta (
            key TEXT PRIMARY KEY,
            value TEXT NOT NULL
        );

        CREATE TABLE IF NOT EXISTS traffic_hazards (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            osm_id TEXT,
            hazard_type TEXT NOT NULL,
            lat REAL NOT NULL,
            lon REAL NOT NULL,
            max_speed_kmh REAL,
            direction_deg REAL,
            name TEXT
        );

        CREATE VIRTUAL TABLE IF NOT EXISTS traffic_hazards_rtree USING rtree(
            id, min_lat, max_lat, min_lon, max_lon
        );

        CREATE TABLE IF NOT EXISTS speed_limit_signs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            lat REAL NOT NULL,
            lon REAL NOT NULL,
            maxspeed_kmh INTEGER NOT NULL,
            heading_deg REAL,
            source TEXT NOT NULL,
            sample_count INTEGER NOT NULL DEFAULT 1,
            confidence REAL NOT NULL DEFAULT 1.0
        );

        CREATE VIRTUAL TABLE IF NOT EXISTS speed_limit_signs_rtree USING rtree(
            id, min_lat, max_lat, min_lon, max_lon
        );

        CREATE TABLE IF NOT EXISTS overlay_pois (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            osm_id TEXT,
            name TEXT NOT NULL,
            name_ascii TEXT NOT NULL,
            category TEXT,
            sub_category TEXT,
            lat REAL NOT NULL,
            lon REAL NOT NULL,
            address TEXT,
            street TEXT,
            housenumber TEXT,
            prominence INTEGER NOT NULL DEFAULT 5
        );

        CREATE VIRTUAL TABLE IF NOT EXISTS overlay_pois_rtree USING rtree(
            id, min_lat, max_lat, min_lon, max_lon
        );
        """
    )
    conn.commit()


def build_overlay_database(
    output_path: Path,
    version: str = "overlay-v1.0.0",
    hazards: Sequence[Dict[str, Any]] = (),
    speed_signs: Sequence[ConsensusSpeedLimitSign] = (),
    pois: Sequence[ConsensusPoiRecord] = (),
) -> Dict[str, int]:
    """Build file `community_overlay.db` moi (atomic overwrite)."""
    output_path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = output_path.with_suffix(".db.tmp")
    if tmp_path.exists():
        tmp_path.unlink()

    conn = sqlite3.connect(str(tmp_path))
    try:
        init_overlay_schema(conn)
        cur = conn.cursor()

        hazards_count = 0
        for h in hazards:
            lat = float(h["lat"])
            lon = float(h["lon"])
            cur.execute(
                """
                INSERT INTO traffic_hazards
                    (osm_id, hazard_type, lat, lon, max_speed_kmh, direction_deg, name)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    h.get("osm_id"),
                    str(h["hazard_type"]),
                    lat,
                    lon,
                    h.get("max_speed_kmh"),
                    h.get("direction_deg"),
                    h.get("name"),
                ),
            )
            row_id = cur.lastrowid
            cur.execute(
                """
                INSERT INTO traffic_hazards_rtree (id, min_lat, max_lat, min_lon, max_lon)
                VALUES (?, ?, ?, ?, ?)
                """,
                (row_id, lat, lat, lon, lon),
            )
            hazards_count += 1

        speed_count = 0
        for s in speed_signs:
            cur.execute(
                """
                INSERT INTO speed_limit_signs
                    (lat, lon, maxspeed_kmh, heading_deg, source, sample_count, confidence)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    s.lat,
                    s.lon,
                    s.speed_limit_kmh,
                    s.heading_deg,
                    f"community_{s.dominant_source}",
                    s.report_count,
                    s.consensus_ratio,
                ),
            )
            row_id = cur.lastrowid
            cur.execute(
                """
                INSERT INTO speed_limit_signs_rtree (id, min_lat, max_lat, min_lon, max_lon)
                VALUES (?, ?, ?, ?, ?)
                """,
                (row_id, s.lat, s.lat, s.lon, s.lon),
            )
            speed_count += 1

        pois_count = 0
        for p in pois:
            cur.execute(
                """
                INSERT INTO overlay_pois
                    (osm_id, name, name_ascii, category, sub_category,
                     lat, lon, address, street, housenumber, prominence)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    p.target_poi_key or f"overlay:{p.name_ascii[:20]}:{p.lat}:{p.lon}",
                    p.name,
                    p.name_ascii,
                    p.category,
                    p.sub_category,
                    p.lat,
                    p.lon,
                    p.address,
                    p.street,
                    p.house_number,
                    5,
                ),
            )
            row_id = cur.lastrowid
            cur.execute(
                """
                INSERT INTO overlay_pois_rtree (id, min_lat, max_lat, min_lon, max_lon)
                VALUES (?, ?, ?, ?, ?)
                """,
                (row_id, p.lat, p.lat, p.lon, p.lon),
            )
            pois_count += 1

        meta_rows = [
            ("version", version),
            ("built_at", datetime.now(timezone.utc).isoformat()),
            ("hazards_count", str(hazards_count)),
            ("speed_signs_count", str(speed_count)),
            ("pois_count", str(pois_count)),
        ]
        cur.executemany(
            "INSERT OR REPLACE INTO overlay_meta (key, value) VALUES (?, ?)",
            meta_rows,
        )
        conn.commit()
    finally:
        conn.close()

    if output_path.exists():
        output_path.unlink()
    tmp_path.rename(output_path)

    return {
        "hazards": hazards_count,
        "speed_signs": speed_count,
        "pois": pois_count,
    }


def _load_speed_signs_from_geojson(path: Path) -> List[ConsensusSpeedLimitSign]:
    data = json.loads(path.read_text(encoding="utf-8"))
    results: List[ConsensusSpeedLimitSign] = []
    for feat in data.get("features", []):
        coords = feat.get("geometry", {}).get("coordinates", [])
        props = feat.get("properties", {})
        if len(coords) < 2:
            continue
        speed = props.get("speed_limit_kmh") or props.get("maxspeed_kmh")
        if speed is None:
            continue
        results.append(
            ConsensusSpeedLimitSign(
                lat=float(coords[1]),
                lon=float(coords[0]),
                heading_deg=(
                    float(props["heading_deg"])
                    if props.get("heading_deg") is not None
                    else None
                ),
                speed_limit_kmh=int(round(float(speed))),
                report_count=int(props.get("sample_count", props.get("report_count", 2))),
                unique_user_count=int(props.get("unique_user_count", 2)),
                consensus_ratio=float(props.get("consensus_ratio", 1.0)),
                weighted_score=float(props.get("weighted_score", 2.0)),
                dominant_source=str(props.get("source", "mapillary")),
            )
        )
    return results


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Build lightweight community_overlay.db without rebuilding base 964MB map."
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=Path("output/community_overlay.db"),
        help="Output SQLite overlay database path.",
    )
    parser.add_argument("--version", default="overlay-v1.0.0")
    parser.add_argument(
        "--hazards-json",
        type=Path,
        default=None,
        help="Optional JSON list of traffic hazards (speed_camera, railway_crossing).",
    )
    parser.add_argument(
        "--mapillary-geojson",
        type=Path,
        default=None,
        help="Optional GeoJSON from fetch_mapillary_speed_limits.py.",
    )
    parser.add_argument(
        "--community-speed-json",
        type=Path,
        default=None,
        help="Optional exported Firestore community_speed_limits JSON.",
    )
    parser.add_argument(
        "--community-pois-json",
        type=Path,
        default=None,
        help="Optional exported Firestore community_pois JSON.",
    )
    args = parser.parse_args()

    hazards: List[Dict[str, Any]] = []
    if args.hazards_json and args.hazards_json.exists():
        hazards = json.loads(args.hazards_json.read_text(encoding="utf-8"))

    speed_signs: List[ConsensusSpeedLimitSign] = []
    if args.mapillary_geojson and args.mapillary_geojson.exists():
        speed_signs.extend(_load_speed_signs_from_geojson(args.mapillary_geojson))
    if args.community_speed_json and args.community_speed_json.exists():
        raw_speed = json.loads(args.community_speed_json.read_text(encoding="utf-8"))
        parsed_speed = [r for item in raw_speed if (r := parse_speed_report(item)) is not None]
        speed_signs.extend(aggregate_speed_reports(parsed_speed))

    pois: List[ConsensusPoiRecord] = []
    if args.community_pois_json and args.community_pois_json.exists():
        raw_pois = json.loads(args.community_pois_json.read_text(encoding="utf-8"))
        parsed_pois = [r for item in raw_pois if (r := parse_poi_report(item)) is not None]
        pois.extend(aggregate_poi_reports(parsed_pois))

    stats = build_overlay_database(
        output_path=args.output,
        version=args.version,
        hazards=hazards,
        speed_signs=speed_signs,
        pois=pois,
    )
    size_kb = args.output.stat().st_size / 1024.0
    print(f"Built {args.output} ({size_kb:.1f} KB): {stats}")


if __name__ == "__main__":
    main()
