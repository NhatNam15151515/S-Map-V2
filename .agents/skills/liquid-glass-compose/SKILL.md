---
name: liquid-glass-compose
description: Quy chuẩn thiết kế và triển khai Liquid Glass UI trên Jetpack Compose cho S-Map V2, đảm bảo độ tương phản cao trên nền bản đồ MapLibre 60fps và tuân thủ 100% Zero-Hardcode.
---

# Liquid Glass Design System Skill (Jetpack Compose)

## 1. Bản chất thẩm mỹ Liquid Glass
Hiệu ứng **Liquid Glass** (kính lỏng pha lê) không phải là làm mờ đục phẳng thông thường, mà gồm **4 lớp cấu thành đồng bộ**:
1. **Backdrop Blur (Khúc xạ nền):** Làm mờ nội dung bản đồ / ảnh phía sau qua **Haze (`dev.chrisbanes.haze`)** hoặc `RenderEffect.createBlurEffect` trên Android 12+ (API 31+).
2. **Adaptive Frosted Tint:** Lớp phủ bán trong suốt tinh chỉnh theo `Light` / `Dark` / `MapOverlay` để chữ & icon luôn đạt chuẩn tương phản WCAG AA (>= 4.5:1) bất kể phía dưới là nền đường trắng, công viên xanh hay bản đồ tối.
3. **Specular Rim Border (Viền ánh sáng khúc xạ):** Stroke `1.dp` dùng `Brush.linearGradient` sáng ở góc trên-trái (highlight) → mờ dần sang cạnh dưới-phải, tạo chiều sâu thủy tinh nổi khối.
4. **Soft Ambient Shadow:** Đổ bóng mềm để tách cụm HUD / Search Bar / Bottom Pill khỏi mặt bản đồ mà không gây nặng nề.

---

## 2. Bảo vệ 60fps cho MapLibre Native (CỰC KỲ QUAN TRỌNG)
Bản đồ MapLibre render liên tục ở 60fps. Nếu lạm dụng real-time backdrop blur lên quá nhiều node cùng lúc sẽ gây rớt frame trên máy Android tầm trung:
- **Quy tắc số 1:** Chỉ áp dụng real-time Haze blur cho các bề mặt nổi chính (`SearchBar`, `TurnBanner`, `BottomEtaPill`, `PoiQuickCard`, `Speedometer`, `BottomNavBar`).
- **Quy tắc số 2 (Auto-Fallback):**
  - Trên Android < 12 (API < 31) hoặc khi `isCameraMovingFast == true` (tùy chọn giảm tải): tự động hạ `blurEnabled = false` và chuyển sang `fallbackSurfaceAlpha` cao hơn một chút (frosted translucent) để giữ **60fps ổn định 100%**.
- **Quy tắc số 3:** Không lồng `LiquidGlassSurface` bên trong một `LiquidGlassSurface` khác (tránh double-blur pass).

---

## 3. Hệ thống Tokens Bắt buộc (`core:designsystem`)
Tuyệt đối **KHÔNG** viết `Color(0xFF...)`, `16.dp`, `20.dp` blur trực tiếp trong màn hình feature. Mọi giá trị đều lấy qua `SMapTheme`:

```kotlin
// Truy cập chuẩn trong mọi Composable:
val colors = SMapTheme.colors
val glass = SMapTheme.glass
val spacing = SMapTheme.spacing
val radius = SMapTheme.radius
val typography = SMapTheme.typography
```

### Bảng Glass Tokens (`GlassTokens.kt`)
| Token | Light Mode (Map Sáng) | Dark Mode (Map Tối) | Mục đích |
| :--- | :--- | :--- | :--- |
| `blurRadius` | `20.dp` | `22.dp` | Bán kính làm mờ nền chuẩn |
| `surfaceTintAlpha` | `0.62f` | `0.58f` | Độ phủ tint trên Android 12+ (có blur) |
| `fallbackTintAlpha` | `0.86f` | `0.84f` | Độ phủ tint khi fallback (API < 31 / low-power) |
| `specularTopLeftAlpha` | `0.65f` | `0.38f` | Highlight viền kính góc trên-trái |
| `specularBottomRightAlpha` | `0.18f` | `0.10f` | Viền kính góc dưới-phải |
| `borderWidth` | `1.dp` | `1.dp` | Độ dày viền khúc xạ |
| `pillCornerRadius` | `999.dp` | `999.dp` | Bo tròn viên thuốc (Search Bar, ETA Pill, Chips) |
| `cardCornerRadius` | `24.dp` | `24.dp` | Bo tròn thẻ nổi (Quick Card, Bottom Sheet) |

---

## 4. Bộ Component Chuẩn Phải Tái Sử Dụng
Mọi màn hình feature chỉ được dùng các component chuẩn từ `core:designsystem`:
- `LiquidGlassSurface`: Bề mặt kính lỏng cơ sở (nhận `hazeState`, `shape`, `tone`).
- `LiquidGlassPill`: Dạng viên thuốc cho Search Bar, Turn ETA Pill, Dev GPS Dock, Category Chip.
- `LiquidGlassIconButton`: Nút tròn kính lỏng cho cụm điều khiển bản đồ (La bàn, Lớp bản đồ, Zoom, Định vị, Thêm địa điểm).
- `LiquidGlassBottomSheet`: Sheet trượt bo tròn trên đỉnh có drag handle kính mờ cho Explore, Search Results, POI Form, Route Preview.

## 5. Checklist Review trước khi tạo PR UI
- [ ] Có Preview cả **Light Mode** và **Dark Mode** trên nền bản đồ mô phỏng.
- [ ] **0** `Color(0x...)` inline ngoài `ColorTokens.kt`.
- [ ] **0** chuỗi text hardcode (100% `stringResource(R.string.*)`).
- [ ] **0** `dp`/`sp` magic number ngoài `SpacingTokens`/`RadiusTokens`/`TypographyTokens`.
- [ ] Không lồng glass-in-glass; đã kiểm tra fallback mượt khi `hazeState == null`.
