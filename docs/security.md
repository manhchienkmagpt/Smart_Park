# Thiết kế bảo mật

Đối chiếu OWASP ASVS 5.0 (skill `security-guidance`) và MASVS v2 (skill `mobile-security-*`).
Mã ASVS được ghi ngay trong comment mã nguồn tại chỗ áp dụng.

## 1. Băm mật khẩu bằng Argon2id
- `argon2-cffi`, `Type.ID`, memory 64 MiB, time 3, parallelism 4, salt 16 byte, hash 32 byte;
  định dạng lưu `$argon2id$v=19$m=65536,t=3,p=4$...`.
- Đổi tham số → hash được nâng cấp lần đăng nhập kế tiếp (`check_needs_rehash`).
- Băm chạy trong thread pool để không chặn event loop.
- Chính sách (ASVS 6.2): 8–128 ký tự, **không** ép thành phần ký tự (6.2.5), chặn 10.000 mật khẩu
  phổ biến (6.2.4) và từ ngữ cảnh: phần trước @ của email, "park", "congvien" (6.2.11).
- Email không tồn tại vẫn chạy verify với hash giả → thời gian phản hồi đồng đều.

## 2. Xác thực và quản lý phiên bằng JWT
- Access token HS256, 15 phút; claim `sub, role, tv, jti, iat, nbf, exp, iss, aud, typ`.
  Giải mã cố định `algorithms=["HS256"]`, bắt buộc `iss/aud/exp` → chặn `alg=none`, token sai
  đối tượng, token hết hạn (ASVS 9.1.1, 9.1.2, 9.2.1, 9.2.3).
- Mỗi request đối chiếu `tv` với `users.token_version` → thu hồi tức thì khi đăng xuất, đổi/đặt lại
  mật khẩu, khoá tài khoản, đổi vai trò (ASVS 7.4).
- Refresh token 256 bit ngẫu nhiên, chỉ lưu SHA-256; xoay vòng mỗi lần dùng. Dùng lại token đã xoay
  → thu hồi toàn bộ family + audit `REFRESH_TOKEN_REUSE`.
- Chống brute force: 5 lần sai → khoá 15 phút (HTTP 423); rate limit theo IP ở FastAPI và Nginx.
- Quên mật khẩu: phản hồi giống hệt dù email có tồn tại; OTP 6 số lưu HMAC-SHA256 (pepper),
  hạn 10 phút, tối đa 5 lần thử, dùng một lần; đặt lại thành công thu hồi mọi phiên.
- App Android: token mã hoá AES-256-GCM bằng khoá Android Keystore (StrongBox nếu có), lưu DataStore;
  `allowBackup=false`. OkHttp `Authenticator` refresh **một lần** cho nhiều 401 song song,
  không refresh khi 403; refresh bị từ chối → xoá phiên, quay về đăng nhập.

## 3. Mã hoá đường truyền HTTPS/TLS
- Nginx: chỉ TLS 1.2/1.3, bộ mã ECDHE + AEAD, tắt session ticket, HSTS, `X-Frame-Options`,
  `X-Content-Type-Options`, CSP; cổng 80 chỉ trả 301 sang HTTPS. API và DB không mở cổng ra host.
- Chứng chỉ: CA nội bộ (EC P-256) + chứng chỉ server có SAN `localhost`, `10.0.2.2`, IP LAN;
  khoá CA nằm riêng `infra/certs/private/`, không mount vào Nginx.
- App: `cleartextTrafficPermitted=false`, không tin CA người dùng cài; OkHttp dùng TrustManager chỉ
  chứa CA dự án (tương đương pin ở mức CA) và `ConnectionSpec` TLS 1.2/1.3.

## 4. Phân quyền truy cập API theo vai trò (RBAC)
- `core/rbac.py` là nơi duy nhất ánh xạ vai trò → quyền; vai trò lạ bị từ chối (deny by default).
- Mọi route nghiệp vụ dùng `Depends(require(Perm.X))`; quét QR tại trò chơi cần thêm `scan:ride`.
- Chống IDOR: tài nguyên cá nhân luôn lọc theo `user_id`; truy cập của người khác trả 404.
- Đăng ký luôn tạo VISITOR (trường `role` từ client bị bỏ qua); chỉ ADMIN đổi vai trò, không tự hạ quyền.

## 5. QR Code có chữ ký, thời hạn và chống Replay Attack
- Token: `PK1.<base64url(payload)>.<base64url(Ed25519 sig)>`; chữ ký ký trên chuỗi đã mã hoá
  (không malleability). Payload: `v, typ (TICKET|BOOKING|QUEUE), rid, uid, iat, exp, jti`.
  Không chứa tên/email.
- Khoá riêng Ed25519 sinh trong volume `qrkeys` (quyền 0600), không nằm trong mã nguồn hay image.
- App lấy QR động TTL 60 s, tự làm mới; màn hình QR bật `FLAG_SECURE` (chặn chụp màn hình).
- Khi quét (một transaction): định dạng → chữ ký → hạn (±5 s lệch giờ) → loại QR đúng điểm quét
  → `INSERT qr_nonces(jti)` (trùng → `REPLAY`) → khoá dòng tài nguyên, kiểm chủ sở hữu và trạng thái.
  Bị từ chối → rollback (nonce không bị tiêu) và ghi audit `QR_SCAN_REJECTED` bằng transaction riêng.

## Các biện pháp bổ trợ
- Ví: khoá dòng `FOR UPDATE`, `CHECK (balance >= 0)`, giá do server tính, `Idempotency-Key` bắt buộc
  cho mọi thao tác tiền, sổ cái chỉ-INSERT (trigger DB chặn UPDATE/DELETE).
- Đặt chỗ nguyên tử `UPDATE ... WHERE booked_count < capacity`; hàng đợi dùng `SKIP LOCKED`.
- Lỗi không lộ stack trace; input kiểm tra độ dài/khoảng giá trị; header `Cache-Control: no-store`.
- Container chạy user không phải root; bí mật đọc từ `.env` (không commit).
- App release bật R8, xoá log debug; cảnh báo khi thiết bị có dấu hiệu root.

## Giới hạn đã biết
- Rate limit ở FastAPI lưu trong bộ nhớ (đúng cho 1 tiến trình); Nginx `limit_req` là lớp thứ hai.
- Trạng thái "tài khoản đang bị khoá" (HTTP 423) cho biết email tồn tại — đánh đổi để người dùng
  hiểu vì sao không đăng nhập được.
- CA nội bộ phục vụ demo; triển khai thật dùng CA công khai và pin SPKI kèm pin dự phòng.
