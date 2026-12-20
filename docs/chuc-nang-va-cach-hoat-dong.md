# Chức năng chính & Cách hoạt động của hệ thống Smart Park

Tài liệu này tổng hợp toàn bộ các chức năng chính mà người dùng tương tác trên hệ thống **Smart Park (ATBM Team 8)** cùng cơ chế hoạt động phía sau cho từng vai trò.

---

## 1. Tổng quan vai trò và nền tảng

| Vai trò | Nền tảng sử dụng | Chức năng chính |
| --- | --- | --- |
| **Khách tham quan (`VISITOR`)** | App Android (APK) hoặc iPhone PWA (`/app/`) | Kết nối máy chủ qua QR, đăng ký/đăng nhập, nạp ví & thanh toán VietQR, mua vé, lấy QR vào cổng 1 lần (đơn/nhóm), xem tình trạng đông/vắng trò chơi, mua vé lượt trò có phí / đặt suất giờ cố định (kèm nạp nhanh VietQR), xem bản đồ công viên |
| **Nhân viên (`STAFF`)** | App Android / PWA (Cổng, Trò chơi) & Web Portal (Quầy POS, Tra cứu, Điều phối) | Soát vé vào cổng 1 lần (`GATE`), cập nhật mức độ đông/vắng & quét QR trò chơi có phí/đặt suất (`RIDE`), bán vé/nạp ví tại quầy POS & đối soát chuyển khoản (`COUNTER`) |
| **Quản trị viên (`ADMIN`)** | Web Portal (`https://localhost/`) & soát vé nhanh trên App | Dashboard & báo cáo doanh thu, quản lý tài khoản/chốt trực, hạng vé, trò chơi, lịch mở cửa & xử lý sự cố hoàn tiền, bản đồ, cấu hình thanh toán & SePay Webhook, nhật ký audit |

---

## 2. Kết nối máy chủ cục bộ bằng mã QR (hỗ trợ đổi IP LAN)

### Người dùng làm gì?
- **Trên máy chủ**: Nhấp đúp `Start-SmartPark.cmd` để khởi động Docker stack (hoặc chạy lại nhanh mỗi khi máy tính đổi Wi-Fi / đổi IP LAN). Hệ thống in mã QR ngay trên cửa sổ dòng lệnh, mở trang `https://localhost/install` và cho phép bấm **Tải ảnh QR** (PNG) hoặc mở nút **QR điện thoại** ngay trên thanh đầu trang Web Portal.
- **Trên điện thoại Android**:
  - Mở app Smart Park → bấm **Quét QR** tại màn *Đăng nhập*, màn *Chưa kết nối được máy chủ* (khi IP vừa đổi), hoặc *Tài khoản → Máy chủ kết nối*.
  - Có thể **quét trực tiếp bằng camera**, **chọn ảnh QR từ thư viện** (không bắt buộc bật camera), **nhập tay IP**, hoặc dùng Camera mặc định Android quét tab *Camera Android* (`smartpark://connect?...`) để mở thẳng hộp thoại xác nhận kết nối.
- **Trên iPhone (PWA)**: Cài và tin cậy chứng chỉ Root CA `infra/certs/ca.crt` lần đầu, sau đó quét mã QR chuẩn (`https://<IP>/app/`) bằng Camera → mở Safari → *Thêm vào Màn hình chính*.

### Cách hoạt động phía sau
1. Script `infra/scripts/connect_qr.py` tự dò IPv4 LAN hiện hành và kiểm tra `GET /api/v1/health` qua HTTPS.
2. Nếu IP mới chưa có trong SAN của chứng chỉ máy chủ, `gen_certs.py` (`PARK_EXTRA_IP`) tự ký lại `server.crt` bổ sung IP mới mà **giữ nguyên Root CA (`ca.crt`)**, rồi nạp lại Nginx → App Android **không cần build hay cài lại APK** khi đổi Wi-Fi.
3. Khi điện thoại quét/chọn ảnh QR:
   - `ServerUrlParser` chỉ chấp nhận địa chỉ **HTTPS** (từ chối HTTP và URL chứa thông tin đăng nhập).
   - `ServerConnectionTester` đối chiếu dấu vân tay SHA-256 của Root CA (`fp`, nếu có) và gọi `GET /api/v1/health` bằng `ParkTrust` (TLS 1.2/1.3, chỉ tin cậy CA ghim của dự án).
   - Khi xác thực thành công, URL mới được lưu vào `DataStore`. `DynamicBaseUrlInterceptor` tự động chuyển hướng mọi API Retrofit, `ParkEventClient` tự nối lại luồng SSE, và WebView bản đồ (`ParkMapScreen`) tự tải lại tài nguyên qua OkHttp + `ParkTrust`.

---

## 3. Tài khoản, Xác thực và Bảo mật phiên

### Người dùng làm gì?
- **Đăng ký tài khoản**: Nhập email, mật khẩu, họ tên, số điện thoại (luôn tạo vai trò `VISITOR`).
- **Đăng nhập / Đăng xuất**: Đăng nhập bằng email & mật khẩu; xem thông tin hồ sơ, cập nhật họ tên/SĐT, đổi giao diện **Sáng / Tối**.
- **Đổi mật khẩu & Quên mật khẩu**:
  - Khi quên mật khẩu: nhập email → nhận **mã OTP 6 số** qua email (xem tại Mailpit khi chạy local) → xác minh mã OTP → đặt mật khẩu mới (nhập 2 lần kèm thanh đánh giá độ mạnh).
  - Đổi mật khẩu trong mục *Tài khoản* yêu cầu xác nhận mật khẩu hiện tại và nhập lại mật khẩu mới.

### Cách hoạt động phía sau
- **Băm mật khẩu**: Dùng **Argon2id** (`m=64 MiB, t=3, p=4`), chặn 10.000 mật khẩu phổ biến và mật khẩu chứa tên email/từ khóa ngữ cảnh; tự kiểm tra `needs_rehash` khi đăng nhập.
- **Chống brute-force**: Sai mật khẩu 5 lần liên tiếp → khóa tài khoản 15 phút (`HTTP 423`), kết hợp giới hạn tần suất (rate limit) ở cả FastAPI và Nginx.
- **Quản lý phiên**:
  - **App Android**: JWT Access Token (HS256, 15 phút) + Refresh Token ngẫu nhiên 256-bit (7 ngày, chỉ lưu SHA-256 trên DB), mã hóa **AES-GCM bằng Android Keystore** trong DataStore. Refresh token xoay vòng mỗi lần làm mới; nếu phát hiện dùng lại token cũ → thu hồi toàn bộ chuỗi phiên và ghi audit `REFRESH_TOKEN_REUSE`.
  - **Web Portal & iPhone PWA**: Cookie `HttpOnly`, `Secure`, `SameSite=Strict` tách biệt phiên web và mobile.
  - Mọi thao tác đăng xuất, đổi/đặt lại mật khẩu, đổi vai trò hoặc khóa tài khoản đều tăng `token_version` (`tv`) để vô hiệu hóa mọi phiên cũ ngay lập tức.
- **OTP quên mật khẩu**: Lưu dạng HMAC-SHA256 kèm `OTP_PEPPER`, có hạn 10 phút, tối đa 5 lần thử và chỉ dùng một lần.

---

## 4. Ví điện tử & Thanh toán (VietQR tự động qua SePay)

### Người dùng làm gì?
- **Xem ví & lịch sử giao dịch**: Xem số dư hiện tại, lọc lịch sử nạp tiền / chi tiêu / hoàn tiền.
- **Nạp tiền vào ví** (từ `10.000 ₫` đến `10.000.000 ₫`):
  - Chọn mệnh giá nhanh hoặc nhập số tiền → chọn kênh **Chuyển khoản ngân hàng (VietQR)** → tạo lệnh thanh toán có mã QR và nội dung chuyển khoản `SPK...` (hạn 15 phút).
  - **Lưu ảnh QR**:
    - Trên **App Android**: bấm **Lưu ảnh QR vào thư viện** để lưu trực tiếp ảnh PNG vào `Pictures/SmartPark` qua `MediaStore` (không bật hộp thoại chia sẻ).
    - Trên **iPhone PWA**: nhấn giữ trực tiếp lên ảnh QR → *Lưu vào Ảnh*; trên trình duyệt Android/PC bấm **Tải ảnh QR**.
  - Quét mã QR trên ứng dụng ngân hàng và chuyển đúng số tiền + giữ nguyên nội dung `SPK...`.
- **Thanh toán bằng ví**: Dùng số dư ví để mua vé tham quan hoặc trả phí lượt chơi ngay lập tức; tiền hoàn khi hủy vé/bảo trì cũng được ghi có tự động vào ví.

### Cách hoạt động phía sau
```mermaid
sequenceDiagram
    participant U as Khách (App/PWA)
    participant API as Smart Park API
    participant Bank as Ngân hàng & SePay
    participant Tun as Cloudflare Tunnel → Nginx :8081

    U->>API: POST /api/v1/payments/intents (Idempotency-Key)
    API-->>U: Trả mã VietQR + nội dung SPK... (PENDING, hạn 15 phút)
    U->>Bank: Chuyển khoản thật qua app ngân hàng
    Bank->>Tun: SePay gửi POST /api/v1/payments/webhooks/sepay (Authorization: Apikey)
    Tun->>API: Chỉ chuyển tiếp đường dẫn /api/v1/payments/webhooks/*
    API->>API: Kiểm tra API Key → Tiền vào → Khớp STK & số tiền → Khóa dòng FOR UPDATE
    API->>API: Ghi có ví (sổ cái chỉ-INSERT) & chuyển lệnh SUCCEEDED
    API-->>U: Đẩy sự kiện SSE PAYMENT_SUCCEEDED (tự cập nhật số dư tức thì)
```

- **An toàn giao dịch tiền**: Bắt buộc `Idempotency-Key` chống gửi trùng; khóa dòng ví `FOR UPDATE`; ràng buộc DB `balance >= 0`; bảng `wallet_transactions` có trigger chặn `UPDATE`/`DELETE` (sổ cái bất biến).
- **Bảo mật Cloudflare Tunnel**: Container `tunnel` chỉ nối vào cổng nội bộ `nginx:8081` (không mở ra host), chỉ cho phép duy nhất `/api/v1/payments/webhooks/*`, toàn bộ Web Portal và API khác trả `404` từ Internet.
- **Xử lý ngoại lệ an toàn**:
  - SePay gửi trùng cùng giao dịch (`SEPAY-<id>`) → xử lý idempotent, không bao giờ cộng tiền 2 lần.
  - Chuyển sai số tiền → ghi audit `WEBHOOK_AMOUNT_MISMATCH`, không tự cộng ví.
  - Tiền về sau khi lệnh đã hết hạn 15 phút → tự động chuyển sang trạng thái **`REVIEW`** để nhân viên/admin đối soát thủ công rồi mới ghi có ví (không xuất vé quá hạn).

---

## 5. Mua vé, Quản lý vé & QR động vào cổng (check-in 1 lần)

### Người dùng làm gì?
- **Mua vé**: Chọn ngày tham quan, chọn các hạng vé (vd. Vé thường, Vé VIP kèm lượt Fast-Pass), tối đa 10 vé/đơn → thanh toán bằng **Ví Smart Park** hoặc **VietQR** (trả trực tiếp qua VietQR sẽ tự động phát hành vé ngay sau khi tiền về).
- **Quản lý vé (`Vé của tôi`)**: Xem danh sách vé theo trạng thái (`ISSUED`, `CHECKED_IN`, `CANCELLED`, `EXPIRED`), hủy vé chưa dùng (`ISSUED`) để nhận hoàn tiền vào ví.
- **Xuất trình QR qua cổng (chỉ check-in 1 lần, không cần check-out)**:
  - **QR đơn**: Mở chi tiết 1 vé `ISSUED` hôm nay → hiển thị mã QR động tự làm mới kèm đếm ngược.
  - **QR nhóm**: Tích chọn nhiều vé `ISSUED` hôm nay (ví dụ cả gia đình cùng vào cổng) → bấm **QR nhóm** để nhân viên chỉ cần quét 1 mã duy nhất cho cả nhóm.
  - Sau khi quét thành công (`CHECKED_IN`), vé hiển thị *"Đã vào cổng · Hợp lệ chơi các trò hôm nay"* và không cần mở điện thoại quét ra cổng.

### Cách hoạt động phía sau
- **Quy tắc bán vé**: Theo múi giờ `Asia/Ho_Chi_Minh`, tự động cắt bán trước giờ đóng cửa **30 phút**; kiểm tra sức chứa ngày (`daily_capacity`) và giữ chỗ tối đa 15 phút cho lệnh đang chờ thanh toán (tác vụ nền `sweeper` chạy mỗi 30 giây để giải phóng lệnh hết hạn).
- **QR ký số chống giả mạo & chống Replay Attack**:
  - Cấu trúc token: `PK1.<base64url(payload)>.<base64url(Ed25519 signature)>`.
  - Payload chứa `v`, `typ` (`TICKET` / `BOOKING` / `QUEUE`), `rid`, `uid`, `iat`, `exp` (TTL **60 giây**), và `jti` dùng một lần (không chứa thông tin cá nhân).
  - App tự làm mới QR mỗi ~45 giây và bật **`FLAG_SECURE`** chặn chụp/quay màn hình.
  - Khi nhân viên cổng quét (`action = CHECK_IN`), trong **một transaction duy nhất**, backend kiểm tra: định dạng → chữ ký Ed25519 → thời hạn (±5 giây lệch giờ) → đúng chốt quét → chèn `jti` vào bảng `qr_nonces` (trùng → từ chối `REPLAY`) → khóa dòng vé `FOR UPDATE`:
    - `ISSUED` → `CHECKED_IN` (chấp nhận vào cổng).
    - Vé đã `CHECKED_IN` mà cố quét lại → từ chối với mã **`ALREADY_USED`** (mỗi vé chỉ vào cổng đúng 1 lần).
    - Cuối ngày sang hôm sau, tác vụ nền `sweeper` tự động đóng phiên vé đã check-in.

---

## 6. Trò chơi, Tình trạng đông/vắng, Vé lượt có phí & Suất chiếu cố định

### 3 nhóm trải nghiệm trò chơi thực tế
Hệ thống bỏ cơ chế hàng chờ ảo rườm rà và phân loại trò chơi theo 2 thuộc tính **`requires_booking`** (có suất giờ cố định hay không) và **`price`** (miễn phí hay tính phụ phí), kết hợp hiển thị trực tiếp **mức độ đông khách (`crowd_level`)**: **Đang vắng (`LOW`)**, **Vừa phải (`MEDIUM`)**, **Đang đông (`HIGH`)** (nhân viên chốt trò chơi cập nhật 1 chạm).

| Nhóm trò chơi | Điều kiện | Khách làm gì? |
| --- | --- | --- |
| **1. Trò chơi miễn phí, vào tự do** | `requires_booking = false`, `price = 0 ₫` *(đa số trò chơi phổ thông)* | Khách đã check-in vào cổng tự đi dạo, xem nhãn **Đang vắng / Vừa phải / Đang đông** trên danh sách hoặc Bản đồ, rồi vào xếp hàng trực tiếp chơi mà **không cần đặt chỗ hay quét mã QR**. |
| **2. Trò chơi tính phụ phí, vào tự do** | `requires_booking = false`, `price > 0 ₫` *(vd. Tháp rơi tự do, Đĩa bay, Thuyền vượt sóng…)* | Bấm **Mua lượt chơi · Nhận QR** ngay tại màn chi tiết trò chơi (trừ ví hoặc dùng lượt VIP Fast-Pass). Mã QR **có hiệu lực cả ngày hôm nay** (không hết hạn sau 10 phút), khi nào tới lượt thì đưa nhân viên quét; hủy trước khi quét sẽ được hoàn tiền/lượt VIP về ví. |
| **3. Trò chơi theo suất giờ cố định** | `requires_booking = true` *(vd. **Rạp phim 5D**)* | Chọn ngày và **khung giờ cố định (`RideSlot`)** còn chỗ → đặt bằng ví hoặc VIP Fast-Pass (tối đa 5 lượt/ngày, hủy trước 30 phút để hoàn tiền). |

> **Nạp nhanh VietQR ngay tại màn trò chơi**: Khi mua lượt chơi có phí hoặc đặt suất giờ cố định mà số dư ví không đủ, giao diện tự tính số tiền thiếu và hiển thị nút **Nạp nhanh qua VietQR** ngay tại chỗ (tự cộng tiền qua SePay Webhook rồi tiếp tục mua mà không cần thoát màn hình).

### Cách hoạt động phía sau
- **Cập nhật mật độ khách theo thời gian thực**: Nhân viên phụ trách trò chơi (`RIDE`) hoặc `ADMIN` gọi `PATCH /api/v1/staff/rides/{id}/crowd-level` (`LOW`/`MEDIUM`/`HIGH`). Backend kiểm tra phân công chốt trực (`check_ride`) và phát sự kiện SSE `RIDE_STATUS_CHANGED` để toàn bộ App, PWA và Bản đồ cập nhật ngay.
- **Chống đặt quá tải đồng thời**: Đặt suất giờ cố định cập nhật nguyên tử `UPDATE ride_slots SET booked_count = booked_count + :qty WHERE booked_count + :qty <= capacity`.
- **Vé lượt có phí (`POST /api/v1/rides/{id}/walk-up`)**: Yêu cầu vé đã `CHECKED_IN` hôm nay, kiểm tra `Idempotency-Key`, cấp ngay vé lượt `CALLED` (`entry_mode = WALK_UP`) dùng cả ngày hôm nay (chỉ tự hết hạn sang ngày mới bởi `sweeper`). Khi nhân viên quét tại đúng chốt trò chơi (`action = RIDE`), trạng thái chuyển sang `RIDDEN` (hoặc `USED` với đặt suất).

---

## 7. Bản đồ công viên tương tác (`ParkMap`)

### Người dùng làm gì?
- Xem sơ đồ tổng thể các khu vực và vị trí từng trò chơi (trên Android, iPhone PWA và Web Portal).
- Tìm kiếm trò chơi theo tên/khu vực, xem tình trạng đóng/mở, giá phụ phí và mức độ đông khách (**Đang vắng / Vừa phải / Đang đông**).
- Chọn điểm xuất phát để xem **đường đi gợi ý** tới trò chơi mong muốn, bấm trực tiếp từ bản đồ để chuyển sang màn chi tiết (Đặt khung giờ / Mua lượt chơi / Xem trò chơi).

### Cách hoạt động phía sau
- Dữ liệu bản đồ được phục vụ từ `GET /api/v1/park/map` kết hợp trạng thái vận hành trực tiếp của các trò chơi.
- Trên Android (`ParkMapScreen`), WebView tải giao diện `/native-map` và gọi `/api/v1/park/map` thông qua lớp `shouldInterceptRequest` của OkHttp: tài nguyên HTML/JS/CSS dùng client không token, chỉ riêng API bản đồ dùng client có Bearer token (script không bao giờ đọc được token), đồng thời luôn đi qua `ParkTrust` CA pinning trên mọi IP LAN động.
- Khi có sự kiện SSE mới, bản đồ tự phát sự kiện `park-update` để làm mới trạng thái trò chơi theo thời gian thực.

---

## 8. Chức năng dành cho Nhân viên (`STAFF`)

Nhân viên được Admin phân công vào một trong 3 chốt trực (RBAC kiểm tra quyền tại mọi API):

| Chốt trực | Chức năng & Cách hoạt động |
| --- | --- |
| **Cổng (`GATE`)** | Quét mã QR vé vào cổng 1 lần (`CHECK_IN`) bằng CameraX + ML Kit (Android) hoặc `jsQR` (PWA); hỗ trợ quét QR nhóm nhiều vé cùng lúc; tra cứu lịch sử vé tại **Tra cứu vé** trên Web Portal và xử lý `manual-checkin` khi cần thiết. |
| **Trò chơi (`RIDE`)** | Mở bảng **Điều phối** đúng trò chơi được phân công để **bấm 1 chạm cập nhật mức độ đông khách** (`Đang vắng` / `Vừa phải` / `Đang đông`), xem danh sách vé lượt/đặt suất trong ngày, và dùng **Quét QR** xác nhận khách lên trò chơi (`BOOKING_SCANNED`). |
| **Quầy (`COUNTER` / POS)** | Mở **Quầy POS** trên Web Portal để tra cứu khách theo chính xác email hoặc SĐT, **bán vé trực tiếp** (thu tiền mặt/chuyển khoản tại quầy và xuất vé ngay) hoặc **nạp tiền vào ví khách**; xử lý bảng **Đối soát chuyển khoản** (duyệt/từ chối các lệnh `PENDING`, xử lý lệnh đến muộn ở `REVIEW`/`EXPIRED`). |

---

## 9. Chức năng Quản trị (`ADMIN` trên Web Portal)

- **Tổng quan & Báo cáo (`Tổng quan`)**:
  - Xem chỉ số vận hành theo thời gian thực (số khách đang trong công viên chỉ tính vé `CHECKED_IN`, tổng vé bán, doanh thu thực thu theo kỳ).
  - Doanh thu chỉ tính từ đơn bán vé/dịch vụ (`ticket_orders`), **không tính khoản nạp ví là doanh thu**, và trừ khoản hoàn vé đúng 1 lần theo ngày hạch toán.
- **Quản lý Tài khoản (`Tài khoản`)**: Tạo tài khoản nhân viên, đổi vai trò (`VISITOR`/`STAFF`/`ADMIN`), phân công chốt trực (`GATE`/`COUNTER`/`RIDE` + gán trò chơi phụ trách), khóa/mở khóa tài khoản. Khi đổi vai trò hoặc chốt, phiên cũ tự bị thu hồi để buộc đăng nhập lại.
- **Quản lý Danh mục (`Hạng vé`, `Trò chơi`, `Lịch mở cửa`, `Bản đồ`)**:
  - Thêm/sửa hạng vé, trò chơi (kèm tạo hàng loạt khung giờ `slots` theo khoảng ngày & bước phút), tùy chỉnh giờ mở/đóng cửa từng ngày và chỉnh sửa các điểm trên bản đồ công viên.
  - **Đóng ngày / Bảo trì an toàn**: Trước khi đóng ngày hoặc bảo trì trò chơi, hệ thống trả về bản xem trước ảnh hưởng (`impact_token`: số vé, lượt đặt, hàng đợi, tổng tiền hoàn). Chỉ khi gửi lại đúng `impact_token` với `cancel_and_refund=true`, hệ thống mới hủy đồng bộ và hoàn tiền vào ví khách.
  - **Xóa thông minh & Khôi phục (`Đã lưu trữ`)**: Kiểm tra ảnh hưởng trước khi xóa (`delete-impact`): mục chưa dùng thì xóa vĩnh viễn, mục đã có lịch sử thì lưu trữ mềm và có thể khôi phục lại tại **Đã lưu trữ**; chặn xóa nếu còn nghiệp vụ đang mở.
- **Cấu hình Thanh toán (`Thanh toán`)**:
  - Cài đặt tài khoản ngân hàng thụ hưởng VietQR (có bước **Xem trước QR** kiểm tra trước khi lưu), bật/tắt các phương thức thanh toán, thiết lập `webhook_secret` (mã hóa AES-GCM bằng `PAYMENT_ENCRYPTION_KEY`) và sao chép URL **SePay Webhook** công khai.
- **Sổ giao dịch & Nhật ký (`Sổ giao dịch`, `Nhật ký`)**:
  - Tra cứu toàn bộ giao dịch ví, đơn hàng và nhật ký kiểm toán bảo mật (`LOGIN_FAILED`, `REFRESH_TOKEN_REUSE`, `QR_SCAN_REJECTED`, `WEBHOOK_REJECTED`, `PAYMENT_SUCCEEDED`,...).
