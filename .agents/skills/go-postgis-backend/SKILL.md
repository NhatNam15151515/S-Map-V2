---
name: go-postgis-backend
description: Kiến trúc và quy chuẩn lập trình Backend nghiệp vụ bằng Go (chi, pgx/v5, sqlc, goose, PostgreSQL/PostGIS, Cloudflare R2) cho S-Map V2, đảm bảo Zero-Hardcode và bảo mật chặt.
---

# Go + PostGIS Backend Skill (S-Map V2)

## 1. Cấu trúc Thư mục Chuẩn (`backend/`)
```text
backend/
├── cmd/
│   ├── api/main.go              # HTTP API Server (chi + slog + graceful shutdown)
│   └── consensus/main.go        # Cron/CLI Job chạy PostGIS consensus -> xuất community_overlay.db -> upload R2
├── internal/
│   ├── config/config.go         # Load 100% từ env (caarlos0/env) + Validate fail-fast
│   ├── apierr/errors.go         # Chuẩn hóa error_code enum (KHÔNG hardcode câu chữ ngôn ngữ)
│   ├── domain/                  # Pure Go structs & validation rules
│   ├── middleware/              # Auth JWT, RequestID, Structured Slog, RateLimit, Recovery
│   ├── handler/                 # HTTP Handlers (parse JSON, gọi service, ghi response - CẤM SQL)
│   ├── service/                 # Business Logic (Auth, SyncTrips, SyncSpeedLimits, SyncPois, Manifest)
│   ├── repo/                    # Code sinh tự động từ sqlc (KHÔNG sửa tay)
│   ├── overlay/                 # Builder xuất community_overlay.db (SQLite + R*Tree) từ PostGIS consensus
│   └── storage/                 # Cloudflare R2 client (AWS SDK v2 S3-compatible)
├── sql/
│   ├── migrations/              # Goose SQL migrations (001_init_postgis.sql, ...)
│   └── queries/                 # SQL PostGIS queries cho sqlc (*.sql)
├── sqlc.yaml
├── .golangci.yml
├── docker-compose.yml           # PostgreSQL 16 + PostGIS 3.4 local dev
└── .env.example
```

## 2. Quy chuẩn Kỹ thuật Bắt buộc
1. **Zero-Hardcode Config:**
   - Mọi port, DSN, JWT secret, Google OAuth Client ID, R2 endpoint/bucket/keys, ngưỡng consensus (`CLUSTER_RADIUS_SPEED_M`, `CLUSTER_RADIUS_POI_M`, `MIN_UNIQUE_USERS`, `MIN_CONSENSUS_RATIO`) đều nằm trong `internal/config/config.go`.
   - Khởi động **fail-fast** nếu thiếu biến môi trường bắt buộc.
2. **100% `sqlc` + `pgx/v5` (CẤM viết SQL rải rác trong Go):**
   - Dùng `GEOGRAPHY(Point, 4326)` + `CREATE INDEX ... USING GIST (geom)` cho mọi bảng có tọa độ (`community_speed_limits`, `community_pois`).
   - Gom cụm không gian bằng `ST_DWithin(a.geom, b.geom, $radius_m)` và kiểm tra góc hướng `±45°`.
3. **API Error Contract (Zero Hardcoded UI Messages):**
   - Response lỗi luôn có dạng:
     ```json
     { "code": "ERR_INVALID_COORDINATES", "field": "lat" }
     ```
   - App Android map `code` sang `R.string.err_invalid_coordinates` theo ngôn ngữ người dùng.
4. **Privacy & Bandwidth First:**
   - Endpoint `/v1/sync/speed-limits` và `/v1/sync/pois` dùng `DisallowUnknownFields()` khi decode JSON và giới hạn body size (`http.MaxBytesReader`) để chặn cứng mọi payload chứa ảnh/video/base64.
5. **Idempotency tuyệt đối:**
   - Mọi batch sync (`trips`, `daily_stats`, `speed_limits`, `pois`, `saved_places`, `custom_routes`) đều dùng `INSERT ... ON CONFLICT (...) DO UPDATE` trong transaction để client retry nhiều lần không bao giờ bị trùng dữ liệu.

## 3. Verification Commands (BẮT BUỘC trước mỗi PR)
```powershell
Set-Location "c:\Nhat Nam\s-map\S-Map-V2\backend"
sqlc generate
golangci-lint run
go test -race ./...
```
Mọi PR chỉ được merge khi **0 `golangci-lint` issues và 100% `go test -race` pass**.
