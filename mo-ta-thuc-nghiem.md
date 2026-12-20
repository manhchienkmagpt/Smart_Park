# Mô tả 5 thực nghiệm bảo mật

## 1. Thực nghiệm băm mật khẩu Argon2id

Tạo hai tài khoản A và B với hai email khác nhau, cùng dùng mật khẩu mẫu `DemoArgon2@2026`. Kiểm tra trong PostgreSQL để thấy Argon2id tạo hai giá trị băm khác nhau nhờ salt riêng cho từng tài khoản. Cuối cùng, thử đăng ký bằng mật khẩu yếu `12345678` và nhận lỗi 422.

## 2. Thực nghiệm xác thực JWT

Đăng nhập để nhận Access Token và Refresh Token. Thực hiện làm mới token, sau đó sử dụng lại Refresh Token cũ để kiểm tra khả năng phát hiện hành vi bất thường, thu hồi toàn bộ chuỗi Refresh Token và ghi nhật ký sự kiện.

## 3. Thực nghiệm bảo mật HTTPS/TLS

Kiểm tra chuyển hướng HTTP sang HTTPS và xác nhận Nginx từ chối TLS 1.0 và 1.1, chấp nhận TLS 1.2 và 1.3.

Để thử thủ công, mở **3 TLS / Nhập CA**, lần lượt chọn **CA nội bộ** và **CA thử nghiệm** rồi bấm **Thử kết nối và ghi** sau mỗi lần chọn. Python dùng riêng CA vừa nhập để xác thực máy chủ ở cổng 18443. Ứng dụng so sánh dấu vân tay của CA đó với CA mà OkHttp tin cậy. App vẫn giữ cấu hình ban đầu nên có thể kết nối ngay cả khi phép thử bằng CA khác bị từ chối.

Trên Android, kiểm tra OkHttp dùng cho API chỉ tin một CA và dấu vân tay SHA-256 của CA đó trùng với `infra/certs/ca.crt`. Cùng ứng dụng gọi `GET /api/v1/health` trên `10.0.2.2`. Cổng 18443 dùng chứng chỉ do CA nội bộ ký và trả HTTP 200. Cổng 18444 dùng chứng chỉ do CA thử nghiệm ký và bị Android từ chối với lỗi `Trust anchor for certification path not found`. Python kiểm tra riêng cổng 18444 với CA thử nghiệm để xác nhận chứng chỉ đúng IP, còn hạn và máy chủ trả HTTP 200. Cuối cùng, đăng nhập qua HTTPS trên ứng dụng.

## 4. Thực nghiệm phân quyền RBAC

Sử dụng các tài khoản VISITOR, STAFF và ADMIN để kiểm tra sự khác biệt về chức năng trên ứng dụng và quyền truy cập API. Xác minh máy chủ trả về lỗi 403 khi người dùng truy cập chức năng vượt quá quyền hạn.

## 5. Thực nghiệm bảo mật QR Code Ed25519

Kiểm tra khả năng chống chụp màn hình và tự động làm mới mã QR. Sau đó, thử quét mã QR bị chỉnh sửa, mã QR hợp lệ và quét lại mã đã sử dụng để chứng minh khả năng chống giả mạo và chống tấn công phát lại (Replay Attack). Cuối cùng, đối chiếu bản ghi trong cơ sở dữ liệu.
