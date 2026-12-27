# -*- coding: utf-8 -*-
"""
S-Map Data Pipeline: Configuration & Region Definitions.
Chứa thông tin cấu hình và ranh giới địa lý dùng chung cho toàn bộ các script pipeline.
"""

from pathlib import Path

DATA_DIR = Path("data-pipeline/data")
RAW_PBF = DATA_DIR / "raw" / "vietnam-latest.osm.pbf"

PMTILES_DIR = DATA_DIR / "output_pmtiles"
GHZ_DIR = DATA_DIR / "output_ghz"
POI_DB_DIR = DATA_DIR / "output_poi_db"
PACKAGES_DIR = DATA_DIR / "output_packages"

# Overture Places is downloaded once for the country and filtered per region
# while building each regional database.  GeoJSONSeq keeps the national cache
# streamable instead of requiring the whole FeatureCollection in memory.
OVERTURE_DIR = DATA_DIR / "overture"
OVERTURE_GEOJSON = OVERTURE_DIR / "vietnam_places.geojson"
OVERTURE_GEOJSONSEQ = OVERTURE_DIR / "vietnam_places.geojsonseq"
OVERTURE_METADATA = OVERTURE_DIR / "vietnam_places.metadata.json"
OVERTURE_RELEASE = "2026-12-16.0"

# Configurable Overture Places quality & freshness thresholds (v1.2.2+, tuned on 2026-12-16.0 histogram)
OVERTURE_QUALITY_CONFIG = {
    "allowed_operating_statuses": ("open", ""),
    "min_confidence": 0.65,
    "min_confidence_with_contact": 0.50,
    # 99.98% of VN Overture records have null operating_status; only reject explicit closed statuses.
    "blank_status_confidence_penalty": 0.0,
    # Strong contact = phone OR non-social website (Meta auto-attaches Facebook URLs in `socials`).
    "social_website_domains": ("facebook.com", "fb.com", "instagram.com", "tiktok.com"),
    # Tier-2 relaxation for small VN shops tightly aligned to their claimed street (e.g. Quán Hến 168).
    "tight_street_min_confidence": 0.35,
    "tight_street_max_distance_m": 45.0,
    "tight_street_prominence_penalty": 6,
    # Defensive freshness guard for non-Meta sources (Meta dumps currently stamp the release date).
    "max_stale_years": 4,
    "stale_drop_confidence": 0.70,
    "stale_demote_confidence": 0.80,
    "stale_prominence_penalty": 15,
    "max_street_distance_m": 120.0,
    "max_street_distance_alley_m": 250.0,
    "max_street_distance_campus_m": 250.0,
    "warn_street_distance_max_m": 300.0,
    "warn_zone_min_confidence": 0.75,
    "warn_zone_prominence_penalty": 15,
    "anchor_max_street_distance_m": 45.0,
    "campus_categories": (
        "hospital",
        "school",
        "university",
        "mall",
        "industrial",
        "park",
        "apartment",
    ),
}

MAPILLARY_DIR = DATA_DIR / "mapillary"
MAPILLARY_SPEED_SIGNS_GEOJSON = MAPILLARY_DIR / "vietnam_speed_signs.geojson"

REGIONS = {
    "vietnam": {
        "name": "Toàn quốc Việt Nam",
        "bbox": "102.1,8.5,109.5,23.4",
        "bbox_tuple": (102.1, 8.5, 109.5, 23.4),
        "boundary": None,
    },
    "metro_hcm": {
        "name": "Vùng TP.HCM (HCM, Bình Dương, Đồng Nai, Long An)",
        "bbox": "106.10,10.35,107.25,11.35",
        "bbox_tuple": (106.10, 10.35, 107.25, 11.35),
        "boundary": "data-pipeline/boundaries/metro_hcm.geojson",
    },
    "metro_hn": {
        "name": "Vùng Hà Nội (Hà Nội, Bắc Ninh, Hưng Yên, Vĩnh Phúc)",
        "bbox": "105.30,20.60,106.30,21.40",
        "bbox_tuple": (105.30, 20.60, 106.30, 21.40),
        "boundary": "data-pipeline/boundaries/metro_hn.geojson",
    },
    "mien_nam": {
        "name": "Miền Nam (Đông Nam Bộ + Tây Nam Bộ)",
        "bbox": "104.40,8.50,107.80,12.00",
        "bbox_tuple": (104.40, 8.50, 107.80, 12.00),
        "boundary": "data-pipeline/boundaries/mien_nam.geojson",
    },
    "mien_trung": {
        "name": "Miền Trung (Bắc Trung Bộ + Nam Trung Bộ + Tây Nguyên)",
        "bbox": "105.00,11.50,109.50,19.50",
        "bbox_tuple": (105.00, 11.50, 109.50, 19.50),
        "boundary": "data-pipeline/boundaries/mien_trung.geojson",
    },
    "mien_bac": {
        "name": "Miền Bắc (Đông Bắc + Tây Bắc + Đồng bằng Sông Hồng)",
        "bbox": "102.10,19.50,108.00,23.40",
        "bbox_tuple": (102.10, 19.50, 108.00, 23.40),
        "boundary": "data-pipeline/boundaries/mien_bac.geojson",
    },
}
