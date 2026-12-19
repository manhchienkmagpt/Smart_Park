# Kiến trúc hệ thống

```mermaid
flowchart LR
    subgraph Phone["App Android (Kotlin + Compose)"]
        UI["feature:* (UI + ViewModel)"] --> DATA["core:data (Repository, Room cache)"]
        DATA --> NET["core:network (Retrofit/OkHttp)"]
        NET --> SEC["core:security (Keystore AES-GCM)"]
    end
    NET -- "HTTPS TLS 1.2/1.3\nchỉ tin CA dự án" --> NGINX
    WEB["Web Portal · ADMIN / STAFF"] -- "HTTPS · REST + SSE" --> NGINX
    subgraph Docker["Docker Compose"]
        NGINX["nginx :443\n(TLS, HSTS, limit_req)"] --> API["FastAPI :8000\n(chỉ mạng nội bộ)"]
        API --> DB[("PostgreSQL 17")]
        API --> MAIL["Mailpit (SMTP demo)"]
        INIT["init: sinh CA + cert"] -.-> NGINX
    end
```

## Backend (`backend/app`)

| Lớp | Nội dung |
| --- | --- |
| `core/` | cấu hình, kết nối DB, lỗi chuẩn hoá, Argon2id, JWT, RBAC, QR signer Ed25519, rate limit |
| `models.py` | Các bảng PostgreSQL (BIGINT identity, TIMESTAMPTZ, CHECK/UNIQUE, partial unique index) |
| `services/` | nghiệp vụ: xác thực, ví, vé, trò chơi/đặt lịch/hàng đợi, quét QR, audit, idempotency |
| `api/` | router `/api/v1`: `auth`, `users/me`, `wallet`, `tickets`, `rides`, `bookings`, `queue`, `staff`, `admin`, `payments`, `events`, `orders` |
| `alembic/` | migration (kèm trigger chặn UPDATE/DELETE sổ cái ví) |

Định dạng lỗi thống nhất: `{"error": {"code": "INSUFFICIENT_FUNDS", "message": "..."}}`.

### Dữ liệu chính

| Bảng | Ghi chú |
| --- | --- |
| `users`, `refresh_tokens`, `password_reset_otps`, `audit_logs` | tài khoản, phiên, OTP (HMAC), nhật ký bảo mật |
| `ticket_types`, `tickets`, `qr_nonces` | loại vé, vé (ISSUED → CHECKED_IN ⇄ TEMP_OUT → CHECKED_OUT), jti QR đã dùng |
| `rides`, `ride_slots`, `bookings`, `queue_entries` | trò chơi, khung giờ (`booked_count <= capacity`), đặt lượt, hàng đợi ảo |
| `wallets`, `wallet_transactions`, `idempotency_records` | số dư (`>= 0`), sổ cái bất biến, khoá chống trùng |
| `operating_schedules` | lịch mở/đóng cửa theo ngày |

## Luồng nghiệp vụ chính

```mermaid
sequenceDiagram
    participant V as Khách (app)
    participant A as API
    participant S as Nhân viên (app)
    V->>A: POST /tickets/purchase (Idempotency-Key)
    A-->>V: vé ISSUED (trừ ví trong cùng transaction)
    loop mỗi ~45 giây
        V->>A: GET /tickets/{id}/qr
        A-->>V: PK1.payload.sig (Ed25519, hạn 60 s)
    end
    S->>A: POST /staff/scan {qr, CHECK_IN}
    A->>A: chữ ký → hạn → jti chưa dùng → trạng thái vé (FOR UPDATE)
    A-->>S: HỢP LỆ / TỪ CHỐI (REPLAY, EXPIRED, INVALID_SIGNATURE...)
```

## Thanh toán và cập nhật thời gian thực

Một đơn `ticket_orders` gom vé theo ngày, phương thức và khách. Đơn ví tạo một bút toán thanh toán. Đơn POS và thanh toán trực tiếp được cộng vào doanh thu từ bảng đơn hàng. Thống kê trừ các khoản hoàn ví một lần theo ngày hạch toán. Việc qua cổng được ghi tại `gate_logs`. Bộ đếm khách trong công viên chỉ tính vé `CHECKED_IN`.

Lệnh `payment_intents` lưu giá và số chỗ giữ từ lúc báo giá. PostgreSQL khóa theo ngày và theo lệnh. Webhook và quầy dùng chung hàm hoàn tất. `payment_channels` lưu khóa mã hóa AES-GCM. `linked_payment_methods` chỉ dành cho bản mô phỏng.

API gửi SSE sau commit. Client sử dụng Bearer trong header, tải lại dữ liệu sau khi kết nối lại. Tác vụ nền hết hạn lượt chơi, lệnh thanh toán và tự đóng vé qua ngày. Xem [quy trình vận hành](operations.md).

## App Android (`android/`)

- Đa module: `core:model` (Kotlin thuần), `core:security`, `core:network`, `core:data`,
  `core:designsystem`, 6 `feature:*` (mua vé sử dụng chung màn thanh toán của ví), `app` ghép điều hướng.
- MVVM + UDF: mỗi màn một `UiState` (`StateFlow`), effect một-lần qua `Channel`.
- Repository là ranh giới lỗi: ngoại lệ Retrofit/OkHttp được ánh xạ sang `DataError`.
- Room cache danh sách trò chơi và vé; Coil tải ảnh; CameraX + ML Kit quét QR; ZXing vẽ QR.
- Trang chủ hiển thị chức năng theo quyền (`permissions` trả về từ `/users/me`).
- Design system theo skill ui-ux-pro-max: rose `#E11D48` + xanh `#2563EB`, tương phản ≥ 4.5:1.

## Ứng dụng di động và thanh toán

Web Portal và PWA dùng chung React, REST và SSE. PWA tại `/app/` có phiên `park_mobile` riêng, cookie HttpOnly Secure SameSite Strict chỉ gửi tới `/api/v1/auth/mobile`. Service worker chỉ lưu các tệp JavaScript và CSS có tên gắn mã băm. Khi quay lại từ nền, ứng dụng tải lại dữ liệu.

`settlement_accounts` giữ phiên bản thông tin nhận tiền. Chỉ mục duy nhất có điều kiện bảo đảm chỉ một phiên bản hiện hành. Lệnh mới tham chiếu phiên bản lúc tạo. Các cổng dùng `payment_channels` để giữ cấu hình riêng. `payment_switches` quản lý mua vé bằng ví và liên kết thử nghiệm. Việc xác nhận chuyển khoản và quyết toán bên ngoài vẫn độc lập với sinh QR.

Quản trị sử dụng `GET /admin/{kind}/{key}/delete-impact`, `DELETE /admin/{kind}/{key}?mode=delete|archive` và `POST /admin/archive/{kind}/{key}/restore`. Backend kiểm tra lại ảnh hưởng trong giao dịch. `seed_exclusions` ngăn khởi tạo lại dữ liệu mẫu đã xóa vĩnh viễn.
