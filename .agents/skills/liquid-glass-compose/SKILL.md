---
name: liquid-glass-compose
description: Quy chuẩn thiết kế và triển khai Liquid Glass UI trên Jetpack Compose cho S-Map V2, lấy cảm hứng từ segmented control trong ảnh tham chiếu; ưu tiên khúc xạ/viền sáng, trạng thái chọn sáng rõ, tương phản tốt và hiệu năng MapLibre.
---

# Liquid Glass UI — S-Map V2

Thiết kế Liquid Glass theo hình tham chiếu: một bề mặt capsule bán trong suốt, các lựa chọn cùng nằm trong capsule và lựa chọn hiện tại nổi bật bằng lớp kính sáng hơn, viền khúc xạ mảnh. Cảm giác phải trong, nhẹ và phẳng; không biến lựa chọn thành một nút đặc, tối hoặc lồi.

Tham khảo ý tưởng và giới hạn kỹ thuật: [Liquid Glass on the Web](https://blog.master.dev/liquid-glass-on-the-web/). Bài viết minh họa blur, refraction/displacement, highlights và các biến thể khác nhau; không đồng nhất Liquid Glass với `backdrop blur` đơn thuần. Các kỹ thuật SVG displacement trên web không tự động áp dụng được cho Compose. Chỉ triển khai hiệu ứng mà Android stack hiện có hỗ trợ ổn định; không quảng bá tint/blur thành refraction thực.

## Ngôn ngữ thị giác

- **Bề mặt nền:** Dùng tint kính trong suốt, cho phép màu/nội dung nền dịu nhẹ xuyên qua. Nếu đặt trên bản đồ, bảo đảm nội dung và chữ vẫn đọc được ở cả vùng sáng lẫn tối.
- **Lựa chọn đang hoạt động:** Tạo một lớp fill đồng đều, sáng hơn hoặc tách biệt vừa đủ với capsule nền; thêm viền specular mảnh, dịu. Có thể dùng chuyển sắc nhẹ trên viền, không dùng radial gradient sáng tập trung giữa nút.
- **Trạng thái chưa chọn:** Không vẽ viền riêng quanh từng lựa chọn. Giữ nền trong suốt; phân biệt bằng nội dung, khoảng cách và semantics.
- **Độ nổi:** Không thêm shadow/inner shadow hoặc scale lớn riêng cho lựa chọn khiến nó trông phồng/lồi. Shadow mềm chỉ dành cho bề mặt nổi tổng thể khi cần tách khỏi bản đồ.
- **Độ trong:** Không phủ màu đục hoặc xám đen nặng lên selection. Điều chỉnh alpha và màu theo Light/Dark/MapOverlay qua token; không hardcode màu trong feature.
- **Padding và hình dạng:** Nút dạng pill có padding ngang/dọc cân đối quanh icon và label. Nhóm segmented dùng cùng chiều cao; khi thiết kế yêu cầu các segment cân nhau, chia đều chiều rộng thay vì để segment được chọn lớn hơn theo label. Giữ bo góc nhất quán với token.
- **Motion:** Nếu có animation đổi lựa chọn, ưu tiên chuyển fill/viền mềm và shape morph nhẹ. Không dùng spring nảy, phóng to hoặc shadow bật mạnh. Dùng motion token sẵn có.

## Phân biệt blur và refraction

`Haze`/`RenderEffect` làm mờ nền phía sau; đây là **frosting**, không phải distortion/refraction. Dùng haze khi có nguồn nền thật và hiệu ứng mang lại lợi ích thị giác. Không thêm blur giả vào mọi nút, không tạo lớp blur lồng nhau, và không tạo hiệu ứng distortion bằng chi phí render không kiểm soát. Nếu kỹ thuật refraction không có sẵn hoặc không chạy ổn định trên thiết bị mục tiêu, dùng tint trong, viền sáng và highlight tiết chế thay vì giả vờ có displacement.

## Hiệu năng MapLibre

MapLibre render liên tục; blur thời gian thực có thể tốn kém.

- Chỉ dùng Haze trên các bề mặt lớn, nổi chính khi có backdrop phù hợp: search surface, turn banner, ETA pill, POI card, speedometer và bottom navigation.
- Tránh blur trên từng chip/segment, từng icon, hoặc trên các node nhỏ lặp trong `LazyRow`/`LazyColumn`.
- Hạn chế lớp effect lồng nhau. Đặc biệt, không tạo một `LiquidGlassSurface` bên trong một bề mặt glass khác chỉ để tô trạng thái chọn; dùng selection layer nhẹ.
- Theo dõi fallback hiện có khi không có `hazeState`, API không hỗ trợ hoặc camera đang chuyển động nhanh. Fallback phải dùng tint đủ rõ cho nội dung, không giả lập blur.
- Đánh giá trên thiết bị tầm trung và nền bản đồ chuyển động; ưu tiên frame ổn định hơn distortion trang trí.

## Tokens và theme

Mọi màu sắc, alpha, blur, border, spacing, radius và motion lấy từ `SMapTheme` / token trong `core:designsystem`. Không viết `Color(0x...)`, `.dp`/`.sp` tùy ý hoặc alpha rải rác trong feature UI.

```kotlin
val colors = SMapTheme.colors
val glass = SMapTheme.glass
val spacing = SMapTheme.spacing
val radius = SMapTheme.radius
val typography = SMapTheme.typography
```

Token cần có giá trị phù hợp Light/Dark, và nếu cần MapOverlay. Khi bổ sung token cho selected glass, chọn tên theo mục đích như `selectionSurfaceAlpha` hoặc `selectionLightenFraction`; tránh tái sử dụng token highlight của bề mặt lớn nếu tạo tương phản quá gắt. `glassSurface` vốn đã có alpha trong một số palette: kiểm tra kết quả alpha tổng để tránh selection tối hoặc đục ngoài ý muốn.

Không tuyên bố đạt WCAG AA chỉ dựa vào alpha/token. Kiểm tra contrast thực trên các nền đại diện, nhất là nội dung đặt trên bản đồ; ưu tiên màu chữ/icon đảm bảo đọc được hơn hiệu ứng trang trí.

## Component chuẩn

Tái sử dụng component của `core:designsystem`; không tự dựng biến thể glass riêng trong feature nếu component chuẩn có thể mở rộng:

- `LiquidGlassSurface`: bề mặt cơ sở cho card/HUD, nhận `hazeState`, `shape`, `tone` khi phù hợp.
- `LiquidGlassPill`: capsule cho search, ETA, category và nhóm điều khiển.
- `LiquidGlassSelectionSurface`: lớp fill/rim chỉ cho trạng thái đã chọn; chưa chọn không vẽ border.
- `LiquidGlassIconButton`: nút icon tròn cho điều khiển bản đồ.
- `LiquidGlassBottomSheet`: sheet theo theme với drag handle.

Button hành động thông thường (ví dụ Submit/Start/Back) không phải selection control. Không áp hiệu ứng selected lâu dài cho chúng; dùng kiểu button chuẩn và trạng thái pressed/disabled phù hợp. Dùng semantics `selectable`/`toggleable` cùng `Role` tương ứng cho lựa chọn, giữ vùng tương tác đủ rộng và trạng thái được screen reader công bố.

## Checklist

- [ ] Ảnh tham chiếu được dùng như định hướng về capsule, selected fill sáng đều và rim mảnh; không sao chép máy móc hiệu ứng không hỗ trợ.
- [ ] Chỉ lựa chọn hiện tại có selected treatment; nút chưa chọn không có viền.
- [ ] Fill không có điểm sáng tập trung giữa nút; không có shadow làm selection trông lồi.
- [ ] Padding quanh label/icon cân đối; các segment có chiều cao/chiều rộng theo đúng layout dự kiến.
- [ ] Có preview Light và Dark trên nền mô phỏng; kiểm tra contrast ở nền sáng/tối.
- [ ] Không có màu, alpha, dp/sp hardcode trong feature UI.
- [ ] Blur chỉ dùng trên bề mặt lớn phù hợp; không có glass-in-glass hoặc blur lặp trên danh sách.
- [ ] Fallback khi thiếu haze/API hỗ trợ vẫn rõ nội dung và nhẹ hiệu năng.
