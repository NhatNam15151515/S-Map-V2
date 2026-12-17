#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Unit tests for Issue #136 OSM traffic hazards extractor & SQLite R*Tree schema."""

import sqlite3
import tempfile
import unittest
from pathlib import Path

from build_poi_database import create_sqlite_poi_database
from traffic_hazards_extractor import (
    extract_traffic_hazard_from_tags,
    insert_traffic_hazards,
    parse_osm_direction,
    parse_osm_maxspeed,
)


class TrafficHazardsExtractorTest(unittest.TestCase):
    def test_parse_osm_maxspeed(self):
        self.assertEqual(parse_osm_maxspeed("50"), 50.0)
        self.assertEqual(parse_osm_maxspeed("60 km/h"), 60.0)
        self.assertEqual(parse_osm_maxspeed("80km/h"), 80.0)
        self.assertIsNone(parse_osm_maxspeed("none"))
        self.assertIsNone(parse_osm_maxspeed(""))
        self.assertIsNone(parse_osm_maxspeed(None))

    def test_parse_osm_direction(self):
        self.assertEqual(parse_osm_direction("90"), 90.0)
        self.assertEqual(parse_osm_direction("360"), 0.0)
        self.assertEqual(parse_osm_direction("NE"), 45.0)
        self.assertEqual(parse_osm_direction("SW"), 225.0)
        self.assertIsNone(parse_osm_direction("both"))
        self.assertIsNone(parse_osm_direction("N;S"))
        self.assertIsNone(parse_osm_direction("forward"))

    def test_extract_speed_camera_and_railway_level_crossing_only(self):
        cam = extract_traffic_hazard_from_tags(
            "n101",
            {"highway": "speed_camera", "maxspeed": "50 km/h", "direction": "90"},
            10.78,
            106.64,
        )
        self.assertIsNotNone(cam)
        self.assertEqual(cam["hazard_type"], "speed_camera")
        self.assertEqual(cam["max_speed_kmh"], 50.0)
        self.assertEqual(cam["direction_deg"], 90.0)

        rail = extract_traffic_hazard_from_tags(
            "n202",
            {"railway": "level_crossing", "name": "Đường ngang Nguyễn Văn Trỗi"},
            10.79,
            106.68,
        )
        self.assertIsNotNone(rail)
        self.assertEqual(rail["hazard_type"], "railway_crossing")
        self.assertIsNone(rail["direction_deg"])

        # Pedestrian railway=crossing must be ignored
        pedestrian = extract_traffic_hazard_from_tags(
            "n303",
            {"railway": "crossing"},
            10.79,
            106.68,
        )
        self.assertIsNone(pedestrian)

    def test_sqlite_rtree_schema_and_spatial_query(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = Path(tmpdir) / "test_poi.db"
            hazards = [
                {
                    "osm_id": "n1",
                    "hazard_type": "speed_camera",
                    "lat": 10.7800,
                    "lon": 106.6400,
                    "max_speed_kmh": 50.0,
                    "direction_deg": 90.0,
                    "name": "Cam Âu Cơ",
                },
                {
                    "osm_id": "n2",
                    "hazard_type": "railway_crossing",
                    "lat": 21.0285,
                    "lon": 105.8542,
                    "max_speed_kmh": None,
                    "direction_deg": None,
                    "name": "Đường sắt Hà Nội",
                },
            ]
            create_sqlite_poi_database(db_path, [], traffic_hazards=hazards)

            conn = sqlite3.connect(str(db_path))
            try:
                rows = conn.execute(
                    """
                    SELECT h.osm_id, h.hazard_type, h.max_speed_kmh, h.direction_deg
                    FROM traffic_hazards_rtree r
                    JOIN traffic_hazards h ON h.id = r.id
                    WHERE r.min_lat <= ? AND r.max_lat >= ?
                      AND r.min_lon <= ? AND r.max_lon >= ?
                    """,
                    (10.80, 10.75, 106.70, 106.60),
                ).fetchall()
                self.assertEqual(len(rows), 1)
                self.assertEqual(rows[0][0], "n1")
                self.assertEqual(rows[0][1], "speed_camera")
                self.assertEqual(rows[0][2], 50.0)
                self.assertEqual(rows[0][3], 90.0)

                # Idempotent re-insert with replace_existing=False does not duplicate
                insert_traffic_hazards(conn, hazards, replace_existing=False)
                total = conn.execute("SELECT COUNT(*) FROM traffic_hazards").fetchone()[0]
                self.assertEqual(total, 2)
            finally:
                conn.close()


if __name__ == "__main__":
    unittest.main()
