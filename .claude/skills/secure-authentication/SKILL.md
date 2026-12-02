---
name: secure-authentication
description: Quy tắc xác thực của đề tài công viên giải trí — Argon2id, JWT access/refresh xoay vòng, RBAC VISITOR/STAFF/ADMIN, khoá tài khoản, quên mật khẩu bằng OTP. Dùng khi viết hoặc sửa bất kỳ code nào liên quan đăng ký, đăng nhập, token, phân quyền, đổi/quên mật khẩu ở backend FastAPI hoặc app Android.
---

# Secure Authentication (custom)

Áp dụng cùng `auth-implementation-patterns` và `security-guidance` (ASVS V6, V7, V8, V9, V11). Các quy tắc dưới đây là **bắt buộc** cho dự án; nếu cần lệch, ghi lý do trong `docs/security.md`.

## Mật khẩu — Argon2id (ASVS 6.2, 11.4)
- Dùng `argon2-cffi` `PasswordHasher(type=Type.ID, time_cost=3, memory_cost=65536, parallelism=4, hash_len=32, salt_len=16)`. Không tự cài thuật toán, không dùng bcrypt/SHA cho mật khẩu.
- Khi đăng nhập thành công gọi `check_needs_rehash` và cập nhật hash nếu tham số thay đổi.
- Chính sách (ASVS 6.2.1, 6.2.4, 6.2.5, 6.2.8, 6.2.11): 8–128 ký tự; **không** bắt buộc thành phần ký tự; từ chối mật khẩu nằm trong danh sách 10.000 mật khẩu phổ biến (`backend/app/data/common_passwords.txt`) hoặc chứa từ theo ngữ cảnh (phần trước @ của email, "park", "congvien"). Không cắt ngắn, không đổi hoa/thường mật khẩu.
- Khi email không tồn tại vẫn chạy verify với một hash giả để thời gian phản hồi đồng đều (chống dò tài khoản).

## Đăng nhập & khoá tài khoản (ASVS 6.3, 2.4)
- Sai 5 lần liên tiếp → `locked_until = now + 15 phút`; thông báo lỗi chung "Email hoặc mật khẩu không đúng".
- Giới hạn tần suất theo IP cho `/auth/*` (cửa sổ trượt) → HTTP 429.
- Ghi `audit_logs`: LOGIN_SUCCESS, LOGIN_FAILED, ACCOUNT_LOCKED, PASSWORD_RESET, PASSWORD_CHANGED, ROLE_CHANGED.

## JWT (ASVS 9.1, 9.2, 7.x)
- Access token HS256, khoá `JWT_SECRET` ≥ 32 byte từ biến môi trường; TTL 15 phút.
- Claims: `sub` (user id), `role`, `tv` (token_version), `jti`, `iat`, `exp`, `typ="access"`, `iss`, `aud`.
- Giải mã **luôn** truyền `algorithms=["HS256"]`, kiểm `iss`, `aud`, `typ`; từ chối `alg=none` và token sai loại.
- Mỗi request nạp user từ DB: phải `is_active` và `tv == users.token_version` → thu hồi tức thì khi đổi mật khẩu, khoá tài khoản, đổi vai trò, đăng xuất mọi thiết bị.
- Refresh token: 32 byte ngẫu nhiên (`secrets.token_urlsafe`), chỉ lưu SHA-256, TTL 7 ngày, thuộc một `family_id`.
  - Mỗi lần refresh: thu hồi token cũ, cấp token mới cùng family (rotation).
  - Dùng lại token đã thu hồi → thu hồi **cả family** và ghi audit REFRESH_REUSE (phát hiện đánh cắp).
- Logout: thu hồi family hiện tại. Logout-all: tăng `token_version` và thu hồi mọi refresh token.

## RBAC (ASVS 8.2, 8.3)
- Vai trò: `VISITOR`, `STAFF`, `ADMIN`. Quyền khai báo tập trung trong `app/core/rbac.py` (map role → set permission).
- Mọi route (trừ `/health`, `/auth/register|login|refresh|forgot-password|reset-password`) phải có `Depends(require_permission("..."))`.
- Chống IDOR: tài nguyên của người dùng luôn lọc theo `user_id == current_user.id`; không tìm thấy → 404 (không tiết lộ tồn tại).
- Chỉ ADMIN được đổi vai trò; ADMIN không tự hạ quyền chính mình.

## Quên mật khẩu (ASVS 6.4)
- `POST /auth/forgot-password` luôn trả 202 với cùng nội dung dù email có tồn tại hay không.
- Sinh OTP 6 chữ số bằng `secrets.randbelow`, lưu `HMAC-SHA256(OTP_PEPPER, user_id:otp)`, hết hạn 10 phút, tối đa 5 lần thử, dùng 1 lần; tạo OTP mới vô hiệu OTP cũ.
- Đặt lại thành công → tăng `token_version`, thu hồi mọi refresh token.
- Email gửi qua SMTP (Mailpit khi demo). Không bao giờ trả OTP trong response API hay log.

## Phía Android
- Lưu access/refresh token mã hoá AES-256-GCM bằng khoá trong Android Keystore (xem `mobile-security-token-storage`, `mobile-security-keystore-keychain`).
- OkHttp `Authenticator` tự refresh 1 lần khi nhận 401, đồng bộ bằng `Mutex` để không refresh song song; refresh thất bại → xoá phiên, về màn hình đăng nhập.
- Không log header `Authorization`, không đưa token vào URL.
