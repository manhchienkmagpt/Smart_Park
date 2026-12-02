# Kết quả kiểm thử bảo mật

Ngày chạy: 2026-12-02. Môi trường: PostgreSQL 17 thật trong Docker (không dùng SQLite vì cần
`FOR UPDATE`, partial unique index và hành vi đồng thời).

```bash
docker compose --profile test run --rm tests        # backend: 58 passed
cd android && ./gradlew testDebugUnitTest            # Android: 18 passed
```

## Backend — kịch bản tấn công (`backend/tests/security/`)

| Nhóm | Kịch bản | Kỳ vọng | Test | Kết quả |
| --- | --- | --- | --- | --- |
| RBAC | VISITOR/STAFF gọi 7 API quản trị | 403 | `test_access_control.py::test_non_admin_cannot_call_admin_api[VISITOR,STAFF]` | Đạt |
| RBAC | VISITOR quét QR / gọi lượt | 403 | `test_visitor_cannot_scan_or_call_queue` | Đạt |
| RBAC | STAFF mua vé / dùng ví | 403 | `test_staff_cannot_buy_tickets_or_use_wallet` | Đạt |
| RBAC | Gọi API không có token | 401 + `WWW-Authenticate: Bearer` | `test_unauthenticated_requests_rejected` | Đạt |
| IDOR | Xem / lấy QR / huỷ vé của người khác | 404 | `test_idor_other_users_ticket` | Đạt |
| JWT | Sửa payload nâng quyền, sai khoá, `alg=none`, hết hạn, sai `typ`, sai `iss`, chuỗi rác | 401 | `test_forged_and_tampered_jwt_rejected` | Đạt |
| JWT | Dùng refresh token làm access token | 401 | `test_refresh_token_cannot_be_used_as_access_token` | Đạt |
| Phiên | Khoá tài khoản → mất quyền ngay, refresh bị từ chối | 401 | `test_deactivated_user_loses_access_immediately` | Đạt |
| Refresh | Dùng lại refresh token đã xoay vòng | 401, thu hồi cả family, audit | `test_auth_attacks.py::test_refresh_token_reuse_revokes_family` | Đạt |
| Refresh | Token lưu dạng hash SHA-256 | không có bản rõ trong DB | `test_refresh_tokens_stored_hashed` | Đạt |
| Brute force | 5 lần sai mật khẩu | lần 6 bị khoá (423) kể cả đúng mật khẩu | `test_account_lockout_after_5_failures` | Đạt |
| Brute force | Vượt rate limit `/auth/*` | 429 | `test_auth_rate_limit` | Đạt |
| Dò tài khoản | Email không tồn tại vs sai mật khẩu | phản hồi giống hệt | `test_unknown_email_same_error_as_wrong_password` | Đạt |
| Dò tài khoản | Quên mật khẩu với email không tồn tại | 202 giống hệt, không gửi thư | `test_forgot_password_no_enumeration` | Đạt |
| OTP | Sai 5 lần → OTP bị huỷ; dùng lại OTP | 400 | `test_otp_single_use_and_attempt_limit` | Đạt |
| OTP | OTP mới vô hiệu OTP cũ | 400 | `test_new_otp_invalidates_previous` | Đạt |
| OTP | Đặt lại mật khẩu thu hồi mọi phiên | 401 cho token cũ | `test_password_reset_revokes_sessions` | Đạt |
| Input | Email sai, mật khẩu > 128, tên rỗng, SĐT sai | 422 `VALIDATION_ERROR` | `test_input_validation` | Đạt |
| QR | Quét lại QR đã dùng (replay) | `REPLAY` | `test_qr_attacks.py::test_replay_same_qr_rejected` | Đạt |
| QR | 5 lần quét đồng thời cùng QR | đúng 1 thành công | `test_concurrent_replay_only_one_succeeds` | Đạt |
| QR | Sửa `rid`/`exp` trong payload | `INVALID_SIGNATURE` | `test_tampered_payload_rejected` | Đạt |
| QR | QR ký bằng khoá của kẻ tấn công | `INVALID_SIGNATURE` | `test_qr_signed_by_attacker_key_rejected` | Đạt |
| QR | QR hết hạn | `EXPIRED` | `test_expired_qr_rejected` | Đạt |
| QR | Chuỗi rác, sai tiền tố, sai loại QR | `INVALID_FORMAT` / `WRONG_TYPE` | `test_garbage_and_wrong_type` | Đạt |
| QR | Chữ ký hợp lệ nhưng `uid` không phải chủ vé | `INVALID_STATE` | `test_qr_uid_mismatch_rejected` | Đạt |
| QR | Quét bị từ chối không tiêu nonce, có audit | QR vẫn check-in được sau đó | `test_rejected_scan_does_not_consume_nonce_and_is_audited` | Đạt |
| Ví | 5 request đồng thời cùng Idempotency-Key | trừ tiền đúng 1 lần | `test_concurrency.py::test_same_idempotency_key_charges_once` | Đạt |
| Ví | Cùng key khác nội dung | 422 | `test_idempotency_key_reuse_with_different_body` | Đạt |
| Ví | Thiếu Idempotency-Key | 400 | `test_missing_idempotency_key_rejected` | Đạt |
| Ví | 10 thanh toán đồng thời vượt số dư | 2 thành công, số dư ≥ 0, sổ cái khớp | `test_concurrent_spending_never_negative` | Đạt |
| Ví | UPDATE/DELETE trực tiếp sổ cái | DB từ chối (trigger) | `test_ledger_is_append_only` | Đạt |
| Đặt chỗ | 12 người đặt đồng thời slot 5 chỗ | đúng 5 thành công | `test_concurrent_booking_no_overbooking` | Đạt |
| Đặt chỗ | Đặt trùng slot | 409 | `test_double_booking_same_slot_rejected` | Đạt |
| Hàng đợi | 2 nhân viên gọi lượt đồng thời | không gọi trùng người | `test_concurrent_call_next_no_duplicates` | Đạt |

Ngoài ra: unit test mật mã (`test_units.py`: Argon2id, chính sách mật khẩu, JWT, QR Ed25519),
luồng nghiệp vụ đầy đủ (`test_park_flow.py`, trong đó client gửi `price: 1` bị bỏ qua) và xác thực
(`test_auth.py`) — tổng cộng **58/58 đạt**.

## Kiểm thử HTTPS/TLS (thủ công, qua Nginx)

| Kiểm tra | Lệnh | Kết quả |
| --- | --- | --- |
| HTTPS với CA dự án | `curl --cacert infra/certs/ca.crt https://localhost/api/v1/health` | 200, có HSTS, `X-Frame-Options: DENY`, `Cache-Control: no-store` |
| Không có CA | `curl https://localhost/...` | `SEC_E_UNTRUSTED_ROOT` (bị từ chối) |
| HTTP | `curl http://localhost/api/v1/health` | 301 → `https://` |
| TLS 1.0 / 1.1 | `openssl s_client -tls1 / -tls1_1` | server trả alert `protocol version` |
| TLS 1.2 / 1.3 | `curl --tlsv1.2 --tls-max 1.2` / `--tlsv1.3` | 200 |

## Kịch bản demo end-to-end qua HTTPS

Đăng nhập 3 vai trò → nạp ví → mua vé → lấy QR → nhân viên check-in (**HỢP LỆ**) → quét lại cùng QR
(**REPLAY — "Mã QR này đã được sử dụng"**) → VISITOR/STAFF gọi API quản trị (**403**) → thống kê admin →
quên mật khẩu (email OTP xuất hiện trong Mailpit).

## Android (`./gradlew testDebugUnitTest`) — 18/18 đạt

| Test | Nội dung |
| --- | --- |
| `core:network` `TokenAuthenticatorTest` | 5 request nhận 401 song song → chỉ 1 lần refresh; refresh bị từ chối (400/401) → xoá token + phát sự kiện hết phiên; refresh bị 429/503 → **giữ** phiên; request đăng nhập không gắn header `Authorization` |
| `core:data` `DataErrorTest` | Ánh xạ lỗi server/401/TLS/mạng/JSON sai định dạng sang `DataError` (không crash); đọc thời gian `Z` và `+07:00` |
| `feature:tickets` `BuyTicketViewModelTest` | Thử lại sau lỗi mạng dùng **cùng** Idempotency-Key; đổi đơn → key mới; số lượng 1–10 |
| `feature:auth` `LoginTest` | Đăng nhập sai hiển thị thông báo server và xoá mật khẩu; nút đăng nhập chỉ bật khi hợp lệ (Compose UI test, Robolectric) |
| `core:designsystem` `DynamicQrTest` | QR động hiển thị ảnh mã; lỗi lấy QR hiển thị thông báo |

## Smoke test app thật trên emulator (Android 15, API 35, x86_64)

| Bước | Kết quả |
| --- | --- |
| Mở app, chưa có phiên | Màn đăng nhập hiển thị đúng design system |
| Đăng nhập email sai định dạng | Server trả 422 qua HTTPS (CA pinning hoạt động), app hiển thị lỗi |
| Đăng nhập `visitor@park.local` | `POST /auth/login` 200 → `GET /users/me` 200 → trang chủ đúng quyền VISITOR (không có ô Quét QR/Quản trị) |
| Vé của tôi | `GET /tickets?limit=100&offset=0` 200, hiển thị 2 vé "Đang trong công viên" |
| Mở QR ra cổng | `GET /tickets/2/qr` 200; ảnh chụp màn hình bị đen hoàn toàn (`FLAG_SECURE`) |
| Để màn QR mở | QR tự làm mới sau ~46 giây (14:22:47 → 14:23:33) |

Bản release (`assembleRelease`, R8 bật) build thành công.
