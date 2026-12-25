import sqlite3
import unittest
from pathlib import Path
from unittest.mock import patch

import shapely

from interpolate_addresses import METRES, KEY, populate, ranges


class BuildingInterpolationTest(unittest.TestCase):
    def test_direction_and_bounded_end_extrapolation(self):
        anchors = [(10, 14, None), (50, 10, None)]
        candidates = list(ranges(anchors, 110))
        self.assertEqual(candidates[0][2], [(12, 30)])
        self.assertEqual(candidates[1][2], [])
        self.assertEqual(len(candidates), 2)

    def test_snap_fallback_metadata_and_real_house_preservation(self):
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.executescript("""
            CREATE TABLE address_line(id, lon, lat, sx);
            INSERT INTO address_line VALUES(1,0,0,111195);
            CREATE TABLE address_vertex(line,m,x,y);
            INSERT INTO address_vertex VALUES(1,0,0,0),(1,100,100,0);
            CREATE TABLE address_group(id, street, ward_id, district_id, province_id);
            INSERT INTO address_group VALUES(1,'Le Loi',8,6,4);
            CREATE TABLE house_points(id,group_id,number,lat,lon,line,legacy_id);
            CREATE TABLE pois(id INTEGER PRIMARY KEY,osm_id,name,name_ascii,category,lat,lon,street,
                housenumber,house_no,house_no_main,address,address_ascii,prominence,ward_id,
                district_id,province_id,legacy_id);
            INSERT INTO pois(id,osm_id,name) VALUES(1,'osm-verified','original');
            CREATE VIRTUAL TABLE poi_fts USING fts5(name,content='pois',content_rowid='id');
        """)
        anchors = [("10A", 10, 8), ("16", 70, 8), ("11", 10, -8), ("15", 70, -8),
                   ("999/12/5", 42, 8)]
        db.executemany("INSERT INTO house_points VALUES(?,1,?,?,?,1,NULL)",
                       [(i, label, y / METRES, x / METRES) for i, (label, x, y) in enumerate(anchors)])
        polygon = shapely.box(26, 6, 34, 14)
        footprints = [polygon, shapely.box(8, 6, 13, 10)]
        with patch("interpolate_addresses.footprints", side_effect=lambda *args: iter(footprints)):
            for _ in range(2):
                stats = populate(db, Path("test.pmtiles"))
        self.assertEqual((stats["building"], stats["fallback"]), (1, 2))
        self.assertEqual(db.execute("SELECT name FROM pois WHERE osm_id='osm-verified'").fetchone(),
                         ("original",))
        predictions = db.execute("""
            SELECT a.number,p.lat,p.lon,a.source,a.method,a.confidence FROM address_interpolation a
            JOIN pois p ON p.id=a.poi_id ORDER BY a.number
        """).fetchall()
        self.assertEqual([row[0] for row in predictions], ["12", "13", "14"])
        self.assertTrue(polygon.covers(shapely.Point(predictions[0][2] * METRES, predictions[0][1] * METRES)))
        self.assertAlmostEqual(predictions[1][1] * METRES, -7)
        self.assertAlmostEqual(predictions[2][1] * METRES, 7)
        self.assertTrue(all(row[3] == "interpolated" for row in predictions))
        self.assertGreater(predictions[0][5], predictions[1][5])
        self.assertEqual(db.execute("SELECT count(*) FROM pois WHERE osm_id LIKE ?", (KEY + "%",)).fetchone(), (3,))
        db.execute("INSERT INTO poi_fts(poi_fts) VALUES('rebuild')")
        self.assertEqual(db.execute("SELECT name FROM poi_fts WHERE poi_fts MATCH '12 Le Loi'").fetchall(),
                         [("12 Le Loi",)])
