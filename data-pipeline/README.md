# S-Map Data Pipeline

Thư mục chứa các file cấu hình và tools để build offline data cho S-Map.

## Tải lại dữ liệu từ GitHub Releases

Các gói dữ liệu lớn đã được phát hành riêng trong GitHub Releases nên không lưu
trong Git. Sau khi clone repo, có thể tải và giải nén lại package vào các thư mục
pipeline bằng lệnh:

```powershell
python data-pipeline/download_release_data.py --region vietnam
```

Script đọc manifest mới nhất, tải package, xác minh SHA-256 của package và từng
file dữ liệu, rồi đặt tiles, routing graph, POI DB và trie vào đúng thư mục.
File hiện có khác bản release sẽ được giữ nguyên; thêm `--force` nếu muốn thay.
Package ZIP đã tải được lưu tại `data-pipeline/data/vietnam.zip`.

## Dựng routing graph

`build_routing_graph.py` tự tải GraphHopper Web 8.0 từ Maven Central nếu chưa
có `data-pipeline/graphhopper-web.jar`, đồng thời xác minh SHA-256 theo checksum
của Maven Central. Phiên bản này phải khớp GraphHopper 8.0 mà Android sử dụng.
Planetiler cũng được script `build_vector_tiles.py` tải và kiểm tra SHA-256.

## Cấu trúc

```text
data-pipeline/
├── custom_model_moped.json     # Custom routing model cho xe máy VN
├── graphhopper-config.yml      # Config GraphHopper server
├── route_test_cases.md         # Test cases so sánh với Google Maps
└── README.md                   # File này
```

## Custom Model - Xe máy Việt Nam

### Triết lý thiết kế

Xe máy ở Việt Nam có đặc thù riêng so với ô tô:

1. **Cấm cao tốc** — Xe máy không được phép lên đường cao tốc (motorway)
2. **Ưu tiên hẻm** — Xe máy có thể đi hẻm nhỏ, đường residential rất thuận lợi
3. **Tốc độ thực tế thấp** — Tốc độ trung bình trong TP khoảng 20-35 km/h (kẹt xe)
4. **Không thu phí** — Tránh đường toll (xe máy không trả phí trạm BOT cao tốc)
5. **Đường ngắn hơn đường nhanh** — Xe máy ưu tiên đường ngắn vì tốc độ không chênh nhiều

### Road Class Priority

| Road Class | Priority | Lý do |
|---|---|---|
| MOTORWAY | 🚫 0.0 | Cấm xe máy |
| TRUNK (>80km/h) | 🚫 0.0 | Quốc lộ tốc độ cao, nguy hiểm |
| TRUNK | 0.6 | Cho phép nhưng không ưu tiên |
| PRIMARY | 0.8 | OK, nhưng hay kẹt |
| SECONDARY | 0.9 | Tốt |
| TERTIARY | **1.0** | ✅ Ưu tiên cao nhất |
| RESIDENTIAL | **1.0** | ✅ Ưu tiên cao nhất |
| SERVICE | 0.9 | Hẻm nhỏ, đường nội bộ — ưu tiên cao |
| TRACK | 0.3 | Đường đất, rất ít dùng |

### Speed Limits (km/h)

| Road Class | Limit | Lý do |
|---|---|---|
| TRUNK | 60 | Tốc độ tối đa xe máy trên quốc lộ |
| PRIMARY | 50 | Đường chính nội thành |
| SECONDARY | 45 | Đường nhánh |
| TERTIARY | 40 | Đường nhỏ hơn |
| RESIDENTIAL | 30 | Khu dân cư |
| In CITY | 35 | Giới hạn thêm trong nội thành |

### Cách test

Xem chi tiết tại [route_test_cases.md](route_test_cases.md)

## Yêu cầu cài đặt

- Java 11+ (để chạy GraphHopper)
- Dung lượng: ~500MB RAM cho build graph VN
- Download OSM: https://download.geofabrik.de/asia/vietnam-latest.osm.pbf (~150MB)

## Gói ngoại tuyến 34 tỉnh cho Android V2

Chạy từ thư mục gốc với Python 3.12+, SQLite có FTS5 và R*Tree, JDK 21, osmium-tool và GraphHopper Web 8.0. Cài thư viện Python bằng `python -m pip install -r data-pipeline/requirements-provinces.txt`.

Bản thử địa chỉ dùng các tệp sau trong `data-pipeline/data`.

- `vietnam.pmtiles` và `vietnam_poi.db` từ [bản toàn quốc 1.4.0](https://github.com/NhatNam15151515/S-Map/releases/tag/map-data-v1.4.0). Đối chiếu SHA-256 của ZIP với `vietnam_latest.json` trước khi giải nén.
- `raw/extract.osm.pbf` từ [Geofabrik Việt Nam](https://download.geofabrik.de/asia/vietnam/vietnam-261221.osm.pbf). Đối chiếu checksum của Geofabrik.
- `raw/legacy.osm.pbf` từ [Geofabrik 01/01/2025](https://download.geofabrik.de/asia/vietnam/vietnam-250101.osm.pbf) cho xã, huyện và tỉnh cũ. Ghi công [© OpenStreetMap contributors, ODbL](https://www.openstreetmap.org/copyright) khi phân phối.
- [xa-cu-moi.csv](https://raw.githubusercontent.com/HuyChuong/vietnam-administrative-units/17bc7dd44aa71b1aff671664c6ccb2bd21ed5e32/data/xa-cu-moi.csv) của [HuyChuong, CC BY 4.0](https://github.com/HuyChuong/vietnam-administrative-units/blob/17bc7dd44aa71b1aff671664c6ccb2bd21ed5e32/LICENSE), SHA-256 `039640e635bb3151ca4ea927cfce9a6a6baf8cdce9614e00fb096a2154e488ae`. Bản chuyển đổi lưu tên cũ để tra cứu và chỉ suy xã mới khi cả xã chuyển về đúng một nơi.
- `vnm_admin_boundaries.geojson.zip` từ [GSO, OCHA ROAP/HDX, CC BY 3.0 IGO](../android/feature/settings/src/main/assets/boundaries/ATTRIBUTION.md). Dùng lớp tỉnh gốc, đối chiếu mã băm theo tài liệu này.
- [graphhopper.jar](https://repo.maven.apache.org/maven2/com/graphhopper/graphhopper-web/8.0/graphhopper-web-8.0.jar) có SHA-256 `dc13a7a56b1f40a0746b04730ec970ae2cfb09a60590256b8ca46eb56eaa086a`.
- Ranh giới dùng chung với [màn tải bản đồ Android](../android/feature/settings/src/main/assets/boundaries/ATTRIBUTION.md).

```powershell
python data-pipeline/build_province_packs.py --version 1.1.0-test --provinces VN-SG VN-LD --crosswalk data-pipeline/data/xa-cu-moi.csv --legacy-pbf data-pipeline/data/raw/legacy.osm.pbf --hdx data-pipeline/data/vnm_admin_boundaries.geojson.zip --pbf data-pipeline/data/raw/extract.osm.pbf --tiles data-pipeline/data/vietnam.pmtiles --poi data-pipeline/data/vietnam_poi.db --jar data-pipeline/data/graphhopper.jar --output-dir data-pipeline/output/provinces
```

Ví dụ trên chỉ dựng hai tỉnh mẫu. Xem [cách đo và kết quả địa chỉ](OFFLINE_ADDRESSES.md). Chỉ các tỉnh đã build mới có `base_pack`. Khi phát hành phiên bản mới, thay cả phiên bản và URL tag, tải các ZIP cùng `provinces_manifest.json` lên bản nháp rồi đối chiếu dung lượng và SHA-256 với từng asset trước khi công bố. Không tải thư mục `_work` lên GitHub.

### Nguồn bổ sung thử nghiệm

Không bật Overture trong lệnh trên. Phép thử dùng [Overture Maps Foundation](https://docs.overturemaps.org/attribution/) bản 2026-12-16.0. Places có nhiều nguồn theo [CDLA Permissive 2.0](https://cdla.dev/permissive-2-0/) và có nguồn CC0. Addresses có điều kiện theo từng nguồn, không có dòng nào ở hai bbox trong lần đo. Nếu phân phối dữ liệu, kèm ghi công, bản quyền và văn bản giấy phép áp dụng cho nguồn đã chọn. Không đưa GeoParquet vào ZIP.

Để lặp lại thử nghiệm, dùng `overturemaps==1.0.2` và PyArrow. Với từng tỉnh, dùng bbox WGS84 của polygon đã đệm 4 km. Tải hai loại `place` và `address` dạng GeoParquet vào một thư mục riêng rồi thêm `--overture-dir <thư mục>` vào lệnh build. Ví dụ sau dùng bbox theo thứ tự tây, nam, đông, bắc và mã gói chữ thường.

```powershell
overturemaps download --release 2026-12-16.0 --bbox $bbox --type place -f geoparquet -o data-pipeline/data/trial/vn-sg-place.parquet
overturemaps download --release 2026-12-16.0 --bbox $bbox --type address -f geoparquet -o data-pipeline/data/trial/vn-sg-address.parquet
```

Pipeline cắt lại theo polygon. Places dùng `addresses[].freeform`, Addresses dùng `number` và `street`. Chỉ nhận số rõ ràng với đường cùng tên trong 45 m. Khử trùng theo số, đường và địa bàn sau POI và OSM. Điểm của cơ sở kinh doanh có thể cách cửa nhà. Xem [đánh giá nguồn](OFFLINE_ADDRESSES.md) trước khi cân nhắc bật.


Với GitHub Releases, đặt `PROVINCE_MANIFEST_URL` trong `.env.<flavor>` theo `.env.example`. Với R2, bỏ tham số `--release-url`, tải các gói lên đúng `object_key` và đặt manifest ở `provinces/manifest.json`. Để trống `PROVINCE_MANIFEST_URL` để Android gọi `API_BASE_URL/v1/maps/provinces`.

Vùng đệm mặc định là 4 km. Địa điểm được lọc theo polygon. PMTiles giữ nguyên ô giao với polygon, osmium giữ trọn đường có nút trong vùng cắt. Đồ thị xe máy độc lập theo từng tỉnh. Vùng đệm chỉ giúp đi qua đường sát ranh, chưa hỗ trợ ghép tuyến đường dài qua nhiều tỉnh.
