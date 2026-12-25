# Thử nghiệm địa chỉ offline ở TP.HCM và Lâm Đồng

Hai gói mẫu dùng POI toàn quốc 1.4.0 và vùng đệm 4 km của bản 1.0.0. Tệp thử giữ nguyên tiles và graph trong ZIP 1.0.0 để cô lập phần thay đổi do POI. Kích thước tính theo MB thập phân. Không dùng ZIP thử để phát hành.

## Gợi ý khi thiếu số nhà

Ưu tiên số chính xác và nội suy. Với số nguyên chưa định vị được, lấy tối đa ba mốc có hình học trên cùng đường và địa bàn, lệch tối đa 12 số. Ưu tiên cùng chẵn lẻ trong từng cặp khoảng chênh (1–2, 3–4, …). Mỗi ghim dùng số và tọa độ quan sát. Khi hết mốc phù hợp, ghim đại diện tuyến dùng vị trí mốc giữa theo lý trình trên nhánh nhiều quan sát nhất. Thiếu hình học thì bỏ qua. Với hẻm, tiếp tục dùng mốc đầu hẻm khi có.

- TP.HCM, “142 Nguyễn Súy” và “142 nguyen suyy” trả 140, 143, 147. “49 d9 phu lam” trả 46 và 37. “9999 Đường số 9 Phú Lâm” trả tuyến đường.
- Chỉ sửa một lỗi gõ khi truy vấn địa chỉ trực tiếp thất bại và tìm được duy nhất một khóa phù hợp trong tối đa 512 khóa cùng hai ký tự đầu. Bỏ qua tên đường chứa chữ số. Dùng chỉ mục hiện tại, không tăng dung lượng gói.
- Hold-out 250 m trên nhóm đường đã biết, tính riêng gợi ý đầu tiên khi không nội suy được. TP.HCM có 11.508/24.463 gợi ý (46,87 m trung vị, P90 738,88 m), Lâm Đồng có 1.355/2.922 (68,79 m trung vị, P90 667,56 m). Mẫu số là toàn bộ địa chỉ giấu. Những số này có thể cách xa địa chỉ truy vấn, nhất là khi số nhà đánh lại theo đoạn. Gợi ý là địa chỉ khác, không tính vào coverage nội suy.

## Kết quả cập nhật trên hai gói mẫu

Gói mẫu dùng chung tiles và graph với bản 1.0.0. Dung lượng tính theo MB thập phân. “Trước” là thử nghiệm địa chỉ offline vòng đầu đã duyệt. So sánh dùng cùng các số nhà giữ lại từ gói vòng đầu, seed 202512, ngưỡng 250 m. Coverage chỉ đếm kết quả nội suy. Trung vị và P90 là khoảng cách tới tọa độ quan sát của các điểm nội suy được.

| Tỉnh | Coverage trước → sau | Trung vị trước → sau (m) | P90 trước → sau (m) | poi.db trước → sau (MB) | Mục poi.db trong ZIP (MB) | Toàn ZIP trước → sau (MB) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| TP.HCM | 11,20% → 20,75% (5.076/24.463) | 10,5 → 10,4 | 111,0 → 110,0 | 299,680 → 301,380 | 95,547 → 95,718 | 147,339 → 147,510 |
| Lâm Đồng | 9,79% → 16,15% (472/2.922) | 14,3 → 14,4 | 320,6 → 214,2 | 31,568 → 31,744 | 11,129 → 11,170 | 46,226 → 46,268 |

Các thay đổi được bật lần lượt để xác định đóng góp. Cột dung lượng ở thử nghiệm Overture so với đúng bản nối tuyến trước lần dọn địa chỉ cuối.

| Biến thể ở 250 m | TP.HCM coverage / median / P90 | Lâm Đồng coverage / median / P90 |
| --- | ---: | ---: |
| Gói vòng đầu, chỉ đổi Kotlin sang gộp mốc trùng theo trung vị | 17,45% / 10,3 / 106,1 m | 14,10% / 13,6 / 256,7 m |
| Địa giới, khóa tên đường và lý trình mới | 20,39% / 10,4 / 106,7 m | 15,61% / 14,3 / 220,8 m |
| Thêm số nhà khôi phục từ POI | 20,37% / 10,4 / 106,7 m | 15,61% / 14,3 / 220,8 m |
| Nối nhánh thẳng cùng tên dưới 35° | 20,75% / 10,4 / 110,0 m | 16,15% / 14,4 / 214,2 m |
| Thêm Overture vào bản nối tuyến | 19,96% / 10,5 / 114,8 m | 15,71% / 13,8 / 200,2 m |

Giữ nối tuyến vì thêm 92 kết quả ở TP.HCM và 16 ở Lâm Đồng. P90 TP.HCM tăng 3,4 m so với trước khi nối, còn Lâm Đồng giảm 6,5 m. Giữ ngưỡng 250 m vì 500 m nâng coverage lên 21,11% và 17,08% nhưng P90 lên 118,8 m và 241,3 m. Với 800 m, coverage lần lượt là 21,13% và 17,32%, P90 là 119,7 m và 238,3 m. Ở 250 m, nhóm đô thị có coverage 22,16% và 20,20%, P90 105,9 m và 211,9 m. Nhóm còn lại có coverage 4,89% và 7,02%, P90 409,7 m và 606,1 m. Ba địa chỉ đối chứng TP.HCM không còn khớp bản ghi sau khử trùng vẫn nằm trong mẫu và được tính là chưa nội suy. Số đo phụ thuộc chất lượng tọa độ nguồn, đặc biệt với số nhà trùng ở nhiều vị trí.

### Hành chính và nguồn mốc

| Chỉ số | TP.HCM | Lâm Đồng |
| --- | ---: | ---: |
| Tổng POI | 506.479 | 60.561 |
| Khớp polygon xã/phường mới | 505.814 | 60.520 |
| Bổ sung xã/phường trong 200 m, cùng tỉnh | 87 | 23 |
| Bổ sung xã/phường bằng ánh xạ toàn bộ, đích duy nhất | 457 | 0 |
| Có xã/phường mới sau bổ sung | 506.358 (99,976%) | 60.543 (99,970%) |
| Có quận/huyện cũ | 506.424 (99,989%) | 60.519 (99,931%) |
| Có tỉnh mới | 506.479 (100%) | 60.550 (99,982%) |
| Tỉnh mới bổ sung bằng ánh xạ | 115 | 60 |
| Đủ cả ba trường | 506.314 (99,967%) | 60.519 (99,931%) |
| Quan sát từ cột số nhà gốc của POI | 323.090 | 32.536 |
| Quan sát khôi phục từ tên POI / chuỗi địa chỉ | 82 / 0 | 1 / 0 |
| Quan sát thêm từ OSM | 9.053 | 112 |
| Overture Places trong bbox | 570.835 | 106.340 |
| Overture Addresses trong bbox | 0 | 0 |
| Overture qua lọc / trùng / thêm được | 219.914 / 192.896 / 27.018 | 22.634 / 19.695 / 2.939 |
| Tăng dung lượng thử Overture (poi.db / mục nén trong ZIP) | +1,733 / +0,923 MB | +0,213 / +0,125 MB |

Bản mặc định giữ POI và OSM. Overture giảm coverage ở cả hai tỉnh, đồng thời làm P90 TP.HCM tăng. Ở Lâm Đồng, P90 giảm trên tập điểm nhỏ hơn. Số nhà khôi phục phải khớp tên đường và cách hình học đường tối đa 45 m. Tiêu chí này bỏ qua địa chỉ tự do không đủ rõ. [Nguồn, phiên bản và ghi công](README.md)

DB lưu ID hành chính và tên dùng chung. Địa chỉ hiển thị ghép địa chỉ cục bộ, xã/phường/đặc khu mới và tỉnh/thành phố mới. Tên cũ vẫn dùng để lọc trong FTS và bộ tra cứu số nhà. Trường hợp xã cũ bị chia hoặc thiếu căn cứ ghép được giữ trống. Các bộ đếm polygon, sát biên và ánh xạ có trong `db_meta`. Phần địa chỉ tự do được tách bằng tên hành chính đã biết và các tiền tố thường gặp. Văn bản có cấu trúc bất thường vẫn có thể cần rà soát.

### Tra cứu và kiểm tra

| Truy vấn mẫu | Địa chỉ hiển thị | Kết quả |
| --- | --- | --- |
| Số 68 Đường số 10 Bình Tân | 68 Đường Số 10, Phường Bình Tân, Thành phố Hồ Chí Minh | Nội suy |
| 120 Nguyễn Trãi Quận 1 | 120 Nguyễn Trãi, Phường Bến Thành, Thành phố Hồ Chí Minh | Khớp số nhà |
| 37 Bến Lội, Bình Trị Đông A, Quận Bình Tân | 37 Bến Lội, Phường Bình Tân, Thành phố Hồ Chí Minh | Khớp số nhà |
| 55 Đường Thắng Nhì, Thắng Hải, Hàm Tân, Bình Thuận | 55 Đường Thắng Nhì, Xã Sơn Mỹ, Tỉnh Lâm Đồng | Khớp số nhà |

Thẻ địa điểm hiển thị trạng thái ước lượng và số nhà quan sát với kết quả “Gần số…”. Luồng thêm địa điểm giữ số nhà và địa chỉ của ghim địa chỉ để người dùng chỉnh hoặc xác nhận.

Xác minh Gradle đã qua `ktlintCheck detekt lintDebug testDebugUnitTest :core:domain:test`. Python qua 60 kiểm thử. Hai gói qua kiểm tra SQLite, khóa ngoại, lý trình và CRC ZIP. Benchmark gói cuối dùng `SMAP_REFERENCE_DB` trỏ tới gói vòng đầu tương ứng và `SMAP_BENCH_DB` trỏ tới gói cần đo.

## Kết quả vòng đầu để đối chiếu


## Phương pháp

- [Đầu vào, giấy phép và lệnh build](README.md). Hai ảnh chụp OSM là 21/12/2026 và 01/01/2025. Cả hai dùng relation hành chính cấp 6, phân biệt theo thời điểm và tiền tố tiếng Việt. Dựng được 3.317 polygon phường/xã/đặc khu hiện hành và 692 huyện/quận/thị xã/thành phố cũ. Lớp 34 tỉnh dùng GeoJSON gốc của GSO/OCHA trên HDX. Polygon màn chọn tỉnh chỉ quyết định phạm vi cắt.
- STRtree lọc ứng viên và covers kiểm tra cả biên. Khi trùng biên lấy tên đứng trước theo thứ tự Unicode. Tỷ lệ ghép chỉ đo sự hiện diện của polygon, chưa kiểm chứng tên tại thực địa. Nếu thiếu, giữ trống. Với huyện thiếu, có thể đối chiếu [geoBoundaries VNM ADM2](https://www.geoboundaries.org/api/current/gbOpen/VNM/ADM2/) của OCHA ROAP năm 2020 (CC BY 3.0 IGO), sau khi đối chiếu các thay đổi tới 2025. HDX 2025 cấp tỉnh không thể tự điền phường. Xã thiếu cần kiểm tra relation OSM và nguồn bổ sung có quyền tái phân phối trước khi nhập.
- Các cột và mã nguồn được giữ trong pois, bảng street chỉ chứa các dòng được tham chiếu. Ba ID trỏ tới admin_unit, namespace pack: dành riêng cho tên ghép bằng polygon. Không đồng nhất các mã suy ra của bản cũ với ID không gian. pois.address giữ phần địa chỉ cục bộ. View poi_display ghép tên và cung cấp nội dung ngoài cho FTS5. Chỉ mục detail=none phục vụ các token tiền tố, không hỗ trợ tìm cụm từ theo vị trí. Gói cũ vẫn dùng bảng pois trực tiếp.
- observation lưu ID nhóm đường và số gốc. Tọa độ được đọc từ POI có sẵn hoặc số nguyên E7 của OSM. house_label giữ riêng số có chữ, số đầu 0 và hẻm. address_anchor chỉ chứa số nguyên liên kết quan sát, tuyến, lý trình, phía và độ lệch. Trục đường chuyển sang hệ mét địa phương, nối qua đầu mút chung, giản lược 2 m rồi lượng tử hóa đỉnh theo mét. Chỉ lưu tuyến có mốc, loại vòng kín và mốc xa trục hơn 45 m.
- Không trải dải addr:interpolation thành nhà giả. Chỉ dùng node có số và building khép kín có số cùng tên đường. Điểm đại diện trong polygon tòa nhà có thể khác cửa ra vào. Chưa dùng diện tích hoặc số footprint để hiệu chỉnh mật độ vì thiếu bằng chứng một hình tương ứng một mặt tiền.
- Ưu tiên số đầy đủ. Với hẻm chưa biết chỉ dùng số gốc. Chia theo tên đường chuẩn hóa và ba cấp hành chính, tìm hai số kẹp cùng chẵn/lẻ trên cùng trục và cùng phía. Không nối qua nhiều cặp tuyến khác nhau. Kiểm tra thứ tự các mốc theo lý trình, từ chối đảo chiều cục bộ. Chênh tối đa 40 số, trên 6 số cần mốc xác nhận chiều. Nội suy theo lý trình rồi dịch theo pháp tuyến 4–12 m. Điểm gần nhất được báo riêng, không tính vào coverage. Chưa thể phát hiện mọi lần đánh số lại nếu không có quan sát gần điểm reset.

## Chạy lại phép đo

Từ thư mục gốc, đặt SMAP_BENCH_DB bằng hai đường dẫn tuyệt đối đến poi.db đã giải nén, ngăn bằng dấu chấm phẩy trên Windows. Chạy với JDK 21.

```powershell
python -m unittest discover -s data-pipeline -p "test_*.py" -v
.\android\gradlew.bat -p android :core:database:testDebugUnitTest --tests "*AddressBenchmarkTest" --rerun
Get-Content android/core/database/build/test-results/testDebugUnitTest/*AddressBenchmarkTest.xml -Encoding utf8
```

Seed Kotlin 202512, xác suất 15% trên từng khóa đường, địa bàn, số nguyên. Mọi quan sát trùng khóa đi cùng tập. Lấy tọa độ đầu tiên theo ID làm đối chứng. Loại số có chữ và hẻm khỏi phép đo nội suy mặt tiền. Giữ trong mẫu cả các số không chiếu được lên đường. Cùng một mẫu cho ba ngưỡng. Đo Haversine giữa điểm dự đoán và tọa độ nguồn, phân vị theo thứ hạng làm tròn lên. Đây là phép đo bộ định vị khi biết đúng nhóm đường và địa bàn, không đo xếp hạng chuỗi tìm kiếm tự do. Địa chỉ nguồn có thể sai hoặc trùng số ở nhiều vị trí.

Mã vùng 0 là toàn gói, 1 gồm quận và thành phố cũ, 2 gồm phần còn lại kể cả điểm chưa có huyện. Đây là phân nhóm gần đúng theo địa giới, không phải phân loại mật độ xây dựng. Các quyết định thử nghiệm đã tham khảo cùng mẫu, cần bộ kiểm định độc lập trước phát hành.

## Kết quả hai mẫu

### TP.HCM

- 506,479 POI. Trúng xã 505,814 (99.869%), huyện 506,424 (99.989%), tỉnh 506,364 (99.977%). Đủ cả ba 505,734 (99.853%), thiếu ít nhất một lớp 745.
- SQLite 265.445 → 299.680 MB (+34.234 MB, +12.90%). Phần POI trong ZIP 83.880 → 95.547 MB. Toàn ZIP 135.672 → 147.339 MB.
- Trong PBF cắt có 22943 node có số, 8611 tòa nhà khép kín có số và đường, 9 way nội suy. Thêm 9057 quan sát OSM sau lọc và khử trùng theo khóa và tọa độ làm tròn 5 chữ số. Có 161,900 khóa số nguyên.

#### Khoảng cách tối đa 250 m

- Toàn gói có 2740/24463 điểm nội suy (11.20%), trung vị 10.5 m, P90 111.0 m. Mốc gần nhất riêng có 4579 điểm, trung vị 18.2 m, P90 188.2 m.
- Đô thị có 2670/22459 điểm nội suy (11.89%), trung vị 10.4 m, P90 108.1 m. Mốc gần nhất riêng có 4488 điểm, trung vị 18.0 m, P90 170.2 m.
- Còn lại có 70/2004 điểm nội suy (3.49%), trung vị 19.5 m, P90 290.0 m. Mốc gần nhất riêng có 91 điểm, trung vị 64.2 m, P90 2501.2 m.

#### Khoảng cách tối đa 500 m

- Toàn gói có 2787/24463 điểm nội suy (11.39%), trung vị 10.6 m, P90 120.8 m. Mốc gần nhất riêng có 4569 điểm, trung vị 18.2 m, P90 188.2 m.
- Đô thị có 2705/22459 điểm nội suy (12.04%), trung vị 10.5 m, P90 114.4 m. Mốc gần nhất riêng có 4481 điểm, trung vị 17.9 m, P90 169.5 m.
- Còn lại có 82/2004 điểm nội suy (4.09%), trung vị 22.3 m, P90 270.8 m. Mốc gần nhất riêng có 88 điểm, trung vị 64.2 m, P90 2720.1 m.

#### Khoảng cách tối đa 800 m

- Toàn gói có 2793/24463 điểm nội suy (11.42%), trung vị 10.7 m, P90 121.0 m. Mốc gần nhất riêng có 4569 điểm, trung vị 18.2 m, P90 188.2 m.
- Đô thị có 2710/22459 điểm nội suy (12.07%), trung vị 10.5 m, P90 114.4 m. Mốc gần nhất riêng có 4481 điểm, trung vị 17.9 m, P90 169.5 m.
- Còn lại có 83/2004 điểm nội suy (4.14%), trung vị 22.3 m, P90 270.8 m. Mốc gần nhất riêng có 88 điểm, trung vị 64.2 m, P90 2720.1 m.

### Lâm Đồng

- 60,561 POI. Trúng xã 60,520 (99.932%), huyện 60,519 (99.931%), tỉnh 60,490 (99.883%). Đủ cả ba 60,485 (99.875%), thiếu ít nhất một lớp 76.
- SQLite 28.021 → 31.568 MB (+3.547 MB, +12.66%). Phần POI trong ZIP 9.959 → 11.129 MB. Toàn ZIP 45.057 → 46.226 MB.
- Trong PBF cắt có 1472 node có số, 89 tòa nhà khép kín có số và đường, 0 way nội suy. Thêm 112 quan sát OSM sau lọc và khử trùng theo khóa và tọa độ làm tròn 5 chữ số. Có 19,569 khóa số nguyên.

#### Khoảng cách tối đa 250 m

- Toàn gói có 286/2922 điểm nội suy (9.79%), trung vị 14.3 m, P90 320.6 m. Mốc gần nhất riêng có 437 điểm, trung vị 27.2 m, P90 285.1 m.
- Đô thị có 242/2025 điểm nội suy (11.95%), trung vị 13.8 m, P90 314.9 m. Mốc gần nhất riêng có 413 điểm, trung vị 26.9 m, P90 285.1 m.
- Còn lại có 44/897 điểm nội suy (4.91%), trung vị 17.3 m, P90 606.1 m. Mốc gần nhất riêng có 24 điểm, trung vị 31.0 m, P90 233.4 m.

#### Khoảng cách tối đa 500 m

- Toàn gói có 304/2922 điểm nội suy (10.40%), trung vị 14.8 m, P90 320.6 m. Mốc gần nhất riêng có 432 điểm, trung vị 26.9 m, P90 279.3 m.
- Đô thị có 254/2025 điểm nội suy (12.54%), trung vị 14.5 m, P90 314.9 m. Mốc gần nhất riêng có 409 điểm, trung vị 26.4 m, P90 300.7 m.
- Còn lại có 50/897 điểm nội suy (5.57%), trung vị 20.5 m, P90 459.4 m. Mốc gần nhất riêng có 23 điểm, trung vị 31.0 m, P90 156.2 m.

#### Khoảng cách tối đa 800 m

- Toàn gói có 307/2922 điểm nội suy (10.51%), trung vị 15.1 m, P90 320.6 m. Mốc gần nhất riêng có 432 điểm, trung vị 26.9 m, P90 279.3 m.
- Đô thị có 255/2025 điểm nội suy (12.59%), trung vị 14.6 m, P90 314.9 m. Mốc gần nhất riêng có 409 điểm, trung vị 26.4 m, P90 300.7 m.
- Còn lại có 52/897 điểm nội suy (5.80%), trung vị 21.2 m, P90 459.4 m. Mốc gần nhất riêng có 23 điểm, trung vị 31.0 m, P90 156.2 m.

## Nhận định

Giữ 250 m làm mặc định thử nghiệm. Tăng lên 800 m chỉ thêm 53 và 21 điểm ở hai mẫu. Tại TP.HCM P90 tăng khoảng 10 m. Tại Lâm Đồng P90 toàn gói vẫn trên 300 m. Nhóm ngoài đô thị có ít điểm nội suy nên P90 nhạy với vài địa chỉ sai. Không dùng mốc gần nhất như vị trí thực, nhất là ngoài đô thị TP.HCM nơi P90 vượt 2 km.

Truy vấn “68 Đường số 10, Bình Tân, TP.HCM” tìm thấy cặp 56–76 ở Phường Bình Tân. Kotlin trả INTERPOLATED tại 10.7917003, 106.5929177. Chưa có tọa độ thực địa của số 68 để xác nhận.
## Nội suy theo khối nhà khi tạo gói

Bật `--interpolate-addresses` trong `build_province_packs.py` và truyền PMTiles có lớp `building` qua `--tiles`. Có thể chọn tỉnh bằng `--provinces`, hoặc bỏ tùy chọn này để chạy toàn bộ. Script dùng đường và địa chỉ quan sát đã nhập vào gói.

Để cập nhật một bản sao `poi.db` đã có `house_points` và `address_vertex`, chạy từ thư mục gốc:

```powershell
python data-pipeline/interpolate_addresses.py path/to/poi.db path/to/tiles.pmtiles
```

Bản ghi sinh ra nằm trong `pois`, `poi_fts` và `poi_rtree`. Bảng `address_interpolation` giữ nguồn, cách gán điểm và độ tin cậy. Chạy lại chỉ thay dữ liệu của lần nội suy trước. Điểm tự sinh không được dùng lại làm mốc. Điểm ghép khối nhà dùng centroid hoặc điểm nằm trong polygon, trong dải 25 m từ tim đường. Điểm chia đều dịch 7 m sang đúng phía. Ngoại suy chỉ ghép vào khối nhà, tối đa 30 m và ba bước số. Confidence là trọng số quy tắc, chưa được hiệu chuẩn theo sai số thực địa.
## Đóng gói dữ liệu 1.2.0 từ bản 1.1.0

```powershell
python data-pipeline/enrich_province_buildings.py <thu-muc-1.1.0> <thu-muc-1.2.0> <overture-collections.parquet> --version 1.2.0 --microsoft-index <dataset-links.csv> --interpolate-addresses --release-url https://github.com/NhatNam15151515/S-Map-V2/releases/download/province-packs-v1.2.0
```

Giữ bản chỉ mục của hai nguồn cùng kết quả build để đối chiếu SHA-256 khi chạy tiếp. Kiểm tra đủ 34 gói ZIP và các mục tương ứng trong manifest trước khi chuyển URL mặc định sang bản 1.2.0.
