"""Unit tests for data-pipeline/build_community_overlay.py."""

import sqlite3
import tempfile
import unittest
from pathlib import Path

from aggregate_community_pois import ConsensusPoiRecord
from aggregate_community_speed_limits import ConsensusSpeedLimitSign
from build_community_overlay import build_overlay_database


class TestBuildCommunityOverlay(unittest.TestCase):
    def test_builds_lightweight_sqlite_with_all_rtree_indexes(self) -> None:
        hazards = [
            {
                "osm_id": "node/1",
                "hazard_type": "speed_camera",
                "lat": 10.7765,
                "lon": 106.7012,
                "max_speed_kmh": 50.0,
                "direction_deg": 90.0,
                "name": "Camera Độc Lập",
            },
            {
                "osm_id": "node/2",
                "hazard_type": "railway_crossing",
                "lat": 10.7850,
                "lon": 106.6800,
                "name": "Giao cắt đường sắt",
            },
        ]
        speed_signs = [
            ConsensusSpeedLimitSign(
                lat=10.7766,
                lon=106.7013,
                heading_deg=90.0,
                speed_limit_kmh=50,
                report_count=3,
                unique_user_count=3,
                consensus_ratio=1.0,
                weighted_score=6.0,
                dominant_source="user_manual",
            )
        ]
        pois = [
            ConsensusPoiRecord(
                action_type="create",
                target_poi_key=None,
                name="Quán Phở Độc Lập",
                name_ascii="quan pho doc lap",
                lat=10.7767,
                lon=106.7014,
                category="food",
                sub_category=None,
                address="45 Độc Lập",
                address_ascii="45 doc lap",
                street="Độc Lập",
                house_number="45",
                phone="0901234567",
                opening_hours="06:00 - 22:00",
                note=None,
                report_count=2,
                unique_user_count=2,
            )
        ]

        with tempfile.TemporaryDirectory() as tmpdir:
            out = Path(tmpdir) / "community_overlay.db"
            stats = build_overlay_database(
                output_path=out,
                version="overlay-v1.0.0",
                hazards=hazards,
                speed_signs=speed_signs,
                pois=pois,
            )
            self.assertEqual(stats, {"hazards": 2, "speed_signs": 1, "pois": 1})
            self.assertTrue(out.exists())

            conn = sqlite3.connect(str(out))
            h_count = conn.execute(
                "SELECT COUNT(*) FROM traffic_hazards_rtree WHERE min_lat >= 10.77 AND max_lat <= 10.79"
            ).fetchone()[0]
            s_count = conn.execute(
                "SELECT COUNT(*) FROM speed_limit_signs_rtree WHERE min_lat >= 10.77 AND max_lat <= 10.78"
            ).fetchone()[0]
            p_count = conn.execute(
                "SELECT COUNT(*) FROM overlay_pois_rtree WHERE min_lat >= 10.77 AND max_lat <= 10.78"
            ).fetchone()[0]
            ver = conn.execute(
                "SELECT value FROM overlay_meta WHERE key = 'version'"
            ).fetchone()[0]
            conn.close()

            self.assertEqual(h_count, 2)
            self.assertEqual(s_count, 1)
            self.assertEqual(p_count, 1)
            self.assertEqual(ver, "overlay-v1.0.0")


if __name__ == "__main__":
    unittest.main()
