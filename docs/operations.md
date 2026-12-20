# Vận hành Smart Park

## Chuẩn bị

Chạy `python infra/scripts/init_env.py` cho lần cài mới. Giữ bí mật file `.env`. Nếu nâng cấp hệ thống cũ, giữ các khóa cũ và bổ sung `PAYMENT_ENCRYPTION_KEY` gồm 64 ký tự hex ngẫu nhiên. Sao lưu khóa này tách biệt với bản sao PostgreSQL. Đổi khóa trực tiếp sẽ khiến các cấu hình cổng đã mã hóa không đọc được.

Chạy `docker compose up -d --build --wait`. API tự chạy Alembic, `seed.py` và `refresh_sample_live.py` (khi `REFRESH_SAMPLE_TODAY=true` và DB có sẵn bộ tài khoản mẫu `sample_code IS NOT NULL`) trước khi phục vụ: tự bổ sung dữ liệu sống động cho ngày hôm nay (khách `CHECKED_IN`, doanh thu, vé lượt có phí, suất đặt *Rạp phim 5D* chừa sẵn ghế trống, mật độ đông/vắng cho 15 trò chơi) đồng thời tự dọn dữ liệu mẫu cũ hơn 90 ngày theo cửa sổ trượt để giữ dung lượng ổn định mà không chạm vào tài khoản thật hay trigger bất biến `wallet_transactions_append_only`. Revision `20261217_business` giữ vé cũ với `order_id` trống. Vé VIP đang có hiệu lực được cấp ba lượt. Các khung giờ tương lai đã có khách giữ nguyên dữ liệu. Hãy sao lưu cơ sở dữ liệu trước khi nâng cấp. Muốn quay về bản cũ sau khi nhận giao dịch mới, cần đối soát thay đổi và khôi phục bản sao tương ứng. Downgrade sẽ làm mất bảng nghiệp vụ mới.

Mở [Web Portal](https://localhost/) sau khi tin cậy CA nội bộ của dự án. Cấu hình tên máy và cổng HTTPS khớp chứng chỉ khi truy cập qua LAN. [Swagger UI](https://localhost/docs) nằm ngoài nhóm API có CSP nghiêm ngặt.

| Tài khoản mẫu | Công việc | Biến mật khẩu |
|---|---|---|
| admin@park.local | Quản trị Web và quét khẩn cấp | SEED_ADMIN_PASSWORD |
| staff@park.local | Cổng | SEED_STAFF_PASSWORD |
| visitor@park.local | Android hoặc iPhone | SEED_VISITOR_PASSWORD |

Chỉ có ba tài khoản mẫu. Trong **Tài khoản**, sửa nhân viên để chuyển giữa cổng, quầy và trò chơi. Chọn thêm trò chơi nếu phân công tại chốt trò chơi. Không dùng mật khẩu thử nghiệm trên mạng dùng chung. Đổi mật khẩu và khóa tài khoản mẫu trước khi sử dụng dữ liệu thật. Khi thay đổi chốt hoặc vai trò, nhân viên phải đăng nhập lại.

## Quản lý dữ liệu

Trước khi nâng cấp, sao lưu PostgreSQL và khóa mã hóa. Revision `20261218_catalog` lưu trữ hai tài khoản chốt cũ, thu hồi phiên của họ, giữ lịch sử giao dịch và chọn cấu hình VietQR đang bật, ưu tiên mặc định rồi bản cập nhật mới nhất. Revision `20261218_draft` đưa thông tin ngân hàng còn thiếu tên chủ tài khoản trở lại biểu mẫu ở trạng thái tắt. Dữ liệu mẫu khác và tài khoản đã đăng ký vẫn còn. Khi cần quay lại, phục hồi bản sao lưu đồng bộ với phiên bản ứng dụng cũ.

Chọn **Xóa** để xem ảnh hưởng. Hệ thống xóa vĩnh viễn mục chưa dùng, lưu trữ mục có lịch sử và chặn khi còn nghiệp vụ phải giải quyết. Khôi phục danh mục trong **Đã lưu trữ**. Phân công lại nhân viên sau khi khôi phục. Xóa lịch tùy chỉnh sẽ trả ngày đó về giờ mở cửa mặc định. Để ngừng bán, chọn đóng ngày. Tài khoản thụ hưởng từng phát sinh giao dịch có thể được khôi phục khi chưa có tài khoản hiện hành. Tài khoản vừa khôi phục ở trạng thái tắt. Xác nhận thông tin trước khi bật.

## Bán vé, ca trực và sự cố

- Trên Android, chọn ngày và tối đa 10 vé. Khách có thể trả bằng ví hoặc tạo lệnh thanh toán. Chọn nhiều vé `ISSUED` hôm nay để qua cổng theo nhóm; mỗi vé chỉ check-in vào cổng 1 lần (không cần quét check-out).
- Trên POS, tra cứu chính xác email hoặc số điện thoại, chọn khách, kiểm tra số tiền đã nhận và xác nhận bán hoặc nạp. Các khoản nạp không được tính vào doanh thu. Hoàn vé sẽ ghi có ví khách.
- Trò chơi chia 3 chế độ theo `requires_booking` và `price`: miễn phí vào tự do (không cần QR/đặt chỗ), có phụ phí vào tự do (mua vé lượt `walk-up` dùng cả ngày hôm nay, hủy trước khi quét để hoàn tiền/VIP), và suất giờ cố định (`requires_booking = true`, ví dụ *Rạp phim 5D*). Nhân viên chốt trò chơi cập nhật mức độ đông khách (`Đang vắng`/`Vừa phải`/`Đang đông`) qua `PATCH /api/v1/staff/rides/{id}/crowd-level`. Một nhóm VIP cần đủ một vé còn lượt cho mỗi người.
- Khi đóng ngày hoặc bảo trì, xem số vé, lượt chơi, lệnh giữ chỗ và tiền hoàn. Gửi lại `impact_token` với `cancel_and_refund=true`. Nếu có người vừa mua vé hay thay đổi lượt, tải lại bản xem trước. Đóng trò chơi chỉ ảnh hưởng đến các lượt chơi của trò đó.
- Ngày hoạt động dùng múi giờ Asia/Ho_Chi_Minh. Cắt bán trước khi đóng cửa 30 phút. Lệnh giữ vé hết hạn sau tối đa 15 phút. Quy trình nền chạy mỗi 30 giây.

## Nhận tiền

Mở **Thanh toán** trên Web bằng tài khoản quản trị. Trong **Tài khoản nhận tiền**, chọn ngân hàng, nhập số tài khoản và tên chủ tài khoản. Bấm **Xem trước QR**, kiểm tra thông tin rồi xác nhận lưu để bật VietQR. Mục **Nâng cao** chỉ dành cho cấu hình khóa và mã đối tác. Việc thay tài khoản không thay đổi nơi quyết toán trên hệ thống của MoMo hoặc VNPay. Khi kết nối cổng thật phải đăng ký và đối chiếu cùng một tài khoản với từng đối tác. Dùng mã xem trước để kiểm tra dữ liệu nhận bằng ứng dụng ngân hàng trước khi chuyển tiền. Mã QR chỉ chứa chỉ dẫn chuyển khoản. Trạng thái trả tiền được xác nhận riêng.

| Kênh | Cấu hình và xác nhận |
|---|---|
| VietQR | Nhân viên đối chiếu sao kê và duyệt với mã giao dịch hoặc dùng webhook do hệ thống nhận biến động số dư gửi |
| MoMo Sandbox | Merchant code tương ứng partnerCode, access key và secret key. IPN tại `/api/v1/payments/webhooks/momo` |
| VNPay Sandbox | Merchant code tương ứng TmnCode và hash secret. Đăng ký IPN dạng GET tại `/api/v1/payments/webhooks/vnpay` |
| Nguồn liên kết | Chỉ chạy mô phỏng. OTP email 6 số có hạn 3 phút, khóa sau 5 lần sai. Chỉ nhập dữ liệu thử nghiệm |

Đặt `PAYMENT_PUBLIC_URL` thành địa chỉ gốc HTTPS công khai cho hai Sandbox. Cổng trả trình duyệt về `/payment-result`. Backend chỉ chấp nhận xác nhận đã ký từ cổng hoặc thao tác đối soát đúng quyền. Không dùng khóa Sandbox với sổ giao dịch thực. Phiên bản này chưa kết nối merchant production.

### Webhook ngân hàng & Tự động cộng tiền qua SePay

#### 1. Tự động cộng tiền VietQR qua SePay (khuyên dùng)
- Khi chạy `Start-SmartPark.cmd` (có Internet), hệ thống tự khởi động thêm container `tunnel` (Cloudflare Quick Tunnel) chỉ nối vào cổng nội bộ `nginx:8081` — **chỉ mở duy nhất đường dẫn `/api/v1/payments/webhooks/`**, mọi route khác (Web Portal, API người dùng, Swagger) đều chặn `404`.
- URL webhook công khai dạng `https://<random>.trycloudflare.com/api/v1/payments/webhooks/sepay` được in trực tiếp ra Terminal và hiển thị sẵn (kèm nút sao chép) trong mục **Thanh toán → Tự động cộng tiền VietQR (SePay Webhook)** trên Web Portal.
- Cấu hình trong **Web Portal → Thanh toán**:
  1. Thiết lập tài khoản ngân hàng thụ hưởng và bật **Chuyển khoản ngân hàng (VietQR)**.
  2. Bấm **Đặt API Key SePay** (hoặc **Nâng cao** của kênh VietQR) để lưu `webhook_secret` (mã hóa AES-GCM trong DB).
- Cấu hình trên **my.sepay.vn → Tích hợp Webhooks → Thêm Webhook**:
  1. Dán URL `.../api/v1/payments/webhooks/sepay`.
  2. Kiểu chứng thực: **API Key**, điền đúng giá trị `webhook_secret` đã đặt (SePay gửi `Authorization: Apikey <secret>`).
  3. Sự kiện: **Chỉ tiền vào**.
- Khi khách quét VietQR chuyển đúng số tiền và nội dung `SPK...`, hệ thống tự xác thực khóa, đối khớp số tài khoản + số tiền, chống trùng giao dịch (`SEPAY-<id>`), tự động cộng ví (hoặc phát hành vé) và đẩy thông báo SSE lên điện thoại ngay lập tức. *(Nếu muốn tắt Tunnel khi chạy hoàn toàn offline, dùng `Start-SmartPark.cmd --no-tunnel`.)*

#### 2. Webhook ngân hàng tùy chỉnh (`/api/v1/payments/webhooks/bank_vietqr`)
Gửi POST tới `/api/v1/payments/webhooks/bank_vietqr` với JSON UTF-8. Header `X-Signature` là HMAC-SHA256 dạng hex trên nguyên văn body bằng webhook secret của kênh. Nếu dịch vụ biến động số dư có định dạng khác, cần chuyển đổi tại hệ thống tích hợp đã xác minh nguồn.

```json
{"reference_code":"SPK123456789ABC","external_tx_id":"BANK-123","status":"SUCCEEDED","amount":100000}
```

Mã giao dịch duy nhất trong mỗi kênh. Nếu tiền đến sau hạn, bản ghi chuyển sang `REVIEW`. Nhân viên kiểm tra chứng từ rồi duyệt đúng mã giao dịch để ghi có ví. Hệ thống không phát hành vé quá hạn. Với chuyển khoản thủ công đến muộn, tìm trong danh sách `EXPIRED`, nhập mã giao dịch, sau đó xác nhận ở danh sách `REVIEW`.

### Môi trường mô phỏng

Chạy `python demo/main.py --run all --no-emulator` để khởi tạo dự án Compose riêng `park-evidence`. Web demo dùng [cổng 18443](https://127.0.0.1:18443/) và mật khẩu trong `demo/.env`. Các cờ `PAYMENT_SIMULATION` và `ALLOW_LEGACY_MOCK_TOPUP` chỉ có hiệu lực ngoài production. Bản demo bỏ qua giờ cắt bán để bài kiểm tra có thể chạy ban đêm.

Đọc OTP từ nhật ký thư trong Mailpit. Stack chính mở Mailpit tại [localhost](http://localhost:8025/). Stack trình diễn mở Mailpit riêng tại [cổng 18025](http://localhost:18025/). Email xác nhận thao tác mô phỏng của khách. Hệ thống không có quyền truy cập tài khoản ngân hàng cá nhân.

## Kiểm thử và giám sát

Sau khi khởi động dự án demo `park-evidence`, chạy `python -X utf8 demo/test_pos.py` để kiểm tra bán vé, nạp ví, thông báo thanh toán qua SSE, phân công chốt, tạo lịch hai ngày và xác nhận bảo trì trên Edge. Bài kiểm thử tạo tài khoản, giao dịch và trò chơi mẫu trong cơ sở dữ liệu demo.

- Chạy `docker compose --profile test run --rm --build tests` trên cơ sở dữ liệu riêng `park_test`. Fixture dựng lại schema của DB test.
- Chạy `npm --prefix web ci`, `npm --prefix web run typecheck`, `npm --prefix web run build`. Sau khi cài bộ công cụ demo, chạy `python demo/test_portal.py` để kiểm tra các màn hình và phiên Web trên Edge.
- Trong thư mục Android chạy `.\gradlew.bat testDebugUnitTest assembleDebug` rồi `.\gradlew.bat -PparkDemo=true :app:assembleDebug`.
- Chạy `python -X utf8 demo/main.py --run all` để ghi video kèm giả lập. Thêm `--no-emulator` nếu kiểm tra độc lập năm cơ chế backend.
- Xem `docker compose ps`, `docker compose logs api nginx`, nhật ký audit và các khoản `REVIEW`. SSE hiện dùng một tiến trình FastAPI. Khi kết nối lại, ứng dụng tải dữ liệu REST để bù các sự kiện bị lỡ. Cần dùng kênh truyền sự kiện chung trước khi tăng số worker.

## Kết nối điện thoại khi đổi IP LAN (Android & iPhone)

1. Dùng mạng Wi-Fi riêng tin cậy cho máy chủ Windows và điện thoại. Nhấp đúp `Start-SmartPark.cmd` để khởi động toàn bộ stack và xuất mã QR. Nếu máy chủ đã chạy và chỉ vừa đổi Wi-Fi/IP, chạy lại `Start-SmartPark.cmd` sẽ tự động bỏ qua bước build Docker để cập nhật IP và xuất QR ngay (thêm `--build` khi cần build lại image). Nếu máy có VPN hay nhiều card mạng, chỉ rõ IPv4 Wi-Fi bằng `Start-SmartPark.cmd --ip 192.168.1.20`.
2. Script tự kiểm tra `/api/v1/health` qua HTTPS; nếu IP mới chưa có trong SAN của `server.crt`, hệ thống tự gọi `init` với `PARK_EXTRA_IP` để ký lại chứng chỉ server mà **giữ nguyên Root CA (`infra/certs/ca.crt`)**, nạp lại Nginx, in mã QR ngay trên terminal và mở trang `https://localhost/install` (đồng thời cập nhật nút **QR điện thoại** trên Web Portal).
3. **Trên Android (APK)**:
   - Mở Smart Park → bấm **Quét QR** tại màn Đăng nhập, màn **Chưa kết nối được máy chủ** (tự khôi phục phiên sau khi đổi IP), hoặc **Tài khoản → Máy chủ kết nối** rồi quét mã QR chuẩn (`https://<IP>/app/`).
   - Hoặc chọn tab **Camera Android** trên trang `/install` (`smartpark://connect?url=...&fp=...`) để quét bằng Camera mặc định của Android → Smart Park tự mở hộp thoại xác nhận trước khi kiểm tra chứng chỉ CA và lưu.
   - Có thể nhập tay IP (`192.168.x.x`) hoặc bấm **Khôi phục mặc định** (`10.0.2.2`). App luôn yêu cầu HTTPS TLS 1.2/1.3 và đối chiếu Root CA ghim trong APK. Nếu xóa `infra/certs/` để tạo Root CA mới, cần build lại APK một lần.
4. **Trên iPhone (PWA)**:
   - Lần đầu, chuyển riêng chứng chỉ công khai `infra/certs/ca.crt` sang iPhone qua kênh tin cậy, đối chiếu dấu vân tay SHA-256 với kết quả script và bật tin cậy cho `ATBM Team8 Park Root CA` (Cài đặt chung → Giới thiệu → Cài đặt tin cậy chứng nhận). Xem [hướng dẫn chứng chỉ của Apple](https://support.apple.com/en-us/102390).
   - Quét QR chuẩn bằng Camera iPhone → mở Safari → Chia sẻ → Thêm vào Màn hình chính → Mở dưới dạng ứng dụng web. Xem [hướng dẫn Safari](https://support.apple.com/guide/iphone/open-as-web-app-iphea86e5236/ios).
5. Dùng tài khoản chính trong `.env`. Nếu điện thoại không chạm tới cổng 443 trên LAN, kiểm tra Windows Firewall đã cho phép kết nối vào cổng HTTPS của Smart Park trên mạng Private (không mở cổng demo 18443).

Chạy `python -X utf8 demo/test_mobile.py` và `python -X utf8 demo/test_mobile.py webkit` sau khi cài trình duyệt Playwright tương ứng. Kiểm thử cấu hình bằng `python -X utf8 demo/test_settings.py`. Các bài này chỉ ghi dữ liệu vào park-evidence.
