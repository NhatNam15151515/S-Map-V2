# Vietnam province picker boundaries

This dataset covers 34 provincial units following the 2025 reorganization. The two archipelago
geometries are included for display and excluded from province downloads.

- Source: General Statistics Office of Vietnam, published by OCHA ROAP and
  [Humanitarian Data Exchange (HDX)](https://data.humdata.org/dataset/cod-ab-vnm).
- License: [Creative Commons Attribution 3.0 IGO](https://creativecommons.org/licenses/by/3.0/igo/).
- Changes: simplified shared boundaries for small screens, matched S-Map province codes, and derived
  bounding boxes and representative points. The source does not endorse S-Map.

The input is [vnm_admin_boundaries.geojson.zip](https://data.humdata.org/dataset/3cb544a9-9d04-4f54-94e2-93230efd8ceb/resource/52e5c458-419a-4955-9c5e-5dbd8812d8b3/download/vnm_admin_boundaries.geojson.zip).
SHA-256: c89c3c9b41bb5718646f029849d987807cde984f45d4fa0bcc599e86b5e8c40b.

Regenerate from the repository root with Shapely 2.1.2:

    python android/feature/settings/tools/import_province_boundaries.py vnm_admin_boundaries.geojson.zip data-pipeline/boundaries/vietnam_provinces_2025.geojson android/feature/settings/src/main/assets/boundaries/vietnam_provinces_2025_hdx.geojson

This GeoJSON is bundled with the picker for offline display. Installable ZIP packages
are listed separately by the backend at GET /v1/maps/provinces.
