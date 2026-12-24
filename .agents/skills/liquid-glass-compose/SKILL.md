---
name: liquid-glass-compose
description: Quy chuẩn thiết kế và triển khai Liquid Glass UI trên Jetpack Compose cho S-Map V2, đồng bộ với kiến trúc Haze core, LocalLiquidGlassBackdrop, token màu/kính trong core:designsystem và hiệu năng MapLibre.
---

# Liquid Glass UI — S-Map V2

Thiết kế Liquid Glass theo hình tham chiếu: một bề mặt capsule/card bán trong suốt, các lựa chọn cùng nằm trong capsule và lựa chọn hiện tại nổi bật bằng lớp kính sáng hơn, viền khúc xạ mảnh. Cảm giác phải trong, nhẹ và phẳng; không biến lựa chọn thành một nút đặc, tối hoặc lồi.

Tham khảo ý tưởng và giới hạn kỹ thuật: *Liquid Glass on the Web* (https://blog.master.dev/liquid-glass-on-the-web/). Các kỹ thuật SVG displacement trên web **không tự động áp dụng được cho Compose**. Chỉ triển khai hiệu ứng mà Android stack hiện có hỗ trợ ổn định; không quảng bá tint/blur thành refraction thực.

## Ngôn ngữ thị giác

- **Bề mặt nền**: Dùng tint kính trong suốt vừa đủ để thấy rõ độ nhòe của nền phía sau, tránh kiểu "đục sữa" (alpha quá dày) hoặc bệt màu (`blurRadius` quá lớn). Nếu đặt trên bản đồ, bảo đảm nội dung và chữ vẫn đọc được ở cả vùng sáng lẫn tối.
- **Root background**: Ở cả Light và Dark theme, khóa đồng bộ màu nền root/Scaffold/status bar (`SMapTheme.colors.surface`) để không lộ dải nền sáng dưới lớp kính tối.
- **Lựa chọn đang hoạt động**: Tạo một lớp fill đồng đều, sáng hơn hoặc tách biệt vừa đủ với capsule nền; thêm viền specular mảnh, dịu. Dùng gradient tuyến tính nhẹ trên viền (`topLeft` sáng → `bottomRight` mờ), **không** dùng radial gradient sáng tập trung giữa nút.
- **Trạng thái chưa chọn**: Không vẽ viền riêng quanh từng lựa chọn. Giữ nền trong suốt; phân biệt bằng nội dung, khoảng cách và semantics.
- **Độ nổi**: Không thêm shadow/inner shadow hoặc scale lớn riêng cho selection khiến nó trông phồng/lồi. Shadow mềm chỉ dành cho bề mặt nổi tổng thể và phải cắt rỗng phần ruột (`ClipOp.Difference`) để bóng không loang làm xỉn mặt kính.
- **Đồng bộ Input & bo góc**: Các ô nhập liệu (như Search, tìm tỉnh) dùng chung `LiquidGlassSurface(shape = SMapTheme.radius.input)` thay vì `OutlinedTextField` góc vuông viền cứng.
- **Motion**: Nếu có animation đổi lựa chọn, ưu tiên chuyển fill/viền mềm và shape morph nhẹ. Không dùng spring nảy hoặc phóng to. Tôn trọng `Reduce Motion` nếu hệ thống bật.

## Biến thể: Regular và Clear

- **Regular (mặc định)**: Ưu tiên legibility; dùng cho control, HUD, search, bottom navigation đặt trên bản đồ.
- **Clear**: Trong hơn, dùng trên nền media/wallpaper giàu màu; **bắt buộc** có dimming layer khi nền phía sau sáng để giữ contrast. Không dùng clear cho control trên bản đồ có mật độ nền thay đổi liên tục.

Không trộn `regular` và `clear` trong cùng một control group.

## Kiến trúc triển khai chuẩn trong S-Map V2 (Haze Core)

Hiện tại S-Map V2 dùng **Haze core (`hazeSource` / `hazeEffect`)** qua wrapper trong `core:designsystem`. Không tự ý thêm dependency `haze-glass` hoặc trộn `haze-glass` với `hazeEffect` khi chưa có quyết định nâng cấp toàn dự án.

### 1. Kiến trúc 2 `HazeState` + `LocalLiquidGlassBackdrop`

Haze **không cho phép** một composable vừa nằm bên trong `hazeSource(state)` vừa gọi `hazeEffect(state)` trên cùng một `HazeState` (gây vòng lặp hoặc mất blur). Vì vậy bắt buộc tách 2 nguồn:

- **`backdropHaze` (nền/logo/wallpaper)**: Chỉ gắn `Modifier.hazeSource(backdropHaze)` lên lớp nền phía sau `content` (hoặc dùng `homeMap.backdrop` từ MapLibre `textureMode(true)` khi đang ở Home). Cung cấp mặc định qua `CompositionLocalProvider(LocalLiquidGlassBackdrop provides glassBackdrop)` cho toàn bộ Card, Input và Overlay Sheet.
- **`haze` (nội dung cuộn)**: Gắn `Modifier.hazeSource(haze)` lên `Box` bọc toàn bộ nội dung màn hình (trừ Home khi đang dùng MapLibre source) và **truyền tường minh** `hazeState = haze` cho `SMapBottomBar`. Nhờ vậy Bottom Bar blur được cả chữ/card đang cuộn phía dưới mà không đụng vòng lặp với `backdropHaze`.

### 2. Thứ tự `Modifier` & xử lý Shadow chuẩn trong `LiquidGlassSurface`

```kotlin
val backdrop = hazeState ?: LocalLiquidGlassBackdrop.current
val blurEnabled = backdrop != null &&
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
    !isCameraMovingFast

val hazeModifier = if (blurEnabled) {
    Modifier.hazeEffect(state = backdrop) {
        backgroundColor = colors.glassFallback
        tints = listOf(HazeTint(fill))
        blurRadius = glass.blurRadius
        noiseFactor = 0f // giữ mặt kính trong kiểu liquid, tránh nhám đục
    }
} else {
    Modifier.background(fill, shape)
}

Box(modifier = modifier) {
    // 1. Lớp shadow tách riêng với ClipOp.Difference (nếu shadowAlpha > 0f)
    // 2. Lớp kính: bắt buộc đúng thứ tự clip -> hazeEffect -> border
    Box(
        Modifier
            .matchParentSize()
            .clip(shape)
            .then(hazeModifier)
            .border(BorderStroke(glass.borderWidth, liquidGlassRim()), shape)
    )
    // 3. Nội dung
    content()
}
```

### 3. Tint, ranh giới Window và fallback

- `blurRadius` tham chiếu từ `11.dp` đến `15.dp`. Giá trị hiện tại là `11.dp` cho Light và `12.dp` cho Dark.
- `noiseFactor` mặc định là `0f`. Giữ trong khoảng `0f`–`0.02f` nếu cần tinh chỉnh.
- Alpha tham chiếu cho `glassSurface` là `0.28f`–`0.40f` với tint trắng ở Light và `0.22f`–`0.30f` với tint tối sâu ở Dark.
- Ưu tiên đặt nguồn và lớp kính trong cùng Android Window. Với Dialog hoặc ModalBottomSheet có Window riêng, kiểm tra blur trên thiết bị. Nếu không lấy được backdrop, dùng overlay trong cùng Window hoặc fallback đủ đục theo `sheetTintAlpha`.
- Khi thiếu backdrop, API dưới 31 hoặc camera di chuyển nhanh, wrapper dùng `Modifier.background(fill, shape)`. Map overlay dùng `glassFallback` với `mapFallbackAlpha`, sheet dùng `glassFallback` với `sheetTintAlpha`, còn bề mặt thường dùng `glassSurface`. Xử lý yêu cầu giảm độ trong suốt tại wrapper. Kiểm tra phiên bản Android tập trung ở design system.

## Lộ trình nâng cấp refraction

Chỉ cân nhắc nâng cấp khi kiểm tra trên thiết bị thật cho thấy Haze core chưa đủ cho một bề mặt nổi chính, ví dụ banner chỉ đường.

| Phương án | Hiệu ứng | Điều kiện và phạm vi |
| --- | --- | --- |
| Haze core (`hazeEffect`) | Blur và viền specular | Mặc định của S-Map V2. Wrapper bật blur từ API 31. |
| Haze 2.1+ (`haze-glass`) | Refraction cơ bản | Cân nhắc khi có quyết định chuyển đổi toàn dự án. |
| AGSL `RuntimeShader` | Refraction với IOR, bevel và tán sắc | API 33+. Dành cho bề mặt lớn, đơn lẻ. |

## Hiệu năng MapLibre

- Trên Home có bản đồ, chỉ bật `textureMode(true)` và `hazeSource` khi API từ 31 và có `HazeState`.
- Truyền `isCameraMovingFast` để tạm tắt blur khi người dùng pan hoặc zoom nhanh.
- Dành blur cho các bề mặt chính như ô tìm kiếm, banner chỉ đường, ETA pill, POI card, settings card, đồng hồ tốc độ và Bottom Bar.
- Hạn chế blur riêng trên chip, segment, icon nhỏ và item lặp trong `LazyRow` hoặc `LazyColumn`. Dùng `LiquidGlassSelectionSurface` cho fill và viền của trạng thái chọn để tránh lồng bề mặt kính.

## Token và component chuẩn

Lấy màu, alpha, blur, viền, khoảng cách, bo góc và motion từ `SMapTheme` trong `core:designsystem`. Đặt giá trị trong token thay vì rải literal `Color(0x...)`, `.dp`, `.sp` và alpha trong feature.

- `LiquidGlassSurface` dùng cho card, input và HUD. Wrapper đọc `LocalLiquidGlassBackdrop` khi điểm gọi thiếu `hazeState`.
- `LiquidGlassPill` dùng cho Bottom Bar, ETA và nhóm điều khiển.
- `LiquidGlassSelectionSurface` vẽ fill và viền cho lựa chọn đang hoạt động.
- `LiquidGlassIconButton` dùng cho nút icon tròn trên bản đồ.
- `LiquidGlassBottomSheet` cung cấp sheet theo theme và drag handle.
- Nút hành động thông thường như Submit, Start và Back dùng trạng thái nhấn hoặc vô hiệu hóa phù hợp.

## Accessibility

- Dùng semantics `selectable` hoặc `toggleable` cùng `Role` phù hợp. Vùng chạm tối thiểu `48.dp`.
- Biểu đạt trạng thái chọn bằng label, icon hoặc role rõ ràng bên cạnh màu.
- Kiểm tra tương phản thực trên nền Light, Dark và MapOverlay.
- Kiểm tra fallback với Reduce Transparency, Increase Contrast, Reduce Motion và Dynamic Type.

## Checklist

- [ ] `SMapBottomBar` nhận `hazeState = haze` để blur nội dung cuộn. Card, input và overlay dùng `LocalLiquidGlassBackdrop` lấy nền/logo hoặc MapLibre.
- [ ] Shadow dùng lớp riêng với `ClipOp.Difference`. Lớp kính theo thứ tự `.clip(shape)` → `.hazeEffect(...)` với `noiseFactor = 0f` → `.border(...)`.
- [ ] Sheet hoặc dialog khác Window dùng fallback đủ rõ khi thiếu backdrop.
- [ ] Chỉ lựa chọn hiện tại có fill và viền chọn. Trạng thái chọn dùng `LiquidGlassSelectionSurface`.
- [ ] Nền root, Scaffold và vùng status bar đồng bộ với theme.
- [ ] Ô tìm kiếm và input dùng `LiquidGlassSurface(shape = SMapTheme.radius.input)`.
- [ ] Giá trị thiết kế lấy từ token. Kiểm tra API nằm trong wrapper.
- [ ] Blur tự tắt khi camera di chuyển nhanh hoặc thiết bị thiếu hỗ trợ. Fallback giữ đủ tương phản.
- [ ] Đã kiểm tra tương phản trên Light, Dark và MapOverlay cùng các tùy chọn accessibility.
