---
name: park-business-rules
description: Nghiệp vụ công viên giải trí của đề tài ATBM-Team8 — loại vé, vé tham quan, trò chơi, lịch hoạt động, check-in/check-out, quản trị và phân quyền nhân viên. Dùng khi thêm hoặc sửa chức năng nghiệp vụ, API, màn hình hoặc dữ liệu mẫu của hệ thống.
---

# Park Business Rules (custom)

## Vai trò & chức năng
| Vai trò | Chức năng |
| --- | --- |
| VISITOR | Đăng ký/đăng nhập/quên mật khẩu/cập nhật hồ sơ; mua vé; xem vé + QR; xem trò chơi; đặt lịch; xếp hàng ảo; ví (nạp giả lập, thanh toán, lịch sử) |
| STAFF | Quét QR cổng (check-in/check-out), quét QR trò chơi, gọi lượt hàng đợi, xem danh sách trò chơi |
| ADMIN | Toàn bộ quyền STAFF + quản lý người dùng (khoá/mở, đổi vai trò), loại vé, trò chơi, khung giờ, lịch hoạt động, xem vé, giao dịch, nhật ký audit |

Tài khoản đăng ký mới luôn là VISITOR; chỉ ADMIN cấp STAFF/ADMIN.

## Vé tham quan
- `ticket_types(code UNIQUE, name, description, price, is_active)` — ví dụ: Vé người lớn, Vé trẻ em, Vé VIP (ưu tiên).
- Mua: chọn loại vé, ngày tham quan (từ hôm nay đến +60 ngày, công viên không đóng cửa ngày đó), số lượng 1–10 → tạo N vé `ISSUED`, trừ ví một lần (tổng tiền).
- Vé hết hạn khi qua ngày tham quan mà chưa check-in. Huỷ vé `ISSUED` trước ngày tham quan → hoàn tiền.
- Check-in/check-out tại cổng qua `secure-qr-ticketing`.

## Trò chơi
- `rides(name, description, image_url, zone, min_height_cm, duration_minutes, capacity_per_run, price, status ∈ {OPEN, CLOSED, MAINTENANCE})`.
- Danh sách trò chơi công khai cho người đã đăng nhập, kèm số người đang chờ và thời gian chờ ước tính.

## Lịch hoạt động
- `operating_schedules(date UNIQUE, open_time, close_time, is_closed, note)`; ngày không có bản ghi dùng mặc định 08:00–22:00.
- Múi giờ nghiệp vụ: `Asia/Ho_Chi_Minh`; lưu thời điểm bằng `TIMESTAMPTZ`.

## Quy ước API
- Tiền tố `/api/v1`. Lỗi trả `{"error": {"code": "SNAKE_UPPER", "message": "tiếng Việt"}}`.
- Phân trang `?limit=&offset=` (limit ≤ 100). Thời gian ISO-8601 có múi giờ.
- Dữ liệu mẫu (seed): `admin@park.local`, `staff@park.local`, `visitor@park.local` (mật khẩu trong `.env`), 3 loại vé, 6 trò chơi, slot 7 ngày tới.
