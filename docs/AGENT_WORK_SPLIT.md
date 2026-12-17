# S-Map V2 — Phân Công Multi-Agent & Ranh Giới Kỹ Thuật

Tài liệu này là **source of truth** phân chia công việc giữa 2 Agent song song trên monorepo `S-Map-V2`, nhằm:
1. Tập trung toàn bộ phần **thuật toán nặng, native engine, database, networking và backend** vào **Agent 1 (Core & Backend)**.
2. Tập trung toàn bộ phần **UI Jetpack Compose Liquid Glass, điều hướng màn hình và tương tác nhẹ** vào **Agent 2 (Android UI)**.
3. Đảm bảo **0 xung đột merge** nhờ ranh giới thư mục tuyệt đối và mô hình **Contract-First (Interface trước, UI nối sau)**.

---

## 1. Ranh giới Thư mục Tuyệt đối

| Agent | Thư mục sở hữu độc quyền | File dùng chung (chỉ append tối thiểu) |
| :--- | :--- | :--- |
| **Agent 1 — Backend, Pipeline & Android Core Engines** | `backend/`<br>`data-pipeline/`<br>`android/core/domain/`<br>`android/core/database/`<br>`android/core/data/`<br>`android/core/routing/`<br>`android/core/navigation/`<br>`android/core/location/`<br>`android/core/ai/`<br>`android/core/sync/` | `android/settings.gradle.kts`<br>`android/gradle/libs.versions.toml` |
| **Agent 2 — Android UI (Jetpack Compose Liquid Glass)** | `android/app/`<br>`android/core/designsystem/`<br>`android/feature/*` | `android/settings.gradle.kts`<br>`android/gradle/libs.versions.toml` |

> **Quy tắc bắt buộc với file dùng chung:** Luôn chạy `git pull origin main` trước khi tạo nhánh mới; chỉ thêm đúng dòng `include(...)` hoặc dependency cho module của mình, tuyệt đối không format lại toàn file.

---

## 2. Danh sách Issue của Agent 1 (Backend + Data Pipeline + Android Core Engines)

### A. Backend Go (`backend/`) & Data Pipeline (`data-pipeline/`)
- **Đã hoàn thành & merge `main`:** `#1 [F1]` (CI Go/Python), `#23 [B1]` → `#32 [B10]`.
- **Còn lại (làm trước để chốt API & GeoJSON 2025):**

| Thứ tự | Issue | Nội dung | Thư mục |
| :---: | :--- | :--- | :--- |
| 1 | **`#34 [B11]`** | Backend Go: API Manifest & phân phối gói bản đồ **34 tỉnh/thành mới 2025** (`GET /v1/maps/provinces`, `GET /v1/maps/provinces/{code}`) trên Cloudflare R2 | `backend/` |
| 2 | **`#33 [P1]`** | Data Pipeline: Bộ ranh giới 34 tỉnh/thành mới 2025 + Hoàng Sa/Trường Sa (`vietnam_provinces_2025.geojson`, graph coloring `color_slot` 0..5) + `build_province_packs.py` | `data-pipeline/` |

### B. Android Core Engines (`android/core/*`)
*(Thuần Kotlin / Native SDK / Room / SQLite / WorkManager / ONNX — expose Interface & `StateFlow` sạch sẽ cho UI)*

| Thứ tự | Issue | Nội dung kỹ thuật nặng | Module |
| :---: | :--- | :--- | :--- |
| 3 | **`#4 [F4]`** | `core:domain` thuần Kotlin: `MapGeometryUtils`, `SpeedLimitAlertEvaluator`, `TrafficHazardMatcher`, `PoiOverlayHelper`, `StabilityFilter`, `IncrementalReroute` | `:core:domain` |
| 4 | **`#6 [A2]`** | Room Database (Trips, Favorites, Recent, Routes, SpeedLimits, PoiEdits) & Jetpack DataStore | `:core:database` |
| 5 | **`#7 [A3]`** | Offline SQLite Engine: `PoiDatabase` (FTS5 có dấu/không dấu + R\*Tree) & `OverlayDatabase` (`community_overlay.db`) | `:core:database` |
| 6 | **`#8 [A4]`** | Offline Map Download Engine (HTTP Range Resume + SHA-256 verify + Map-ready Gate) | `:core:data` |
| 7 | **`#36 [A20]`** | Multi-Province Data Manager (quản lý đa gói SQLite, PMTiles, GraphHopper & Overlay theo 34 tỉnh/thành) | `:core:data` |
| 8 | **`#13 [A9]`** *(Engine)* | Di trú GraphHopper Kotlin Routing Engine (tính tuyến, tuyến thay thế, đọc `.ghz` offline) | `:core:routing` |
| 9 | **`#15 [A11]`** | Navigation State Machine (`TurnByTurnEngine`, `OffRouteDetector`, Unified Incremental Rerouting, `TripMetrics`) | `:core:navigation` |
| 10 | **`#16 [A12]`** *(Engine)* | Android Fused 1Hz `LocationService`, `ForegroundService`, WakeLock & `DevGpsSimulatorController` | `:core:location` |
| 11 | **`#19 [A15]`** | Offline AI Speed-Sign Fallback: CameraX Zero-Copy + ONNX Runtime NNAPI (2–3 FPS) | `:core:ai` |
| 12 | **`#22 [A18]`** | Background Sync Engine bằng `WorkManager` (Exponential Backoff đồng bộ Trips, Favorites, Routes, SpeedLimits, POIs với Go BE) | `:core:sync` |

---

## 3. Danh sách Issue của Agent 2 (Android UI / Jetpack Compose Liquid Glass)

- **Đã hoàn thành & merge `main`:** `#1 [F1]` (Android CI/Linters), `#2 [F2]` (Assets & i18n Strings), `#3 [F3]` (`:core:designsystem` Liquid Glass).
- **Còn lại (theo thứ tự khuyến nghị):**

| Thứ tự | Issue | Nội dung UI | Tích hợp với Core Engine |
| :---: | :--- | :--- | :--- |
| 1 | **`#5 [A1]`** | Multi-Module Gradle wiring, Build Flavors (`dev`/`sta`/`pro`), Hilt DI & Env Config | Làm đầu tiên để chốt bộ khung Gradle/Hilt |
| 2 | **`#9 [A5]`** | MapLibre Native Canvas, 3D Camera Controller, La bàn, Cử chỉ mượt & Auto-Recenter 8s | Độc lập, có thể làm ngay sau `#5` |
| 3 | **`#10 [A6]`** *(UI)* | Liquid Glass Search UI (Search bar, gợi ý, danh sách kết quả) | Dùng interface `PoiSearchRepository` từ `#7` |
| 4 | **`#11 [A7]`** | Voice Search (`SpeechRecognizer`), Category Chips & Viewport Search UI | Thuần UI + Android Speech API |
| 5 | **`#12 [A8]`** | Liquid Glass POI Quick Card, Favorites & Form Thêm/Chỉnh sửa địa điểm | Gọi `UserDataRepository` từ `#6` |
| 6 | **`#14 [A10]`** | Custom Route Drawing UI (chạm điểm mốc trên map, danh sách lộ trình đã lưu) | Gọi `RoutingEngine` (`#13`) + `RouteRepository` (`#6`) |
| 7 | **`#17 [A13]`** | Navigation HUD (Liquid Glass Turn Banner, ETA Pill, 3D Heading-Up 60fps) | Render `StateFlow<NavState>` từ `#15` |
| 8 | **`#18 [A14]`** | Speedometer HUD, nút `+` đặt tốc độ 1 chạm (30..80), Cảnh báo biển báo & TTS tiếng Việt | Render state từ `#4` + `#15` |
| 9 | **`#20 [A16]`** | Màn hình Hoạt động & Thống kê chuyến đi (Lịch sử, Biểu đồ, Chi tiết từng chặng) | Đọc từ `TripRepository` (`#6`) |
| 10 | **`#21 [A17]`** | Màn hình Tài khoản (Guest-first + Google Sign-In UI) & Liquid Glass Settings | Gọi `AuthRepository` / `SettingsStore` (`#6`) |
| 11 | **`#35 [A19]`** | Bản đồ Việt Nam tương tác chọn tải **34 tỉnh/thành mới 2025** (vùng màu nhạt + viền đậm, Liquid Glass) | Đọc GeoJSON `#33` + API `#34` + Manager `#36` |

---

## 4. Quy tắc Contract-First khi làm song song
1. **Không viết lại thuật toán lõi ở tầng UI:** Agent 2 tuyệt đối không tự code lại Haversine, Off-Route, Reroute, SQLite FTS5, GraphHopper hay ONNX trong `feature/*`.
2. **Dùng Interface + Preview Fake khi Core chưa merge:** Nếu Agent 2 làm UI của một màn hình trước khi module `:core:*` tương ứng merge vào `main`, chỉ cần định nghĩa `UiState` + `@Preview` fake data để hoàn thiện UI chuẩn Liquid Glass & Zero-Hardcode; sau khi `:core:*` merge sẽ bind qua Hilt.
3. **Kiến trúc triển khai thực tế:** App Android (`android/`) chạy **100% offline trên điện thoại**; Go Backend (`backend/`) chạy trên **server riêng** (VPS/Docker/PC) chỉ phục vụ tải gói bản đồ 34 tỉnh, đồng bộ tài khoản và chạy PostGIS Consensus.
