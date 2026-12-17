# S-Map V2 — Android Native (`android/`)

Module Android Native (Kotlin + Jetpack Compose + Liquid Glass UI).

Các lệnh kiểm tra chạy từ thư mục này:

```powershell
.\gradlew.bat ktlintCheck detekt lintDebug testDebugUnitTest
```

## Build flavors

Copy `.env.example` ở thư mục gốc thành `.env.dev`, `.env.sta` và `.env.pro`, sau
đó đặt URL API/manifest và Google Web Client ID tương ứng. BuildConfig được sinh
riêng theo flavor; không đưa thông tin thật vào Git.

```powershell
.\gradlew.bat assembleDevDebug assembleProRelease
```

Tham khảo quy chuẩn bắt buộc:
- `../.agents/AGENTS.md`
- `../.agents/skills/liquid-glass-compose/SKILL.md`
- `../.agents/skills/android-native-smap/SKILL.md`
