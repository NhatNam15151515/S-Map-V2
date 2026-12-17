"""Unit tests for data-pipeline/aggregate_community_speed_limits.py (Issue #139)."""

import json
import sqlite3
import tempfile
import unittest
from pathlib import Path

from aggregate_community_speed_limits import (
    CommunitySpeedReport,
    aggregate_reports,
    export_geojson,
    import_into_sqlite,
    parse_report,
)


class TestCommunitySpeedLimitsConsensus(unittest.TestCase):
    def test_user_manual_outweighs_ai_offline_in_same_cluster(self) -> None:
        # 2 user_manual (weight 2.0 * 2 = 4.0) vs 2 ai_offline (weight 0.8 * 2 = 1.6)
        # => 4.0 / 5.6 = 0.714 >= 0.65 -> chon 50 km/h
        reports = [
            CommunitySpeedReport("r1", "u1", 10.77650, 106.70120, 50, "user_manual", 1.0, 90.0),
            CommunitySpeedReport("r2", "u2", 10.77652, 106.70122, 50, "user_manual", 1.0, 95.0),
            CommunitySpeedReport("r3", "u3", 10.77651, 106.70121, 60, "ai_offline", 0.8, 88.0),
            CommunitySpeedReport("r4", "u4", 10.77653, 106.70123, 60, "ai_offline", 0.8, 92.0),
        ]
        signs = aggregate_reports(reports)
        self.assertEqual(len(signs), 1)
        self.assertEqual(signs[0].speed_limit_kmh, 50)
        self.assertEqual(signs[0].dominant_source, "user_manual")
        self.assertEqual(signs[0].unique_user_count, 4)

    def test_separates_opposite_directions(self) -> None:
        # 3 bao cao chieu Dong (90 deg) = 50 km/h, 3 bao cao chieu Tay (270 deg) = 60 km/h
        reports = [
            CommunitySpeedReport("e1", "u1", 10.77650, 106.70120, 50, "user_manual", 1.0, 90.0),
            CommunitySpeedReport("e2", "u2", 10.77651, 106.70121, 50, "user_manual", 1.0, 85.0),
            CommunitySpeedReport("e3", "u3", 10.77652, 106.70122, 50, "ai_offline", 0.9, 95.0),
            CommunitySpeedReport("w1", "u4", 10.77650, 106.70120, 60, "user_manual", 1.0, 270.0),
            CommunitySpeedReport("w2", "u5", 10.77651, 106.70121, 60, "user_manual", 1.0, 265.0),
            CommunitySpeedReport("w3", "u6", 10.77652, 106.70122, 60, "ai_offline", 0.9, 275.0),
        ]
        signs = aggregate_reports(reports)
        self.assertEqual(len(signs), 2)
        speeds = sorted(s.speed_limit_kmh for s in signs)
        self.assertEqual(speeds, [50, 60])

    def test_rejects_single_user_spam(self) -> None:
        reports = [
            CommunitySpeedReport("s1", "spammer", 10.77650, 106.70120, 80, "user_manual", 1.0, 90.0),
            CommunitySpeedReport("s2", "spammer", 10.77651, 106.70121, 80, "user_manual", 1.0, 90.0),
            CommunitySpeedReport("s3", "spammer", 10.77652, 106.70122, 80, "user_manual", 1.0, 90.0),
        ]
        signs = aggregate_reports(reports)
        self.assertEqual(signs, [])

    def test_rejects_split_vote_below_consensus_threshold(self) -> None:
        # 50/50 split -> 0.50 < 0.65 -> bi loai
        reports = [
            CommunitySpeedReport("a1", "u1", 10.77650, 106.70120, 40, "user_manual", 1.0, 90.0),
            CommunitySpeedReport("a2", "u2", 10.77651, 106.70121, 40, "user_manual", 1.0, 90.0),
            CommunitySpeedReport("b1", "u3", 10.77652, 106.70122, 60, "user_manual", 1.0, 90.0),
            CommunitySpeedReport("b2", "u4", 10.77653, 106.70123, 60, "user_manual", 1.0, 90.0),
        ]
        signs = aggregate_reports(reports)
        self.assertEqual(signs, [])

    def test_parse_report_validates_bounds_and_exports_geojson_sqlite(self) -> None:
        invalid = parse_report({"lat": 200, "lon": 106, "speedLimitKmh": 50, "source": "user_manual", "userId": "u1"})
        self.assertIsNone(invalid)

        valid = parse_report(
            {
                "id": "r1",
                "userId": "u1",
                "lat": 10.7765,
                "lon": 106.7012,
                "headingDeg": 90.0,
                "speedLimitKmh": 49.0,
                "source": "user_manual",
                "confidence": 1.0,
            }
        )
        self.assertIsNotNone(valid)
        assert valid is not None
        self.assertEqual(valid.speed_limit_kmh, 50)

        signs = aggregate_reports(
            [
                valid,
                CommunitySpeedReport("r2", "u2", 10.77651, 106.70121, 50, "user_manual", 1.0, 90.0),
                CommunitySpeedReport("r3", "u3", 10.77652, 106.70122, 50, "ai_offline", 0.9, 92.0),
            ]
        )
        with tempfile.TemporaryDirectory() as tmpdir:
            geojson_path = Path(tmpdir) / "consensus.geojson"
            db_path = Path(tmpdir) / "poi.db"
            export_geojson(signs, geojson_path)
            inserted = import_into_sqlite(signs, db_path)

            self.assertEqual(inserted, 1)
            gj = json.loads(geojson_path.read_text(encoding="utf-8"))
            self.assertEqual(len(gj["features"]), 1)
            self.assertEqual(gj["features"][0]["properties"]["speed_limit_kmh"], 50)

            conn = sqlite3.connect(str(db_path))
            row = conn.execute("SELECT maxspeed_kmh, sample_count FROM speed_limit_signs").fetchone()
            conn.close()
            self.assertEqual(row, (50, 3))


if __name__ == "__main__":
    unittest.main()
