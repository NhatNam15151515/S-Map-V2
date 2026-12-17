#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
S-Map Data Pipeline: Trích xuất & đóng gói điểm cảnh báo giao thông OSM (Issue #136).

Hỗ trợ 2 loại điểm cảnh báo 100% từ dữ liệu mở OpenStreetMap:
- `speed_camera`: node `highway=speed_camera` hoặc `enforcement=maxspeed`
- `railway_crossing`: node `railway=level_crossing` (giao cắt đồng mức cho xe cơ giới;
  KHÔNG lấy `railway=crossing` của người đi bộ để tránh báo giả).

Quy ước trường `direction_deg`:
- Hướng di chuyển của dòng xe bị giám sát trong `[0.0, 360.0)` (0 = Bắc, 90 = Đông).
- `None` nếu camera giám sát cả 2 chiều / không có thông tin hướng hoặc là giao cắt đường sắt.

Có thể import từ `build_poi_database.py` hoặc chạy CLI để bổ sung bảng `traffic_hazards`
+ chỉ mục không gian `traffic_hazards_rtree` vào một file SQLite `.db` có sẵn mà không
ảnh hưởng bảng `poi` hay `trie_index.bin`.
"""

from __future__ import annotations

import argparse
import json
import re
import sqlite3
import sys
from pathlib import Path
from typing import Iterable, Mapping, Optional

if sys.platform == "win32":
    try:
        sys.stdout.reconfigure(encoding="utf-8")
        sys.stderr.reconfigure(encoding="utf-8")
    except Exception:
        pass

CARDINAL_DIRECTIONS_DEG = {
    "N": 0.0,
    "NNE": 22.5,
    "NE": 45.0,
    "ENE": 67.5,
    "E": 90.0,
    "ESE": 112.5,
    "SE": 135.0,
    "SSE": 157.5,
    "S": 180.0,
    "SSW": 202.5,
    "SW": 225.0,
    "WSW": 247.5,
    "W": 270.0,
    "WNW": 292.5,
    "NW": 315.0,
    "NNW": 337.5,
}

_SPEED_NUMBER_RE = re.compile(r"(\d+(?:\.\d+)?)")
_NUMERIC_DEG_RE = re.compile(r"^-?\d+(?:\.\d+)?$")


def parse_osm_maxspeed(raw_value: Optional[str]) -> Optional[float]:
    """Parse giá trị OSM tag `maxspeed` (vd: '50', '60 km/h', '80km/h') sang km/h."""
    if not raw_value:
        return None
    text = str(raw_value).strip().lower()
    if not text or text in {"none", "signals", "variable", "implicit"}:
        return None
    match = _SPEED_NUMBER_RE.search(text)
    if not match:
        return None
    value = float(match.group(1))
    if "mph" in text:
        value *= 1.60934
    if value <= 0.0 or value > 200.0:
        return None
    return round(value, 1)


def parse_osm_direction(raw_value: Optional[str]) -> Optional[float]:
    """Parse giá trị OSM tag `direction` / `camera:direction` sang góc [0.0, 360.0).

    Trả về `None` nếu giá trị là đa hướng ('both', '0-360', 'N;S', 'forward', 'backward')
    hoặc không hợp lệ.
    """
    if not raw_value:
        return None
    text = str(raw_value).strip()
    if not text:
        return None
    lowered = text.lower()
    if lowered in {"both", "all", "forward", "backward", "clockwise", "anticlockwise"}:
        return None
    if any(sep in text for sep in (";", ",", "-")):
        # Bỏ qua dải góc hoặc nhiều hướng (coi như đa hướng -> None)
        if not _NUMERIC_DEG_RE.match(text):
            return None

    upper = text.upper()
    if upper in CARDINAL_DIRECTIONS_DEG:
        return CARDINAL_DIRECTIONS_DEG[upper]

    if _NUMERIC_DEG_RE.match(text):
        deg = float(text)
        return (deg % 360.0 + 360.0) % 360.0

    return None


def extract_traffic_hazard_from_tags(
    osm_id: str,
    tags: Mapping[str, str],
    lat: float,
    lon: float,
) -> Optional[dict]:
    """Trích xuất bản ghi cảnh báo giao thông từ tags của một OSM node.

    Trả về dict hợp lệ hoặc `None` nếu node không phải điểm cảnh báo cần quan tâm.
    """
    highway = (tags.get("highway") or "").strip().lower()
    enforcement = (tags.get("enforcement") or "").strip().lower()
    railway = (tags.get("railway") or "").strip().lower()

    hazard_type: Optional[str] = None
    if highway == "speed_camera" or enforcement == "maxspeed":
        hazard_type = "speed_camera"
    elif railway == "level_crossing":
        # Chỉ lấy giao cắt đồng mức đường bộ - đường sắt (bỏ qua railway=crossing cho người đi bộ)
        hazard_type = "railway_crossing"
    else:
        return None

    max_speed = parse_osm_maxspeed(tags.get("maxspeed"))
    direction_raw = (
        tags.get("traffic_direction")
        or tags.get("direction")
        or tags.get("camera:direction")
    )
    direction_deg = (
        parse_osm_direction(direction_raw)
        if hazard_type == "speed_camera"
        else None
    )
    name = (tags.get("name") or tags.get("ref") or "").strip() or None

    return {
        "osm_id": osm_id,
        "hazard_type": hazard_type,
        "lat": float(lat),
        "lon": float(lon),
        "max_speed_kmh": max_speed,
        "direction_deg": direction_deg,
        "name": name,
    }


def ensure_traffic_hazards_schema(conn: sqlite3.Connection) -> None:
    """Tạo bảng `traffic_hazards` và R*Tree `traffic_hazards_rtree` (idempotent)."""
    cursor = conn.cursor()
    cursor.execute(
        """
        CREATE TABLE IF NOT EXISTS traffic_hazards (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            osm_id TEXT UNIQUE,
            hazard_type TEXT NOT NULL,
            lat REAL NOT NULL,
            lon REAL NOT NULL,
            max_speed_kmh REAL,
            direction_deg REAL,
            name TEXT
        );
        """
    )
    cursor.execute(
        """
        CREATE VIRTUAL TABLE IF NOT EXISTS traffic_hazards_rtree USING rtree(
            id,
            min_lat, max_lat,
            min_lon, max_lon
        );
        """
    )
    cursor.execute(
        """
        CREATE TRIGGER IF NOT EXISTS traffic_hazards_rtree_ai
        AFTER INSERT ON traffic_hazards BEGIN
            INSERT INTO traffic_hazards_rtree(id, min_lat, max_lat, min_lon, max_lon)
            VALUES (new.id, new.lat, new.lat, new.lon, new.lon);
        END;
        """
    )
    cursor.execute(
        """
        CREATE TRIGGER IF NOT EXISTS traffic_hazards_rtree_ad
        AFTER DELETE ON traffic_hazards BEGIN
            DELETE FROM traffic_hazards_rtree WHERE id = old.id;
        END;
        """
    )
    cursor.execute(
        "CREATE INDEX IF NOT EXISTS idx_traffic_hazards_type ON traffic_hazards(hazard_type);"
    )


def insert_traffic_hazards(
    conn: sqlite3.Connection,
    hazards: Iterable[Mapping[str, object]],
    *,
    replace_existing: bool = False,
) -> int:
    """Chèn danh sách điểm cảnh báo giao thông vào SQLite (có R*Tree tự động)."""
    ensure_traffic_hazards_schema(conn)
    cursor = conn.cursor()
    if replace_existing:
        cursor.execute("DELETE FROM traffic_hazards;")
        cursor.execute("DELETE FROM traffic_hazards_rtree;")

    rows = [
        (
            h.get("osm_id"),
            h["hazard_type"],
            float(h["lat"]),
            float(h["lon"]),
            h.get("max_speed_kmh"),
            h.get("direction_deg"),
            h.get("name"),
        )
        for h in hazards
    ]
    if not rows:
        return 0

    cursor.executemany(
        """
        INSERT OR IGNORE INTO traffic_hazards (
            osm_id, hazard_type, lat, lon, max_speed_kmh, direction_deg, name
        ) VALUES (?, ?, ?, ?, ?, ?, ?);
        """,
        rows,
    )
    return cursor.rowcount


def extract_hazards_from_pbf(
    pbf_path: Path,
    bbox: Optional[tuple[float, float, float, float]] = None,
) -> list[dict]:
    """Đọc file .osm.pbf bằng pyosmium và trích toàn bộ traffic_hazards."""
    import osmium

    class _HazardHandler(osmium.SimpleHandler):
        def __init__(self):
            super().__init__()
            self.hazards: list[dict] = []

        def node(self, n):
            if not n.location.valid():
                return
            lat, lon = n.location.lat, n.location.lon
            if bbox is not None:
                min_lon, min_lat, max_lon, max_lat = bbox
                if not (min_lat <= lat <= max_lat and min_lon <= lon <= max_lon):
                    return
            record = extract_traffic_hazard_from_tags(f"n{n.id}", n.tags, lat, lon)
            if record is not None:
                self.hazards.append(record)

    handler = _HazardHandler()
    handler.apply_file(str(pbf_path), locations=False)
    return handler.hazards


def load_hazards_from_geojson(geojson_path: Path) -> list[dict]:
    """Đọc danh sách traffic_hazards từ file GeoJSON (vd: xuất từ Overpass Turbo)."""
    with geojson_path.open("r", encoding="utf-8") as f:
        payload = json.load(f)
    hazards: list[dict] = []
    for idx, feat in enumerate(payload.get("features", [])):
        geom = feat.get("geometry") or {}
        if geom.get("type") != "Point":
            continue
        coords = geom.get("coordinates") or []
        if len(coords) < 2:
            continue
        lon, lat = float(coords[0]), float(coords[1])
        props = feat.get("properties") or {}
        osm_id = str(props.get("@id") or props.get("id") or f"gj_{idx}")
        record = extract_traffic_hazard_from_tags(osm_id, props, lat, lon)
        if record is not None:
            hazards.append(record)
    return hazards


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Bổ sung bảng traffic_hazards + R*Tree vào file SQLite POI DB có sẵn."
    )
    parser.add_argument("db_path", type=Path, help="Đường dẫn file SQLite .db cần cập nhật")
    parser.add_argument("--pbf", type=Path, help="File OSM .osm.pbf nguồn")
    parser.add_argument("--geojson", type=Path, help="File GeoJSON nguồn (từ Overpass)")
    parser.add_argument(
        "--replace",
        action="store_true",
        help="Xóa dữ liệu traffic_hazards cũ trước khi nạp lại",
    )
    args = parser.parse_args()

    if not args.pbf and not args.geojson:
        parser.error("Cần truyền --pbf hoặc --geojson")

    hazards = (
        extract_hazards_from_pbf(args.pbf)
        if args.pbf
        else load_hazards_from_geojson(args.geojson)
    )

    conn = sqlite3.connect(str(args.db_path))
    try:
        inserted = insert_traffic_hazards(conn, hazards, replace_existing=args.replace)
        conn.commit()
        cam_count = sum(1 for h in hazards if h["hazard_type"] == "speed_camera")
        rail_count = sum(1 for h in hazards if h["hazard_type"] == "railway_crossing")
        print(
            f"✅ Đã nạp {inserted:,} điểm cảnh báo vào {args.db_path.name} "
            f"(speed_camera={cam_count:,}, railway_crossing={rail_count:,})"
        )
    finally:
        conn.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
