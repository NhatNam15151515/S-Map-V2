import sqlite3
import tempfile
from collections import Counter
from pathlib import Path
import unittest
from unittest.mock import patch

import shapely

from admin_boundaries import AdminBoundaries, MergeIndex
from address_sources import RoadLookup, join_straight, street_key, verified_observation
from province_addresses import copy_selected, local_address, enrich


class AddressTests(unittest.TestCase):
    def test_components(self):
        admin = ("Phường Bình Tân", "Quận Bình Tân", "Thành phố Hồ Chí Minh")
        self.assertEqual(local_address("68 Đường số 10, Bình Tân, TP.HCM", "68", "Đường số 10", admin),
                         "68 Đường số 10")
        self.assertEqual(local_address("Số 3 đường số 6, Thôn Hà Lãng, Số 3, Xã cũ", "3", "Đường số 6", admin),
                         "3 Đường số 6, Thôn Hà Lãng")
        self.assertEqual(local_address("Ấp 2, Ấp 2", "", "", admin), "Ấp 2")

    def test_embedded_legacy_suffix(self):
        admin = ("Phường Bình Tân", "Quận Bình Tân", "Thành phố Hồ Chí Minh")
        old = ("Phường Bình Trị Đông A",)
        for suffix in (" - Bình Trị Đông A - Bình Tân", " P.Bình Trị Đông A Q.Bình Tân", " Bình Trị Đông A"):
            self.assertEqual(local_address("94/5 Tây Lân" + suffix, "94/5", "Tây Lân" + suffix,
                                           admin, old), "94/5 Tây Lân")
        self.assertEqual(local_address("12 Đường Bình Tân", "12", "Đường Bình Tân", admin),
                         "12 Đường Bình Tân")

    def test_only_whole_transfers_and_nearest_in_same_province(self):
        with tempfile.TemporaryDirectory() as tmp:
            csv = Path(tmp) / "merge.csv"
            csv.write_text(
                "tinh_cu,quan_huyen_cu,ten_xa_cu,ma_xa_cu,ten_tinh,ten_xa_moi,pham_vi\n"
                "Bình Thuận,Hàm Tân,Xã Thắng Hải,1,Tỉnh Lâm Đồng,Xã Sơn Mỹ,toàn bộ\n"
                "TP.HCM,Bình Tân,Phường Bình Trị Đông A,2,TP.HCM,Phường Bình Tân,một phần\n"
                "TP.HCM,Bình Tân,Phường Bình Trị Đông A,2,TP.HCM,Phường Bình Trị Đông,một phần\n",
                encoding="utf8")
            index = MergeIndex(csv)
            self.assertEqual(index.match("", "Bình Trị Đông A", "Bình Tân", "TP.HCM", "")[2], "")
            area = shapely.box(106, 10, 107, 11)
            boundaries = AdminBoundaries([
                ("ward", "Xã A", shapely.box(106, 10, 106.5, 11)),
                ("district", "Huyện Hàm Tân", area), ("province", "Tỉnh Lâm Đồng", area),
                ("legacy_province", "Bình Thuận", area), ("legacy_ward", "Thắng Hải", area)
            ], csv)
            stats = Counter()
            hits = list(boundaries.resolve([(106.501, 10.5), (106.51, 10.5)], ["", ""], stats))
            self.assertEqual([admin[0] for admin, _ in hits], ["Xã A", "Xã Sơn Mỹ"])
            self.assertEqual(boundaries.near_ward((106.501, 10.5), "Tỉnh khác"), "")
            self.assertEqual((stats["ward_near"], stats["ward_mapped"]), (1, 1))
            legacy = tuple(index.aliases("Đường A, Bình Trị Đông A, Thắng Hải"))
            self.assertEqual(local_address("Đường A, Bình Trị Đông A, Thắng Hải", "", "Đường A",
                                           hits[0][0], legacy), "Đường A")

    def test_number_requires_named_road_nearby(self):
        roads = RoadLookup({"le loi": [[(106, 10), (106.2, 10)]]})
        self.assertEqual(verified_observation("Số 12 Đường Lê Lợi", roads, (106.1, 10)), ("12", "Đường Lê Lợi"))
        self.assertIsNone(verified_observation("12 Lê Lợi", roads, (106.1, 11)))
        for bad in ("1999 Lê Lợi", "0901123456 Lê Lợi", "12 Lầu 1", "Lô 3", "12 Khu A"):
            self.assertIsNone(verified_observation(bad, roads, (106.1, 10)))
        for prefix in ("Đường", "Hẻm", "Ngõ", "Phố"):
            self.assertEqual(street_key(prefix + " Số 10"), "so 10")

    def test_only_straight_branch_is_joined(self):
        lines = [shapely.LineString([(0, 0), end]) for end in ((-1, 0), (1, .1), (0, 1))]
        self.assertEqual(sorted(len(line.coords) for line in join_straight(lines)), [2, 3])
        lines[1] = shapely.LineString([(0, 0), (1, 1)])
        self.assertEqual(len(list(join_straight(lines))), 3)

    def test_pack_has_only_real_observations_and_preserves_source(self):
        area = shapely.box(106, 10, 107, 11)
        boundaries = AdminBoundaries([("ward", "Phường A", area), ("district", "Quận B", area),
                                      ("province", "Tỉnh C", area)])
        self.assertEqual(list(boundaries.lookup([(106, 10), (105, 10)])),
                         [("Phường A", "Quận B", "Tỉnh C"), ("", "", "")])
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.executescript("""
            ATTACH ':memory:' AS national;
            CREATE TABLE national.poi(id INTEGER PRIMARY KEY,osm_id TEXT,name TEXT,name_ascii TEXT,prominence INTEGER,admin_aliases TEXT,scope TEXT,lon REAL,lat REAL,street_id INTEGER,
                house_no_main INTEGER,province_code TEXT,category TEXT,housenumber TEXT,
                house_no TEXT,street TEXT,address TEXT,address_ascii TEXT,admin_source TEXT);
            INSERT INTO national.poi VALUES(7,NULL,NULL,NULL,0,NULL,NULL,106.5,10.5001,3,66,'01','shop','','66','','','','text');
            CREATE TABLE national.street(id INTEGER PRIMARY KEY,name TEXT,name_core TEXT,
                province_code TEXT,district_code TEXT);
            INSERT INTO national.street VALUES(3,'Đường A','a','01','001'),(4,'B','b','02','002');
            CREATE TABLE national.admin_unit(level INTEGER,name_core TEXT,name TEXT,code TEXT,accent_core TEXT,parent_code TEXT,is_legacy INTEGER);
            CREATE TABLE national.admin_neighbor(a TEXT);
            CREATE TABLE national.admin_alias(a TEXT);
            CREATE TABLE national.db_meta(key TEXT PRIMARY KEY,value TEXT);
            CREATE TEMP TABLE selected(id INTEGER PRIMARY KEY);
            INSERT INTO selected VALUES(7);
        """)
        copy_selected(db)
        with patch("province_addresses.read_osm", return_value=(
                {"a": [[(106.49, 10.5), (106.51, 10.5)]]},
                [("70", "Đường A", (106.501, 10.5001))])):
            enrich(db, boundaries, None, area)
        self.assertEqual(db.execute("SELECT id FROM street").fetchall(), [(3,)])
        self.assertEqual(db.execute("SELECT p.admin_source,d.address FROM pois p JOIN poi_display d USING(id)").fetchone(),
                         ("text", "66 Đường A, Phường A, Tỉnh C"))
        self.assertEqual(db.execute("SELECT number FROM house_points WHERE line IS NOT NULL ORDER BY m")
                         .fetchall(), [("66",), ("70",)])
