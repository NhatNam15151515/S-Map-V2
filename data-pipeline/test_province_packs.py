"""Unit tests for Vietnam 2025 34-province boundaries, graph coloring, and pack manifest."""

import json
import tempfile
import unittest
from pathlib import Path

from build_province_packs import build_provinces_manifest, package_province_zip
from vietnam_provinces_2025 import (
    ADMIN_ALIASES_PATH,
    ARCHIPELAGOS_VN,
    DEFAULT_GEOJSON_PATH,
    MAX_COLOR_SLOTS,
    PROVINCES_2025,
    assign_color_slots,
    buffer_bbox,
    generate_provinces_geojson,
    resolve_legacy_province,
)


class TestVietnamProvinces2025(unittest.TestCase):
    def test_exact_34_provinces_and_2_archipelagos(self):
        self.assertEqual(len(PROVINCES_2025), 34)
        self.assertEqual(len(ARCHIPELAGOS_VN), 2)
        codes = [p.code for p in PROVINCES_2025]
        self.assertEqual(len(set(codes)), 34, "Province codes must be unique")
        arch_codes = {a.code for a in ARCHIPELAGOS_VN}
        self.assertEqual(arch_codes, {"VN-HS", "VN-TS"})

    def test_adjacency_graph_is_symmetric_and_valid(self):
        by_code = {p.code: p for p in PROVINCES_2025}
        for p in PROVINCES_2025:
            for nb in p.neighbors:
                self.assertIn(nb, by_code, f"{p.code} references unknown neighbor {nb}")
                self.assertIn(
                    p.code,
                    by_code[nb].neighbors,
                    f"Asymmetric adjacency: {p.code} -> {nb} but not {nb} -> {p.code}",
                )

    def test_zero_adjacent_color_collisions(self):
        color_map = assign_color_slots(PROVINCES_2025, MAX_COLOR_SLOTS)
        self.assertEqual(len(color_map), 34)
        for code, slot in color_map.items():
            self.assertGreaterEqual(slot, 0)
            self.assertLess(slot, MAX_COLOR_SLOTS)
        for p in PROVINCES_2025:
            for nb in p.neighbors:
                self.assertNotEqual(
                    color_map[p.code],
                    color_map[nb],
                    f"Adjacent provinces {p.code} and {nb} share color_slot {color_map[p.code]}",
                )

    def test_legacy_province_resolution_matches_admin_aliases(self):
        self.assertEqual(resolve_legacy_province("Bình Dương").code, "VN-SG")
        self.assertEqual(resolve_legacy_province("Ba Ria - Vung Tau").code, "VN-SG")
        self.assertEqual(resolve_legacy_province("Quảng Nam").code, "VN-DN")
        self.assertEqual(resolve_legacy_province("Kiên Giang").code, "VN-AG")
        self.assertEqual(resolve_legacy_province("Hải Dương").code, "VN-HP")
        self.assertEqual(resolve_legacy_province("Thừa Thiên Huế").code, "VN-HU")
        self.assertEqual(resolve_legacy_province("Bình Định").code, "VN-GL")
        self.assertIsNone(resolve_legacy_province("Không Tồn Tại"))

        # Verify every group in admin_aliases.json maps to one of our 34 provinces
        aliases_data = json.loads(ADMIN_ALIASES_PATH.read_text(encoding="utf-8"))
        self.assertEqual(len(aliases_data["groups"]), 34)
        for grp in aliases_data["groups"]:
            resolved = resolve_legacy_province(grp["canonical"])
            self.assertIsNotNone(resolved, f"Unresolved canonical province: {grp['canonical']}")
            for alias in grp["aliases"]:
                self.assertEqual(
                    resolve_legacy_province(alias).code,
                    resolved.code,
                    f"Alias {alias!r} did not resolve to {resolved.code}",
                )

    def test_geojson_under_400kb_and_complete_properties(self):
        with tempfile.TemporaryDirectory() as tmp:
            out_path = Path(tmp) / "vietnam_provinces_2025.geojson"
            generate_provinces_geojson(out_path)
            size = out_path.stat().st_size
            self.assertLess(size, 400 * 1024, f"GeoJSON too large: {size} bytes")

            data = json.loads(out_path.read_text(encoding="utf-8"))
            self.assertEqual(data["type"], "FeatureCollection")
            self.assertEqual(len(data["features"]), 36)
            required_props = {
                "province_code",
                "name",
                "name_ascii",
                "region",
                "feature_type",
                "merged_from",
                "bbox",
                "center_lat",
                "center_lon",
                "color_slot",
            }
            for feat in data["features"]:
                self.assertTrue(required_props.issubset(feat["properties"].keys()))

    def test_buffer_bbox_expands_all_sides(self):
        orig = (106.35, 10.32, 107.58, 11.52)
        buf = buffer_bbox(orig, buffer_km=4.0)
        self.assertLess(buf[0], orig[0])
        self.assertLess(buf[1], orig[1])
        self.assertGreater(buf[2], orig[2])
        self.assertGreater(buf[3], orig[3])

    def test_package_zip_and_manifest_schema(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            geo = tmp_dir / "vietnam_provinces_2025.geojson"
            generate_provinces_geojson(geo)

            sample_file = tmp_dir / "poi_vn-sg.db"
            sample_file.write_bytes(b"sqlite-test-bytes")
            stat = package_province_zip("VN-SG", "2026.12", [sample_file], tmp_dir / "out")
            self.assertGreater(stat["size_bytes"], 0)
            self.assertEqual(len(stat["sha256"]), 64)

            manifest = build_provinces_manifest(
                geojson_path=geo,
                version="2026.12",
                r2_prefix="provinces",
                pack_stats_by_code={"VN-SG": stat},
            )
            self.assertEqual(manifest["schema_version"], 1)
            self.assertEqual(len(manifest["provinces"]), 34)
            sg = next(p for p in manifest["provinces"] if p["code"] == "VN-SG")
            self.assertEqual(sg["base_pack"]["object_key"], "provinces/vn-sg/base-2026.12.zip")
            self.assertEqual(sg["base_pack"]["sha256"], stat["sha256"])

    def test_checked_in_geojson_exists_and_valid(self):
        self.assertTrue(DEFAULT_GEOJSON_PATH.exists(), "vietnam_provinces_2025.geojson must be generated")
        self.assertLess(DEFAULT_GEOJSON_PATH.stat().st_size, 400 * 1024)


if __name__ == "__main__":
    unittest.main()
