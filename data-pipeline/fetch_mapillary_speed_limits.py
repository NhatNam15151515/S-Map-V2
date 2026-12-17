#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
S-Map Data Pipeline: Tích hợp Mapillary Traffic Signs API để làm giàu dữ liệu
biển báo giới hạn tốc độ Việt Nam (Issue #137).

Chức năng chính:
1. Truy vấn Mapillary Graph API v4 (`/map_features`) với filter
   `regulatory--maximum-speed-limit-*` theo lưới bounding box nhỏ (<= 0.01 deg^2),
   có kiểm soát rate-limit & retry exponential backoff.
2. Bộ lọc chống nhiễu nghiêm ngặt (chống ăn biên bản oan):
   - Chỉ nhận các mốc tốc độ hợp lệ tại Việt Nam (20, 30, 40, 50, 60, 70, 80, 90, 100, 120 km/h).
   - Gom cụm theo bán kính <= 25m, cùng mốc tốc độ và cùng hướng (`compass_angle` lệch <= 45°).
   - Chỉ chấp nhận cụm được phát hiện lặp lại trên >= 2 ảnh độc lập.
   - Ưu tiên giữ nguyên tag `maxspeed` chuẩn từ OSM nếu đã có trong bán kính <= 30m.
3. Xuất file GeoJSON sạch và bảng SQLite `speed_limit_signs` + R*Tree
   `speed_limit_signs_rtree` sẵn sàng đóng gói offline, kèm thống kê theo thành phố.

Ví dụ chạy CLI:
    # Kéo trực tiếp từ Mapillary API cho vùng TP.HCM (cần MAPILLARY_ACCESS_TOKEN)
    python data-pipeline/fetch_mapillary_speed_limits.py --region metro_hcm

    # Chạy tái lập offline từ GeoJSON raw đã lưu + nhúng vào SQLite DB
    python data-pipeline/fetch_mapillary_speed_limits.py \\
        --input-geojson raw_mapillary.geojson \\
        --out-geojson data-pipeline/data/mapillary/vietnam_speed_signs.geojson \\
        --out-db assets/database/poi.db
"""

from __future__ import annotations

import argparse
import json
import math
import os
import re
import sqlite3
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path
from typing import Iterable, Mapping, Optional, Sequence

if sys.platform == "win32":
    try:
        sys.stdout.reconfigure(encoding="utf-8")
        sys.stderr.reconfigure(encoding="utf-8")
    except Exception:
        pass

sys.path.append(str(Path(__file__).parent))
from config import MAPILLARY_SPEED_SIGNS_GEOJSON, RAW_PBF, REGIONS  # noqa: E402

MAPILLARY_GRAPH_URL = "https://graph.mapillary.com/map_features"
VALID_VN_SPEED_LIMITS_KMH = frozenset({20, 30, 40, 50, 60, 70, 80, 90, 100, 120})
DEFAULT_MAPILLARY_OBJECT_VALUES = tuple(
    f"regulatory--maximum-speed-limit-{v}--g1"
    for v in sorted(VALID_VN_SPEED_LIMITS_KMH)
)

_MAPILLARY_SPEED_RE = re.compile(
    r"^regulatory--maximum-speed-limit-(\d+)(?:--g\d+)?$",
    re.IGNORECASE,
)

EARTH_RADIUS_M = 6371000.0
DEFAULT_CLUSTER_RADIUS_M = 25.0
DEFAULT_MAX_DIRECTION_DIFF_DEG = 45.0
DEFAULT_MIN_INDEPENDENT_IMAGES = 2
DEFAULT_OSM_OVERRIDE_RADIUS_M = 30.0
# Mapillary Graph API giới hạn diện tích mỗi bbox <= 0.01 deg^2 (0.08 * 0.08 = 0.0064)
DEFAULT_TILE_STEP_DEG = 0.08


def haversine_meters(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Khoảng cách Haversine (mét) giữa 2 tọa độ WGS-84."""
    d_lat = math.radians(lat2 - lat1)
    d_lon = math.radians(lon2 - lon1)
    phi1 = math.radians(lat1)
    phi2 = math.radians(lat2)
    a = (
        math.sin(d_lat / 2.0) ** 2
        + math.cos(phi1) * math.cos(phi2) * math.sin(d_lon / 2.0) ** 2
    )
    c = 2.0 * math.asin(math.sqrt(min(1.0, max(0.0, a))))
    return EARTH_RADIUS_M * c


def angular_diff_deg(a: float, b: float) -> float:
    """Độ lệch góc ngắn nhất trong [0.0, 180.0] giữa hai góc phương vị."""
    norm_a = (a % 360.0 + 360.0) % 360.0
    norm_b = (b % 360.0 + 360.0) % 360.0
    diff = abs(norm_a - norm_b)
    return 360.0 - diff if diff > 180.0 else diff


def circular_mean_deg(angles: Sequence[float]) -> Optional[float]:
    """Trung bình tròn cho danh sách góc phương vị (xử lý mượt biên 359°/1°)."""
    if not angles:
        return None
    sin_sum = sum(math.sin(math.radians(a)) for a in angles)
    cos_sum = sum(math.cos(math.radians(a)) for a in angles)
    if abs(sin_sum) < 1e-9 and abs(cos_sum) < 1e-9:
        return (angles[0] % 360.0 + 360.0) % 360.0
    deg = math.degrees(math.atan2(sin_sum, cos_sum))
    return round((deg % 360.0 + 360.0) % 360.0, 1)


def parse_mapillary_speed_value(object_value: Optional[str]) -> Optional[int]:
    """Parse Mapillary `object_value` (vd: 'regulatory--maximum-speed-limit-50--g1') -> 50.

    Chỉ chấp nhận các mốc tốc độ hợp lệ tại Việt Nam (`VALID_VN_SPEED_LIMITS_KMH`).
    """
    if not object_value:
        return None
    match = _MAPILLARY_SPEED_RE.match(str(object_value).strip())
    if not match:
        return None
    speed = int(match.group(1))
    if speed not in VALID_VN_SPEED_LIMITS_KMH:
        return None
    return speed


def split_bbox_into_tiles(
    bbox: tuple[float, float, float, float],
    step_deg: float = DEFAULT_TILE_STEP_DEG,
) -> list[tuple[float, float, float, float]]:
    """Chia bounding box `(min_lon, min_lat, max_lon, max_lat)` thành lưới tile <= 0.01 deg^2."""
    min_lon, min_lat, max_lon, max_lat = bbox
    if step_deg <= 0 or step_deg * step_deg > 0.01:
        step_deg = DEFAULT_TILE_STEP_DEG

    tiles: list[tuple[float, float, float, float]] = []
    lat = min_lat
    while lat < max_lat - 1e-9:
        next_lat = min(max_lat, round(lat + step_deg, 6))
        lon = min_lon
        while lon < max_lon - 1e-9:
            next_lon = min(max_lon, round(lon + step_deg, 6))
            tiles.append((round(lon, 6), round(lat, 6), next_lon, next_lat))
            lon = next_lon
        lat = next_lat
    return tiles


def normalize_raw_mapillary_feature(feature: Mapping[str, object]) -> Optional[dict]:
    """Chuẩn hóa 1 feature từ Mapillary Graph API hoặc GeoJSON raw sang bản ghi nội bộ."""
    props = feature.get("properties") if isinstance(feature.get("properties"), Mapping) else feature
    geom = feature.get("geometry") if isinstance(feature.get("geometry"), Mapping) else {}

    object_value = props.get("object_value") or props.get("value")
    speed_kmh = parse_mapillary_speed_value(str(object_value) if object_value is not None else None)
    if speed_kmh is None:
        return None

    coords = geom.get("coordinates") if isinstance(geom, Mapping) else None
    if isinstance(coords, (list, tuple)) and len(coords) >= 2:
        lon, lat = float(coords[0]), float(coords[1])
    elif "lat" in props and "lon" in props:
        lat, lon = float(props["lat"]), float(props["lon"])
    else:
        return None

    angle_raw = props.get("aligned_direction")
    if angle_raw is None:
        angle_raw = props.get("compass_angle")
    if angle_raw is None:
        angle_raw = props.get("direction_deg")
    direction_deg: Optional[float] = None
    if angle_raw is not None:
        try:
            val = float(angle_raw)
            if math.isfinite(val):
                direction_deg = (val % 360.0 + 360.0) % 360.0
        except (TypeError, ValueError):
            direction_deg = None

    # Trích xuất tập image IDs độc lập nếu có trong payload (`images.data`)
    image_ids: set[str] = set()
    raw_images = props.get("images")
    if isinstance(raw_images, Mapping):
        for img in raw_images.get("data", []) or []:
            if isinstance(img, Mapping) and img.get("id") is not None:
                image_ids.add(str(img["id"]))
    elif isinstance(raw_images, list):
        for img in raw_images:
            if isinstance(img, Mapping) and img.get("id") is not None:
                image_ids.add(str(img["id"]))
            elif img is not None:
                image_ids.add(str(img))
    elif props.get("image_id") is not None:
        image_ids.add(str(props["image_id"]))

    feature_id = str(feature.get("id") or props.get("id") or "")
    if not image_ids and feature_id:
        # Mỗi detection riêng lẻ không có danh sách ảnh được xem là 1 nguồn độc lập theo feature_id
        image_ids.add(f"feat:{feature_id}")

    return {
        "feature_id": feature_id,
        "speed_limit_kmh": speed_kmh,
        "lat": lat,
        "lon": lon,
        "direction_deg": direction_deg,
        "image_ids": image_ids,
        "first_seen_at": props.get("first_seen_at"),
        "last_seen_at": props.get("last_seen_at"),
    }


def cluster_and_filter_speed_signs(
    raw_features: Iterable[Mapping[str, object]],
    *,
    cluster_radius_m: float = DEFAULT_CLUSTER_RADIUS_M,
    max_direction_diff_deg: float = DEFAULT_MAX_DIRECTION_DIFF_DEG,
    min_independent_images: int = DEFAULT_MIN_INDEPENDENT_IMAGES,
) -> list[dict]:
    """Gom cụm và lọc chống nhiễu các biển báo tốc độ từ Mapillary.

    Quy tắc:
    1. Gom các detection cùng `speed_limit_kmh`, khoảng cách <= `cluster_radius_m` (25m),
       và lệch hướng `direction_deg` <= `max_direction_diff_deg` (45°).
    2. Chỉ chấp nhận cụm có >= `min_independent_images` (2) ảnh độc lập.
    3. Tính tọa độ tâm cụm, góc phương vị trung bình tròn và độ tin cậy `confidence`.
    """
    normalized: list[dict] = []
    for raw in raw_features:
        rec = normalize_raw_mapillary_feature(raw)
        if rec is not None:
            normalized.append(rec)

    clusters: list[dict] = []
    for rec in normalized:
        matched_cluster = None
        for cluster in clusters:
            if cluster["speed_limit_kmh"] != rec["speed_limit_kmh"]:
                continue
            dist = haversine_meters(
                cluster["lat"],
                cluster["lon"],
                rec["lat"],
                rec["lon"],
            )
            if dist > cluster_radius_m:
                continue
            c_dir = cluster["direction_deg"]
            r_dir = rec["direction_deg"]
            if c_dir is not None and r_dir is not None:
                if angular_diff_deg(c_dir, r_dir) > max_direction_diff_deg:
                    continue
            matched_cluster = cluster
            break

        if matched_cluster is None:
            clusters.append(
                {
                    "speed_limit_kmh": rec["speed_limit_kmh"],
                    "lats": [rec["lat"]],
                    "lons": [rec["lon"]],
                    "lat": rec["lat"],
                    "lon": rec["lon"],
                    "directions": [rec["direction_deg"]] if rec["direction_deg"] is not None else [],
                    "direction_deg": rec["direction_deg"],
                    "image_ids": set(rec["image_ids"]),
                    "feature_ids": [rec["feature_id"]] if rec["feature_id"] else [],
                    "first_seen_at": rec["first_seen_at"],
                    "last_seen_at": rec["last_seen_at"],
                }
            )
        else:
            matched_cluster["lats"].append(rec["lat"])
            matched_cluster["lons"].append(rec["lon"])
            matched_cluster["lat"] = sum(matched_cluster["lats"]) / len(matched_cluster["lats"])
            matched_cluster["lon"] = sum(matched_cluster["lons"]) / len(matched_cluster["lons"])
            if rec["direction_deg"] is not None:
                matched_cluster["directions"].append(rec["direction_deg"])
                matched_cluster["direction_deg"] = circular_mean_deg(matched_cluster["directions"])
            matched_cluster["image_ids"].update(rec["image_ids"])
            if rec["feature_id"]:
                matched_cluster["feature_ids"].append(rec["feature_id"])

    accepted: list[dict] = []
    for idx, cluster in enumerate(clusters, start=1):
        img_count = len(cluster["image_ids"])
        if img_count < min_independent_images:
            continue
        confidence = round(min(0.99, 0.70 + 0.08 * img_count), 2)
        sign_id = (
            f"mapillary_{cluster['feature_ids'][0]}"
            if cluster["feature_ids"]
            else f"mapillary_cluster_{idx}"
        )
        accepted.append(
            {
                "source_id": sign_id,
                "speed_limit_kmh": float(cluster["speed_limit_kmh"]),
                "lat": round(cluster["lat"], 6),
                "lon": round(cluster["lon"], 6),
                "direction_deg": cluster["direction_deg"],
                "detection_count": img_count,
                "confidence": confidence,
                "source": "mapillary",
                "first_seen_at": cluster["first_seen_at"],
                "last_seen_at": cluster["last_seen_at"],
            }
        )

    accepted.sort(key=lambda s: (s["lat"], s["lon"], s["speed_limit_kmh"]))
    return accepted


def filter_out_osm_maxspeed_conflicts(
    mapillary_signs: Sequence[dict],
    osm_maxspeed_points: Sequence[Mapping[str, object]],
    *,
    override_radius_m: float = DEFAULT_OSM_OVERRIDE_RADIUS_M,
    max_direction_diff_deg: float = DEFAULT_MAX_DIRECTION_DIFF_DEG,
) -> tuple[list[dict], int]:
    """Loại bỏ các biển Mapillary nằm trùng đoạn đã có tag `maxspeed` chuẩn từ OSM.

    Đảm bảo không bao giờ gây sai lệch ±10 km/h trên các tuyến đã có `maxspeed` OSM.
    Trả về `(filtered_signs, skipped_due_to_osm_count)`.
    """
    if not osm_maxspeed_points:
        return list(mapillary_signs), 0

    kept: list[dict] = []
    skipped = 0

    for sign in mapillary_signs:
        s_lat = float(sign["lat"])
        s_lon = float(sign["lon"])
        s_dir = sign.get("direction_deg")
        conflicts_with_osm = False

        for osm_pt in osm_maxspeed_points:
            o_lat = float(osm_pt["lat"])
            o_lon = float(osm_pt["lon"])
            # Fast bounding-box pre-filter (~0.0004 deg ≈ 44m)
            if abs(s_lat - o_lat) > 0.0005 or abs(s_lon - o_lon) > 0.0005:
                continue
            dist = haversine_meters(s_lat, s_lon, o_lat, o_lon)
            if dist > override_radius_m:
                continue
            o_dir = osm_pt.get("direction_deg")
            if s_dir is not None and o_dir is not None:
                if angular_diff_deg(float(s_dir), float(o_dir)) > max_direction_diff_deg:
                    continue
            conflicts_with_osm = True
            break

        if conflicts_with_osm:
            skipped += 1
        else:
            kept.append(sign)

    return kept, skipped


def extract_osm_maxspeed_points(
    pbf_path: Path,
    bbox: Optional[tuple[float, float, float, float]] = None,
) -> list[dict]:
    """Trích các tọa độ đại diện của đường đã có tag `maxspeed` từ file `.osm.pbf`."""
    import osmium

    class _OsmMaxSpeedHandler(osmium.SimpleHandler):
        def __init__(self):
            super().__init__()
            self.points: list[dict] = []

        def way(self, w):
            if "highway" not in w.tags or "maxspeed" not in w.tags:
                return
            for n in w.nodes:
                if not n.location.valid():
                    continue
                lat, lon = n.location.lat, n.location.lon
                if bbox is not None:
                    min_lon, min_lat, max_lon, max_lat = bbox
                    if not (min_lat <= lat <= max_lat and min_lon <= lon <= max_lon):
                        continue
                self.points.append({"lat": lat, "lon": lon, "direction_deg": None})

    handler = _OsmMaxSpeedHandler()
    handler.apply_file(str(pbf_path), locations=True)
    return handler.points


class MapillaryRateLimitedClient:
    """Client HTTP gọi Mapillary Graph API v4 có kiểm soát rate-limit & retry backoff."""

    def __init__(
        self,
        access_token: str,
        *,
        min_interval_sec: float = 0.25,
        max_retries: int = 4,
        timeout_sec: float = 20.0,
    ):
        self.access_token = access_token.strip()
        self.min_interval_sec = min_interval_sec
        self.max_retries = max_retries
        self.timeout_sec = timeout_sec
        self._last_request_at = 0.0
        self.request_count = 0

    def _wait_rate_limit(self) -> None:
        elapsed = time.monotonic() - self._last_request_at
        if elapsed < self.min_interval_sec:
            time.sleep(self.min_interval_sec - elapsed)

    def _get_json(self, url: str) -> dict:
        backoff = 1.0
        for attempt in range(self.max_retries + 1):
            self._wait_rate_limit()
            self._last_request_at = time.monotonic()
            self.request_count += 1
            req = urllib.request.Request(
                url,
                headers={"Authorization": f"OAuth {self.access_token}"},
            )
            try:
                with urllib.request.urlopen(req, timeout=self.timeout_sec) as resp:
                    return json.loads(resp.read().decode("utf-8"))
            except urllib.error.HTTPError as err:
                if err.code in (429, 500, 502, 503, 504) and attempt < self.max_retries:
                    retry_after = err.headers.get("Retry-After")
                    wait_sec = float(retry_after) if retry_after and retry_after.isdigit() else backoff
                    time.sleep(wait_sec)
                    backoff *= 2.0
                    continue
                raise
            except (urllib.error.URLError, TimeoutError):
                if attempt < self.max_retries:
                    time.sleep(backoff)
                    backoff *= 2.0
                    continue
                raise
        return {}

    def fetch_tile(
        self,
        tile_bbox: tuple[float, float, float, float],
        *,
        object_values: Sequence[str] = DEFAULT_MAPILLARY_OBJECT_VALUES,
    ) -> list[dict]:
        """Truy vấn toàn bộ trang (pagination) biển tốc độ trong 1 tile bbox."""
        min_lon, min_lat, max_lon, max_lat = tile_bbox
        params = urllib.parse.urlencode(
            {
                "fields": "id,object_value,geometry,aligned_direction,first_seen_at,last_seen_at,images",
                "bbox": f"{min_lon},{min_lat},{max_lon},{max_lat}",
                "object_values": ",".join(object_values),
                "limit": "2000",
            }
        )
        next_url: Optional[str] = f"{MAPILLARY_GRAPH_URL}?{params}"
        features: list[dict] = []

        while next_url:
            payload = self._get_json(next_url)
            batch = payload.get("data") or []
            features.extend(batch)
            paging = payload.get("paging") or {}
            next_url = paging.get("next")

        return features


def export_speed_signs_geojson(signs: Sequence[dict], output_path: Path) -> None:
    """Xuất danh sách biển báo tốc độ sạch ra GeoJSON FeatureCollection."""
    output_path.parent.mkdir(parents=True, exist_ok=True)
    features = [
        {
            "type": "Feature",
            "id": sign["source_id"],
            "geometry": {
                "type": "Point",
                "coordinates": [sign["lon"], sign["lat"]],
            },
            "properties": {
                "source_id": sign["source_id"],
                "speed_limit_kmh": sign["speed_limit_kmh"],
                "direction_deg": sign["direction_deg"],
                "detection_count": sign["detection_count"],
                "confidence": sign["confidence"],
                "source": sign.get("source", "mapillary"),
                "first_seen_at": sign.get("first_seen_at"),
                "last_seen_at": sign.get("last_seen_at"),
            },
        }
        for sign in signs
    ]
    payload = {
        "type": "FeatureCollection",
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "count": len(features),
        "features": features,
    }
    with output_path.open("w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, indent=2)


def load_speed_signs_geojson(
    geojson_path: Path,
    *,
    bbox: Optional[tuple[float, float, float, float]] = None,
) -> list[dict]:
    """Đọc danh sách biển tốc độ sạch từ file GeoJSON đã lọc."""
    with geojson_path.open("r", encoding="utf-8") as f:
        payload = json.load(f)

    results: list[dict] = []
    for idx, feat in enumerate(payload.get("features", [])):
        geom = feat.get("geometry") or {}
        if geom.get("type") != "Point":
            continue
        coords = geom.get("coordinates") or []
        if len(coords) < 2:
            continue
        lon, lat = float(coords[0]), float(coords[1])
        if bbox is not None:
            min_lon, min_lat, max_lon, max_lat = bbox
            if not (min_lat <= lat <= max_lat and min_lon <= lon <= max_lon):
                continue
        props = feat.get("properties") or {}
        speed = props.get("speed_limit_kmh")
        if speed is None:
            continue
        results.append(
            {
                "source_id": str(props.get("source_id") or feat.get("id") or f"mapillary_{idx}"),
                "speed_limit_kmh": float(speed),
                "lat": lat,
                "lon": lon,
                "direction_deg": (
                    float(props["direction_deg"])
                    if props.get("direction_deg") is not None
                    else None
                ),
                "detection_count": int(props.get("detection_count") or 2),
                "confidence": float(props.get("confidence") or 0.85),
                "source": str(props.get("source") or "mapillary"),
            }
        )
    return results


def ensure_speed_limit_signs_schema(conn: sqlite3.Connection) -> None:
    """Tạo bảng `speed_limit_signs` + chỉ mục không gian R*Tree `speed_limit_signs_rtree`."""
    cursor = conn.cursor()
    cursor.execute(
        """
        CREATE TABLE IF NOT EXISTS speed_limit_signs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            source_id TEXT UNIQUE,
            speed_limit_kmh REAL NOT NULL,
            lat REAL NOT NULL,
            lon REAL NOT NULL,
            direction_deg REAL,
            detection_count INTEGER NOT NULL DEFAULT 2,
            confidence REAL NOT NULL DEFAULT 0.85,
            source TEXT NOT NULL DEFAULT 'mapillary'
        );
        """
    )
    cursor.execute(
        """
        CREATE VIRTUAL TABLE IF NOT EXISTS speed_limit_signs_rtree USING rtree(
            id,
            min_lat, max_lat,
            min_lon, max_lon
        );
        """
    )
    cursor.execute(
        """
        CREATE TRIGGER IF NOT EXISTS speed_limit_signs_rtree_ai
        AFTER INSERT ON speed_limit_signs BEGIN
            INSERT INTO speed_limit_signs_rtree(id, min_lat, max_lat, min_lon, max_lon)
            VALUES (new.id, new.lat, new.lat, new.lon, new.lon);
        END;
        """
    )
    cursor.execute(
        """
        CREATE TRIGGER IF NOT EXISTS speed_limit_signs_rtree_ad
        AFTER DELETE ON speed_limit_signs BEGIN
            DELETE FROM speed_limit_signs_rtree WHERE id = old.id;
        END;
        """
    )
    cursor.execute(
        "CREATE INDEX IF NOT EXISTS idx_speed_limit_signs_speed ON speed_limit_signs(speed_limit_kmh);"
    )


def insert_speed_limit_signs(
    conn: sqlite3.Connection,
    signs: Iterable[Mapping[str, object]],
    *,
    replace_existing: bool = False,
) -> int:
    """Chèn danh sách biển tốc độ sạch vào SQLite (tự động cập nhật R*Tree)."""
    ensure_speed_limit_signs_schema(conn)
    cursor = conn.cursor()
    if replace_existing:
        cursor.execute("DELETE FROM speed_limit_signs;")
        cursor.execute("DELETE FROM speed_limit_signs_rtree;")

    rows = [
        (
            s.get("source_id"),
            float(s["speed_limit_kmh"]),
            float(s["lat"]),
            float(s["lon"]),
            s.get("direction_deg"),
            int(s.get("detection_count") or 2),
            float(s.get("confidence") or 0.85),
            str(s.get("source") or "mapillary"),
        )
        for s in signs
    ]
    if not rows:
        return 0

    cursor.executemany(
        """
        INSERT OR IGNORE INTO speed_limit_signs (
            source_id, speed_limit_kmh, lat, lon, direction_deg,
            detection_count, confidence, source
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?);
        """,
        rows,
    )
    return cursor.rowcount


def summarize_by_region(signs: Sequence[dict]) -> dict[str, dict]:
    """Thống kê số lượng biển lọc ra theo từng thành phố/vùng và theo mốc tốc độ."""
    summary: dict[str, dict] = {}
    for region_key, info in REGIONS.items():
        min_lon, min_lat, max_lon, max_lat = info["bbox_tuple"]
        in_region = [
            s
            for s in signs
            if min_lat <= float(s["lat"]) <= max_lat
            and min_lon <= float(s["lon"]) <= max_lon
        ]
        speed_dist = Counter(int(round(float(s["speed_limit_kmh"]))) for s in in_region)
        summary[region_key] = {
            "name": info["name"],
            "total": len(in_region),
            "by_speed_kmh": dict(sorted(speed_dist.items())),
        }
    return summary


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Truy vấn & lọc biển báo tốc độ Mapillary cho Việt Nam (Issue #137)."
    )
    parser.add_argument(
        "--region",
        default="metro_hcm",
        choices=list(REGIONS.keys()),
        help="Vùng/thành phố cần truy vấn (mặc định: metro_hcm)",
    )
    parser.add_argument(
        "--token",
        default=os.environ.get("MAPILLARY_ACCESS_TOKEN", ""),
        help="Mapillary Graph API access token (hoặc đặt biến môi trường MAPILLARY_ACCESS_TOKEN)",
    )
    parser.add_argument(
        "--input-geojson",
        type=Path,
        help="Chạy tái lập offline từ file raw GeoJSON thay vì gọi API trực tiếp",
    )
    parser.add_argument(
        "--osm-pbf",
        type=Path,
        default=RAW_PBF if RAW_PBF.exists() else None,
        help="File .osm.pbf để lọc giữ nguyên các đoạn đã có maxspeed chuẩn từ OSM",
    )
    parser.add_argument(
        "--out-geojson",
        type=Path,
        default=MAPILLARY_SPEED_SIGNS_GEOJSON,
        help="Đường dẫn xuất GeoJSON sạch",
    )
    parser.add_argument(
        "--out-db",
        type=Path,
        help="Tùy chọn: nhúng bảng speed_limit_signs + R*Tree vào file SQLite .db",
    )
    parser.add_argument(
        "--min-images",
        type=int,
        default=DEFAULT_MIN_INDEPENDENT_IMAGES,
        help="Số ảnh độc lập tối thiểu để chấp nhận 1 cụm biển báo (mặc định: 2)",
    )
    args = parser.parse_args()

    region_bbox = REGIONS[args.region]["bbox_tuple"]

    if args.input_geojson:
        with args.input_geojson.open("r", encoding="utf-8") as f:
            payload = json.load(f)
        raw_features = payload.get("features") or payload.get("data") or []
    else:
        if not args.token:
            parser.error(
                "Thiếu Mapillary access token. Truyền --token hoặc đặt MAPILLARY_ACCESS_TOKEN (hoặc dùng --input-geojson)."
            )
        tiles = split_bbox_into_tiles(region_bbox)
        client = MapillaryRateLimitedClient(args.token)
        raw_features = []
        print(f"🌐 Truy vấn Mapillary cho {args.region}: {len(tiles)} tiles...")
        for idx, tile in enumerate(tiles, start=1):
            batch = client.fetch_tile(tile)
            raw_features.extend(batch)
            if idx % 20 == 0 or idx == len(tiles):
                print(
                    f"  [{idx}/{len(tiles)}] tổng raw features: {len(raw_features):,} "
                    f"(HTTP requests: {client.request_count})"
                )

    clustered = cluster_and_filter_speed_signs(
        raw_features,
        min_independent_images=args.min_images,
    )

    osm_skipped = 0
    final_signs = clustered
    if args.osm_pbf and args.osm_pbf.exists():
        print(f"🛡️ Đang đối chiếu với tag maxspeed chuẩn từ OSM ({args.osm_pbf.name})...")
        osm_points = extract_osm_maxspeed_points(args.osm_pbf, bbox=region_bbox)
        final_signs, osm_skipped = filter_out_osm_maxspeed_conflicts(
            clustered,
            osm_points,
        )

    export_speed_signs_geojson(final_signs, args.out_geojson)

    if args.out_db:
        conn = sqlite3.connect(str(args.out_db))
        try:
            inserted = insert_speed_limit_signs(conn, final_signs, replace_existing=True)
            conn.commit()
            print(f"💾 Đã nhúng {inserted:,} biển tốc độ Mapillary vào {args.out_db.name}")
        finally:
            conn.close()

    stats = summarize_by_region(final_signs)
    print(
        f"\n✅ Hoàn tất lọc Mapillary ({args.region}): "
        f"raw={len(raw_features):,} -> clustered(>={args.min_images} ảnh)={len(clustered):,} "
        f"-> giữ lại sau đối chiếu OSM={len(final_signs):,} (nhường OSM: {osm_skipped:,})"
    )
    print("📊 Thống kê theo vùng/thành phố:")
    for key, info in stats.items():
        if info["total"] > 0:
            print(f"  - {key} ({info['name']}): {info['total']:,} biển | {info['by_speed_kmh']}")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
