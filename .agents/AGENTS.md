# S-Map V2 — Development Rules & AI Engineering Contract

> **BẮT BUỘC:** Luôn trả lời bằng tiếng Việt. Tuân thủ nghiêm ngặt toàn bộ quy tắc kiến trúc, Liquid Glass UI và Zero-Hardcode dưới đây.
IMPORTANT: When applicable, prefer using android-studio-index MCP tools for code navigation and refactoring.
---

## 1. Chiến lược chuyển đổi (Migration Strategy)
- **Foundation-First + Vertical Slice:** Dựng xong toàn bộ lớp nền (`F1` → `F4`) trước, sau đó chuyển đổi theo từng **tính năng khép kín** (`Model → Data → ViewModel/Service → UI/Handler → Unit Test → Parity Check`).
- **CẤM dịch 1-1 theo file/thư mục** từ repo Flutter cũ (`c:\Nhat Nam\s-map\S-Map`). Repo Flutter cũ chỉ dùng làm **nguồn đối chiếu read-only**, tuyệt đối không chỉnh sửa vào repo cũ.
- Trước khi bắt tay code mỗi Vertical Slice, **BẮT BUỘC** đọc skill tương ứng trong `.agents/skills/`:
  - UI/Theme Compose: `.agents/skills/liquid-glass-compose/SKILL.md`
  - Android Native: `.agents/skills/android-native-smap/SKILL.md`
  - Go PostGIS Backend: `.agents/skills/go-postgis-backend/SKILL.md`
  - Đối chiếu tính năng từ Flutter cũ: `.agents/skills/migration-parity-check/SKILL.md`

---

## 2. Quy tắc Phân tầng Kiến trúc (Một chiều, KHÔNG ngược)

### A. Android Native (`android/`)
```text
feature:*:ui (Composable) → feature:*:viewmodel (StateFlow) → core:domain (Pure Kotlin)
                                                                       ↑
                                                      core:data (Repositories) → core:database / core:network / native SDK
```
- **Composable UI thuần khai báo (`UI = f(State)`):**
  - CẤM gọi Repository, Database, Network, LocationService hay `try-catch` nghiệp vụ trong Composable.
  - Chỉ nhận `UiState` + lambda callbacks; mọi sự kiện 1 lần (Toast/Snackbar/Navigation) đi qua `SharedFlow<Effect>`.
- **`core:domain` độc lập hoàn toàn:** Pure Kotlin (không import `android.*`, sẵn sàng cho KMP sau này).
- **Interface-First & DI (Hilt):** Mọi Repository/Service đều định nghĩa interface trước, inject qua constructor để Unit Test mock sạch sẽ.

### B. Go Backend (`backend/`)
```text
handler (HTTP/JSON) → service (Business Logic) → repo (sqlc generated) → PostgreSQL/PostGIS & Cloudflare R2
```
- **Handler** chỉ parse request, validate input, gọi `service` và ghi JSON response — **CẤM viết SQL hay business logic trong Handler**.
- **Repository** 100% sinh code từ `sql/queries/*.sql` qua **`sqlc`** — **CẤM ghép chuỗi SQL thủ công**.
- **Error Contract:** API chỉ trả `{"code": "ERR_...", "details": ...}` + HTTP status code chuẩn; **CẤM trả chuỗi thông báo tiếng Việt/Anh hardcode cho user**.

---

## 3. Chính sách Zero-Hardcode tuyệt đối (BẮT BUỘC)

### Frontend (`android/`)
1. **0 Hardcoded UI Strings:** 100% chữ hiển thị qua `stringResource(R.string.*)` (`values/strings.xml` + `values-vi/strings.xml`). Bật Android Lint `HardcodedText = ERROR`.
2. **0 Inline Hex Colors:** CẤM dùng `Color(0xFF...)` bên ngoài `core/designsystem/tokens/ColorTokens.kt` (chặn bằng Detekt).
3. **0 Magic Dimensions / Blur / Radius / Animation:** Mọi `dp`, `sp`, `blurRadius`, `cornerRadius`, `durationMs` phải lấy từ `SMapTheme.spacing`, `SMapTheme.radius`, `SMapTheme.typography`, `SMapTheme.glass`, `SMapTheme.motion`.
4. **0 Hardcoded URL / API Key / Feature Flag:** Lấy 100% từ `BuildConfig` (build flavors `dev` / `sta` / `pro` đọc từ `.env.*`).
5. **0 Magic Navigation / GPS Constants:** Gom toàn bộ ngưỡng (bán kính 45m, góc 45°, cooldown 15s, ngưỡng quá tốc độ +4.5 km/h, auto-recenter 8s) vào `core/common/NavigationConfig.kt`.

### Backend (`backend/`)
1. **0 Hardcoded Config / Secrets / URLs / Buckets:** Load 100% qua `internal/config/config.go` (`caarlos0/env`), **fail-fast** ngay khi start nếu thiếu biến bắt buộc.
2. **0 Inline SQL Strings:** 100% query nằm trong `sql/queries/*.sql` (PostGIS) và generate bằng `sqlc`.
3. **0 Magic Consensus / Rate-Limit Numbers:** Đưa vào `ConsensusConfig` & `RateLimitConfig` có thể override qua biến môi trường.

---

## 4. Verification Gate & Git Workflow (BẮT BUỘC)
- **KHÔNG BAO GIỜ push thẳng lên `main`.**
- Quy trình mỗi issue:
  1. `git checkout main; git pull origin main`
  2. `git checkout -b feat/issue-<N>-<short-desc>`
  3. Code + viết unit tests.
  4. Chạy full kiểm chứng trước khi tạo PR:
     - **Android:** `./gradlew ktlintCheck detekt lintDebug testDebugUnitTest` (0 errors/warnings, 100% pass).
     - **Go Backend:** `sqlc generate; golangci-lint run; go test -race ./...` (0 issues, 100% pass).
     - **Python Pipeline:** `python -m unittest discover -s data-pipeline -p "test_*.py" -v` (100% pass).
  5. `git push -u origin feat/issue-<N>-<short-desc>` → `gh pr create --base main --body "Closes #<N>..."` → squash merge.

---

## 5. Phân công Multi-Agent & Ranh giới Thư mục (BẮT BUỘC)
Dự án chạy song song 2 Agent theo [docs/AGENT_WORK_SPLIT.md](../docs/AGENT_WORK_SPLIT.md):
- **Agent 1 (Backend, Data Pipeline & Android Core Engines):** sở hữu `backend/`, `data-pipeline/`, và `android/core/{domain,database,data,routing,navigation,location,ai,sync}/` (`#4`, `#6`, `#7`, `#8`, `#13` engine, `#15`, `#16` engine, `#19`, `#22`, `#33`, `#34`, `#36`).
- **Agent 2 (Android UI — Jetpack Compose Liquid Glass):** sở hữu `android/app/`, `android/core/designsystem/`, và `android/feature/*` (`#5`, `#9`, `#10` UI, `#11`, `#12`, `#14`, `#17`, `#18`, `#20`, `#21`, `#35`).
- **Tránh xung đột:** Luôn `git pull origin main` trước khi tạo nhánh; chỉ append tối thiểu vào `android/settings.gradle.kts` & `android/gradle/libs.versions.toml`; áp dụng **Contract-First** (UI không tự viết lại thuật toán lõi).
