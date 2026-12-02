---
name: booking-and-queue
description: Quy tắc đặt lịch trò chơi theo khung giờ và xếp hàng ảo của đề tài công viên giải trí, xử lý đặt chỗ đồng thời không overbook. Dùng khi viết hoặc sửa code ride slot, booking, virtual queue, gọi lượt.
---

# Booking and Queue (custom)

## Đặt lịch theo khung giờ (slot)
- `ride_slots(ride_id, start_at, end_at, capacity, booked_count, CHECK (0 <= booked_count AND booked_count <= capacity), CHECK (end_at > start_at))`.
- `bookings(user_id, slot_id, status ∈ {BOOKED, USED, CANCELLED}, price_paid)`, chỉ một booking hoạt động mỗi user/slot (unique index một phần `WHERE status <> 'CANCELLED'`).
- Điều kiện đặt: trò chơi `OPEN`; slot chưa bắt đầu; user có vé hợp lệ cho ngày của slot (`ISSUED` hoặc `CHECKED_IN`); tối đa 5 booking hoạt động mỗi ngày.
- Giữ chỗ nguyên tử (không đọc-rồi-ghi):
  ```sql
  UPDATE ride_slots SET booked_count = booked_count + 1
  WHERE id = :slot_id AND booked_count < capacity RETURNING id
  ```
  Không có dòng trả về → 409 `SLOT_FULL`. Phí trò chơi (nếu > 0) trừ ví trong cùng transaction theo `wallet-transaction`.
- Huỷ trước giờ bắt đầu ≥ 30 phút → hoàn tiền (`REFUND`) và giảm `booked_count`.

## Xếp hàng ảo
- `queue_entries(ride_id, user_id, status ∈ {WAITING, CALLED, RIDDEN, CANCELLED, EXPIRED}, joined_at, called_at)`; unique index một phần `(ride_id, user_id) WHERE status IN ('WAITING','CALLED')`.
- Điều kiện vào hàng: vé hôm nay đã `CHECKED_IN`, trò chơi `OPEN`, tối đa 2 hàng đợi đồng thời.
- Vị trí = số entry `WAITING` cùng ride có `joined_at` (rồi `id`) nhỏ hơn + 1. Thời gian chờ ước tính = `ceil(vị trí / capacity_per_run) * duration_minutes`.
- STAFF `POST /staff/rides/{id}/call-next?count=n` dùng `SELECT ... FOR UPDATE SKIP LOCKED ORDER BY joined_at LIMIT n` để chuyển `WAITING → CALLED`; CALLED quá 10 phút không quét → `EXPIRED` (xử lý khi gọi lượt kế tiếp).
- Vào cổng trò chơi bằng QR `typ=QUEUE` (xem `secure-qr-ticketing`).

## Bắt buộc kiểm thử
50 request đồng thời đặt slot capacity 10 → đúng 10 thành công, `booked_count = 10`; vào hàng 2 lần → 409; gọi lượt đồng thời từ 2 nhân viên không gọi trùng người.
