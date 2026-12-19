param(
    [string]$Repo = "NhatNam15151515/S-Map-V2"
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

Write-Host "=== 1. Creating GitHub Labels on $Repo ===" -ForegroundColor Cyan

$labels = @(
    @{ Name = "track: foundation"; Color = "5319E7"; Desc = "Foundation, tooling, design system & core domain" },
    @{ Name = "track: android"; Color = "1D76DB"; Desc = "Android Native (Kotlin + Jetpack Compose)" },
    @{ Name = "track: backend"; Color = "0E8A16"; Desc = "Go Backend + PostgreSQL/PostGIS + Cloudflare R2" },
    @{ Name = "design: liquid-glass"; Color = "00B4D8"; Desc = "Liquid Glass UI & Design Tokens" },
    @{ Name = "zero-hardcode"; Color = "D93F0B"; Desc = "Zero-Hardcode guardrails & linting" },
    @{ Name = "priority: p0"; Color = "B60205"; Desc = "Critical blocker / Phase 0" },
    @{ Name = "priority: p1"; Color = "FBCA04"; Desc = "Core feature parity" },
    @{ Name = "priority: p2"; Color = "0075CA"; Desc = "Enhancement & sync" }
)

foreach ($lbl in $labels) {
    gh label create $lbl.Name -R $Repo --color $lbl.Color --description $lbl.Desc --force | Out-Null
}

Write-Host "=== 2. Checking existing issues on $Repo ===" -ForegroundColor Cyan
$existingJson = gh issue list -R $Repo --state all --limit 200 --json title
$existingTitles = @{}
if ($existingJson) {
    foreach ($item in ($existingJson | ConvertFrom-Json)) {
        $existingTitles[$item.title] = $true
    }
}

$issues = @(
    # ==================== TRACK 0: FOUNDATION (F1 - F4) ====================
    @{
        Title = "[F1] Thiết lập Gradle/Go Tooling, CI Linters (Detekt/ktlint/Android Lint/golangci-lint) chặn Zero-Hardcode"
        Labels = @("track: foundation", "zero-hardcode", "priority: p0")
        Body = @"
## Mục tiêu
Dựng rào chắn tự động ngay từ ngày đầu để mọi PR của cả Android (Kotlin/Compose) và Backend (Go) đều bị chặn nếu vi phạm **Zero-Hardcode** hoặc quy tắc phân tầng kiến trúc.

## Phạm vi công việc
1. Cấu hình `detekt.yml` (bật `MagicNumber`, cấm `Color(0x...)` ngoài `ColorTokens.kt`), `.editorconfig` (`ktlint`) và Android Lint (`HardcodedText = ERROR`, `SetTextI18n = ERROR`).
2. Cấu hình `backend/.golangci.yml` (bật `errcheck`, `govet`, `gosec`, `staticcheck`, `mnd`, `revive`).
3. Tạo GitHub Actions workflow `.github/workflows/ci.yml` chạy kiểm tra độc lập cho `android/`, `backend/`, và `data-pipeline/`.

## Đối chiếu từ S-Map V1
- `S-Map/.agents/AGENTS.md` và `S-Map/tools/codebase_mcp/`

## Tiêu chí nghiệm thu
- [ ] Thử viết 1 chuỗi text hardcode hoặc 1 màu `Color(0xFF...)` sai chỗ -> lint fail ngay.
- [ ] CI workflow chạy xanh cho cả 3 thư mục.
"@
    },
    @{
        Title = "[F2] Di trú Assets & i18n Strings: Montserrat, Map Styles và 391 keys vi/en sang strings.xml"
        Labels = @("track: foundation", "zero-hardcode", "priority: p0")
        Body = @"
## Mục tiêu
Chuyển đổi toàn bộ tài nguyên tĩnh (font Montserrat, map styles, vector icons) và toàn bộ chuỗi ngôn ngữ từ Flutter sang Android Resources trước khi code màn hình nào, đảm bảo **0 hardcoded strings**.

## Phạm vi công việc
1. Copy font **Montserrat** (`Regular`, `Medium`, `SemiBold`, `Bold`) vào `core/designsystem/src/main/res/font/`.
2. Copy map styles (`style.json`, dark style, layers) từ `S-Map/assets/map/` vào `core/designsystem/src/main/assets/map/`.
3. Viết script chuyển đổi toàn bộ ~391 keys từ `S-Map/assets/translations/vi.json` & `en.json` sang `values-vi/strings.xml` và `values/strings.xml` (chuẩn hóa placeholder `{}` -> `%1$s`).
4. Bổ sung đầy đủ string keys cho các tính năng mới (tự nhập tốc độ, thêm/sửa địa điểm, AI camera offline, error codes từ Go BE).

## Đối chiếu từ S-Map V1
- `S-Map/assets/translations/vi.json`, `en.json`, `S-Map/assets/fonts/`, `S-Map/assets/map/`

## Tiêu chí nghiệm thu
- [ ] 100% keys tồn tại song song ở cả `values/strings.xml` và `values-vi/strings.xml`.
- [ ] Không thiếu key khi đổi ngôn ngữ hệ thống Việt <-> Anh.
"@
    },
    @{
        Title = "[F3] Xây dựng Liquid Glass Design System (ColorTokens, GlassTokens, Typography, Spacing, LiquidGlassSurface/Pill/Sheet)"
        Labels = @("track: foundation", "design: liquid-glass", "zero-hardcode", "priority: p0")
        Body = @"
## Mục tiêu
Xây dựng trọn bộ Design System **Liquid Glass** trong module `core:designsystem` để mọi màn hình chỉ tái sử dụng component chuẩn, tuyệt đối không hardcode màu/dp/blur.

## Phạm vi công việc
1. Định nghĩa toàn bộ Tokens:
   - `ColorTokens.kt` (nơi DUY NHẤT được phép khai báo hex `Color(0xFF...)`)
   - `GlassTokens.kt` (`blurRadius`, `surfaceTintAlpha`, `fallbackTintAlpha`, `specularTopLeftAlpha`, `specularBottomRightAlpha`, `borderWidth` cho Light / Dark / MapOverlay)
   - `TypographyTokens.kt` (font Montserrat duy nhất)
   - `SpacingTokens.kt`, `RadiusTokens.kt`, `MotionTokens.kt`
2. Xây dựng `SMapTheme` (`CompositionLocalProvider`) cung cấp `SMapTheme.colors`, `.glass`, `.spacing`, `.radius`, `.typography`, `.motion`.
3. Xây dựng 4 component nền tảng dùng Haze (`dev.chrisbanes.haze`) + auto-fallback cho API < 31:
   - `LiquidGlassSurface` (blur + tint + specular rim gradient border + ambient shadow)
   - `LiquidGlassPill`
   - `LiquidGlassIconButton`
   - `LiquidGlassBottomSheet`
4. Tạo Compose Preview kiểm thử độ tương phản cả Light Mode và Dark Mode trên nền bản đồ.

## Đối chiếu từ S-Map V1
- `S-Map/lib/commons/styles/` và `.agents/skills/liquid-glass-compose/SKILL.md`

## Tiêu chí nghiệm thu
- [ ] 0 `Color(0x...)` ngoài `ColorTokens.kt`, 0 magic `dp`/`sp`.
- [ ] Render mượt 60fps trên API 31+ và fallback đẹp trên API < 31.
"@
    },
    @{
        Title = "[F4] Dựng core:domain thuần Kotlin (MapGeometryUtils, SpeedLimitAlertEvaluator, TrafficHazardMatcher, PoiOverlayHelper, StabilityFilter, IncrementalReroute)"
        Labels = @("track: foundation", "zero-hardcode", "priority: p0")
        Body = @"
## Mục tiêu
Di trú toàn bộ thuật toán thuần (pure domain logic) sang module `core:domain` (pure Kotlin, không phụ thuộc `android.*` để sẵn sàng KMP sau này) với 100% unit test coverage.

## Phạm vi công việc
1. `core/common/NavigationConfig.kt`: gom mọi hằng số ngưỡng (radius 45m, heading 45°, overspeed +4.5 km/h, cooldown 15s, auto-recenter 8s, stationary clamp 1.5 m/s & 4m).
2. Di trú & viết unit tests 100% pass cho:
   - `MapGeometryUtils` (Haversine, bearing, angularDiff, polyline projection, 22m lookahead bearing)
   - `IncrementalRerouteHelper` (tìm điểm neo & ghép đuôi tuyến cũ)
   - `SpeedLimitAlertEvaluator` (5-10-20m upcoming + overspeed + road signs)
   - `TrafficHazardRouteMatcher` (50-100m, lọc đường song song & chiều ngược lại)
   - `SpeedLimitContributionMatcher` (`user_manual > OSM > ai_offline`, <= 45m, <= 45°)
   - `SpeedSignStabilityFilter` (`confidence >= 0.80`, `>= 2` frames trong `<= 4s`)
   - `PoiContributionOverlayHelper` (overlay + merge tìm kiếm có dấu/không dấu & bounds)
   - `TripLegExtractor` (tách chặng chuyến đi giữ đúng tên đường thật)

## Đối chiếu từ S-Map V1
- `S-Map/lib/commons/utils/*.dart`

## Tiêu chí nghiệm thu
- [ ] `core:domain` không import bất kỳ package `android.*` nào.
- [ ] 100% unit tests pass, 0 detekt/ktlint issues.
"@
    },

    # ==================== TRACK A: ANDROID NATIVE (A1 - A18) ====================
    @{
        Title = "[A1] Khởi tạo Android Multi-Module, Build Flavors (dev/sta/pro), Hilt DI và Env Config (.env)"
        Labels = @("track: android", "zero-hardcode", "priority: p0")
        Body = @"
## Mục tiêu
Khởi tạo dự án Android Gradle Kotlin DSL (`android/`) với cấu trúc multi-module sạch, Version Catalog (`libs.versions.toml`), Hilt DI và đọc config theo flavor `dev`/`sta`/`pro`.

## Phạm vi công việc
1. Cấu hình `settings.gradle.kts` & `gradle/libs.versions.toml` cho các module: `:app`, `:core:common`, `:core:designsystem`, `:core:domain`, `:core:database`, `:core:network`, `:core:data`, và `:feature:*`.
2. Thiết lập 3 product flavors `dev`, `sta`, `pro` (`applicationIdSuffix` `.dev`/`.sta`), nạp `API_BASE_URL`, `MAP_MANIFEST_URL`, `GOOGLE_WEB_CLIENT_ID`, `ENABLE_DEV_SIMULATOR` từ `.env.*` vào `BuildConfig`.
3. Thiết lập Hilt (`@HiltAndroidApp`), Navigation Compose (`NavHost` với 4 bottom tabs trong `LiquidGlassPill`), và Splash/Onboarding flow.

## Đối chiếu từ S-Map V1
- `S-Map/android/app/build.gradle`, `S-Map/.env/`, `S-Map/lib/routers/app_routes.dart`

## Tiêu chí nghiệm thu
- [ ] Build thành công `assembleDevDebug` và `assembleProRelease`.
- [ ] Không hardcode bất kỳ URL, key hay package ID nào trong code Kotlin.
"@
    },
    @{
        Title = "[A2] Xây dựng Local Storage: Room Database (Trips, Favorites, Recent, Routes, SpeedLimits, PoiEdits) & DataStore"
        Labels = @("track: android", "priority: p1")
        Body = @"
## Mục tiêu
Thay thế toàn bộ Hive boxes và SharedPreferences của V1 bằng **Room Database** (type-safe, Flow reactive) và **Jetpack DataStore** trong `:core:database`.

## Phạm vi công việc
1. Tạo các Room Entity & DAO:
   - `TripEntity` + `TripDao` (kèm cờ `isSynced`, hỗ trợ `Flow<List<TripEntity>>`)
   - `FavoritePlaceEntity` + `FavoriteDao`
   - `RecentSearchEntity` + `RecentSearchDao`
   - `CustomRouteEntity` + `CustomRouteDao`
   - `SpeedLimitContributionEntity` + `SpeedLimitContributionDao` (cờ `isSynced`, dedup <= 25m & <= 45°)
   - `PoiContributionEntity` + `PoiContributionDao` (upsert theo `targetPoiKey`, cờ `isSynced`)
2. Tạo `UserPreferencesDataStore` lưu: `ThemeMode`, `Locale`, `speedAlertVoiceEnabled` (default `true`), `aiSpeedSignCameraEnabled` (default `false`), `onboardingCompleted`, `activeTripSnapshot`.

## Đối chiếu từ S-Map V1
- `S-Map/lib/services/*_service.dart` (trip, favorites, recent_search, custom_route, speed_limit_contribution, poi_contribution)

## Tiêu chí nghiệm thu
- [ ] Unit test Room in-memory cho toàn bộ 6 DAO pass 100%.
- [ ] 0 hardcode tên bảng/cột rải rác ngoài Entity/Schema constants.
"@
    },
    @{
        Title = "[A3] Xây dựng Offline SQLite Engine: PoiDatabase (FTS5 + R*Tree) & OverlayDatabase (community_overlay.db)"
        Labels = @("track: android", "priority: p1")
        Body = @"
## Mục tiêu
Xây dựng engine đọc SQLite offline hỗ trợ đầy đủ **FTS5 + R\*Tree** trên mọi máy Android OEM, đọc song song gói nền `vietnam_poi.db` (964 MB) và gói bổ sung siêu nhẹ `community_overlay.db` (~2-5 MB).

## Phạm vi công việc
1. Tích hợp bundled SQLite (`io.requery:sqlite-android`) mở read-only cho `vietnam_poi.db` và `community_overlay.db`.
2. Triển khai `OfflinePoiDataSource` (truy vấn FTS5 `poi_fts`, R\*Tree `poi_rtree`, `getPoiById`, `findStreets`, `findHouseNumbers`).
3. Triển khai `OverlayDataSource` đọc `traffic_hazards` + `speed_limit_signs` + `overlay_pois` từ `community_overlay.db` (tương thích ngược an toàn nếu máy chưa có file overlay).

## Đối chiếu từ S-Map V1
- `S-Map/lib/services/poi_database_service.dart`, `overlay_database_service.dart`, `S-Map/lib/repos/poi_*.dart`

## Tiêu chí nghiệm thu
- [ ] Unit test kiểm chứng đọc song song `vietnam_poi.db` v1.4.0 (không có `traffic_hazards`) + `community_overlay.db` trả đủ camera tốc độ & đường sắt.
"@
    },
    @{
        Title = "[A4] Offline Map Manager: Tải vietnam.zip & community_overlay.db (Resume + SHA-256 + Gate yêu cầu map)"
        Labels = @("track: android", "design: liquid-glass", "priority: p1")
        Body = @"
## Mục tiêu
Quản lý tải, kiểm tra toàn vẹn và giải nén gói bản đồ nền `vietnam.zip` (~964 MB) & gói cập nhật nhẹ `community_overlay.db` (~2-5 MB) qua HTTP Range Resume từ Cloudflare R2 / Manifest API.

## Phạm vi công việc
1. `OfflineMapDownloadManager`: tải bằng OkHttp với `Range` header (tiếp tục khi rớt mạng), kiểm tra SHA-256, giải nén atomic `.tmp -> final`.
2. Màn hình quản lý Bản đồ Offline (Liquid Glass cards) hiển thị phiên bản Base Map & Overlay Pack, nút cập nhật riêng gói Overlay (~vài MB).
3. Gate bắt buộc có bản đồ offline trước khi tìm kiếm, voice search, category chips, chỉ đường và vẽ lộ trình (Liquid Glass dialog gợi ý tải).

## Đối chiếu từ S-Map V1
- `S-Map/lib/services/region_download_service.dart`, `S-Map/lib/commons/widgets/offline_map_required_dialog.dart`

## Tiêu chí nghiệm thu
- [ ] Chặn mượt mọi thao tác tìm kiếm/chỉ đường khi chưa có map offline.
- [ ] Tải lại sau khi ngắt mạng tiếp tục đúng byte offset.
"@
    },
    @{
        Title = "[A5] MapLibre Native Canvas, 3D Camera Controller, La bàn, Cử chỉ mượt & Auto-Recenter 8s"
        Labels = @("track: android", "design: liquid-glass", "priority: p1")
        Body = @"
## Mục tiêu
Dựng màn hình bản đồ chính sử dụng **MapLibre Native Android SDK** trực tiếp (60fps, không qua PlatformView Flutter) kèm cụm nút điều khiển **Liquid Glass**.

## Phạm vi công việc
1. Tích hợp `MapView` (MapLibre Android SDK) load `vietnam.pmtiles` + Light/Dark style từ `assets/map/`.
2. `MapCameraController`: hỗ trợ North-Up / Heading-Up 3D (tilt + smooth animation 800ms), xử lý cử chỉ zoom/pan/rotate mượt, lọc chạm nhầm `>= 16dp`, tự động auto-recenter sau `8s` khi đang dẫn đường.
3. Cụm `LiquidGlassIconButton` bên phải: La bàn (xoay theo góc bản đồ), Nút `+` Thêm địa điểm, Đổi lớp Sáng/Tối, Zoom `+`/`-`, Định vị tâm.

## Đối chiếu từ S-Map V1
- `S-Map/lib/commons/utils/map_camera_controller.dart`, `S-Map/lib/screens/main/home/widgets/map/`

## Tiêu chí nghiệm thu
- [ ] Xoay/kéo/zoom 60fps không giật; không bị mất follow ngoài ý muốn khi đang dẫn đường.
- [ ] 0 hardcode màu/dp/string.
"@
    },
    @{
        Title = "[A6] Offline Search Engine (FTS5 có dấu/không dấu, AddressParser, Ranking) & Liquid Glass Search UI"
        Labels = @("track: android", "design: liquid-glass", "priority: p1")
        Body = @"
## Mục tiêu
Chuyển đổi toàn bộ bộ máy tìm kiếm địa điểm/số nhà offline và giao diện tìm kiếm phong cách **Liquid Glass** (giống Google Maps).

## Phạm vi công việc
1. Di trú `AddressParser`, `SearchResultRanker` (ưu tiên khớp tên chính xác, khoảng cách gần nhất, prominence) và kết hợp `PoiContributionOverlayHelper` để tìm ngay địa điểm người dùng tự thêm/sửa.
2. `LiquidGlassSearchBar` nổi trên đầu bản đồ + màn hình Search gợi ý tức thì (debounce 200ms) + lịch sử tìm kiếm gần đây.
3. `LiquidGlassBottomSheet` danh sách kết quả tìm kiếm + hiển thị marker số thứ tự trên MapLibre.

## Đối chiếu từ S-Map V1
- `S-Map/lib/search_engine/`, `S-Map/lib/commons/blocs/search_bloc/`, `S-Map/lib/screens/search/`

## Tiêu chí nghiệm thu
- [ ] Tìm kiếm cả tiếng Việt có dấu, không dấu và số nhà trả kết quả `< 50ms` hoàn toàn offline.
- [ ] 100% unit tests cho `AddressParser` & `SearchResultRanker` pass.
"@
    },
    @{
        Title = "[A7] Voice Search (Android SpeechRecognizer), Category Chips & Viewport Search (Tìm trong khu vực này)"
        Labels = @("track: android", "design: liquid-glass", "priority: p1")
        Body = @"
## Mục tiêu
Hoàn thiện tìm kiếm giọng nói native tiếng Việt, thanh chip danh mục kính lỏng và tìm kiếm theo khung nhìn bản đồ.

## Phạm vi công việc
1. Tích hợp Android `SpeechRecognizer` (`vi-VN`) trực tiếp với quyền `RECORD_AUDIO` + dialog sóng âm Liquid Glass.
2. Thanh `LiquidGlassPill` Category Chips (Ăn uống, Cà phê, Cây xăng, ATM, Bệnh viện, Khách sạn, Siêu thị...) trượt ngang dưới Search Bar.
3. Nút nổi *"Tìm trong khu vực này"* hiện khi người dùng kéo bản đồ sang vùng mới và gọi `searchInBounds` (kết hợp local POI overlay).

## Đối chiếu từ S-Map V1
- `S-Map/lib/commons/blocs/voice_search_bloc/`, `viewport_search_bloc/`, `S-Map/lib/commons/widgets/map_category_chips.dart`

## Tiêu chí nghiệm thu
- [ ] Nói tiếng Việt nhận dạng mượt và chạy tìm kiếm offline ngay.
- [ ] Kéo map -> bấm "Tìm trong khu vực này" cập nhật đúng marker trong viewport.
"@
    },
    @{
        Title = "[A8] Liquid Glass POI Quick Card, Favorites & Form Thêm/Chỉnh sửa thông tin địa điểm (Offline Overlay)"
        Labels = @("track: android", "design: liquid-glass", "priority: p1")
        Body = @"
## Mục tiêu
Xây dựng thẻ chi tiết địa điểm Liquid Glass, lưu yêu thích và trọn bộ tính năng cho phép người dùng tự thêm địa điểm mới / chỉnh sửa thông tin địa điểm (tên, loại, địa chỉ, số nhà, tên đường, SĐT, giờ mở cửa, ghi chú, tọa độ) có hiệu lực ngay offline.

## Phạm vi công việc
1. `PoiQuickCard` (Liquid Glass): hiển thị tên, danh mục, badge *"Đã cập nhật cục bộ"*, địa chỉ, khoảng cách, SĐT, giờ mở cửa, ghi chú, copy tọa độ, lưu yêu thích, nút **Sửa thông tin / Thêm địa điểm**, nút **Chỉ đường**, **Vẽ lộ trình**.
2. `PoiContributionBottomSheet` (Liquid Glass Form + `PoiContributionViewModel`): 3 điểm vào (nút `+` trên bản đồ, nút trên `PoiQuickCard`, long-press trên map).
3. Tích hợp Room `PoiContributionDao` vào `PoiRepository` để mọi chỉnh sửa hiện tức thì trong tìm kiếm và bản đồ.

## Đối chiếu từ S-Map V1
- `S-Map/lib/commons/widgets/poi_quick_card.dart`, `poi_contribution_sheet.dart`, `S-Map/lib/commons/cubits/poi_contribution_cubit/`

## Tiêu chí nghiệm thu
- [ ] Thêm địa điểm mới -> tìm kiếm ngay theo tên không dấu ra kết quả và chỉ đường được ngay.
- [ ] 0 hardcode strings/colors, 100% unit tests ViewModel pass.
"@
    },
    @{
        Title = "[A9] Di trú GraphHopper Kotlin Routing Engine, Route Preview, Alternative Routes & Vẽ đường dày kiểu Google Maps"
        Labels = @("track: android", "design: liquid-glass", "priority: p1")
        Body = @"
## Mục tiêu
Bê nguyên khối engine định tuyến **GraphHopper JVM Kotlin** từ S-Map V1 vào chạy trực tiếp trong `:feature:routing` (không còn overhead MethodChannel), hỗ trợ tuyến thay thế và vẽ đường dày kiểu Google Maps.

## Phạm vi công việc
1. Di trú `DefaultGraphHopperEngineFactory`, `RouteResult`, xuất `maxSpeedKmh` & `roadEnvironment` (`TUNNEL`, `BRIDGE`, `FERRY`), `snapToRoad` chạy trên background dispatcher.
2. Vẽ tuyến đường trên MapLibre với độ dày tỷ lệ đường kiểu Google Maps (casing + main line + dimmed alternative routes).
3. `RoutePreviewBottomSheet` (Liquid Glass): chọn phương tiện (xe máy/ô tô), chọn tuyến thay thế, hiển thị khoảng cách, thời gian, nút **Bắt đầu đi** và **Vẽ lộ trình**.

## Đối chiếu từ S-Map V1
- `S-Map/android/app/src/main/kotlin/com/vnsmap/app/routing/`, `S-Map/lib/commons/utils/map_route_manager.dart`

## Tiêu chí nghiệm thu
- [ ] Tính tuyến 5-20km hoàn toàn offline trên `vietnam.ghz` mất `< 400ms`, không block UI thread.
"@
    },
    @{
        Title = "[A10] Custom Route Drawing: Vẽ lộ trình nhiều điểm mốc & Quản lý lộ trình đã lưu"
        Labels = @("track: android", "design: liquid-glass", "priority: p2")
        Body = @"
## Mục tiêu
Cho phép người dùng tự chọn nhiều điểm mốc trên bản đồ để tạo lộ trình cá nhân, đảo chiều tuyến, lưu vào Room và mở lại để chạy dẫn đường.

## Phạm vi công việc
1. `RouteDrawingViewModel` + Crosshair chọn điểm trên tâm bản đồ + nối từng đoạn bằng GraphHopper.
2. Marker số thứ tự `1, 2, 3...` trên MapLibre + `LiquidGlassBottomSheet` quản lý danh sách điểm mốc, kéo sắp xếp, đảo chiều tuyến.
3. Lưu/tải/xóa lộ trình đã vẽ trong `CustomRouteDao` (Room) và bấm **Bắt đầu đi** trực tiếp từ lộ trình đã lưu.

## Đối chiếu từ S-Map V1
- `S-Map/lib/commons/blocs/route_drawing_bloc/`, `S-Map/lib/screens/main/home/widgets/drawing/`

## Tiêu chí nghiệm thu
- [ ] Vẽ tuyến 3-9 điểm mốc, lưu, tắt app mở lại vẫn còn và chạy dẫn đường trơn tru.
"@
    },
    @{
        Title = "[A11] Navigation State Machine: TurnByTurnEngine, OffRouteDetector, Unified Incremental Rerouting & TripMetrics"
        Labels = @("track: android", "priority: p0")
        Body = @"
## Mục tiêu
Xây dựng máy trạng thái dẫn đường (`NavigationViewModel` / `NavigationSessionController`) kế thừa toàn bộ bài học thực địa từ V1: chính xác, không chuyển chỉ dẫn sớm, và reroute cục bộ tiết kiệm CPU.

## Phạm vi công việc
1. Tích hợp `TurnByTurnEngine` (chỉ chuyển bước khi thực sự qua giao lộ), `OffRouteDetector` (2 tick liên tiếp + kiểm tra đi ngược chiều `>= 120°`, bỏ qua khi đứng yên `< 5 km/h`).
2. Tích hợp **Unified Incremental Rerouting** (áp dụng thống nhất cho cả tuyến hệ thống lẫn tuyến vẽ tay: chỉ tính đoạn nối vào điểm neo phía trước rồi ghép phần đuôi cũ).
3. `TripMetricsTracker` + auto-save `ActiveTripSnapshot` mỗi 10s để khôi phục phiên dẫn đường nếu OS kill app.

## Đối chiếu từ S-Map V1
- `S-Map/lib/commons/blocs/navigation_bloc/navigation_bloc.dart`, `S-Map/lib/commons/usecases/`

## Tiêu chí nghiệm thu
- [ ] Bộ unit tests mô phỏng chạy đúng tuyến, dừng đèn đỏ, lệch tuyến giữa chặng (incremental reroute) và về đích pass 100%.
"@
    },
    @{
        Title = "[A12] Android Fused 1Hz LocationService, ForegroundService, WakeLock & Dev GPS Simulator (Liquid Glass Dock)"
        Labels = @("track: android", "design: liquid-glass", "priority: p1")
        Body = @"
## Mục tiêu
Cài đặt nguồn định vị gốc Android chuẩn 1Hz (không lọc Kalman gây trễ) kèm Foreground Service chống bị OEM tắt ngầm, và công cụ Dev GPS Simulator zero-invasion chỉ có ở flavor `dev`.

## Phạm vi công việc
1. `AndroidFusedLocationSource`: `FusedLocationProviderClient` 1000ms + 3 quy tắc lọc rác + Zero-Velocity Clamp (`< 1.5 m/s` & `< 4m`) + bỏ góc giả `bearing == 0.0f`.
2. `NavigationForegroundService` (notification tiếng Việt + `WakeLock` giữ màn hình sáng khi đang dẫn đường, tự tắt sạch khi `Stop`/`onDestroy`).
3. `DevGpsSimulator` (chỉ compile/enable ở `BuildConfig.ENABLE_DEV_SIMULATOR == true`): thay thế `LocationSource` không can thiệp logic dẫn đường, dock ngang Liquid Glass mờ ở phía bottom có nút chạy 1Hz theo tuyến, chỉnh tốc độ, D-pad, nút tạo nhiễu 50m / lỗi 0 km/h + puck xanh trên map.

## Đối chiếu từ S-Map V1
- `S-Map/lib/services/dev_location_simulator_service.dart`, `S-Map/lib/screens/main/home/widgets/dev/`

## Tiêu chí nghiệm thu
- [ ] Flavor `pro` hoàn toàn không chứa code/UI của Dev GPS Simulator.
- [ ] Chạy Dev Simulator theo tuyến test được toàn bộ Turn-by-Turn & Reroute ngay tại nhà.
"@
    },
    @{
        Title = "[A13] Navigation HUD (Liquid Glass Turn Banner, ETA Pill, 3D Heading-Up 60fps & Map Matching)"
        Labels = @("track: android", "design: liquid-glass", "priority: p1")
        Body = @"
## Mục tiêu
Thiết kế giao diện dẫn đường (Navigation HUD) mang phong cách **Liquid Glass** hiện đại nhưng vẫn rõ ràng tuyệt đối ngoài trời nắng khi đi xe máy.

## Phạm vi công việc
1. Top Turn Banner (Liquid Glass màu xanh dẫn đường bán trong suốt + specular rim): mũi tên lớn, khoảng cách còn lại, tên đường kế tiếp, thanh phụ *"Sau đó → ..."*.
2. Bottom ETA Pill (Liquid Glass): thời gian còn lại, quãng đường, giờ dự kiến đến, nút tắt dẫn đường, nút Recenter 3D nhanh.
3. Camera 3D Heading-Up 60fps bám tâm vị trí map-matched (snapped polyline) với lookahead bearing 22m, không bị lệch hướng khi đứng đèn đỏ.

## Đối chiếu từ S-Map V1
- `S-Map/lib/screens/main/home/widgets/navigation/navigation_top_panel.dart`, `navigation_bottom_panel.dart`

## Tiêu chí nghiệm thu
- [ ] Đọc rõ chữ cả nền bản đồ Sáng và Tối; camera bám tâm và xoay thẳng theo chiều xe chạy 60fps.
"@
    },
    @{
        Title = "[A14] Speedometer HUD, Biển + đặt tốc độ 1 chạm (30..80), Cảnh báo Camera/Biển báo & Android TTS tiếng Việt"
        Labels = @("track: android", "design: liquid-glass", "priority: p1")
        Body = @"
## Mục tiêu
Hoàn thiện cụm đồng hồ tốc độ Liquid Glass, cho phép đặt giới hạn tốc độ 1 chạm ngay trên HUD và phát giọng nói cảnh báo tiếng Việt chuẩn xác.

## Phạm vi công việc
1. `NavigationSpeedometer` (Liquid Glass): vòng tròn tốc độ hiện tại (chuyển đỏ + haptic khi quá tốc), biển P.127 hiển thị tốc độ tối đa hoặc biển **`+`** khi chưa có dữ liệu, biển cảnh báo nguy hiểm (camera tốc độ, đường sắt, cua gấp, vòng xuyến, hầm, phà, quay đầu).
2. Chạm 1 phát mở `LiquidGlassPill` quick-picker **`30 / 40 / 50 / 60 / 70 / 80 km/h`** -> lưu ngay vào Room (`user_manual`), áp dụng tức thì theo chiều di chuyển (`<= 45m`, `<= 45°`).
3. `AndroidVoiceGuidanceService` (`TextToSpeech` `vi-VN`): đọc chỉ dẫn rẽ, nhắc giới hạn tốc độ trước `5-10-20m`, cảnh báo quá tốc độ (`>= +4.5 km/h`, cooldown `15s`), và cảnh báo camera/đường sắt (`50-100m`).

## Đối chiếu từ S-Map V1
- `S-Map/lib/screens/main/home/widgets/navigation/navigation_speedometer.dart`, `S-Map/lib/commons/utils/voice_instruction_builder.dart`

## Tiêu chí nghiệm thu
- [ ] Thứ tự ưu tiên `user_manual > OSM maxspeed > ai_offline` hoạt động chính xác 100%, không áp nhầm chiều ngược lại.
"@
    },
    @{
        Title = "[A15] Offline AI Speed-Sign Fallback: CameraX ImageAnalysis Zero-Copy + ONNX Runtime NNAPI (2-3 FPS)"
        Labels = @("track: android", "priority: p2")
        Body = @"
## Mục tiêu
Cài đặt tầng fallback nhận diện biển báo tốc độ 100% on-device bằng **CameraX + ONNX Runtime Mobile (NNAPI/GPU delegate)**, zero-copy không qua MethodChannel và tuyệt đối không lưu ảnh.

## Phạm vi công việc
1. Tích hợp `CameraX ImageAnalysis` (`STRATEGY_KEEP_ONLY_LATEST`, throttle `2-3 FPS` trên background executor).
2. Tích hợp `com.microsoft.onnxruntime:onnxruntime-android` nạp model `vnts_speed_yolov8n.onnx` từ `filesDir/models/` (tự no-op an toàn nếu chưa tải model).
3. Fallback Gate nghiêm ngặt: chỉ chạy khi (a) công tắc Cài đặt đang BẬT (mặc định TẮT) VÀ (b) đoạn đường chưa có `user_manual` hay OSM `maxspeed`. Qua `SpeedSignStabilityFilter` (`conf >= 0.80`, `>= 2` frames `<= 4s`) mới ghi Room (`ai_offline`, `isSynced = false`).

## Đối chiếu từ S-Map V1
- `S-Map/android/app/src/main/kotlin/com/vnsmap/app/vision/SpeedSignDetectorChannelHandler.kt`, `S-Map/lib/commons/utils/speed_sign_stability_filter.dart`

## Tiêu chí nghiệm thu
- [ ] 0 file ảnh/video được ghi xuống đĩa; không làm tụt FPS MapLibre; tự tắt camera ngay khi vào đoạn có OSM/User speed limit.
"@
    },
    @{
        Title = "[A16] Hoạt động & Thống kê chuyến đi (Lịch sử, Biểu đồ, Chi tiết từng chặng có tên đường thật)"
        Labels = @("track: android", "design: liquid-glass", "priority: p2")
        Body = @"
## Mục tiêu
Xây dựng tab Hoạt động & Thống kê chuyến đi với thẻ Liquid Glass, biểu đồ quãng đường/tốc độ theo ngày và chi tiết từng chặng hiển thị đúng tên đường thật.

## Phạm vi công việc
1. Màn hình Lịch sử chuyến đi (`ActivityScreen`): lọc theo thời gian, thẻ tóm tắt tổng km, thời gian di chuyển, tốc độ tối đa.
2. Màn hình Chi tiết chuyến đi: vẽ lại polyline đã đi trên MapLibre + danh sách các chặng đường được trích xuất bởi `TripLegExtractor` (tên đường thật, quãng đường, tốc độ TB/tối đa từng chặng).
3. Dialog tóm tắt sau khi hoàn thành chuyến đi (`TripSummaryBottomSheet`).

## Đối chiếu từ S-Map V1
- `S-Map/lib/screens/stats/`, `S-Map/lib/commons/utils/trip_leg_extractor.dart`

## Tiêu chí nghiệm thu
- [ ] Không bao giờ hiển thị nhãn giả "Cung đường 2/3/4" khi tuyến có dữ liệu đường thực tế.
"@
    },
    @{
        Title = "[A17] Tài khoản (Guest-first + Google Sign-In Credential Manager + Sync khi đăng nhập) & Liquid Glass Settings"
        Labels = @("track: android", "design: liquid-glass", "priority: p1")
        Body = @"
## Mục tiêu
Hoàn thiện trải nghiệm Guest-first (dùng app không cần đăng nhập) + đăng nhập Google Sign-In qua Android Credential Manager + màn hình Cài đặt phong cách Liquid Glass.

## Phạm vi công việc
1. Trạng thái Guest: hiển thị nút **"Đăng nhập"** (TUYỆT ĐỐI không hiện "Đăng xuất" khi chưa đăng nhập tài khoản thật); hủy Google Sign-In vẫn giữ nguyên phiên Guest và dữ liệu local.
2. Khi đăng nhập thành công với Go Backend (`/v1/auth/google`): tự động trigger `WorkManager` sync toàn bộ dữ liệu offline (trips, favorites, routes, speed limits, POI edits) vào tài khoản.
3. Màn hình Cài đặt Liquid Glass: Bản đồ offline (Base + Overlay), Giao diện Sáng/Tối/Hệ thống, Ngôn ngữ Việt/Anh, Công tắc *Cảnh báo tốc độ & biển báo*, Công tắc *AI nhận diện biển tốc độ (Offline)* (mặc định TẮT).

## Đối chiếu từ S-Map V1
- `S-Map/lib/screens/settings/settings_screen.dart`, `S-Map/lib/commons/cubits/auth_cubit/`

## Tiêu chí nghiệm thu
- [ ] Guest -> đăng nhập -> dữ liệu offline được đồng bộ đầy đủ, không mất dữ liệu local.
- [ ] 100% text qua `strings.xml`, 0 hardcode.
"@
    },
    @{
        Title = "[A18] Background Sync Engine bằng WorkManager (Exponential Backoff đồng bộ Trips, Favorites, Routes, SpeedLimits, POIs với Go BE)"
        Labels = @("track: android", "priority: p2")
        Body = @"
## Mục tiêu
Thay thế `SyncBloc` in-memory bằng Android **`WorkManager`** (`PeriodicWorkRequest` + `OneTimeWorkRequest` có `NetworkType.CONNECTED` và `BackoffPolicy.EXPONENTIAL`) để đồng bộ bền vững kể cả khi đóng app.

## Phạm vi công việc
1. Tạo `SMapSyncWorker` (`@HiltWorker`): tuần tự batch-sync các bản ghi `isSynced == false` của `trips`, `favorites`, `custom_routes`, `speed_limits`, `pois` lên Go Backend.
2. Chỉ đánh dấu `isSynced = true` sau khi nhận HTTP 200 từ Go Backend; lỗi mạng tự động trả `Result.retry()` với exponential backoff.
3. Tự kiểm tra `/v1/maps/manifest` mỗi 24h khi có Wi-Fi để thông báo có bản cập nhật nhẹ `community_overlay.db` (~2-5 MB).

## Đối chiếu từ S-Map V1
- `S-Map/lib/commons/blocs/sync_bloc/`, `S-Map/lib/repos/sync_repository.dart`

## Tiêu chí nghiệm thu
- [ ] Offline tạo nhiều trips + speed limits + POI edits -> bật mạng tự động sync sạch và đánh dấu `isSynced = true`.
"@
    },

    # ==================== TRACK B: GO BACKEND + POSTGIS + R2 (B1 - B10) ====================
    @{
        Title = "[B1] Khởi tạo Go Backend Skeleton (chi, slog, Config fail-fast từ env, Error Code contract, golangci-lint)"
        Labels = @("track: backend", "zero-hardcode", "priority: p0")
        Body = @"
## Mục tiêu
Dựng khung dự án Go chuẩn production trong `backend/` với cấu hình Zero-Hardcode (load 100% từ env, fail-fast) và chuẩn hóa error code JSON.

## Phạm vi công việc
1. `go mod init github.com/NhatNam15151515/S-Map-V2/backend`, cấu trúc `cmd/api`, `cmd/consensus`, `internal/{config,apierr,domain,middleware,handler,service,repo,storage,overlay}`.
2. `internal/config/config.go` (`caarlos0/env`) + `.env.example`: port, DB DSN, JWT secret, Google Client ID, R2 config, Consensus & RateLimit thresholds.
3. `chi` router + middleware (`RequestID`, `slog` JSON logger, `Recoverer`, `RateLimiter`, `MaxBytesReader`) + endpoint `GET /healthz` + graceful shutdown.
4. `internal/apierr/errors.go`: chuẩn hóa trả `{"code": "ERR_...", "field": "..."}` (không hardcode thông báo ngôn ngữ).

## Tiêu chí nghiệm thu
- [ ] Thiếu biến env bắt buộc -> server fail-fast với log rõ ràng.
- [ ] `golangci-lint run` & `go test -race ./...` pass 100%.
"@
    },
    @{
        Title = "[B2] Docker Compose PostgreSQL/PostGIS & Goose Migrations (users, trips, daily_stats, saved_places, custom_routes, community_speed_limits, community_pois)"
        Labels = @("track: backend", "priority: p0")
        Body = @"
## Mục tiêu
Thiết lập cơ sở dữ liệu **PostgreSQL 16 + PostGIS 3.4** cục bộ qua Docker Compose và bộ migration chuẩn có `GIST` spatial index.

## Phạm vi công việc
1. Tạo `backend/docker-compose.yml` chạy `postgis/postgis:16-3.4-alpine`.
2. Tạo `sql/migrations/001_init_schema.sql` (Goose) bật `CREATE EXTENSION IF NOT EXISTS postgis;` và định nghĩa đủ 7 bảng:
   - `users` (google_sub unique, email, display_name, avatar_url)
   - `trips` (idempotent `(user_id, client_id)` unique, polyline JSONB, legs JSONB)
   - `daily_stats` (unique `(user_id, stat_date)`, `applied_trip_ids`)
   - `saved_places`, `custom_routes`, `recent_searches`
   - `community_speed_limits` (`geom GEOGRAPHY(Point, 4326)`, `GIST` index, `heading_deg`, `speed_limit_kmh`, `source`, `confidence`)
   - `community_pois` (`geom GEOGRAPHY(Point, 4326)`, `GIST` index, `action_type`, `target_poi_key`, `name`, `name_ascii`, `category`, `address`, `phone`, `opening_hours`, `note`)

## Tiêu chí nghiệm thu
- [ ] `goose up` và `goose down` chạy sạch không lỗi trên PostgreSQL/PostGIS Docker.
"@
    },
    @{
        Title = "[B3] Cấu hình sqlc & Viết SQL PostGIS Queries (Spatial GIST Index) + Integration Tests"
        Labels = @("track: backend", "zero-hardcode", "priority: p1")
        Body = @"
## Mục tiêu
Viết toàn bộ truy vấn SQL & PostGIS trong `sql/queries/*.sql` và dùng **`sqlc`** sinh mã Go type-safe (`pgx/v5`), cấm hoàn toàn việc ghép chuỗi SQL trong code Go.

## Phạm vi công việc
1. Tạo `backend/sqlc.yaml` target `pgx/v5`.
2. Viết queries cho: `users.sql`, `trips.sql` (upsert idempotent + update `daily_stats`), `user_data.sql` (`saved_places`, `custom_routes`, `recent_searches`), `community_speed_limits.sql` (upsert + `ST_DWithin` spatial cluster query), `community_pois.sql` (upsert + `ST_DWithin` spatial query).
3. Viết integration tests chạy trên PostGIS test DB kiểm chứng `ST_DWithin` và idempotency.

## Tiêu chí nghiệm thu
- [ ] `sqlc generate` không sinh cảnh báo; 0 câu SQL viết tay trong `internal/handler` hay `internal/service`.
"@
    },
    @{
        Title = "[B4] Auth Module: Xác thực Google ID Token, JWT Access/Refresh & Nâng cấp dữ liệu Guest"
        Labels = @("track: backend", "priority: p1")
        Body = @"
## Mục tiêu
Xây dựng xác thực bảo mật, gọn nhẹ cho ứng dụng di động (không phụ thuộc Firebase Auth).

## Phạm vi công việc
1. `POST /v1/auth/google`: xác thực Google ID Token (`google.golang.org/api/idtoken` với `cfg.GoogleClientID`), tự tạo hoặc cập nhật `users` trong Postgres.
2. Cấp JWT Access Token (ngắn hạn, HS256/EdDSA từ `cfg.JWTSecret`) + Refresh Token (`POST /v1/auth/refresh`, `POST /v1/auth/logout`).
3. Middleware `RequireAuth` gắn `userID` vào `context.Context`; trả `ERR_UNAUTHORIZED` / `ERR_TOKEN_EXPIRED` khi không hợp lệ.

## Tiêu chí nghiệm thu
- [ ] Unit tests kiểm tra token hợp lệ, hết hạn, sai chữ ký và refresh flow pass 100%.
"@
    },
    @{
        Title = "[B5] Sync API Chuyến đi & Thống kê ngày (POST /v1/sync/trips, GET /v1/trips, Idempotent Transaction)"
        Labels = @("track: backend", "priority: p1")
        Body = @"
## Mục tiêu
Đồng bộ batch chuyến đi từ Android `WorkManager` lên PostgreSQL trong transaction idempotent và tự động cộng dồn thống kê theo ngày (`daily_stats`).

## Phạm vi công việc
1. `POST /v1/sync/trips`: nhận mảng tối đa 100 chuyến đi/batch, validate dữ liệu, upsert `trips` và cập nhật `daily_stats` trong cùng 1 transaction (không cộng trùng khi client retry nhờ kiểm tra `applied_trip_ids`).
2. `GET /v1/trips` (phân trang cursor/offset) và `GET /v1/stats/daily`.

## Đối chiếu từ S-Map V1
- `S-Map/lib/services/firebase_firestore_service.dart` (`syncTripsBatch`, `updateDailyStats`)

## Tiêu chí nghiệm thu
- [ ] Gửi lại cùng 1 batch 3 lần liên tiếp -> `daily_stats` chỉ cộng đúng 1 lần.
"@
    },
    @{
        Title = "[B6] Sync API Dữ liệu cá nhân (Favorites, Custom Routes, Recent Searches)"
        Labels = @("track: backend", "priority: p2")
        Body = @"
## Mục tiêu
Đồng bộ hai chiều địa điểm yêu thích, lộ trình tự vẽ và lịch sử tìm kiếm gần đây để người dùng đổi máy hoặc cài lại app không mất dữ liệu.

## Phạm vi công việc
1. `POST /v1/sync/favorites`, `GET /v1/favorites`, `DELETE /v1/favorites/{poiKey}`.
2. `POST /v1/sync/custom-routes`, `GET /v1/custom-routes`, `DELETE /v1/custom-routes/{id}`.
3. `POST /v1/sync/recent-searches`, `GET /v1/recent-searches`.

## Đối chiếu từ S-Map V1
- `S-Map/lib/services/favorites_service.dart`, `custom_route_service.dart`, `recent_search_service.dart`

## Tiêu chí nghiệm thu
- [ ] Kiểm soát chặt quyền sở hữu `user_id` từ JWT; user A tuyệt đối không đọc/xóa được dữ liệu của user B.
"@
    },
    @{
        Title = "[B7] Sync API Giới hạn tốc độ cộng đồng (POST /v1/sync/speed-limits, Strict Validation, Zero Media)"
        Labels = @("track: backend", "zero-hardcode", "priority: p1")
        Body = @"
## Mục tiêu
Tiếp nhận batch metadata giới hạn tốc độ (~120 bytes/bản ghi) do người dùng tự điền (`user_manual`) hoặc AI offline (`ai_offline`) gửi lên, khóa chặt schema không nhận ảnh/video.

## Phạm vi công việc
1. `POST /v1/sync/speed-limits`: decode với `DisallowUnknownFields()` + `MaxBytesReader`.
2. Validate chặt: `lat` in `[-90, 90]`, `lon` in `[-180, 180]`, `speedLimitKmh` in `[10, 150]`, `source` in `["user_manual", "ai_offline"]`, `confidence` in `[0, 1]`.
3. Lưu vào `community_speed_limits` với `ST_SetSRID(ST_MakePoint(lon, lat), 4326)::geography`, idempotent theo `(user_id, client_id)`.

## Đối chiếu từ S-Map V1
- `S-Map/firestore.rules` (`community_speed_limits`) & `S-Map/lib/services/firebase_firestore_service.dart`

## Tiêu chí nghiệm thu
- [ ] Payload chứa trường lạ (`image`, `base64`...) hoặc tọa độ sai bị từ chối ngay với HTTP 400 + `ERR_INVALID_PAYLOAD`.
"@
    },
    @{
        Title = "[B8] Sync API Đóng góp/Chỉnh sửa địa điểm (POST /v1/sync/pois, Strict Validation, Zero Media)"
        Labels = @("track: backend", "zero-hardcode", "priority: p1")
        Body = @"
## Mục tiêu
Tiếp nhận batch metadata địa điểm mới thêm (`create`) và chỉnh sửa (`update`) từ cộng đồng lên PostGIS, tuyệt đối không nhận ảnh/video.

## Phạm vi công việc
1. `POST /v1/sync/pois`: decode `DisallowUnknownFields()` + `MaxBytesReader`.
2. Validate chặt: `actionType` in `["create", "update"]`, `name` (1..160 ký tự), `lat`/`lon` hợp lệ, độ dài tối đa cho `address`, `phone`, `openingHours`, `note`; bắt buộc `targetPoiKey` khi `actionType == "update"`.
3. Upsert vào `community_pois` với `GEOGRAPHY(Point, 4326)`, idempotent theo `(user_id, client_id)`.

## Đối chiếu từ S-Map V1
- `S-Map/firestore.rules` (`community_pois`)

## Tiêu chí nghiệm thu
- [ ] Unit tests kiểm tra đủ case `create`, `update`, trường lạ, tên quá dài và tọa độ ngoài miền pass 100%.
"@
    },
    @{
        Title = "[B9] PostGIS Consensus Job (ST_DWithin 30m/35m, hướng ±45°, trọng số user_manual > ai_offline) & Xuất SQLite community_overlay.db"
        Labels = @("track: backend", "zero-hardcode", "priority: p1")
        Body = @"
## Mục tiêu
Tự động hóa hoàn toàn việc tổng hợp dữ liệu đồng thuận từ PostGIS và xuất thẳng ra file SQLite siêu nhẹ **`community_overlay.db`** (~2-5 MB) có đầy đủ chỉ mục R\*Tree để app Android tải về.

## Phạm vi công việc
1. `cmd/consensus/main.go` đọc tham số từ `ConsensusConfig` (env, 0 magic numbers):
   - Gom cụm `community_speed_limits` bán kính `<= 30m`, góc hướng `± 45°`, trọng số `user_manual (2.0) > ai_offline (1.0)`, yêu cầu `>= min_unique_users` & đồng thuận `>= 0.65`.
   - Gom cụm `community_pois` theo `target_poi_key` (cho `update`) và bán kính `<= 35m` + tên ASCII tương đồng `>= 0.72` (cho `create`), chống spam đa tài khoản.
2. `internal/overlay/builder.go`: tạo file `community_overlay.db` (`overlay_meta`, `traffic_hazards` + R\*Tree, `speed_limit_signs` + R\*Tree, `overlay_pois` + R\*Tree) và tính SHA-256.

## Đối chiếu từ S-Map V1
- `S-Map/data-pipeline/aggregate_community_speed_limits.py`, `aggregate_community_pois.py`, `build_community_overlay.py`

## Tiêu chí nghiệm thu
- [ ] Integration test chạy consensus -> tạo `community_overlay.db` -> truy vấn R\*Tree trả đúng bản ghi đồng thuận và loại bỏ spam 1 người.
"@
    },
    @{
        Title = "[B10] Cloudflare R2 Storage Client & Endpoint GET /v1/maps/manifest (Version, SHA-256, Delta URL)"
        Labels = @("track: backend", "zero-hardcode", "priority: p2")
        Body = @"
## Mục tiêu
Phân phối gói bản đồ nền (`vietnam.zip`, ~964 MB) và gói bổ sung siêu nhẹ (`community_overlay.db`, ~2-5 MB) qua **Cloudflare R2** (egress $0) kèm manifest kiểm tra cập nhật tự động.

## Phạm vi công việc
1. `internal/storage/r2.go` (AWS SDK v2 S3-compatible): upload `community_overlay.db` và `manifest.json` lên Cloudflare R2 từ config env.
2. `GET /v1/maps/manifest`: trả JSON gồm thông tin `base_pack` (`version`, `size_bytes`, `sha256`, `url`) và `overlay_pack` (`version`, `size_bytes`, `sha256`, `url`, `built_at`, `counts`).
3. Kết nối `cmd/consensus` sau khi build xong `community_overlay.db` tự upload lên R2 và cập nhật manifest.

## Tiêu chí nghiệm thu
- [ ] App Android gọi `GET /v1/maps/manifest` nhận đúng version/SHA-256/URL để tải delta ~2-5 MB khi có bản mới.
- [ ] 0 hardcode bucket/endpoint/credentials trong code Go.
"@
    }
)

Write-Host "=== 3. Creating $($issues.Count) micro-issues on $Repo ===" -ForegroundColor Cyan
$created = 0
$skipped = 0

foreach ($issue in $issues) {
    if ($existingTitles.ContainsKey($issue.Title)) {
        Write-Host "[SKIP] Already exists: $($issue.Title)" -ForegroundColor Yellow
        $skipped++
        continue
    }

    $argsList = @("issue", "create", "-R", $Repo, "--title", $issue.Title, "--body-file", "-")
    foreach ($l in $issue.Labels) {
        $argsList += @("--label", $l)
    }

    $url = $issue.Body | & gh @argsList
    if ($LASTEXITCODE -ne 0) {
        Write-Error "Failed to create issue: $($issue.Title)"
        exit 1
    }
    Write-Host "[OK] $url  |  $($issue.Title)" -ForegroundColor Green
    $created++
    Start-Sleep -Milliseconds 350
}

Write-Host "=== DONE: Created=$created, Skipped=$skipped, Total=$($issues.Count) ===" -ForegroundColor Cyan
