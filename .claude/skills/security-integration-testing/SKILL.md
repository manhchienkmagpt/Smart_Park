---
name: security-integration-testing
description: Bộ kịch bản kiểm thử tích hợp bảo mật cho đề tài công viên giải trí — vượt quyền, IDOR, JWT giả mạo, refresh token reuse, QR giả mạo/hết hạn/replay, thanh toán trùng, overbooking, brute force. Dùng khi viết, chạy hoặc mở rộng test bảo mật cho backend.
---

# Security Integration Testing (custom)

Test chạy với PostgreSQL thật (không SQLite) vì cần `FOR UPDATE`, partial unique index và hành vi đồng thời. Lệnh: `docker compose --profile test run --rm tests`.

## Nguyên tắc
- Mỗi test tự tạo dữ liệu qua API hoặc factory; DB test được dựng lại cho mỗi phiên test và dọn giữa các test (TRUNCATE ... CASCADE).
- Test đồng thời dùng `asyncio.gather` với **nhiều connection/session thật**, không chia sẻ một session.
- Mỗi test khẳng định cả mã HTTP **và** trạng thái DB sau cùng (số dư, booked_count, trạng thái vé).

## Danh mục bắt buộc (`backend/tests/security/`)
| Nhóm | Kịch bản | Kỳ vọng |
| --- | --- | --- |
| RBAC | VISITOR gọi `/admin/*`, `/staff/scan` | 403 |
| RBAC | STAFF gọi `/admin/users` | 403 |
| IDOR | Lấy/huỷ/lấy QR vé của người khác | 404 |
| JWT | Token sửa payload, sai chữ ký, `alg=none`, hết hạn, dùng refresh token làm access | 401 |
| JWT | Đổi mật khẩu → access token cũ | 401 |
| Refresh | Dùng lại refresh token đã xoay vòng | 401 và cả family bị thu hồi |
| Brute force | 5 lần sai mật khẩu | lần 6 bị khoá (423/401 chung) kể cả mật khẩu đúng |
| Reset | OTP sai 5 lần, OTP dùng lại, OTP hết hạn | bị từ chối |
| Enumeration | forgot-password email không tồn tại | 202 giống hệt |
| QR | Sửa 1 ký tự payload/chữ ký | `INVALID_SIGNATURE` |
| QR | QR hết hạn | `EXPIRED` |
| QR | Quét cùng QR lần 2 / 2 lần đồng thời | `REPLAY` / đúng 1 thành công |
| QR | QR ký bằng khoá khác | `INVALID_SIGNATURE` |
| Ví | 2 request đồng thời cùng Idempotency-Key | trừ tiền 1 lần |
| Ví | 10 thanh toán đồng thời vượt số dư | balance ≥ 0, đúng số giao dịch |
| Ví | Client gửi `price` giả | bị bỏ qua |
| Booking | 30 request đồng thời vào slot capacity 5 | đúng 5 thành công |
| Input | Email sai định dạng, chuỗi quá dài, số âm | 422 |

## Báo cáo
Sau khi chạy, cập nhật bảng kết quả trong `docs/security-testing.md` (kịch bản → test function → kết quả).
