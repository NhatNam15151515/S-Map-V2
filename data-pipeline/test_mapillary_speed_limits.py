#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Unit tests cho Issue #137: Mapillary Traffic Signs API + bộ lọc chống nhiễu tốc độ VN."""

import sqlite3
import tempfile
import unittest
from pathlib import Path

from build_poi_database import create_sqlite_poi_database
from fetch_mapillary_speed_limits import (
    circular_mean_deg,
    cluster_and_filter_speed_signs,
    export_speed_signs_geojson,
    filter_out_osm_maxspeed_conflicts,
    insert_speed_limit_signs,
    load_speed_signs_geojson,
    parse_mapillary_speed_value,
    split_bbox_into_tiles,
    summarize_by_region,
)


def _make_raw_feature(
    fid: str,
    speed: int,
    lat: float,
    lon: float,
    angle: float,
    image_ids: list[str],
) -> dict:
    return {
        "id": fid,
        "geometry": {"type": "Point", "coordinates": [lon, lat]},
        "object_value": f"regulatory--maximum-speed-limit-{speed}--g1",
        "aligned_direction": angle,
        "images": {"data": [{"id": img_id} for img_id in image_ids]},
        "first_seen_at": 1700000000000,
        "last_seen_at": 1710000000000,
    }


class MapillarySpeedLimitsTest(unittest.TestCase):
    def test_parse_mapillary_speed_value_vn_only(self):
        self.assertEqual(
            parse_mapillary_speed_value("regulatory--maximum-speed-limit-50--g1"),
            50,
        )
        self.assertEqual(
            parse_mapillary_speed_value("regulatory--maximum-speed-limit-60--g3"),
            60,
        )
        self.assertEqual(
            parse_mapillary_speed_value("regulatory--maximum-speed-limit-80"),
            80,
        )
        # Non-VN speed values or unrelated signs must be rejected
        self.assertIsNone(
            parse_mapillary_speed_value("regulatory--maximum-speed-limit-45--g1")
        )
        self.assertIsNone(
            parse_mapillary_speed_value("regulatory--no-entry--g1")
        )
        self.assertIsNone(parse_mapillary_speed_value(None))

    def test_split_bbox_into_tiles_respects_mapillary_area_limit(self):
        tiles = split_bbox_into_tiles((106.50, 10.70, 106.75, 10.90), step_deg=0.08)
        self.assertGreater(len(tiles), 0)
        for min_lon, min_lat, max_lon, max_lat in tiles:
            area = (max_lon - min_lon) * (max_lat - min_lat)
            self.assertLessEqual(area, 0.01)

    def test_circular_mean_deg_handles_north_wraparound(self):
        mean = circular_mean_deg([355.0, 5.0])
        self.assertIsNotNone(mean)
        self.assertTrue(mean >= 359.5 or mean <= 0.5)

    def test_clustering_filters_single_image_noise_and_separates_directions(self):
        raw = [
            # 1. Biển 50 km/h hướng Đông (90°), 2 ảnh độc lập cách nhau ~10m -> GIỮ
            _make_raw_feature("f1", 50, 10.78000, 106.64000, 88.0, ["img_1"]),
            _make_raw_feature("f2", 50, 10.78005, 106.64008, 94.0, ["img_2"]),
            # 2. Biển 50 km/h ở CÙNG vị trí nhưng hướng Tây (270°), 2 ảnh -> TÁCH THÀNH CỤM RIÊNG
            _make_raw_feature("f3", 50, 10.78002, 106.64003, 268.0, ["img_3"]),
            _make_raw_feature("f4", 50, 10.78004, 106.64006, 274.0, ["img_4"]),
            # 3. Biển nhiễu đơn lẻ (chỉ 1 ảnh) -> LOẠI
            _make_raw_feature("f5", 40, 10.78500, 106.64500, 180.0, ["img_5"]),
            # 4. Cùng 1 ảnh phát hiện 2 lần (trùng image_id) -> chỉ tính 1 ảnh độc lập -> LOẠI
            _make_raw_feature("f6", 30, 10.79000, 106.65000, 0.0, ["img_dup"]),
            _make_raw_feature("f7", 30, 10.79002, 106.65001, 2.0, ["img_dup"]),
        ]

        signs = cluster_and_filter_speed_signs(raw, min_independent_images=2)
        self.assertEqual(len(signs), 2)
        directions = sorted(s["direction_deg"] for s in signs)
        self.assertAlmostEqual(directions[0], 91.0, delta=2.0)
        self.assertAlmostEqual(directions[1], 271.0, delta=2.0)
        for s in signs:
            self.assertEqual(s["speed_limit_kmh"], 50.0)
            self.assertEqual(s["detection_count"], 2)

    def test_hcmc_corridor_sample_preserves_osm_maxspeed_and_exports_geojson_sqlite(self):
        # Kịch bản mẫu trên các trục đường lớn TP.HCM:
        # - Võ Văn Kiệt (OSM đã có maxspeed=60 -> Mapillary báo 50 phải bị bỏ qua, không gây lệch ±10 km/h!)
        # - Phạm Văn Đồng (OSM thiếu maxspeed -> Mapillary có 3 ảnh 60 km/h -> GIỮ)
        # - Cộng Hòa (OSM thiếu maxspeed -> Mapillary có 2 ảnh 50 km/h -> GIỮ)
        raw_hcmc = [
            # Võ Văn Kiệt (đã có OSM maxspeed)
            _make_raw_feature("vvk_1", 50, 10.75450, 106.68200, 90.0, ["i1", "i2"]),
            # Phạm Văn Đồng (thiếu OSM maxspeed)
            _make_raw_feature("pvd_1", 60, 10.82310, 106.71240, 45.0, ["i3", "i4"]),
            _make_raw_feature("pvd_2", 60, 10.82315, 106.71245, 48.0, ["i5"]),
            # Cộng Hòa (thiếu OSM maxspeed)
            _make_raw_feature("ch_1", 50, 10.80120, 106.65200, 270.0, ["i6"]),
            _make_raw_feature("ch_2", 50, 10.80122, 106.65208, 273.0, ["i7"]),
        ]

        clustered = cluster_and_filter_speed_signs(raw_hcmc, min_independent_images=2)
        self.assertEqual(len(clustered), 3)

        osm_existing = [
            {"lat": 10.75452, "lon": 106.68205, "direction_deg": None},  # Võ Văn Kiệt đã có OSM maxspeed
        ]
        filtered, skipped = filter_out_osm_maxspeed_conflicts(clustered, osm_existing)
        self.assertEqual(skipped, 1)
        self.assertEqual(len(filtered), 2)
        self.assertEqual(
            sorted(int(s["speed_limit_kmh"]) for s in filtered),
            [50, 60],
        )

        # Thống kê theo thành phố
        stats = summarize_by_region(filtered)
        self.assertEqual(stats["metro_hcm"]["total"], 2)
        self.assertEqual(stats["metro_hcm"]["by_speed_kmh"], {50: 1, 60: 1})
        self.assertEqual(stats["metro_hn"]["total"], 0)

        # Kiểm chứng xuất GeoJSON -> đọc lại -> nhúng SQLite R*Tree
        with tempfile.TemporaryDirectory() as tmpdir:
            gj_path = Path(tmpdir) / "hcmc_speed_signs.geojson"
            db_path = Path(tmpdir) / "hcmc_poi.db"

            export_speed_signs_geojson(filtered, gj_path)
            reloaded = load_speed_signs_geojson(gj_path)
            self.assertEqual(len(reloaded), 2)

            create_sqlite_poi_database(db_path, [], speed_limit_signs=reloaded)
            conn = sqlite3.connect(str(db_path))
            try:
                rows = conn.execute(
                    """
                    SELECT s.speed_limit_kmh, s.direction_deg, s.detection_count
                    FROM speed_limit_signs_rtree r
                    JOIN speed_limit_signs s ON s.id = r.id
                    WHERE r.min_lat <= ? AND r.max_lat >= ?
                      AND r.min_lon <= ? AND r.max_lon >= ?
                    """,
                    (10.83, 10.81, 106.72, 106.70),
                ).fetchall()
                self.assertEqual(len(rows), 1)
                self.assertEqual(rows[0][0], 60.0)
                self.assertEqual(rows[0][2], 3)

                # Idempotent re-insert
                insert_speed_limit_signs(conn, reloaded, replace_existing=False)
                total = conn.execute("SELECT COUNT(*) FROM speed_limit_signs").fetchone()[0]
                self.assertEqual(total, 2)
            finally:
                conn.close()


if __name__ == "__main__":
    unittest.main()
