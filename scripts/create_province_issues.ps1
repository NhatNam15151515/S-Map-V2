param(
    [string]$Repo = "NhatNam15151515/S-Map-V2"
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

gh label create "track: data-pipeline" -R $Repo --color "8A2BE2" --description "Python offline map & AI data pipeline" --force | Out-Null

$existingJson = gh issue list -R $Repo --state all --limit 200 --json title
$existingTitles = @{}
if ($existingJson) {
    foreach ($item in ($existingJson | ConvertFrom-Json)) {
        $existingTitles[$item.title] = $true
    }
}

$issues = @(
    @{
        Title = "[P1] Bộ ranh giới hành chính 34 tỉnh/thành mới (sau sáp nhập 2025) & Script cắt gói bản đồ theo từng tỉnh"
        Labels = @("track: data-pipeline", "zero-hardcode", "priority: p0")
        Body = @"
## Mục tiêu
Chuyển từ đóng gói 1 cục `vietnam.zip` (~964 MB) sang kiến trúc **tải bản đồ theo từng tỉnh/thành phố** theo **ranh giới hành chính mới của Việt Nam sau sáp nhập năm 2025** (34 tỉnh/thành phố trực thuộc Trung ương + quần đảo Hoàng Sa & Trường Sa).

## Phạm vi công việc
1. Chuẩn hóa bộ dữ liệu ranh giới hành chính 2025:
   - File `vietnam_provinces_2025.geojson` (đã đơn giản hóa polygon ~150-300 KB để bundle trực tiếp trong app Android hiển thị mượt ngay cả khi offline).
   - Metadata chuẩn cho mỗi tỉnh: `province_code`, `name`, `name_ascii`, `merged_from` (danh sách tên tỉnh cũ trước sáp nhập 2025 để người dùng tìm theo tên cũ vẫn ra), `bbox`, `center_lat`, `center_lon`, `color_slot` (gán chỉ số màu 0..5 theo thuật toán tô màu đồ thị để 2 tỉnh giáp ranh KHÔNG bao giờ trùng màu).
2. Viết script `data-pipeline/build_province_packs.py`:
   - Cắt OSM PBF theo polygon từng tỉnh (kèm buffer 3-5km vùng giáp ranh để chỉ đường qua ranh giới tỉnh không bị đứt đoạn).
   - Build gói độc lập cho mỗi tỉnh: `pmtiles`, `graphhopper (.ghz)`, `poi_<code >.db`, và `overlay_<code >.db`.
   - Sinh `provinces_manifest.json` gồm dung lượng, SHA-256 và version từng tỉnh.
3. Viết unit tests `data-pipeline/test_province_packs.py` kiểm tra tính hợp lệ của 34 tỉnh, không trùng màu tỉnh giáp ranh, và ánh xạ tên tỉnh cũ -> tỉnh mới.

## Tiêu chí nghiệm thu
- [ ] Đủ 34 tỉnh/thành mới sau sáp nhập 2025 + Hoàng Sa, Trường Sa; 0 cặp tỉnh giáp ranh bị trùng `color_slot`.
- [ ] File `vietnam_provinces_2025.geojson` < 400 KB, render mượt trên mobile.
"@
    },
    @{
        Title = "[B11] Backend Go: API Manifest & Phân phối gói bản đồ theo 34 tỉnh/thành (2025) trên Cloudflare R2"
        Labels = @("track: backend", "zero-hardcode", "priority: p1")
        Body = @"
## Mục tiêu
Mở rộng Go Backend để quản lý và trả manifest tải bản đồ theo từng tỉnh/thành (sau sáp nhập 2025) từ Cloudflare R2 thay vì chỉ trả 1 file `vietnam.zip` duy nhất.

## Phạm vi công việc
1. Thêm endpoint:
   - `GET /v1/maps/provinces`: trả danh sách đầy đủ 34 tỉnh/thành mới (`code`, `name`, `merged_from`, `bbox`, `base_pack { version, size_bytes, sha256, url }`, `overlay_pack { version, size_bytes, sha256, url }`).
   - `GET /v1/maps/provinces/{code}`: trả chi tiết gói tải và kiểm tra cập nhật delta cho 1 tỉnh cụ thể.
2. Cấu trúc lưu trữ chuẩn trên Cloudflare R2 (cấu hình prefix qua env, 0 hardcode):
   - `provinces/{code}/base-{version}.zip`
   - `provinces/{code}/overlay-{version}.db`
3. Cập nhật `cmd/consensus` để ngoài `community_overlay.db` toàn quốc, có thể cắt xuất `overlay_{code}.db` theo ranh giới PostGIS từng tỉnh (`ST_Intersects`).

## Phụ thuộc
- Phụ thuộc `[B10]` (Cloudflare R2 Client) và `[P1]` (ranh giới 34 tỉnh 2025).

## Tiêu chí nghiệm thu
- [ ] `GET /v1/maps/provinces` trả đủ 34 tỉnh với `size_bytes`, `sha256`, URL hợp lệ; trả `ERR_PROVINCE_NOT_FOUND` (404) khi mã tỉnh sai.
- [ ] 0 hardcode URL/bucket/mã tỉnh trong handler; 100% unit tests pass.
"@
    },
    @{
        Title = "[A19] Android UI: Bản đồ Việt Nam tương tác chọn tải theo 34 tỉnh/thành mới (2025) với vùng màu nhạt & viền đậm (Liquid Glass)"
        Labels = @("track: android", "design: liquid-glass", "zero-hardcode", "priority: p1")
        Body = @"
## Mục tiêu
Thiết kế màn hình Quản lý & Tải bản đồ Offline hiển thị **bản đồ Việt Nam trực quan (chỉ lãnh thổ Việt Nam)**, phân vùng rõ từng tỉnh/thành theo **ranh giới hành chính mới sau sáp nhập 2025** bằng màu sắc (viền màu đậm + vùng màu nhạt trong hơn), cho phép người dùng **click trực tiếp vào từng tỉnh** để chọn tải thay vì tải cả nước.

## Phạm vi công việc
1. Render bản đồ Việt Nam từ `vietnam_provinces_2025.geojson` (khóa camera bounds trong Việt Nam, bao gồm quần đảo Hoàng Sa & Trường Sa, không hiển thị nền bản đồ nước ngoài gây rối).
2. Hệ thống màu phân vùng chuẩn **Zero-Hardcode** (định nghĩa hoàn toàn trong `ColorTokens.kt` & `ProvinceMapPalette` cho cả Light/Dark mode):
   - Mỗi tỉnh dùng `color_slot` (0..5) để 2 tỉnh giáp ranh luôn khác màu.
   - **Vùng bên trong:** màu nhạt trong suốt (`fillAlpha` ~0.22–0.30).
   - **Đường viền ranh giới:** cùng tông nhưng **màu đậm rõ nét** (`strokeWidth` 1.5–2.0dp).
   - **Trạng thái trực quan:** *Chưa tải* (màu nhạt chuẩn), *Đang chọn* (viền sáng nổi bật + fill đậm hơn), *Đang tải* (hiệu ứng tiến độ), *Đã tải* (đánh dấu badge xanh / sắc thái rõ).
3. Tương tác mượt mà:
   - **Click trực tiếp vào tỉnh trên bản đồ** -> highlight tỉnh đó + mở `LiquidGlassBottomSheet` hiển thị: Tên tỉnh mới, chú thích *"(Sáp nhập từ: ...)"*, dung lượng Base Pack + Overlay Pack, tiến độ tải % (Pause/Resume), nút **Tải tỉnh này / Cập nhật gói nhẹ / Xóa dữ liệu tỉnh**.
   - **Thanh tìm kiếm nhanh Liquid Glass** trên đầu màn hình: hỗ trợ gõ cả **tên tỉnh mới** lẫn **tên tỉnh cũ** (trước sáp nhập 2025) để zoom thẳng vào tỉnh đó trên bản đồ.

## Phụ thuộc
- Phụ thuộc `[F3]` (Liquid Glass Design System), `[P1]` (GeoJSON 34 tỉnh 2025), `[B11]` (Manifest API theo tỉnh).

## Tiêu chí nghiệm thu
- [ ] Click chính xác vào từng tỉnh trong 34 tỉnh trên bản đồ Việt Nam (kể cả tỉnh diện tích nhỏ như Bắc Ninh, Hưng Yên, TP.HCM, Hà Nội).
- [ ] 0 hardcode màu hex, 0 hardcode tên tỉnh/chuỗi UI, mượt 60fps cả Light & Dark mode.
"@
    },
    @{
        Title = "[A20] Android Core: Quản lý đa gói dữ liệu theo tỉnh (Multi-Province SQLite, PMTiles, GraphHopper & Overlay)"
        Labels = @("track: android", "priority: p1")
        Body = @"
## Mục tiêu
Nâng cấp tầng lõi lưu trữ & truy vấn bản đồ offline của Android để hỗ trợ **tải, lưu, xóa và truy vấn đồng thời nhiều tỉnh lẻ** mà không cần tải cả nước 964 MB.

## Phạm vi công việc
1. Cấu trúc lưu trữ theo tỉnh: `<appDocs>/regions/provinces/{provinceCode}/` chứa `tiles.pmtiles`, `graph.ghz`, `poi.db`, `overlay.db`.
2. `MultiProvinceDownloadManager`: hỗ trợ hàng đợi tải từng tỉnh (resume + SHA-256), xóa riêng từng tỉnh để giải phóng bộ nhớ, theo dõi danh sách tỉnh đã tải trong Room (`DownloadedProvinceEntity`).
3. `MultiProvincePoiRepository`: tìm kiếm FTS5 và `searchInBounds` tự động truy vấn trên tất cả các tỉnh đã tải (khử trùng ở vùng buffer giáp ranh).
4. `MultiProvinceRoutingManager`: tự động nạp `graph.ghz` của tỉnh hiện tại (và cảnh báo thân thiện bằng Liquid Glass dialog nếu điểm đến nằm ở tỉnh chưa tải, kèm nút 1 chạm tải thêm tỉnh đó!).
5. Cập nhật `OfflineMapRequiredGate`: chỉ cần người dùng đã tải **>= 1 tỉnh** là cho phép tìm kiếm & chỉ đường ngay.

## Phụ thuộc
- Phụ thuộc `[A3]`, `[A4]`, `[A9]`, `[A19]`.

## Tiêu chí nghiệm thu
- [ ] Chỉ tải 1 tỉnh (vd TP.HCM ~45 MB) vẫn tìm kiếm, hiển thị bản đồ, dẫn đường và cảnh báo tốc độ hoạt động 100% offline.
- [ ] Xóa 1 tỉnh giải phóng dung lượng ngay mà không ảnh hưởng các tỉnh khác.
"@
    }
)

$created = 0
foreach ($issue in $issues) {
    if ($existingTitles.ContainsKey($issue.Title)) {
        Write-Host "[SKIP] $($issue.Title)" -ForegroundColor Yellow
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
    Write-Host "[OK] $url | $($issue.Title)" -ForegroundColor Green
    $created++
    Start-Sleep -Milliseconds 350
}
Write-Host "=== DONE: Created=$created province issues ===" -ForegroundColor Cyan
