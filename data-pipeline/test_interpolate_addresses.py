import sqlite3
import unittest
from pathlib import Path
from unittest.mock import patch

import shapely

from interpolate_addresses import METRES, KEY, clean_side_anchors, populate, ranges


def _make_memory_db():
    db = sqlite3.connect(":memory:")
    db.executescript("""
        CREATE TABLE address_line(id, lon, lat, sx);
        INSERT INTO address_line VALUES(1,0,0,111195);
        CREATE TABLE address_vertex(line,m,x,y);
        INSERT INTO address_vertex VALUES(1,0,0,0),(1,200,200,0);
        CREATE TABLE address_group(id, street, ward_id, district_id, province_id);
        INSERT INTO address_group VALUES(1,'Le Loi',8,6,4);
        CREATE TABLE house_points(id,group_id,number,lat,lon,line,legacy_id);
        CREATE TABLE pois(id INTEGER PRIMARY KEY,osm_id,name,name_ascii,category,lat,lon,street,
            housenumber,house_no,house_no_main,address,address_ascii,prominence,ward_id,
            district_id,province_id,legacy_id);
        INSERT INTO pois(id,osm_id,name) VALUES(1,'osm-verified','original');
        CREATE VIRTUAL TABLE poi_fts USING fts5(name,content='pois',content_rowid='id');
    """)
    return db


class BuildingInterpolationTest(unittest.TestCase):
    def test_direction_and_bounded_end_extrapolation(self):
        anchors = [(10, 14, None), (50, 10, None)]
        candidates = list(ranges(anchors, 110))
        # Interior: 12 at d=30
        self.assertEqual(candidates[0][2], [(12, 30.0)])
        self.assertFalse(candidates[0][4])
        # End extrapolation past d=50 (spacing=20m): 8 at d=70, 6 at d=90 (stops before d=110)
        self.assertEqual(len(candidates), 2)
        self.assertTrue(candidates[1][4])
        self.assertEqual(candidates[1][2], [(8, 70.0), (6, 90.0)])

    def test_dominant_parity_filters_stray_wrong_side_anchor(self):
        # 4 even anchors + 1 stray mis-snapped odd anchor -> keep even side with step=2
        points = [(10, 2, None), (30, 6, None), (40, 15, None), (50, 10, None), (70, 14, None)]
        cleaned, step = clean_side_anchors(points)
        self.assertEqual(step, 2)
        self.assertEqual([n for _, n, _ in cleaned], [2, 6, 10, 14])

    def test_cross_side_inference_fills_sparse_opposite_side(self):
        db = _make_memory_db()
        self.addCleanup(db.close)
        # Even side (+y): 40 at x=20, 46 at x=50, 52 at x=80 (spacing = 10m per step of 2)
        # Odd side (-y): only ONE anchor 37 at x=5 (like 49 Duong so 9 Phu Lam scenario)
        anchors = [("40", 20, 8), ("46", 50, 8), ("52", 80, 8), ("37", 5, -8)]
        db.executemany("INSERT INTO house_points VALUES(?,1,?,?,?,1,99)",
                       [(i, label, y / METRES, x / METRES) for i, (label, x, y) in enumerate(anchors)])
        # Add a building on the odd side near x=65 (where 49 should land: 37 + 6*2 = 49 at 5 + 6*10 = 65)
        odd_bldg_49 = shapely.box(62, -12, 68, -6)
        with patch("interpolate_addresses.footprints", side_effect=lambda *args: iter([odd_bldg_49])):
            stats = populate(db, Path("test.pmtiles"))
        self.assertGreater(stats["cross_side"], 0)
        row_49 = db.execute("""
            SELECT p.lat, p.lon, a.method, a.legacy_id FROM address_interpolation a
            JOIN pois p ON p.id=a.poi_id WHERE a.number='49'
        """).fetchone()
        self.assertIsNotNone(row_49, "House 49 should be inferred via cross-side extrapolation")
        self.assertEqual(row_49[2], "building")
        self.assertEqual(row_49[3], 99)
        self.assertTrue(odd_bldg_49.covers(shapely.Point(row_49[1] * METRES, row_49[0] * METRES)))

    def test_snap_fallback_metadata_and_real_house_preservation(self):
        db = _make_memory_db()
        self.addCleanup(db.close)
        anchors = [("10A", 10, 8), ("16", 70, 8), ("11", 10, -8), ("15", 70, -8),
                   ("999/12/5", 42, 8)]
        db.executemany("INSERT INTO house_points VALUES(?,1,?,?,?,1,NULL)",
                       [(i, label, y / METRES, x / METRES) for i, (label, x, y) in enumerate(anchors)])
        polygon = shapely.box(26, 6, 34, 14)
        footprints = [polygon, shapely.box(8, 6, 13, 10)]
        with patch("interpolate_addresses.footprints", side_effect=lambda *args: iter(footprints)):
            for _ in range(2):
                stats = populate(db, Path("test.pmtiles"))
        self.assertEqual(stats["building"], 1)
        self.assertEqual(db.execute("SELECT name FROM pois WHERE osm_id='osm-verified'").fetchone(),
                         ("original",))
        predictions = {
            row[0]: row for row in db.execute("""
                SELECT a.number,p.lat,p.lon,a.source,a.method,a.confidence FROM address_interpolation a
                JOIN pois p ON p.id=a.poi_id
            """).fetchall()
        }
        for required in ("12", "13", "14"):
            self.assertIn(required, predictions)
        self.assertTrue(polygon.covers(shapely.Point(predictions["12"][2] * METRES, predictions["12"][1] * METRES)))
        self.assertAlmostEqual(predictions["13"][1] * METRES, -7)
        self.assertAlmostEqual(predictions["14"][1] * METRES, 7)
        self.assertTrue(all(row[3] == "interpolated" for row in predictions.values()))
        self.assertGreater(predictions["12"][5], predictions["13"][5])
        db.execute("INSERT INTO poi_fts(poi_fts) VALUES('rebuild')")
        self.assertEqual(db.execute("SELECT name FROM poi_fts WHERE poi_fts MATCH '12 Le Loi'").fetchall(),
                         [("12 Le Loi",)])


if __name__ == "__main__":
    unittest.main()
