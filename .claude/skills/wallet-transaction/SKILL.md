---
name: wallet-transaction
description: Quy tắc ví nội bộ của đề tài công viên giải trí — nạp tiền giả lập, thanh toán vé/lượt chơi, ACID, khoá dòng, Idempotency-Key và sổ cái bất biến. Dùng khi viết hoặc sửa code ví, thanh toán, hoàn tiền, lịch sử giao dịch.
---

# Wallet Transaction (custom)

## Mô hình dữ liệu
- Tiền tệ VND, kiểu `BIGINT` (đơn vị đồng, VND không có phần lẻ) — không dùng float.
- `wallets(user_id PK/FK, balance BIGINT NOT NULL DEFAULT 0 CHECK (balance >= 0), updated_at)` — tạo cùng lúc với user.
- `wallet_transactions` là **sổ cái bất biến** (chỉ INSERT): `type ∈ {TOPUP, PAYMENT, REFUND}`, `amount` (dương = cộng, âm = trừ), `balance_after`, `description`, `reference_type/reference_id`, `created_at`.
- `idempotency_records(user_id, key, request_hash, response_status, response_body, created_at)` với `UNIQUE(user_id, key)`.

## Quy tắc giao dịch
1. Mọi thao tác thay đổi số dư nằm trong **một transaction** cùng với nghiệp vụ liên quan (tạo vé, tạo booking) — hoặc tất cả thành công, hoặc rollback.
2. Khoá ví bằng `SELECT ... FOR UPDATE` trước khi đọc số dư; kiểm `balance >= amount`, nếu không → 409 `INSUFFICIENT_FUNDS`.
3. Ràng buộc `CHECK (balance >= 0)` ở DB là hàng rào cuối cùng.
4. Mọi số tiền phải là số nguyên dương do **server tính** (giá lấy từ DB, không nhận giá từ client).
5. Nạp giả lập: 10.000 ≤ amount ≤ 10.000.000 mỗi lần; số dư tối đa 100.000.000.

## Idempotency
- Các endpoint gây trừ/cộng tiền (`POST /wallet/topup`, `POST /tickets/purchase`, `POST /bookings`) **bắt buộc** header `Idempotency-Key` (8–64 ký tự `[A-Za-z0-9_-]`), thiếu → 400.
- Trong transaction: `INSERT INTO idempotency_records ... ON CONFLICT DO NOTHING RETURNING id`.
  - Có id → xử lý nghiệp vụ, lưu response vào record, commit.
  - Không có id (request trùng; PostgreSQL đã chờ transaction kia commit) → đọc record: nếu `request_hash` khác → 422 `IDEMPOTENCY_KEY_REUSED`; nếu giống → trả lại response đã lưu (không trừ tiền lần 2).
- `request_hash = SHA-256(method + path + canonical JSON body)`.

## Bắt buộc kiểm thử
Hai request đồng thời cùng key → trừ tiền đúng 1 lần; N request đồng thời khác key vượt số dư → số dư không âm và số giao dịch thành công đúng bằng số dư cho phép; cùng key khác body → 422; client gửi giá giả → bị bỏ qua.
