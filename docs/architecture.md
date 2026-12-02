# Kiến trúc hệ thống

```mermaid
flowchart LR
    subgraph Phone["App Android (Kotlin + Compose)"]
        UI["feature:* (UI + ViewModel)"] --> DATA["core:data (Repository, Room cache)"]
        DATA --> NET["core:network (Retrofit/OkHttp)"]
        NET --> SEC["core:security (Keystore AES-GCM)"]
    end
    NET -- "HTTPS TLS 1.2/1.3\nchỉ tin CA dự án" --> NGINX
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
| `models.py` | 15 bảng PostgreSQL (BIGINT identity, TIMESTAMPTZ, CHECK/UNIQUE, partial unique index) |
| `services/` | nghiệp vụ: xác thực, ví, vé, trò chơi/đặt lịch/hàng đợi, quét QR, audit, idempotency |
| `api/` | router `/api/v1`: `auth`, `users/me`, `wallet`, `tickets`, `rides`, `bookings`, `queue`, `staff`, `admin` |
| `alembic/` | migration (kèm trigger chặn UPDATE/DELETE sổ cái ví) |

Định dạng lỗi thống nhất: `{"error": {"code": "INSUFFICIENT_FUNDS", "message": "..."}}`.

### Dữ liệu chính

| Bảng | Ghi chú |
| --- | --- |
| `users`, `refresh_tokens`, `password_reset_otps`, `audit_logs` | tài khoản, phiên, OTP (HMAC), nhật ký bảo mật |
| `ticket_types`, `tickets`, `qr_nonces` | loại vé, vé (ISSUED → CHECKED_IN → CHECKED_OUT), jti QR đã dùng |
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

## App Android (`android/`)

- Đa module: `core:model` (Kotlin thuần), `core:security`, `core:network`, `core:data`,
  `core:designsystem`, 6 `feature:*` (không phụ thuộc lẫn nhau), `app` ghép điều hướng.
- MVVM + UDF: mỗi màn một `UiState` (`StateFlow`), effect một-lần qua `Channel`.
- Repository là ranh giới lỗi: ngoại lệ Retrofit/OkHttp được ánh xạ sang `DataError`.
- Room cache danh sách trò chơi và vé; Coil tải ảnh; CameraX + ML Kit quét QR; ZXing vẽ QR.
- Trang chủ hiển thị chức năng theo quyền (`permissions` trả về từ `/users/me`).
- Design system theo skill ui-ux-pro-max: rose `#E11D48` + xanh `#2563EB`, tương phản ≥ 4.5:1.
