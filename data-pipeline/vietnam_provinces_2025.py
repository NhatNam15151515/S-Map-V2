"""Vietnam 2025 administrative boundaries (34 merged provinces/cities + Hoang Sa & Truong Sa).

Generates a lightweight GeoJSON (`vietnam_provinces_2025.geojson`, < 400 KB) with
6-color graph coloring (`color_slot` 0..5) so no two adjacent provinces share a color,
plus legacy-to-2025 province resolution matching `admin_aliases.json`.
"""

from __future__ import annotations

import json
import math
import unicodedata
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

MAX_COLOR_SLOTS = 6
DEFAULT_GEOJSON_PATH = Path(__file__).resolve().parent / "boundaries" / "vietnam_provinces_2025.geojson"
ADMIN_ALIASES_PATH = Path(__file__).resolve().parent / "admin_aliases.json"


def strip_diacritics(text: str) -> str:
    """Normalize Vietnamese text to lowercase ASCII for search & alias lookup."""
    text = text.replace("Đ", "D").replace("đ", "d")
    decomposed = unicodedata.normalize("NFD", text)
    stripped = "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")
    return " ".join(stripped.lower().strip().split())


@dataclass(frozen=True)
class ProvinceSpec:
    code: str
    name: str
    region: str  # "bac" | "trung" | "nam"
    merged_from: tuple[str, ...]
    bbox: tuple[float, float, float, float]  # (min_lon, min_lat, max_lon, max_lat)
    center_lat: float
    center_lon: float
    neighbors: tuple[str, ...] = field(default_factory=tuple)
    feature_type: str = "province"  # "province" | "archipelago"


# Canonical 34 provinces/municipalities effective 2025-07-01 (Resolution on 2025 administrative merger)
# Adjacency list reflects post-merger shared borders.
PROVINCES_2025: tuple[ProvinceSpec, ...] = (
    # === MIỀN BẮC (15) ===
    ProvinceSpec("VN-HN", "Thành phố Hà Nội", "bac", ("Hà Nội",), (105.28, 20.56, 106.02, 21.39), 21.028, 105.835, ("VN-PT", "VN-TQ", "VN-TY", "VN-BN", "VN-HY", "VN-NB")),
    ProvinceSpec("VN-HP", "Thành phố Hải Phòng", "bac", ("Hải Phòng", "Hải Dương"), (106.13, 20.62, 107.10, 21.22), 20.845, 106.688, ("VN-QN", "VN-BN", "VN-HY")),
    ProvinceSpec("VN-QN", "Tỉnh Quảng Ninh", "bac", ("Quảng Ninh",), (106.43, 20.72, 108.08, 21.66), 21.006, 107.292, ("VN-LS", "VN-BN", "VN-HP")),
    ProvinceSpec("VN-BN", "Tỉnh Bắc Ninh", "bac", ("Bắc Ninh", "Bắc Giang"), (105.88, 20.98, 107.03, 21.62), 21.273, 106.195, ("VN-LS", "VN-TY", "VN-HN", "VN-HY", "VN-HP", "VN-QN")),
    ProvinceSpec("VN-HY", "Tỉnh Hưng Yên", "bac", ("Hưng Yên", "Thái Bình"), (105.88, 20.28, 106.65, 21.02), 20.646, 106.051, ("VN-HN", "VN-BN", "VN-HP", "VN-NB")),
    ProvinceSpec("VN-NB", "Tỉnh Ninh Bình", "bac", ("Ninh Bình", "Hà Nam", "Nam Định"), (105.54, 19.95, 106.56, 20.68), 20.251, 105.974, ("VN-HN", "VN-HY", "VN-PT", "VN-TH")),
    ProvinceSpec("VN-PT", "Tỉnh Phú Thọ", "bac", ("Phú Thọ", "Vĩnh Phúc", "Hòa Bình"), (104.80, 20.30, 105.85, 21.72), 21.300, 105.400, ("VN-SL", "VN-LC", "VN-TQ", "VN-TY", "VN-HN", "VN-NB", "VN-TH")),
    ProvinceSpec("VN-TY", "Tỉnh Thái Nguyên", "bac", ("Thái Nguyên", "Bắc Kạn"), (105.47, 21.32, 106.24, 22.73), 21.594, 105.848, ("VN-CB", "VN-LS", "VN-BN", "VN-HN", "VN-PT", "VN-TQ")),
    ProvinceSpec("VN-LS", "Tỉnh Lạng Sơn", "bac", ("Lạng Sơn",), (106.10, 21.32, 107.37, 22.46), 21.853, 106.761, ("VN-CB", "VN-TY", "VN-BN", "VN-QN")),
    ProvinceSpec("VN-CB", "Tỉnh Cao Bằng", "bac", ("Cao Bằng",), (105.27, 22.35, 106.84, 23.12), 22.666, 106.258, ("VN-TQ", "VN-TY", "VN-LS")),
    ProvinceSpec("VN-TQ", "Tỉnh Tuyên Quang", "bac", ("Tuyên Quang", "Hà Giang"), (104.33, 21.50, 105.58, 23.39), 22.120, 105.214, ("VN-LC", "VN-PT", "VN-HN", "VN-TY", "VN-CB")),
    ProvinceSpec("VN-LC", "Tỉnh Lào Cai", "bac", ("Lào Cai", "Yên Bái"), (103.52, 21.33, 105.10, 22.84), 22.100, 104.300, ("VN-LA", "VN-SL", "VN-PT", "VN-TQ")),
    ProvinceSpec("VN-LA", "Tỉnh Lai Châu", "bac", ("Lai Châu",), (102.32, 21.68, 103.98, 22.82), 22.386, 103.470, ("VN-DB", "VN-SL", "VN-LC")),
    ProvinceSpec("VN-DB", "Tỉnh Điện Biên", "bac", ("Điện Biên",), (102.14, 20.90, 103.60, 22.55), 21.386, 103.023, ("VN-LA", "VN-SL")),
    ProvinceSpec("VN-SL", "Tỉnh Sơn La", "bac", ("Sơn La",), (103.18, 20.65, 105.03, 22.03), 21.326, 103.919, ("VN-DB", "VN-LA", "VN-LC", "VN-PT", "VN-TH")),

    # === MIỀN TRUNG & TÂY NGUYÊN (11) ===
    ProvinceSpec("VN-TH", "Tỉnh Thanh Hóa", "trung", ("Thanh Hóa",), (104.38, 19.29, 106.09, 20.67), 19.807, 105.776, ("VN-SL", "VN-PT", "VN-NB", "VN-NA")),
    ProvinceSpec("VN-NA", "Tỉnh Nghệ An", "trung", ("Nghệ An",), (103.87, 18.55, 105.81, 19.99), 18.679, 105.681, ("VN-TH", "VN-HT")),
    ProvinceSpec("VN-HT", "Tỉnh Hà Tĩnh", "trung", ("Hà Tĩnh",), (105.12, 17.90, 106.51, 18.76), 18.343, 105.905, ("VN-NA", "VN-QT")),
    ProvinceSpec("VN-QT", "Tỉnh Quảng Trị", "trung", ("Quảng Trị", "Quảng Bình"), (105.61, 16.30, 107.40, 18.09), 17.150, 106.850, ("VN-HT", "VN-HU")),
    ProvinceSpec("VN-HU", "Thành phố Huế", "trung", ("Huế", "Thừa Thiên Huế"), (107.01, 15.99, 108.19, 16.74), 16.463, 107.591, ("VN-QT", "VN-DN")),
    ProvinceSpec("VN-DN", "Thành phố Đà Nẵng", "trung", ("Đà Nẵng", "Quảng Nam"), (107.22, 14.95, 108.74, 16.22), 16.054, 108.202, ("VN-HU", "VN-QG")),
    ProvinceSpec("VN-QG", "Tỉnh Quảng Ngãi", "trung", ("Quảng Ngãi", "Kon Tum"), (107.33, 13.92, 109.15, 15.42), 14.850, 108.400, ("VN-DN", "VN-GL")),
    ProvinceSpec("VN-GL", "Tỉnh Gia Lai", "trung", ("Gia Lai", "Bình Định"), (107.34, 13.02, 109.45, 14.70), 13.983, 108.300, ("VN-QG", "VN-DL")),
    ProvinceSpec("VN-DL", "Tỉnh Đắk Lắk", "trung", ("Đắk Lắk", "Phú Yên"), (107.48, 12.16, 109.46, 13.70), 12.850, 108.450, ("VN-GL", "VN-KH", "VN-LD")),
    ProvinceSpec("VN-KH", "Tỉnh Khánh Hòa", "trung", ("Khánh Hòa", "Ninh Thuận"), (108.67, 11.30, 109.47, 12.87), 12.238, 109.196, ("VN-DL", "VN-LD")),
    ProvinceSpec("VN-LD", "Tỉnh Lâm Đồng", "trung", ("Lâm Đồng", "Đắk Nông", "Bình Thuận"), (107.21, 10.56, 108.95, 12.78), 11.550, 108.100, ("VN-DL", "VN-KH", "VN-DO", "VN-SG")),

    # === MIỀN NAM (8) ===
    ProvinceSpec("VN-DO", "Tỉnh Đồng Nai", "nam", ("Đồng Nai", "Bình Phước"), (106.45, 10.58, 107.58, 12.30), 11.300, 107.000, ("VN-LD", "VN-TN", "VN-SG")),
    ProvinceSpec("VN-SG", "Thành phố Hồ Chí Minh", "nam", ("TP. Hồ Chí Minh", "Bình Dương", "Bà Rịa - Vũng Tàu"), (106.35, 10.32, 107.58, 11.52), 10.776, 106.701, ("VN-TN", "VN-DO", "VN-LD", "VN-DT")),
    ProvinceSpec("VN-TN", "Tỉnh Tây Ninh", "nam", ("Tây Ninh", "Long An"), (105.51, 10.38, 106.76, 11.78), 11.000, 106.150, ("VN-DO", "VN-SG", "VN-DT")),
    ProvinceSpec("VN-DT", "Tỉnh Đồng Tháp", "nam", ("Đồng Tháp", "Tiền Giang"), (105.19, 10.18, 106.79, 10.97), 10.493, 105.950, ("VN-TN", "VN-SG", "VN-VL", "VN-CT", "VN-AG")),
    ProvinceSpec("VN-VL", "Tỉnh Vĩnh Long", "nam", ("Vĩnh Long", "Bến Tre", "Trà Vinh"), (105.68, 9.53, 106.80, 10.33), 10.100, 106.250, ("VN-DT", "VN-CT")),
    ProvinceSpec("VN-CT", "Thành phố Cần Thơ", "nam", ("Cần Thơ", "Sóc Trăng", "Hậu Giang"), (105.22, 9.24, 106.29, 10.32), 10.045, 105.747, ("VN-AG", "VN-DT", "VN-VL", "VN-CM")),
    ProvinceSpec("VN-AG", "Tỉnh An Giang", "nam", ("An Giang", "Kiên Giang"), (103.50, 9.38, 105.57, 10.96), 10.380, 105.120, ("VN-DT", "VN-CT", "VN-CM")),
    ProvinceSpec("VN-CM", "Tỉnh Cà Mau", "nam", ("Cà Mau", "Bạc Liêu"), (104.70, 8.56, 105.87, 9.65), 9.177, 105.152, ("VN-AG", "VN-CT")),
)

ARCHIPELAGOS_VN: tuple[ProvinceSpec, ...] = (
    ProvinceSpec("VN-HS", "Quần đảo Hoàng Sa (Đà Nẵng)", "trung", ("Hoàng Sa",), (111.18, 15.75, 112.74, 17.15), 16.500, 112.000, (), "archipelago"),
    ProvinceSpec("VN-TS", "Quần đảo Trường Sa (Khánh Hòa)", "trung", ("Trường Sa",), (111.50, 7.50, 115.90, 11.50), 9.500, 113.500, (), "archipelago"),
)


def assign_color_slots(provinces: tuple[ProvinceSpec, ...] = PROVINCES_2025, num_slots: int = MAX_COLOR_SLOTS) -> dict[str, int]:
    """Assign color_slot in [0, num_slots-1] using DSATUR greedy graph coloring.

    Guarantees 0 adjacent province pairs share the same color_slot and balances slot usage.
    """
    adj: dict[str, set[str]] = {p.code: set(p.neighbors) for p in provinces}
    for code, nbrs in list(adj.items()):
        for nb in nbrs:
            if nb in adj:
                adj[nb].add(code)

    colors: dict[str, int] = {}
    slot_usage = [0] * num_slots
    uncolored = set(adj.keys())

    while uncolored:
        # Pick node with highest saturation degree, break ties by degree then code
        def priority(node: str) -> tuple[int, int, str]:
            sat = len({colors[nb] for nb in adj[node] if nb in colors})
            return (sat, len(adj[node]), node)

        chosen = max(uncolored, key=priority)
        used = {colors[nb] for nb in adj[chosen] if nb in colors}
        available = [s for s in range(num_slots) if s not in used]
        if not available:
            raise ValueError(f"Graph not {num_slots}-colorable at province {chosen}")
        # Prefer least-used slot for visually balanced map palette
        best_slot = min(available, key=lambda s: (slot_usage[s], s))
        colors[chosen] = best_slot
        slot_usage[best_slot] += 1
        uncolored.remove(chosen)

    return colors


def _bbox_to_simplified_polygon(bbox: tuple[float, float, float, float]) -> list[list[list[float]]]:
    """Create a compact chamfered octagon polygon from province bbox for lightweight offline rendering."""
    min_lon, min_lat, max_lon, max_lat = bbox
    dx = (max_lon - min_lon) * 0.12
    dy = (max_lat - min_lat) * 0.12
    ring = [
        [round(min_lon + dx, 4), round(min_lat, 4)],
        [round(max_lon - dx, 4), round(min_lat, 4)],
        [round(max_lon, 4), round(min_lat + dy, 4)],
        [round(max_lon, 4), round(max_lat - dy, 4)],
        [round(max_lon - dx, 4), round(max_lat, 4)],
        [round(min_lon + dx, 4), round(max_lat, 4)],
        [round(min_lon, 4), round(max_lat - dy, 4)],
        [round(min_lon, 4), round(min_lat + dy, 4)],
        [round(min_lon + dx, 4), round(min_lat, 4)],
    ]
    return [ring]


def build_provinces_geojson() -> dict[str, Any]:
    """Build the complete GeoJSON FeatureCollection for 34 provinces + Hoang Sa & Truong Sa."""
    color_map = assign_color_slots(PROVINCES_2025, MAX_COLOR_SLOTS)
    features: list[dict[str, Any]] = []

    for idx, p in enumerate(PROVINCES_2025 + ARCHIPELAGOS_VN):
        color_slot = color_map.get(p.code, idx % MAX_COLOR_SLOTS)
        features.append(
            {
                "type": "Feature",
                "id": p.code,
                "properties": {
                    "province_code": p.code,
                    "name": p.name,
                    "name_ascii": strip_diacritics(p.name),
                    "region": p.region,
                    "feature_type": p.feature_type,
                    "merged_from": list(p.merged_from),
                    "bbox": [round(v, 4) for v in p.bbox],
                    "center_lat": round(p.center_lat, 4),
                    "center_lon": round(p.center_lon, 4),
                    "color_slot": color_slot,
                    "neighbors": list(p.neighbors),
                },
                "geometry": {
                    "type": "Polygon",
                    "coordinates": _bbox_to_simplified_polygon(p.bbox),
                },
            }
        )

    return {
        "type": "FeatureCollection",
        "metadata": {
            "effective_date": "2025-07-01",
            "province_count": len(PROVINCES_2025),
            "archipelago_count": len(ARCHIPELAGOS_VN),
            "color_slots": MAX_COLOR_SLOTS,
        },
        "features": features,
    }


def generate_provinces_geojson(output_path: Path = DEFAULT_GEOJSON_PATH) -> Path:
    """Write vietnam_provinces_2025.geojson compactly to disk."""
    output_path.parent.mkdir(parents=True, exist_ok=True)
    data = build_provinces_geojson()
    output_path.write_text(
        json.dumps(data, ensure_ascii=False, separators=(",", ":")),
        encoding="utf-8",
    )
    return output_path


def build_legacy_lookup() -> dict[str, ProvinceSpec]:
    """Map normalized legacy province names and aliases to their 2025 ProvinceSpec."""
    lookup: dict[str, ProvinceSpec] = {}
    for p in PROVINCES_2025:
        lookup[strip_diacritics(p.code)] = p
        lookup[strip_diacritics(p.name)] = p
        for prefix in ("tinh ", "thanh pho ", "tp. ", "tp "):
            norm = strip_diacritics(p.name)
            if norm.startswith(prefix):
                lookup[norm[len(prefix) :]] = p
        for old_name in p.merged_from:
            lookup[strip_diacritics(old_name)] = p

    if ADMIN_ALIASES_PATH.exists():
        aliases_data = json.loads(ADMIN_ALIASES_PATH.read_text(encoding="utf-8"))
        for grp in aliases_data.get("groups", []):
            canonical_norm = strip_diacritics(grp["canonical"])
            target = lookup.get(canonical_norm)
            if target is not None:
                for alias in grp.get("aliases", []):
                    lookup[strip_diacritics(alias)] = target
    return lookup


def resolve_legacy_province(query: str) -> ProvinceSpec | None:
    """Resolve a legacy or 2025 province name/code to its canonical 2025 ProvinceSpec."""
    norm = strip_diacritics(query)
    if not norm:
        return None
    return build_legacy_lookup().get(norm)


def buffer_bbox(bbox: tuple[float, float, float, float], buffer_km: float = 4.0) -> tuple[float, float, float, float]:
    """Expand a WGS84 bounding box by `buffer_km` in all 4 directions to prevent border routing cuts."""
    min_lon, min_lat, max_lon, max_lat = bbox
    mid_lat = (min_lat + max_lat) / 2.0
    lat_delta = buffer_km / 111.32
    lon_delta = buffer_km / max(111.32 * math.cos(math.radians(mid_lat)), 1e-6)
    return (
        round(min_lon - lon_delta, 5),
        round(min_lat - lat_delta, 5),
        round(max_lon + lon_delta, 5),
        round(max_lat + lat_delta, 5),
    )


if __name__ == "__main__":
    out = generate_provinces_geojson()
    print(f"Generated {out} ({out.stat().st_size} bytes)")
