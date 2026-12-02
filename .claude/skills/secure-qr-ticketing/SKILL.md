---
name: secure-qr-ticketing
description: Thiết kế QR Code có chữ ký số Ed25519, thời hạn ngắn và chống Replay Attack cho vé tham quan và lượt chơi của đề tài công viên giải trí. Dùng khi sinh, hiển thị, quét hoặc kiểm thử QR vé/lượt chơi, hoặc sửa logic check-in/check-out.
---

# Secure QR Ticketing (custom)

## Định dạng token QR
```
PK1.<base64url(payload_json)>.<base64url(signature)>
signature = Ed25519.sign(private_key, b"PK1." + payload_b64)
payload = {"v":1, "typ":"TICKET"|"BOOKING"|"QUEUE", "rid":<id tài nguyên>, "uid":<user id>,
           "iat":<unix>, "exp":<unix>, "jti":"<uuid4 hex>"}
```
- JSON được serialize với `separators=(",", ":"), sort_keys=True`. base64url không padding.
- Khoá riêng Ed25519 chỉ nằm ở server (file PEM trong volume `keys`, sinh lần đầu bởi service `init`); khoá công khai công bố tại `GET /api/v1/qr/public-key` để thiết bị nhân viên có thể kiểm tra sơ bộ offline.
- Không đưa thông tin cá nhân (tên, email) vào QR.

## Phát hành (QR động)
- App gọi `GET /tickets/{id}/qr` (hoặc `/bookings/{id}/qr`, `/queue/{id}/qr`) → server kiểm quyền sở hữu + trạng thái hợp lệ rồi ký token mới, TTL **60 giây**.
- App tự làm mới QR trước khi hết hạn (khoảng 45 giây), hiển thị đồng hồ đếm ngược, bật `FLAG_SECURE` để chặn chụp màn hình.

## Kiểm tra khi quét (STAFF, `POST /staff/scan`)
Thứ tự bắt buộc, dừng ở lỗi đầu tiên, tất cả trong **một transaction**:
1. Đúng tiền tố `PK1`, tách 3 phần, decode được → nếu không: `INVALID_FORMAT`.
2. Xác minh chữ ký Ed25519 → `INVALID_SIGNATURE`.
3. `exp` ≥ now − 5 giây (dung sai lệch đồng hồ) và `iat` ≤ now + 5 giây → `EXPIRED`.
4. `typ` khớp hành động (CHECK_IN/CHECK_OUT cần TICKET; RIDE cần BOOKING/QUEUE) → `WRONG_TYPE`.
5. `INSERT INTO qr_nonces(jti, ...)` — vi phạm khoá chính → `REPLAY` (QR đã được dùng).
6. `SELECT ... FOR UPDATE` tài nguyên, kiểm `uid` khớp chủ sở hữu và trạng thái hợp lệ → `INVALID_STATE`.
7. Chuyển trạng thái, ghi `audit_logs` (QR_SCAN_OK / QR_SCAN_REJECTED kèm lý do).

Nếu bước 6 thất bại, transaction rollback nên nonce **không** bị tiêu thụ — nhưng lỗi vẫn được ghi audit trong transaction riêng.

## Máy trạng thái
- Vé: `ISSUED → CHECKED_IN → CHECKED_OUT`; `ISSUED → CANCELLED`; hết ngày tham quan → coi là `EXPIRED`. Check-in chỉ trong ngày `visit_date` (giờ Asia/Ho_Chi_Minh) và khi công viên mở cửa theo `operating_schedules`.
- Booking: `BOOKED → USED`; chỉ quét được từ 15 phút trước `start_at` đến `end_at` của slot, đúng `ride_id` nhân viên đang trực.
- Queue: chỉ quét được khi `CALLED` → `RIDDEN`.

## Bắt buộc kiểm thử
QR giả chữ ký, sửa payload, hết hạn, quét lại lần hai (replay), sai loại, QR của người khác, quét đồng thời 2 lần cùng QR → chỉ 1 thành công.
