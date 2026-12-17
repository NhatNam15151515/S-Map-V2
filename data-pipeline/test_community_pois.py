"""Unit tests for data-pipeline/aggregate_community_pois.py (Issue #149)."""

import json
import sqlite3
import tempfile
import unittest
from pathlib import Path

from aggregate_community_pois import (
    CommunityPoiReport,
    aggregate_poi_reports,
    apply_to_sqlite,
    export_geojson,
    parse_poi_report,
    strip_vietnamese_diacritics,
)


def _create_test_poi_db(db_path: Path) -> None:
    conn = sqlite3.connect(str(db_path))
    cur = conn.cursor()
    cur.execute(
        """
        CREATE TABLE poi (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            osm_id TEXT,
            name TEXT NOT NULL,
            name_ascii TEXT NOT NULL,
            category TEXT,
            sub_category TEXT,
            lat REAL NOT NULL,
            lon REAL NOT NULL,
            address TEXT,
            address_ascii TEXT,
            street TEXT,
            housenumber TEXT,
            city TEXT,
            admin_aliases TEXT,
            prominence INTEGER NOT NULL DEFAULT 0
        )
        """
    )
    cur.execute(
        """
        CREATE VIRTUAL TABLE poi_fts USING fts5(
            name, name_ascii, category, address, address_ascii, admin_aliases,
            content='poi', content_rowid='id'
        )
        """
    )
    cur.execute(
        """
        CREATE TRIGGER poi_ai AFTER INSERT ON poi BEGIN
            INSERT INTO poi_fts(rowid, name, name_ascii, category, address, address_ascii, admin_aliases)
            VALUES (new.id, new.name, new.name_ascii, new.category, new.address, new.address_ascii, new.admin_aliases);
        END
        """
    )
    cur.execute(
        """
        CREATE VIRTUAL TABLE poi_rtree USING rtree(
            id, min_lat, max_lat, min_lon, max_lon
        )
        """
    )
    cur.execute(
        """
        CREATE TRIGGER poi_rtree_ai AFTER INSERT ON poi BEGIN
            INSERT INTO poi_rtree(id, min_lat, max_lat, min_lon, max_lon)
            VALUES (new.id, new.lat, new.lat, new.lon, new.lon);
        END
        """
    )
    cur.execute(
        """
        INSERT INTO poi (id, osm_id, name, name_ascii, category, lat, lon, address, address_ascii)
        VALUES (101, 'node/101', 'Quán Cũ', 'quan cu', 'cafe', 10.7765, 106.7012, '10 Độc Lập', '10 doc lap')
        """
    )
    conn.commit()
    conn.close()


class TestCommunityPoisConsensus(unittest.TestCase):
    def test_clusters_nearby_similar_creates_from_multiple_users(self) -> None:
        reports = [
            CommunityPoiReport(
                id="r1",
                user_id="u1",
                action_type="create",
                name="Quán Phở Độc Lập",
                name_ascii=strip_vietnamese_diacritics("Quán Phở Độc Lập"),
                lat=10.77650,
                lon=106.70120,
                category="food",
                address="45 Độc Lập, Tân Phú",
                phone="0901234567",
            ),
            CommunityPoiReport(
                id="r2",
                user_id="u2",
                action_type="create",
                name="Quán Phở Độc Lập",
                name_ascii=strip_vietnamese_diacritics("Quán Phở Độc Lập"),
                lat=10.77655,
                lon=106.70124,
                category="food",
                address="45 Độc Lập, Tân Phú",
                opening_hours="06:00 - 22:00",
            ),
        ]
        accepted = aggregate_poi_reports(reports)
        self.assertEqual(len(accepted), 1)
        self.assertEqual(accepted[0].name, "Quán Phở Độc Lập")
        self.assertEqual(accepted[0].category, "food")
        self.assertEqual(accepted[0].phone, "0901234567")
        self.assertEqual(accepted[0].opening_hours, "06:00 - 22:00")
        self.assertEqual(accepted[0].unique_user_count, 2)

    def test_rejects_single_user_spam(self) -> None:
        reports = [
            CommunityPoiReport(
                id="s1",
                user_id="spammer",
                action_type="create",
                name="Quán Spam",
                name_ascii="quan spam",
                lat=10.77650,
                lon=106.70120,
            ),
            CommunityPoiReport(
                id="s2",
                user_id="spammer",
                action_type="create",
                name="Quán Spam",
                name_ascii="quan spam",
                lat=10.77651,
                lon=106.70121,
            ),
        ]
        self.assertEqual(aggregate_poi_reports(reports), [])

    def test_parse_and_apply_create_and_update_to_sqlite_fts_and_rtree(self) -> None:
        raw_reports = [
            {
                "id": "u1",
                "userId": "user_a",
                "actionType": "update",
                "targetPoiKey": "id:101",
                "name": "Cà Phê Highlands Độc Lập",
                "category": "cafe",
                "lat": 10.7766,
                "lon": 106.7013,
                "address": "10A Độc Lập, Tân Phú",
            },
            {
                "id": "u2",
                "userId": "user_b",
                "actionType": "update",
                "targetPoiKey": "id:101",
                "name": "Cà Phê Highlands Độc Lập",
                "category": "cafe",
                "lat": 10.7766,
                "lon": 106.7013,
                "address": "10A Độc Lập, Tân Phú",
            },
            {
                "id": "c1",
                "userId": "user_a",
                "actionType": "create",
                "name": "Tiệm Sửa Xe Anh Tám",
                "category": "other",
                "lat": 10.7770,
                "lon": 106.7020,
                "address": "45 Hồng Lạc",
            },
            {
                "id": "c2",
                "userId": "user_b",
                "actionType": "create",
                "name": "Tiệm Sửa Xe Anh Tám",
                "category": "other",
                "lat": 10.77705,
                "lon": 106.70205,
                "address": "45 Hồng Lạc",
            },
        ]

        parsed = [r for item in raw_reports if (r := parse_poi_report(item)) is not None]
        accepted = aggregate_poi_reports(parsed)
        self.assertEqual(len(accepted), 2)

        with tempfile.TemporaryDirectory() as tmpdir:
            gj_path = Path(tmpdir) / "community_pois.geojson"
            db_path = Path(tmpdir) / "poi_database.db"
            _create_test_poi_db(db_path)

            export_geojson(accepted, gj_path)
            gj = json.loads(gj_path.read_text(encoding="utf-8"))
            self.assertEqual(len(gj["features"]), 2)

            stats = apply_to_sqlite(accepted, db_path)
            self.assertEqual(stats, {"inserted": 1, "updated": 1})

            conn = sqlite3.connect(str(db_path))
            fts_updated = conn.execute(
                "SELECT p.name FROM poi_fts f JOIN poi p ON f.rowid = p.id WHERE poi_fts MATCH 'highlands'"
            ).fetchall()
            fts_created = conn.execute(
                "SELECT p.name FROM poi_fts f JOIN poi p ON f.rowid = p.id WHERE poi_fts MATCH 'anh tam'"
            ).fetchall()
            rtree_count = conn.execute(
                "SELECT COUNT(*) FROM poi_rtree WHERE min_lat >= 10.77 AND max_lat <= 10.78"
            ).fetchone()[0]
            conn.close()

            self.assertEqual(fts_updated, [("Cà Phê Highlands Độc Lập",)])
            self.assertEqual(fts_created, [("Tiệm Sửa Xe Anh Tám",)])
            self.assertEqual(rtree_count, 2)


if __name__ == "__main__":
    unittest.main()
