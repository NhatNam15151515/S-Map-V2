# S-Map V2 — Offline-First Vietnam Navigation

Monorepo thế hệ mới của **S-Map**, tái kiến trúc từ bản Flutter gốc (`S-Map`) sang:
- **Frontend Mobile (`android/`):** Android Native **Kotlin + Jetpack Compose** với phong cách **Liquid Glass UI**, MapLibre Native, GraphHopper JVM, SQLite FTS5 + R\*Tree, CameraX + ONNX Runtime NNAPI.
- **Backend Nghiệp vụ (`backend/`):** **Go** (`chi` + `pgx/v5` + `sqlc`) + **PostgreSQL/PostGIS** + **Cloudflare R2** (phân phối gói bản đồ theo **34 tỉnh/thành mới 2025** & gói bổ sung siêu nhẹ `community_overlay.db`).
- **Data & AI Pipeline (`data-pipeline/`):** **Python** xử lý OSM PBF, Overture, Mapillary, trích xuất camera/đường sắt, và train/export model ONNX biển báo Việt Nam (VNTS).

## Cấu trúc Monorepo
```text
S-Map-V2/
├── .agents/                 # AI Rules (AGENTS.md) & 4 Skills chuyên sâu
├── android/                 # Android Native (Kotlin + Jetpack Compose + Liquid Glass)
├── backend/                 # Go Backend (chi + PostGIS + sqlc + Cloudflare R2)
├── data-pipeline/           # Python Offline Map & AI Data Pipeline
├── docs/                    # Master Migration Plan, Architecture & Zero-Hardcode Spec
└── scripts/                 # Automation scripts
```

## Nguyên tắc cốt lõi
1. **Foundation-First + Vertical Slice:** Dựng trọn lớp nền (Design System Liquid Glass, Tokens, Strings i18n, Linters, Core Domain) trước khi chuyển đổi từng lát cắt tính năng độc lập.
2. **Zero-Hardcode tuyệt đối:** 0 hardcoded UI strings, 0 inline hex colors, 0 magic dp/sp, 0 hardcoded URLs/secrets/SQL — bắt buộc kiểm tra tự động bằng `ktlint`, `detekt`, Android Lint (`HardcodedText=ERROR`) và `golangci-lint`.
3. **Offline-First & Privacy-First:** Toàn bộ tìm kiếm, chỉ đường, cảnh báo tốc độ, thêm/sửa địa điểm, và AI nhận diện biển báo chạy 100% offline trên máy; tuyệt đối không upload ảnh/video lên cloud.

## Tài liệu tham khảo
- [Kế hoạch chuyển đổi tổng thể (Migration Plan)](docs/MIGRATION_PLAN.md)
- [Phân công Multi-Agent & Ranh giới Kỹ thuật](docs/AGENT_WORK_SPLIT.md)
- [Đặc tả kiến trúc hệ thống](docs/ARCHITECTURE.md)
- [Quy chuẩn Zero-Hardcode](docs/ZERO_HARDCODE_SPEC.md)
- [Bộ quy tắc phát triển & AI Skills](.agents/AGENTS.md)
