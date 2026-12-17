---
name: migration-parity-check
description: Checklist đối chiếu tính năng & các bugfix sống còn từ bản S-Map Flutter gốc (c:\Nhat Nam\s-map\S-Map) sang S-Map V2 để đảm bảo không bỏ sót bất kỳ edge-case nào.
---

# Migration Parity Check Skill (Flutter V1 → Native V2)

Repo gốc **chỉ đọc (Read-Only Reference):** `c:\Nhat Nam\s-map\S-Map`

Trước khi đóng bất kỳ Vertical Slice nào trong `S-Map-V2`, agent **BẮT BUỘC** đối chiếu các hành vi & bugfix sống còn đã được kiểm chứng thực địa trên bản V1:

## 1. Định vị & Dẫn đường (Navigation Core)
- [ ] **Không dùng GPS Kalman Filter gây trễ:** Dùng trực tiếp OS Fused Location 1Hz + 3 quy tắc lọc rác (accuracy > ngưỡng, nhảy vận tốc bất khả thi, zero-velocity clamp `< 1.5 m/s & drift < 4m`) + chiếu thẳng lên polyline. *(Ref: `S-Map/lib/commons/blocs/navigation_bloc/navigation_bloc.dart`)*
- [ ] **Unified Incremental Rerouting:** Khi lệch tuyến, ưu tiên tìm điểm neo phía trước trên tuyến cũ, chỉ tính đoạn nối cục bộ rồi ghép đuôi tuyến cũ (áp dụng thống nhất cho cả tuyến vẽ tay lẫn tuyến hệ thống tìm). *(Ref: `S-Map/lib/commons/utils/incremental_reroute_helper.dart`)*
- [ ] **3D Heading-Up Camera & Gesture Protection:** Không để native `onCameraTrackingDismissed` phá follow khi đang dẫn đường; chỉ nhả follow khi người dùng kéo tay `>= 16dp` và tự auto-recenter sau `8s`. Lọc góc giả `bearing == 0.0` từ Android. *(Ref: `S-Map/lib/commons/utils/map_geometry_utils.dart`)*
- [ ] **Route Line dày kiểu Google Maps:** Vẽ casing + main line tỷ lệ tương ứng độ rộng mặt đường.
- [ ] **Lịch sử chuyến đi lưu đúng tên đường thật:** Không lưu nhãn giả `"Cung đường 2/3/4"`. *(Ref: `S-Map/lib/commons/utils/trip_leg_extractor.dart`)*

## 2. Tốc độ, Biển báo & AI Offline
- [ ] **Thứ tự ưu tiên giới hạn tốc độ:** `user_manual` (Local Room, bán kính `<= 45m` & góc hướng `<= 45°`, không áp chiều ngược lại) > **OSM `maxspeed`** > **`ai_offline`**.
- [ ] **Cảnh báo giọng nói tiếng Việt:** Nhắc biển tốc độ trước `5-10-20m`; cảnh báo quá tốc độ khi vượt `>= +4.5 km/h` (cooldown `15s`); cảnh báo camera phạt nguội / đường sắt (`50-100m`, lọc đường song song & chiều ngược lại) và cua gấp, vòng xuyến, hầm, phà, quay đầu. *(Ref: `S-Map/lib/commons/utils/speed_limit_alert_evaluator.dart`, `traffic_hazard_route_matcher.dart`)*
- [ ] **UI Speedometer HUD rõ ràng:** Luôn hiện biển tròn `+` viền đỏ khi đoạn đường chưa có `maxspeed` → chạm 1 phát mở quick-picker `30 / 40 / 50 / 60 / 70 / 80 km/h`.
- [ ] **AI Offline Fallback Gate:** Mặc định TẮT trong Cài đặt; chỉ bật CameraX+ONNX (2–3 FPS, zero disk I/O) khi công tắc bật VÀ đoạn đường thiếu cả User Local lẫn OSM `maxspeed`; yêu cầu `confidence >= 0.80` và `>= 2` frame liên tiếp trong `<= 4s`.

## 3. Đóng góp Địa điểm (POI) & Dữ liệu 2 Tầng
- [ ] **3 điểm vào UI rõ ràng cho thêm/sửa địa điểm:** Nút tròn trên cụm điều khiển bản đồ, chip *"Sửa thông tin"* / *"Thêm địa điểm"* trên `PoiQuickCard`, và nút trên card long-press.
- [ ] **Hiệu lực tức thì offline:** Thêm/sửa POI hiện ngay trong tìm kiếm có dấu/không dấu, lọc danh mục, viewport bounds và hiển thị SĐT, giờ mở cửa, ghi chú.
- [ ] **Kiến trúc dữ liệu 2 tầng:** Đọc song song `vietnam_poi.db` (964 MB) + `community_overlay.db` (~2–5 MB).

## 4. Tài khoản, Gate Map & Dev Simulator
- [ ] **Guest vs Account:** Chưa đăng nhập hiện nút **"Đăng nhập"** (không hiện "Đăng xuất"); khi đăng nhập tự sync toàn bộ dữ liệu offline lên tài khoản.
- [ ] **Offline Map Required Gate:** Chặn tìm kiếm, voice search, category chips, chỉ đường và vẽ lộ trình khi chưa tải dữ liệu map offline.
- [ ] **Dev GPS Simulator (chỉ flavor `dev`):** Dock ngang trong suốt phía bottom, không can thiệp logic dẫn đường — chỉ thay nguồn vị trí GPS.
