#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Unit tests for Overture quality filters, date-street address cleaner, and anchor monotonicity."""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))

from address_normalizer import _parse_house_street, clean_address_text, is_date_street_name
from address_sources import RoadLookup, street_key
from build_poi_database import _has_contact_info, evaluate_overture_place
from config import OVERTURE_QUALITY_CONFIG
from province_addresses import filter_monotonic_anchors


class TestOvertureQualityFilters(unittest.TestCase):
    def setUp(self):
        # Road "vuon lai" at lat=10.7936 (~1023m north of 10.78441)
        # Road "ni su huynh lien" at lon=106.6459
        self.roads = RoadLookup({
            street_key("Đường Vườn Lài"): [[(106.6400, 10.7936), (106.6520, 10.7936)]],
            street_key("Ni Sư Huỳnh Liên"): [[(106.6459, 10.7800), (106.6459, 10.7900)]],
        })

    def test_strong_contact_ignores_socials_and_social_websites(self):
        self.assertFalse(_has_contact_info({"socials": ["https://facebook.com/shop"]}))
        self.assertFalse(_has_contact_info({"websites": ["https://www.facebook.com/shop", "https://tiktok.com/@a"]}))
        self.assertTrue(_has_contact_info({"phones": ["0901234567"]}))
        self.assertTrue(_has_contact_info({"websites": ["https://quanhen168.vn"]}))

    def test_rejects_closed_operating_statuses(self):
        for status in ("closed", "temporarily_closed", "permanently_closed"):
            rec = {
                "lat": 10.78445,
                "lon": 106.64590,
                "operating_status": status,
                "confidence": 0.95,
                "has_contact": 1,
                "prominence": 40,
            }
            res = evaluate_overture_place(rec, config=OVERTURE_QUALITY_CONFIG)
            self.assertFalse(res["keep"], f"Expected status={status} to be dropped")

    def test_two_tier_confidence_keeps_tight_small_shop_with_prominence_penalty(self):
        # Default tier (no road match): blank status has 0.0 penalty -> 0.65 (no contact) / 0.50 (strong contact)
        no_road_low = {
            "lat": 10.78445,
            "lon": 106.64590,
            "operating_status": "",
            "confidence": 0.60,
            "has_contact": 0,
            "prominence": 40,
        }
        self.assertFalse(evaluate_overture_place(no_road_low, config=OVERTURE_QUALITY_CONFIG)["keep"])
        self.assertTrue(
            evaluate_overture_place(dict(no_road_low, confidence=0.52, has_contact=1), config=OVERTURE_QUALITY_CONFIG)["keep"]
        )
        self.assertTrue(
            evaluate_overture_place(dict(no_road_low, confidence=0.65, has_contact=0), config=OVERTURE_QUALITY_CONFIG)["keep"]
        )

        # Tier 2 relaxation: Quan Hen 168 (conf=0.39, dist=5.4m <= 45m, has house_no='168') -> KEPT with -6 prominence
        quan_hen = {
            "lat": 10.784469,
            "lon": 106.645938,
            "street": "Ni Sư Huỳnh Liên",
            "housenumber": "168",
            "address": "168 Ni Sư Huỳnh Liên",
            "category": "food",
            "operating_status": "",
            "confidence": 0.39,
            "has_contact": 0,
            "prominence": 40,
        }
        res = evaluate_overture_place(quan_hen, config=OVERTURE_QUALITY_CONFIG, road_lookup=self.roads)
        self.assertTrue(res["keep"])
        self.assertEqual(res["prominence"], 34)  # 40 - 6

        # Below 0.35 is still dropped even on-street
        too_low = dict(quan_hen, confidence=0.30)
        self.assertFalse(evaluate_overture_place(too_low, config=OVERTURE_QUALITY_CONFIG, road_lookup=self.roads)["keep"])

    def test_stale_update_time_rules_preserve_missing_and_drop_old_low_conf(self):
        missing_ts = {
            "lat": 10.78445,
            "lon": 106.64590,
            "operating_status": "open",
            "confidence": 0.66,
            "has_contact": 0,
            "source_updated_at": "",
            "prominence": 40,
        }
        self.assertTrue(evaluate_overture_place(missing_ts, config=OVERTURE_QUALITY_CONFIG, now_year=2026)["keep"])

        stale_low = dict(missing_ts, source_updated_at="2020-05-01T00:00:00Z", confidence=0.68)
        self.assertFalse(evaluate_overture_place(stale_low, config=OVERTURE_QUALITY_CONFIG, now_year=2026)["keep"])

        stale_mid = dict(missing_ts, source_updated_at="2020-05-01T00:00:00Z", confidence=0.75)
        res_mid = evaluate_overture_place(stale_mid, config=OVERTURE_QUALITY_CONFIG, now_year=2026)
        self.assertTrue(res_mid["keep"])
        self.assertEqual(res_mid["prominence"], 25)  # 40 - 15 penalty

    def test_geometry_gate_drops_chuyen_vga_macbook_and_allows_alley_and_campus(self):
        # Chuyen Vga Macbook: 1023m from Vuon Lai -> MUST be dropped
        chuyen_vga = {
            "lat": 10.78441,
            "lon": 106.64588,
            "street": "Đ. Vườn Lài",
            "housenumber": "251",
            "address": "251 Đ. Vườn Lài",
            "category": "shop",
            "operating_status": "open",
            "confidence": 0.90,
            "has_contact": 1,
            "prominence": 40,
        }
        res_drop = evaluate_overture_place(chuyen_vga, config=OVERTURE_QUALITY_CONFIG, road_lookup=self.roads)
        self.assertFalse(res_drop["keep"])
        self.assertEqual(res_drop["reason"], "geometry:far_gt_300m")

        # 180m off Ni Su Huynh Lien: regular shop with conf=0.70 -> dropped in warn zone
        regular_180m = {
            "lat": 10.78445,
            "lon": 106.6459 + 180.0 / (111195.0 * 0.982),
            "street": "Ni Sư Huỳnh Liên",
            "housenumber": "168",
            "category": "shop",
            "operating_status": "open",
            "confidence": 0.70,
            "has_contact": 1,
            "prominence": 40,
        }
        self.assertFalse(
            evaluate_overture_place(regular_180m, config=OVERTURE_QUALITY_CONFIG, road_lookup=self.roads)["keep"]
        )

        # Alley address ("168/12") at 180m -> allowed (<= 250m)
        alley_180m = dict(regular_180m, housenumber="168/12")
        res_alley = evaluate_overture_place(alley_180m, config=OVERTURE_QUALITY_CONFIG, road_lookup=self.roads)
        self.assertTrue(res_alley["keep"])
        self.assertFalse(res_alley["allow_anchor"])

        # Campus category ("hospital") at 180m -> allowed (<= 250m)
        hospital_180m = dict(regular_180m, category="hospital")
        res_hosp = evaluate_overture_place(hospital_180m, config=OVERTURE_QUALITY_CONFIG, road_lookup=self.roads)
        self.assertTrue(res_hosp["keep"])


class TestAddressCleanerAndDateStreets(unittest.TestCase):
    def test_cleans_duplicated_prefixes_and_house_numbers(self):
        self.assertEqual(clean_address_text("đường Đường Phạm Văn Đồng"), "Đường Phạm Văn Đồng")
        self.assertEqual(clean_address_text("835b 835B, ấp Long Thạnh"), "835B, ấp Long Thạnh")
        self.assertEqual(clean_address_text("170-170 Đường Bùi Thị Xuân"), "170 Đường Bùi Thị Xuân")
        self.assertEqual(clean_address_text("70 70,  đường số 10,, "), "70, đường số 10")
        self.assertEqual(clean_address_text("318a, 318A Hẻm C11"), "318A Hẻm C11")
        self.assertEqual(clean_address_text("490 490/37/32, HL2"), "490/37/32, HL2")
        self.assertEqual(clean_address_text("57 Nguyễn Hữu Trí, 57 Nguyễn Hữu Trí - Ấp 1"), "57 Nguyễn Hữu Trí - Ấp 1")
        self.assertEqual(clean_address_text("C11/66 ap3, C11/66 ap3 ap3"), "C11/66 ap3")

    def test_protects_vietnamese_date_street_names(self):
        for s in ("3 thang 2", "30 thang 4", "2 thang 9", "19 thang 5", "23 thang 9", "26 thang 3", "14 thang 2"):
            self.assertTrue(is_date_street_name(s), f"Should protect date street: {s}")
            house, main, street = _parse_house_street(s)
            self.assertEqual(house, "")
            self.assertIsNone(main)
            self.assertEqual(street, s)

        # Leading house number BEFORE a date street is still parsed properly
        house, main, street = _parse_house_street("120 3 thang 2")
        self.assertEqual(house, "120")
        self.assertEqual(main, 120)
        self.assertEqual(street, "3 thang 2")


class TestAnchorMonotonicityGuard(unittest.TestCase):
    def test_filters_far_anchors_and_order_inversions(self):
        # (anchor_id, chainage_m, house_no_main, offset_m)
        anchors = [
            (1, 10, 10, 5),
            (2, 30, 12, 6),
            (3, 50, 250, 8),   # outlier breaking ascending order
            (4, 70, 14, 7),
            (5, 90, 16, 60),   # > 45m offset -> must be dropped
            (6, 110, 18, 9),
        ]
        kept = filter_monotonic_anchors(anchors, max_offset_m=45)
        kept_ids = [a[0] for a in kept]
        self.assertEqual(kept_ids, [1, 2, 4, 6])


if __name__ == "__main__":
    unittest.main()
