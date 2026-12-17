---
name: android-native-smap
description: Kiến trúc và quy chuẩn lập trình Android Native (Kotlin, Jetpack Compose, Hilt, Room, MapLibre Native, GraphHopper, CameraX + ONNX, WorkManager) cho S-Map V2.
---

# Android Native Architecture Skill (S-Map V2)

## 1. Cấu trúc Multi-Module (`android/`)
```text
android/
├── app/                     # Entry point, MainActivity, NavHost, Hilt Application, Flavors (dev/sta/pro)
├── core/
│   ├── common/              # Coroutines dispatchers, NavigationConfig, AppResult, Date/Format helpers
│   ├── designsystem/        # Liquid Glass Theme, Tokens, Components, Font Montserrat, Strings i18n
│   ├── domain/              # Pure Kotlin Models, Repository Interfaces, Pure Engines (TurnByTurn, OffRoute, Reroute, SpeedAlert, HazardMatcher)
│   ├── database/            # Room DB (User data) + Bundled SQLite FTS5/R*Tree (vietnam_poi.db + community_overlay.db)
│   ├── network/             # Retrofit/Ktor + OkHttp Auth Interceptor + ErrorCode mapper + R2 Download Manager
│   └── data/                # Repository Implementations + WorkManager Sync Workers
└── feature/
    ├── map/                 # MapLibre Native Canvas, 3D Camera Controller, Compass, Offline Map Gate
    ├── search/              # Offline FTS5 Search, Voice Search, Category Chips, Viewport Search
    ├── routing/             # GraphHopper Native Engine, Route Preview, Alternative Routes, Custom Route Drawing
    ├── navigation/          # Fused 1Hz Location, ForegroundService, Navigation HUD, TTS, Speedometer, AI CameraX/ONNX Fallback, Dev GPS Dock
    ├── contribution/        # Add/Edit POI Sheet, One-Tap Speed Limit Picker
    ├── activity/            # Trip History, Route Detail Legs, Daily Stats Charts
    └── settings/            # Guest/Google Auth, Theme, Voice & AI Camera Toggles, Offline Regions
```

## 2. State Management (MVI với StateFlow)
- Mỗi màn hình / feature dùng **1 immutable `UiState` data class duy nhất** (tương đương Single Class State Pattern):
  - `val uiState: StateFlow<XxxUiState>`
  - `val effects: SharedFlow<XxxEffect>` cho sự kiện 1 lần (Snackbar, Navigation, Haptic).
- Composable collect bằng `collectAsStateWithLifecycle()`.
- **CẤM** giữ `MapLibreMap`, `Context`, `TextToSpeech` hay `LocationCallback` trực tiếp trong `UiState`.

## 3. Native Engines & Quy tắc Hiệu năng
1. **MapLibre Native Android (`org.maplibre.gl:android-sdk`):**
   - Dùng trực tiếp `MapView` trong `AndroidView` (không còn Flutter PlatformView overhead).
   - Giữ cơ chế không để native tracking dismissal tự tắt follow khi đang dẫn đường; chỉ nhả follow khi người dùng kéo tay vượt ngưỡng `>= 16dp` và tự auto-recenter sau `8s`.
2. **GraphHopper JVM (`com.graphhopper:graphhopper-core`):**
   - Di trú trực tiếp logic `DefaultGraphHopperEngineFactory` & `roadEnvironment` (`TUNNEL`, `BRIDGE`, `FERRY`) từ repo Flutter cũ `S-Map/android/app/src/main/kotlin/com/vnsmap/app/routing/`.
   - Chạy tính đường trên `Dispatchers.Default` / dedicated single-thread pool, KHÔNG bao giờ chạy trên Main thread.
3. **Offline SQLite FTS5 + R\*Tree:**
   - Dùng `io.requery:sqlite-android` (hoặc bundled SQLite) để đảm bảo **FTS5 và R\*Tree** hoạt động 100% trên mọi hãng Android OEM (Xiaomi, Samsung, Oppo, Vivo).
   - Đọc song song `vietnam_poi.db` (964 MB base) và `community_overlay.db` (~2–5 MB delta).
4. **Location 1Hz + Foreground Service:**
   - Android `FusedLocationProviderClient` ở `1000ms` (1Hz) + lọc rác 3 quy tắc + chiếu polyline (KHÔNG dùng Kalman gây trễ).
   - Lọc bỏ góc giả `bearing == 0.0f` khi `speed < 1.5 m/s`.
5. **Offline AI Speed-Sign Fallback (`CameraX` + `ONNX Runtime Mobile`):**
   - `CameraX ImageAnalysis` với `STRATEGY_KEEP_ONLY_LATEST`, throttle `2–3 FPS`, xử lý YUV zero-copy trên background executor, **0 disk I/O (không bao giờ lưu ảnh)**.
   - Chỉ kích hoạt khi: (a) User bật công tắc trong Cài đặt (mặc định TẮT), VÀ (b) đoạn đường chưa có tốc độ từ User Local hay OSM `maxspeed`.

## 4. Verification Commands (BẮT BUỘC trước mỗi PR)
```powershell
Set-Location "c:\Nhat Nam\s-map\S-Map-V2\android"
.\gradlew.bat ktlintCheck detekt lintDebug testDebugUnitTest
```
Mọi PR chỉ được merge khi **0 ktlint issues, 0 detekt issues, 0 Android Lint errors (bao gồm `HardcodedText`), 100% unit tests pass**.
