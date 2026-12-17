# Quy Chuẩn Zero-Hardcode Tuyệt Đối (S-Map V2)

Tài liệu này định nghĩa các ràng buộc bắt buộc để **không bao giờ lọt hardcode** vào cả Frontend Android lẫn Backend Go, và cách tự động chặn lỗi ngay tại bước lint/CI.

---

## 1. Frontend Android (`android/`)

| Hạng mục | CẤM (Vi phạm) | BẮT BUỘC (Chuẩn) | Công cụ tự động chặn |
| :--- | :--- | :--- | :--- |
| Chuỗi UI (Text, Label, Hint, Error, ContentDescription) | `Text("Tìm kiếm ở đây")` | `Text(stringResource(R.string.search_placeholder))` | Android Lint `HardcodedText = ERROR` |
| Màu sắc | `Color(0xFFFF3B30)` trong Composable | `SMapTheme.colors.danger` (chỉ định nghĩa hex trong `ColorTokens.kt`) | Detekt custom rule + PR review |
| Kích thước, Padding, Corner Radius | `padding(16.dp)`, `RoundedCornerShape(24.dp)` | `SMapTheme.spacing.md`, `SMapTheme.radius.card` | Detekt `MagicNumber` |
| Hiệu ứng Liquid Glass | `blur(20.dp)`, `copy(alpha = 0.6f)` | `SMapTheme.glass.blurRadius`, `LiquidGlassSurface(...)` | Code review & `liquid-glass-compose` skill |
| Font & TextStyle | `fontSize = 14.sp`, `FontFamily.Default` | `SMapTheme.typography.bodyMedium` (Montserrat) | Detekt + Lint |
| API Base URL, Keys, Feature Flags | `"https://api.smap.vn"` trong code | `BuildConfig.API_BASE_URL` (đọc từ `.env.dev/.sta/.pro`) | Detekt + Env template |
| Ngưỡng GPS, Tốc độ, Reroute | `45.0`, `15000L`, `4.5` rải rác | `NavigationConfig.LOCAL_SPEED_MATCH_RADIUS_M`, `OVERSPEED_DELTA_KMH` | `core:common/NavigationConfig.kt` |

---

## 2. Backend Go (`backend/`)

| Hạng mục | CẤM (Vi phạm) | BẮT BUỘC (Chuẩn) | Công cụ tự động chặn |
| :--- | :--- | :--- | :--- |
| Config, Secrets, Port, DSN, R2 Bucket | `dsn := "postgres://..."` | `cfg.DatabaseURL` từ `internal/config/config.go` (`caarlos0/env`, fail-fast) | `gosec` + `golangci-lint` |
| Câu lệnh SQL | `db.Query("SELECT * FROM ...")` | Viết trong `sql/queries/*.sql` → `sqlc generate` | `sqlc` + PR review |
| Thông báo lỗi trả về client | `{"error": "Tọa độ không hợp lệ"}` | `{"code": "ERR_INVALID_COORDINATES", "field": "lat"}` | `internal/apierr/errors.go` |
| Ngưỡng Consensus & Rate Limit | `30.0`, `0.65`, `100` trong logic | `cfg.Consensus.SpeedRadiusMeters`, `cfg.RateLimit.RequestsPerMin` | `golangci-lint` (`mnd`) |
| Đường dẫn Route & Header | `"/v1/sync/trips"` lặp nhiều chỗ | Hằng số tập trung trong `internal/handler/routes.go` | Code review |
