# S-Map V2 — Kiến Trúc Hệ Thống Tổng Thể

```mermaid
flowchart LR
    subgraph Mobile["Android Native (Kotlin + Jetpack Compose + Liquid Glass)"]
        UI["Liquid Glass UI (Compose + Haze)"]
        VM["ViewModels (MVI StateFlow)"]
        DOM["core:domain (Pure Kotlin Engines)"]
        MAP["MapLibre Native 60fps"]
        GH["GraphHopper JVM Routing"]
        AI["CameraX + ONNX NNAPI (Fallback)"]
        DB["Room + SQLite FTS5/R*Tree (Base + Overlay)"]
        WM["WorkManager Sync"]

        UI --> VM --> DOM
        VM --> MAP
        VM --> GH
        VM --> AI
        DOM --> DB
        WM --> DB
    end

    subgraph Backend["Go Backend (chi + pgx/v5 + sqlc)"]
        API["HTTP API Server"]
        JOB["PostGIS Consensus Job"]
        PG["PostgreSQL 16 + PostGIS (GIST)"]
        R2["Cloudflare R2 (Base 964MB + Overlay 2-5MB)"]

        API --> PG
        JOB --> PG
        JOB --> R2
        API --> R2
    end

    subgraph Pipeline["Python Data & AI Pipeline"]
        PY["OSM / Overture / Mapillary / VNTS ONNX"]
        PY --> PG
        PY --> R2
    end

    WM <-->|"Batch Metadata JSON (Zero Media)"| API
    Mobile -->|"Delta Download (SHA-256 + Resume)"| R2
```

## Kiến trúc Dữ liệu Bản đồ 2 Tầng
1. **Base Pack (`vietnam.zip`, ~964 MB):** `vietnam.pmtiles` + `vietnam.ghz` + `vietnam_poi.db` — ít thay đổi (6–12 tháng cập nhật 1 lần).
2. **Community & Safety Overlay (`community_overlay.db`, ~2–5 MB):** `traffic_hazards` (camera/đường sắt) + `speed_limit_signs` (Mapillary + đồng thuận) + `overlay_pois` (POI cộng đồng) — tự động build từ PostGIS Consensus Job và cập nhật nhẹ qua Cloudflare R2.
3. **Thứ tự ưu tiên dữ liệu tại thiết bị:** `User Local (Room)` > `Overlay DB (community_overlay.db)` > `Base DB (vietnam_poi.db / OSM)` > `AI Offline (CameraX + ONNX)`.
