#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
S-Map Data Pipeline: Trích xuất chỉ dẫn làn đường OSM (`lane_hints`) vào `overlay.db`.

Đọc các tag OSM trên way:
- `turn:lanes`, `turn:lanes:forward`, `turn:lanes:backward`
- `lanes`, `motorcycle:lanes`, `bridge`, `highway`

Quy ước tách chiều `forward` / `backward`:
- Chiều xuôi (`forward` hoặc `turn:lanes` trên đường 1 chiều): tính `bearing_deg` từ 2 node cuối
  hướng về nút giao; đặt tọa độ neo cách điểm cuối way khoảng 25 m về phía trước.
- Chiều ngược (`backward`): tính `(bearing_deg + 180) % 360` từ 2 node đầu hướng về nút giao đầu;
  đặt tọa độ neo cách điểm đầu way khoảng 25 m về phía sau.
- Lưu kèm `is_bridge` (1/0) và `road_class` để app khớp đúng `RoadEnvironment` tại điểm rẽ,
  tránh bắt nhầm giữa cầu vượt và đường gom song song.

Schema xuất ra tương thích 100% với `OverlayDataSource.queryLaneHintsInBounds` (R-Tree SQLite).
"""

from __future__ import annotations

import argparse
import math
import sqlite3
import sys
from pathlib import Path
from typing import Iterable, Mapping, Optional, Sequence, Tuple

if sys.platform == "win32":
    try:
        sys.stdout.reconfigure(encoding="utf-8")
        sys.stderr.reconfigure(encoding="utf-8")
    except Exception:
        pass

EARTH_RADIUS_M = 6_371_000.0
ANCHOR_BACKOFF_METERS = 25.0
SUPPORTED_HIGHWAYS = {
    "motorway",
    "motorway_link",
    "trunk",
    "trunk_link",
    "primary",
    "primary_link",
    "secondary",
    "secondary_link",
    "tertiary",
    "tertiary_link",
    "unclassified",
    "residential",
}


def haversine_meters(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    rlat1, rlat2 = math.radians(lat1), math.radians(lat2)
    dlat = math.radians(lat2 - lat1)
    dlon = math.radians(lon2 - lon1)
    a = math.sin(dlat / 2) ** 2 + math.cos(rlat1) * math.cos(rlat2) * math.sin(dlon / 2) ** 2
    return 2.0 * EARTH_RADIUS_M * math.asin(min(1.0, math.sqrt(a)))


def bearing_degrees(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    rlat1, rlat2 = math.radians(lat1), math.radians(lat2)
    dlon = math.radians(lon2 - lon1)
    y = math.sin(dlon) * math.cos(rlat2)
    x = math.cos(rlat1) * math.sin(rlat2) - math.sin(rlat1) * math.cos(rlat2) * math.cos(dlon)
    return (math.degrees(math.atan2(y, x)) + 360.0) % 360.0


def anchor_point_before_end(
    coords: Sequence[Tuple[float, float]],
    backoff_meters: float = ANCHOR_BACKOFF_METERS,
) -> Tuple[float, float, float]:
    """Trả về `(lat, lon, bearing_deg)` cách điểm cuối `coords` khoảng `backoff_meters`."""
    if len(coords) < 2:
        raise ValueError("Way must have at least 2 coordinates")
    remaining = backoff_meters
    for i in range(len(coords) - 1, 0, -1):
        lat_a, lon_a = coords[i - 1]
        lat_b, lon_b = coords[i]
        seg_len = haversine_meters(lat_a, lon_a, lat_b, lon_b)
        if seg_len <= 0.0:
            continue
        brg = bearing_degrees(lat_a, lon_a, lat_b, lon_b)
        if seg_len >= remaining:
            t = 1.0 - (remaining / seg_len)
            return lat_a + (lat_b - lat_a) * t, lon_a + (lon_b - lon_a) * t, round(brg, 1)
        remaining -= seg_len
    lat_a, lon_a = coords[0]
    lat_b, lon_b = coords[1]
    return lat_a, lon_a, round(bearing_degrees(lat_a, lon_a, lat_b, lon_b), 1)


def is_bridge_way(tags: Mapping[str, str]) -> int:
    val = (tags.get("bridge") or "").strip().lower()
    return 1 if val not in ("", "no", "false", "0") else 0


def resolve_vehicle_filter(tags: Mapping[str, str]) -> str:
    moto = (tags.get("motorcycle:lanes") or "").strip().lower()
    if moto and "no" in moto and "yes" not in moto:
        return "car"
    return "all"


def extract_lane_hints_from_way(
    way_id: str,
    tags: Mapping[str, str],
    coords: Sequence[Tuple[float, float]],
) -> list[dict]:
    """Trích xuất 0, 1 hoặc 2 bản ghi `lane_hints` (forward/backward) từ một OSM way."""
    highway = (tags.get("highway") or "").strip().lower()
    if highway not in SUPPORTED_HIGHWAYS or len(coords) < 2:
        return []

    turn_fwd = (tags.get("turn:lanes:forward") or "").strip()
    turn_bwd = (tags.get("turn:lanes:backward") or "").strip()
    turn_all = (tags.get("turn:lanes") or "").strip()
    oneway = (tags.get("oneway") or "").strip().lower() in {"yes", "1", "true"}
    is_bridge = is_bridge_way(tags)
    vehicle_filter = resolve_vehicle_filter(tags)

    results: list[dict] = []
    if turn_fwd or turn_all:
        spec = turn_fwd or turn_all
        lat, lon, brg = anchor_point_before_end(coords)
        results.append(
            {
                "osm_way_id": f"{way_id}:fwd",
                "lat": lat,
                "lon": lon,
                "bearing_deg": brg,
                "is_bridge": is_bridge,
                "lanes_spec": spec,
                "vehicle_filter": vehicle_filter,
                "road_class": highway,
            }
        )

    if turn_bwd or (turn_all and not oneway and not turn_fwd):
        spec = turn_bwd or turn_all
        rev_coords = list(reversed(coords))
        lat, lon, brg = anchor_point_before_end(rev_coords)
        results.append(
            {
                "osm_way_id": f"{way_id}:bwd",
                "lat": lat,
                "lon": lon,
                "bearing_deg": brg,
                "is_bridge": is_bridge,
                "lanes_spec": spec,
                "vehicle_filter": vehicle_filter,
                "road_class": highway,
            }
        )
    return results


def ensure_lane_hints_schema(conn: sqlite3.Connection) -> None:
    conn.executescript(
        """
        CREATE TABLE IF NOT EXISTS lane_hints (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            osm_way_id TEXT UNIQUE NOT NULL,
            lat REAL NOT NULL,
            lon REAL NOT NULL,
            bearing_deg REAL,
            is_bridge INTEGER NOT NULL DEFAULT 0,
            lanes_spec TEXT NOT NULL,
            vehicle_filter TEXT NOT NULL DEFAULT 'all',
            road_class TEXT NOT NULL DEFAULT ''
        );
        CREATE VIRTUAL TABLE IF NOT EXISTS lane_hints_rtree USING rtree(
            id, min_lat, max_lat, min_lon, max_lon
        );
        """
    )


def write_lane_hints(db_path: Path, records: Iterable[Mapping[str, object]]) -> int:
    conn = sqlite3.connect(str(db_path))
    try:
        ensure_lane_hints_schema(conn)
        count = 0
        for rec in records:
            cur = conn.execute(
                """
                INSERT OR REPLACE INTO lane_hints
                    (osm_way_id, lat, lon, bearing_deg, is_bridge, lanes_spec, vehicle_filter, road_class)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    rec["osm_way_id"],
                    rec["lat"],
                    rec["lon"],
                    rec["bearing_deg"],
                    rec["is_bridge"],
                    rec["lanes_spec"],
                    rec["vehicle_filter"],
                    rec["road_class"],
                ),
            )
            row_id = cur.lastrowid
            lat = float(rec["lat"])
            lon = float(rec["lon"])
            conn.execute(
                "INSERT OR REPLACE INTO lane_hints_rtree (id, min_lat, max_lat, min_lon, max_lon) VALUES (?, ?, ?, ?, ?)",
                (row_id, lat, lat, lon, lon),
            )
            count += 1
        conn.commit()
        return count
    finally:
        conn.close()


def extract_from_pbf(pbf_path: Path) -> list[dict]:
    import osmium  # type: ignore

    class LaneWayHandler(osmium.SimpleHandler):
        def __init__(self) -> None:
            super().__init__()
            self.records: list[dict] = []

        def way(self, w) -> None:  # type: ignore
            tags = {t.k: t.v for t in w.tags}
            if not any(k in tags for k in ("turn:lanes", "turn:lanes:forward", "turn:lanes:backward")):
                return
            coords = [(n.lat, n.lon) for n in w.nodes if n.location.valid()]
            self.records.extend(extract_lane_hints_from_way(str(w.id), tags, coords))

    handler = LaneWayHandler()
    handler.apply_file(str(pbf_path), locations=True)
    return handler.records


def main() -> None:
    parser = argparse.ArgumentParser(description="Extract OSM lane_hints into S-Map overlay.db")
    parser.add_argument("--pbf", required=True, type=Path, help="Input OSM .pbf file")
    parser.add_argument("--db", required=True, type=Path, help="Target overlay.db SQLite file")
    args = parser.parse_args()

    records = extract_from_pbf(args.pbf)
    written = write_lane_hints(args.db, records)
    print(f"[DONE] Wrote {written} lane_hints records into {args.db}")


if __name__ == "__main__":
    main()
