```markdown
---
name: liquid-glass-compose
description: Quy chuẩn thiết kế và triển khai Liquid Glass UI trên Jetpack Compose cho S-Map V2, lấy cảm hứng từ segmented control trong ảnh tham chiếu; ưu tiên khúc xạ/viền sáng, trạng thái chọn sáng rõ, tương phản tốt và hiệu năng MapLibre.
---

# Liquid Glass UI — S-Map V2

Thiết kế Liquid Glass theo hình tham chiếu: một bề mặt capsule bán trong suốt, các lựa chọn cùng nằm trong capsule và lựa chọn hiện tại nổi bật bằng lớp kính sáng hơn, viền khúc xạ mảnh. Cảm giác phải trong, nhẹ và phẳng; không biến lựa chọn thành một nút đặc, tối hoặc lồi.

Tham khảo ý tưởng và giới hạn kỹ thuật: *Liquid Glass on the Web* (https://blog.master.dev/liquid-glass-on-the-web/). Bài viết minh họa blur, refraction/displacement, highlights và các biến thể khác nhau; không đồng nhất Liquid Glass với backdrop blur đơn thuần. Các kỹ thuật SVG displacement trên web **không tự động áp dụng được cho Compose**. Chỉ triển khai hiệu ứng mà Android stack hiện có hỗ trợ ổn định; không quảng bá tint/blur thành refraction thực.

## Ngôn ngữ thị giác

- **Bề mặt nền**: Dùng tint kính trong suốt, cho phép màu/nội dung nền dịu nhẹ xuyên qua. Nếu đặt trên bản đồ, bảo đảm nội dung và chữ vẫn đọc được ở cả vùng sáng lẫn tối.
- **Lựa chọn đang hoạt động**: Tạo một lớp fill đồng đều, sáng hơn hoặc tách biệt vừa đủ với capsule nền; thêm viền specular mảnh, dịu. Có thể dùng chuyển sắc nhẹ trên viền, **không** dùng radial gradient sáng tập trung giữa nút.
- **Trạng thái chưa chọn**: Không vẽ viền riêng quanh từng lựa chọn. Giữ nền trong suốt; phân biệt bằng nội dung, khoảng cách và semantics.
- **Độ nổi**: Không thêm shadow/inner shadow hoặc scale lớn riêng cho lựa chọn khiến nó trông phồng/lồi. Shadow mềm chỉ dành cho bề mặt nổi tổng thể khi cần tách khỏi bản đồ.
- **Độ trong**: Không phủ màu đục hoặc xám đen nặng lên selection. Điều chỉnh alpha và màu theo Light/Dark/MapOverlay qua token; không hardcode màu trong feature.
- **Padding và hình dạng**: Nút dạng pill có padding ngang/dọc cân đối quanh icon và label. Nhóm segmented dùng cùng chiều cao; khi thiết kế yêu cầu các segment cân nhau, chia đều chiều rộng thay vì để segment được chọn lớn hơn theo label. Giữ bo góc nhất quán với token.
- **Motion**: Nếu có animation đổi lựa chọn, ưu tiên chuyển fill/viền mềm và shape morph nhẹ. Không dùng spring nảy, phóng to hoặc shadow bật mạnh. Dùng motion token sẵn có. Tôn trọng `Reduce Motion` nếu hệ thống bật.

## Biến thể: Regular và Clear

Nếu triển khai glass ở bất kỳ mức nào (Haze Glass, AGSL, hay tint thủ công), phân biệt hai chế độ theo tinh thần Apple HIG / bài viết gốc:

- **Regular (mặc định)**: Ưu tiên legibility, tự điều chỉnh blur/luminosity theo nền; dùng cho control, HUD, bottom navigation đặt trên bản đồ.
- **Clear**: Trong hơn, dùng trên nền media giàu màu; **bắt buộc** có dimming layer khi nền phía sau sáng để giữ contrast. Không dùng clear cho control trên bản đồ có mật độ nền thay đổi liên tục.

Không trộn `regular` và `clear` trong cùng một control group (ví dụ: cùng một segmented control).

## Phân biệt blur, refraction và AGSL

Không đồng nhất ba khái niệm này:

- **Blur / frosting**: Haze core (`hazeEffect` / `hazeSource`) và `RenderEffect` làm mờ nền phía sau. Đây là frosting, **không phải** refraction. Dùng khi có nguồn nền thật và hiệu ứng mang lại lợi ích thị giác.
- **Haze Glass**: Từ Haze 2.0, `haze-glass` có `GlassStyle.regular` / `GlassStyle.clear`, hỗ trợ refraction + depth blur + Fresnel/ambient lift + specular highlights ở mức độ nhất định. Tuy nhiên, Haze tự nhận là "informed by Liquid Glass" và **không hứa pixel parity**; khi thiết bị/API không hỗ trợ, nó fallback sang renderer không refraction.
- **Refraction thực trên Android**: Con đường ổn định nhất hiện nay là **AGSL `RuntimeShader` (API 33+)** với SDF-driven lens pipeline (index of refraction, bevel, specular, chromatic dispersion). Không gọi Haze là refraction nếu chưa xác minh shader path thực sự chạy.

Nguyên tắc chọn:

1. Nếu chỉ cần frosting + highlight nhẹ → Haze core hoặc tint thủ công là đủ.
2. Nếu cần cảm giác Liquid Glass rõ hơn → cân nhắc Haze Glass, nhưng phải kiểm tra fallback trên thiết bị mục tiêu.
3. Nếu cần refraction thật và thiết bị mục tiêu hỗ trợ API 33+ → AGSL shader, kèm fallback tint cho API thấp.
4. **Không** dùng blur lồng nhau, không tạo distortion bằng chi phí render không kiểm soát, không thêm blur giả vào mọi nút.

Nếu kỹ thuật refraction không có sẵn hoặc không chạy ổn định trên thiết bị mục tiêu, dùng **tint trong + viền sáng + highlight tiết chế** thay vì giả vờ có displacement.

## Triển khai Kotlin: chọn thư viện gì

Thứ tự ưu tiên cho S-Map V2:

| Phương án | Refraction | API | Trạng thái | Dùng khi |
|---|---|---|---|---|
| **Haze 2.1+ `haze-glass`** | Có (không phải AGSL cấp色散) | Toàn bộ Android, tự fallback | **Stable** (từ 2.1 không còn `@ExperimentalHazeApi`) | **Mặc định** cho mọi bề mặt glass |
| **AGSL `RuntimeShader` tự viết** | Đầy đủ (IOR, bevel, chromatic aberration) | 33+ | Tự bảo trì | Khi Haze không đủ "chất kính" cho Hero surface |
| **Kyant0 / PrismalAGSL** | Đầy đủ | 33+ (fallback sẵn) | Cộng đồng, Compose-first | Cân nhắc nếu không muốn tự viết shader |
| **liquid-glass-compose (Mortd3kay)** | Đầy đủ | 33+ / 21+ fallback | Experimental 0.1.0 | ❌ Không dùng production |
| **Tint thủ công** | Không | Toàn bộ | — | Fallback cuối, hoặc surface nhỏ |

**Khuyến nghị**: dùng **Haze 2.1+ `haze-glass`** làm nền tảng. Chỉ chuyển sang AGSL cho các Hero surface nếu sau khi test trên thiết bị thật thấy refraction chưa đủ.

### Dependency

Haze 2 tách module, chỉ thêm cái cần dùng:

```kotlin
dependencies {
    implementation("dev.chrisbanes.haze:haze:<version>")
    implementation("dev.chrisbanes.haze:haze-glass:<version>")
    // Optional nếu dùng Material 3 integration:
    implementation("dev.chrisbanes.haze:haze-glass-material3:<version>")
}
```

Không trộn `haze-blur` và `haze-glass` cùng lúc.

### Pattern chuẩn: `hazeSource` + `hazeGlass`, selected là layer nhẹ

```kotlin
val hazeState = rememberHazeState()

Box {
    // Nền: MapLibre hoặc nội dung cần làm nền cho glass
    MapLibreView(modifier = Modifier.hazeSource(hazeState))

    // Bề mặt glass: 1 lần duy nhất cho cả group
    Row(
        modifier = Modifier
            .hazeGlass(
                input = HazeInput.Sources(hazeState),
                style = GlassStyle.regular.then {
                    tint(SMapTheme.glass.surfaceTint)
                    fallbackColor(SMapTheme.glass.fallbackSolid)
                    shape(RoundedCornerShape(SMapTheme.radius.pill))
                }
            )
            .padding(
                horizontal = SMapTheme.spacing.glassPillHorizontal,
                vertical = SMapTheme.spacing.glassPillVertical
            )
    ) {
        segments.forEach { segment ->
            val selected = segment == current
            Box(
                modifier = Modifier
                    .then(
                        if (selected) Modifier
                            .background(SMapTheme.glass.selectionFill, RoundedCornerShape(SMapTheme.radius.segment))
                            .border(1.dp, SMapTheme.glass.selectionRim, RoundedCornerShape(SMapTheme.radius.segment))
                        else Modifier
                    )
                    .selectable(
                        selected = selected,
                        role = Role.Tab,
                        onClick = { current = segment }
                    )
                    .padding(horizontal = SMapTheme.spacing.segmentHorizontal, vertical = SMapTheme.spacing.segmentVertical)
            ) {
                Text(segment.label, style = SMapTheme.typography.label)
            }
        }
    }
}
```

Quy tắc bắt buộc:

- **`hazeGlass` chỉ gọi 1 lần cho cả group**, không gọi trên từng segment.
- **Selected state = `background` + `border` thường**, không phải `hazeGlass` lồng nhau → đúng nguyên tắc "không glass-in-glass".
- **Không hardcode** `Color`, `dp`, `sp` — mọi thứ đi qua `SMapTheme`.

### `hazeGlassContainer` cho shape merge (tuỳ chọn)

Haze 2.1 có `hazeGlassContainer` để các bề mặt glass kề nhau merge/split mượt khi selection thay đổi. Dùng khi muốn cảm giác "selected pill mọc ra từ group":

```kotlin
Row(modifier = Modifier.hazeGlassContainer(mergeDistance = 16.dp)) {
    // các segment đều là hazeGlass, sẽ merge khi sát nhau
}
```

Lưu ý: cách này dùng `hazeGlass` trên từng segment, **chỉ nên áp dụng cho Hero segmented control**, không dùng cho list dài hay chip trong `LazyRow`.

### Fallback

Haze 2.1 tự xử lý phần lớn fallback (`isLowRamDevice`, reduced transparency, API thấp, camera chuyển động nhanh). Việc của feature chỉ là cấp `fallbackColor` đủ rõ:

```kotlin
GlassStyle.regular.then {
    tint(SMapTheme.glass.surfaceTint)
    fallbackColor(SMapTheme.glass.fallbackSolid) // bắt buộc, không trong suốt
    shape(RoundedCornerShape(SMapTheme.radius.pill))
}
```

Không tự viết check API trong feature. Không giả lập blur khi fallback.

### Khi nào cần AGSL tự viết

Chỉ khi test thật trên thiết bị thấy Haze Glass chưa đủ "chất kính" cho một Hero surface cụ thể (ví dụ turn banner). Skeleton:

```kotlin
val shader = remember {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(SHADER_SRC) else null
}

Modifier.graphicsLayer {
    if (shader != null) {
        shader.setFloatUniform("resolution", size.width, size.height)
        shader.setFloatUniform("ior", SMapTheme.glass.indexOfRefraction)
        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content")
    }
    // API < 33: tint + border, không blur
}
```

Ràng buộc khi dùng AGSL:

- API 33+ mới có `RuntimeShader`; 31–32 chỉ blur (không refraction); < 31 tint.
- AGSL chạy per-pixel GPU → **chỉ dùng trên bề mặt lớn**, không dùng cho segment/chip/icon.
- Tự bảo trì fallback và reduced-transparency.

### Wrapper chuẩn trong `core:designsystem`

Feature không được chạm `GlassStyle` hay `Color(0x...)`. Wrapper tối thiểu:

```kotlin
@Composable
fun LiquidGlassPill(
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = modifier
            .hazeGlass(
                input = HazeInput.Sources(hazeState),
                style = GlassStyle.regular.then {
                    tint(SMapTheme.glass.surfaceTint)
                    fallbackColor(SMapTheme.glass.fallbackSolid)
                    shape(RoundedCornerShape(SMapTheme.radius.pill))
                }
            )
            .padding(
                horizontal = SMapTheme.spacing.glassPillHorizontal,
                vertical = SMapTheme.spacing.glassPillVertical
            ),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}
```

Selected state được xử lý bởi `LiquidGlassSelectionSurface` (một `Box` + fill + border như trên), không phải `hazeGlass`.

## Hiệu năng MapLibre

MapLibre render liên tục; blur/refraction thời gian thực có thể tốn kém.

- Chỉ dùng Haze/Glass trên các bề mặt lớn, nổi chính khi có backdrop phù hợp: search surface, turn banner, ETA pill, POI card, speedometer và bottom navigation.
- Tránh blur/glass trên từng chip/segment, từng icon, hoặc trên các node nhỏ lặp trong `LazyRow`/`LazyColumn`.
- Hạn chế lớp effect lồng nhau. Đặc biệt, **không** tạo một `LiquidGlassSurface` bên trong một bề mặt glass khác chỉ để tô trạng thái chọn; dùng selection layer nhẹ (fill + rim).
- Ưu tiên **shared blur** hoặc blur ở resolution thấp khi có nhiều bề mặt cùng backdrop.
- Theo dõi fallback hiện có khi không có `hazeState`, API không hỗ trợ, thiết bị `isLowRamDevice`, hoặc camera đang chuyển động nhanh. Fallback phải dùng tint đủ rõ cho nội dung, **không** giả lập blur.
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

- **LiquidGlassSurface**: bề mặt cơ sở cho card/HUD, nhận `hazeState`, `shape`, `tone` khi phù hợp.
- **LiquidGlassPill**: capsule cho search, ETA, category và nhóm điều khiển.
- **LiquidGlassSelectionSurface**: lớp fill/rim chỉ cho trạng thái đã chọn; chưa chọn không vẽ border.
- **LiquidGlassIconButton**: nút icon tròn cho điều khiển bản đồ.
- **LiquidGlassBottomSheet**: sheet theo theme với drag handle.

Button hành động thông thường (ví dụ Submit/Start/Back) **không phải** selection control. Không áp hiệu ứng selected lâu dài cho chúng; dùng kiểu button chuẩn và trạng thái pressed/disabled phù hợp.

## Accessibility

- Dùng semantics `selectable` / `toggleable` cùng `Role` tương ứng cho lựa chọn; giữ vùng tương tác đủ rộng (tối thiểu 48dp) và trạng thái được screen reader công bố.
- **Không truyền đạt selected chỉ bằng màu/tint**. Phải có label, symbol hoặc role rõ ràng để phân biệt trạng thái — đặc biệt quan trọng trên bản đồ, nơi nền thay đổi liên tục.
- Test với các cài đặt accessibility của hệ thống: `Reduce Transparency`, `Increase Contrast`, `Reduce Motion`, `Dynamic Type`. Có fallback tương ứng (ví dụ: tắt glass, tăng alpha nền, tắt animation).
- Kiểm tra contrast thực trên nền sáng/tối/map overlay; không suy luận từ token.

## Checklist

- [ ] Ảnh tham chiếu được dùng như định hướng về capsule, selected fill sáng đều và rim mảnh; không sao chép máy móc hiệu ứng không hỗ trợ.
- [ ] Chỉ lựa chọn hiện tại có selected treatment; nút chưa chọn không có viền.
- [ ] Fill không có điểm sáng tập trung giữa nút; không có shadow làm selection trông lồi.
- [ ] Padding quanh label/icon cân đối; các segment có chiều cao/chiều rộng theo đúng layout dự kiến.
- [ ] Có preview Light và Dark trên nền mô phỏng; kiểm tra contrast ở nền sáng/tối/map overlay.
- [ ] Không có màu, alpha, dp/sp hardcode trong feature UI.
- [ ] Blur/glass chỉ dùng trên bề mặt lớn phù hợp; không có glass-in-glass hoặc blur lặp trên danh sách.
- [ ] Đã phân biệt rõ blur (Haze core) vs Haze Glass vs AGSL; không quảng bá nhầm tint/blur thành refraction.
- [ ] Nếu dùng `regular`/`clear`, không trộn hai biến thể trong cùng một control group.
- [ ] Fallback khi thiếu haze/API hỗ trợ vẫn rõ nội dung và nhẹ hiệu năng.
- [ ] Đã test với `Reduce Transparency` / `Increase Contrast` / `Reduce Motion` / `Dynamic Type` và có fallback tương ứng.
- [ ] Selected state không chỉ truyền đạt bằng màu; semantics và label đầy đủ cho screen reader.
- [ ] `hazeGlass` chỉ gọi 1 lần cho mỗi group; selected state dùng `background` + `border` thường, không lồng `hazeGlass`.
- [ ] Feature không tự viết `checkApi`; fallback do Haze đảm nhiệm, feature chỉ cấp `fallbackColor`.
```

---

### Các thay đổi chính so với bản trước

1. **Thêm mục "Triển khai Kotlin: chọn thư viện gì"** — bảng so sánh Haze 2.1 / AGSL / Kyant0 / PrismalAGSL / liquid-glass-compose / tint thủ công, kèm khuyến nghị chọn Haze làm mặc định.
2. **Thêm dependency snippet** — chỉ rõ module `haze` + `haze-glass` (và optional `haze-glass-material3`).
3. **Thêm pattern chuẩn `hazeSource` + `hazeGlass`** — code mẫu đầy đủ với selected state là `background` + `border`, đúng nguyên tắc không glass-in-glass.
4. **Thêm ghi chú `hazeGlassContainer`** — khi nào dùng, cảnh báo không dùng cho list dài.
5. **Thêm mục fallback cụ thể** — `fallbackColor` là bắt buộc; feature không tự check API.
6. **Thêm skeleton AGSL** — khi nào cần, ràng buộc API 33+, không dùng cho segment/chip.
7. **Thêm wrapper `LiquidGlassPill`** — chuẩn hoá feature không chạm `GlassStyle` / `Color`.
8. **Checklist bổ sung 2 mục** — `hazeGlass` 1 lần/group; feature không tự check API.
