# S-Map V2 — Kế Hoạch Chuyển Đổi Tổng Thể (Master Migration Plan)

## 1. Chiến lược chuyển đổi: Foundation-First + Vertical Slice
- **KHÔNG dịch 1-1 theo file/thư mục** từ repo Flutter cũ (`c:\Nhat Nam\s-map\S-Map`).
- **Phase 0 (Foundation-First — F1 → F4):** Hoàn thiện 100% lớp nền (CI Linters chặn hardcode, Assets, i18n Strings `vi`/`en`, Liquid Glass Design System, Pure Kotlin Domain Engines) trước khi code màn hình.
- **Phase 1+ (Song song Android A1 → A18 & Go Backend B1 → B10):** Chuyển đổi theo từng lát cắt tính năng độc lập (Vertical Slice). Mỗi issue hoàn tất đều build được, test được và đối chiếu parity 100% với bản V1.

---

## 2. Bản đồ Ánh xạ V1 (Flutter) → V2 (Android Native + Go PostGIS)

| Thành phần | S-Map V1 (Flutter + Firebase) | S-Map V2 (Native Android + Go PostGIS) |
| :--- | :--- | :--- |
| UI Framework | Flutter Material 3 | **Jetpack Compose + Liquid Glass Design System** |
| State Management | `flutter_bloc` (Cubit / Bloc) | **MVI `ViewModel` + `StateFlow` / `SharedFlow`** |
| Local User Storage | Hive + SharedPreferences | **Room Database + Jetpack DataStore** |
| Offline POI / Hazards | `sqflite_common_ffi` (`vietnam_poi.db` + `community_overlay.db`) | **Bundled SQLite FTS5/R\*Tree (`sqlite-android`)** |
| Map Rendering | `maplibre_gl` (PlatformView) | **MapLibre Native Android SDK (60fps trực tiếp)** |
| Offline Routing | GraphHopper Kotlin qua MethodChannel | **GraphHopper JVM trực tiếp trong Android module** |
| AI Vision Fallback | MethodChannel + EventChannel | **CameraX `ImageAnalysis` zero-copy → ONNX Runtime NNAPI** |
| Background Sync | `SyncBloc` in-memory retry | **Android `WorkManager` + Exponential Backoff** |
| Backend Nghiệp vụ | Firebase Firestore (không có spatial index chuẩn) | **Go (`chi` + `pgx/v5` + `sqlc`) + PostgreSQL/PostGIS** |
| Map Distribution | GitHub Releases (thủ công) | **Cloudflare R2 (egress \$0) + `/v1/maps/manifest`** |

---

## 3. Lộ trình 36 Micro-Issues

> Xem bảng phân công chi tiết giữa **Agent 1 (Backend + Data Pipeline + Android Core Engines)** và **Agent 2 (Android UI Liquid Glass)** tại [AGENT_WORK_SPLIT.md](AGENT_WORK_SPLIT.md).

### Track 0 — Foundation & Tooling (`F1`–`F4`)
1. **[F1]** Gradle/Go Tooling, CI Linters (`ktlint`, `detekt`, Android Lint `HardcodedText=ERROR`, `golangci-lint`)
2. **[F2]** Di trú Assets (Montserrat, Map Styles) & 391 keys `vi.json`/`en.json` → `strings.xml`
3. **[F3]** Liquid Glass Design System (`SMapTheme`, `ColorTokens`, `GlassTokens`, `LiquidGlassSurface/Pill/Sheet/IconButton`)
4. **[F4]** `core:domain` thuần Kotlin (Geometry, SpeedAlert, HazardMatcher, PoiOverlay, StabilityFilter, IncrementalReroute)

### Track A — Frontend Android Native (`A1`–`A18`)
5. **[A1]** Multi-Module Gradle, Flavors (`dev`/`sta`/`pro`), Hilt DI, Env Config
6. **[A2]** Room DB (Trips, Favorites, Recent, Routes, SpeedLimits, PoiEdits) & DataStore
7. **[A3]** Offline SQLite Engine (`vietnam_poi.db` + `community_overlay.db` FTS5/R\*Tree)
8. **[A4]** Offline Map Manager (Download resume + SHA-256 + Map Required Gate)
9. **[A5]** MapLibre Native Canvas + 3D Camera + Compass + Gesture/Auto-Recenter 8s
10. **[A6]** Offline Search Engine (FTS5, AddressParser, Ranking) + Liquid Glass Search UI
11. **[A7]** Voice Search (`SpeechRecognizer`), Category Chips & Viewport Search
12. **[A8]** Liquid Glass POI Quick Card, Favorites & Add/Edit POI Contribution Sheet
13. **[A9]** GraphHopper Native Routing, Route Preview, Alternative Routes & Thick Route Lines
14. **[A10]** Custom Route Drawing (nhiều điểm mốc + lưu/tải lộ trình)
15. **[A11]** Navigation State Machine (TurnByTurn, OffRoute, Incremental Reroute, TripMetrics)
16. **[A12]** Android Fused 1Hz Location + ForegroundService + WakeLock + Dev GPS Simulator Dock
17. **[A13]** Navigation HUD (Liquid Glass Turn Banner, ETA Pill, 3D Heading-Up 60fps)
18. **[A14]** Speedometer HUD + Biển `+` đặt tốc độ 1 chạm + Camera/Road-Sign Alerts + Android TTS
19. **[A15]** Offline AI Speed-Sign Fallback (CameraX zero-copy + ONNX Runtime NNAPI)
20. **[A16]** Hoạt động & Thống kê chuyến đi (Lịch sử, Biểu đồ, Chặng đường tên thật)
21. **[A17]** Tài khoản (Guest-first + Google Sign-In + Sync khi đăng nhập) & Liquid Glass Settings
22. **[A18]** Background Sync Engine bằng `WorkManager` kết nối Go Backend

### Track B — Backend Go + PostGIS + Cloudflare R2 (`B1`–`B10`)
23. **[B1]** Go Backend Skeleton (`chi`, `slog`, `Config` fail-fast, ErrorCode contract, `golangci-lint`)
24. **[B2]** Docker Compose PostgreSQL/PostGIS + Goose Migrations (toàn bộ bảng + `GIST` index)
25. **[B3]** `sqlc` PostGIS Queries + Integration Tests
26. **[B4]** Auth Module (Google ID Token + JWT Access/Refresh + Guest Upgrade)
27. **[B5]** Sync API Chuyến đi & Thống kê ngày (`POST /v1/sync/trips`, `GET /v1/trips`)
28. **[B6]** Sync API Dữ liệu cá nhân (Favorites, Custom Routes, Recent Searches)
29. **[B7]** Sync API Giới hạn tốc độ cộng đồng (`POST /v1/sync/speed-limits`, Zero Media)
30. **[B8]** Sync API Đóng góp/Chỉnh sửa địa điểm (`POST /v1/sync/pois`, Zero Media)
31. **[B9]** PostGIS Consensus Job (`ST_DWithin` 30m/35m, ±45°, `user_manual > ai_offline`) & Xuất `community_overlay.db`
32. **[B10]** Cloudflare R2 Client & `GET /v1/maps/manifest` (Version, SHA-256, Delta URL)
33. **[B11]** (`#34`) API Manifest & Phân phối gói bản đồ theo **34 tỉnh/thành mới (sau sáp nhập 2025)** trên Cloudflare R2 (`GET /v1/maps/provinces`, `/{code}`)

### Track P & A-Province — Bản đồ 34 Tỉnh/Thành mới (2025) (`P1`, `A19`–`A20`)
34. **[P1]** (`#33`) Data Pipeline: Bộ ranh giới hành chính 34 tỉnh/thành mới 2025 + Hoàng Sa/Trường Sa (`vietnam_provinces_2025.geojson`, `color_slot` 0..5) & `build_province_packs.py`
35. **[A19]** (`#35`) Android UI: Bản đồ Việt Nam tương tác chọn tải theo 34 tỉnh/thành mới 2025 (vùng màu nhạt + viền đậm, Liquid Glass)
36. **[A20]** (`#36`) Android Core: Quản lý đa gói dữ liệu theo tỉnh (Multi-Province SQLite, PMTiles, GraphHopper & Overlay)
