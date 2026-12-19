# Bản đồ công viên và dữ liệu demo Smart Park

Đã duyệt triển khai ngày 19/12/2026. Điểm xuất phát do khách chọn trên sơ đồ.

Khách có thể nhìn bản đồ để biết từng trò chơi ở đâu và ước tính thời gian chờ. Khi trình diễn, quản trị viên có thể xem hoạt động thanh toán và doanh thu trên bảng tổng quan có dữ liệu mẫu.

## Phạm vi đã thống nhất

- **Bản đồ tương tác đầy đủ.** Khách kéo, phóng to, thu nhỏ, tìm và lọc trò chơi. Mỗi điểm hiển thị vị trí, trạng thái và thời gian chờ cập nhật theo hàng chờ.
- **Chi tiết và đặt lượt.** Khách chạm vào một trò để xem thông tin và đặt lượt từ bản đồ.
- **Chỉ đường mô phỏng.** Khách chọn điểm xuất phát và trò muốn tới để xem đường đi trong công viên.
- **Quy mô công viên.** Bản đồ có 15 trò chia đều cho 5 vùng, kèm các tiện ích và đường đi bộ.
- **Hình ảnh đúng trò.** Ưu tiên ảnh thể hiện đúng trò chơi. Nếu thiếu ảnh phù hợp, dùng hình minh họa hoạt họa đặc trưng để khách nhận ra trò trên bản đồ, trong danh sách và khi mở chi tiết.
- **Quản lý bản đồ trên Web Admin.** Admin thêm, sửa, xóa trò chơi và điểm tiện ích, kéo thả vị trí, chọn khu vực và thay đổi hình ảnh. Đồng bộ thay đổi xuống Android và iPhone.
- **Dữ liệu mẫu trong hệ thống hiện tại.** Nạp trực tiếp vào cơ sở dữ liệu chính để khi mở Dashboard, người dùng thấy các giao dịch mẫu cùng các giao dịch phát sinh sau đó. Giữ nguyên cách khởi động bằng hai file CMD hiện có.
- **Chỉ tạo một lần cho 3 tháng gần nhất.** Tính đến thời điểm nạp theo giờ Việt Nam. Không tự sinh thêm giao dịch khi sang ngày mới, khởi động lại hoặc mở Dashboard. Sau đó, các chỉ số thay đổi theo hoạt động của hệ thống.
- **Khách mẫu tham gia hàng chờ thật.** Khách mẫu có vé đã qua cổng và xếp hàng cùng khách đang demo, theo thứ tự ưu tiên VIP, thời điểm tham gia và sức chứa. Nhân viên gọi cả hai nhóm. Bản đồ, danh sách trò chơi, màn hình điều phối và Dashboard cùng đọc hàng chờ này.
- **Cả 520 tài khoản mẫu mới đều đăng nhập được.** 500 khách có thể mở vé, xem lịch sử và xuất QR của chính mình khi được gọi. 20 nhân viên được phân công theo chốt và chỉ thao tác trong phạm vi được giao. Giữ nguyên ba tài khoản đang dùng.
- **Mật khẩu riêng và file Excel tra cứu.** Mỗi tài khoản mới có mật khẩu ban đầu khác nhau. Bàn giao một file Excel cục bộ với mã tra cứu, họ tên, email, mật khẩu ban đầu, vai trò và chốt trực. File chỉ chứa 520 tài khoản mới.
- **Dashboard thống kê theo kỳ.** Cho phép chọn 7, 30 hoặc 90 ngày. Hiển thị doanh thu ròng, vé bán, lượng khách và tiền hoàn. Bổ sung biểu đồ doanh thu và lượng khách theo thời gian, tỷ lệ theo phương thức thanh toán và hạng vé, bảng xếp hạng trò chơi phổ biến và giao dịch gần đây.
- **Tình hình công viên hiện tại.** Hiển thị riêng số khách trong công viên, hàng chờ theo trò và số trò đang mở. Các số liệu này giữ nguyên ý nghĩa khi Admin thay đổi kỳ thống kê.
- Sau khi duyệt kế hoạch, triển khai trên máy đang chạy Smart Park và chụp ảnh bản đồ cùng bảng tổng quan để người dùng xem.

## Trò chơi và tiện ích

| Vùng | Ba trò chơi |
| --- | --- |
| Phiêu lưu | Tàu lượn siêu tốc, Tháp rơi tự do, Đĩa bay |
| Nước | Thác nước mạo hiểm, Cầu trượt nước, Thuyền vượt sóng |
| Gia đình | Ngựa gỗ, Xe điện đụng, Tàu hỏa mini |
| Bí ẩn | Nhà ma, Mê cung gương, Rạp phim 5D |
| Trung tâm | Đu quay khổng lồ, Khinh khí cầu, Vòng xoay trên không |

Hiển thị cổng vào và ra, quầy vé, nhà hàng, quầy đồ ăn, nhà vệ sinh, trạm y tế, bãi đỗ xe và ATM. Bổ sung hồ nước, cây xanh, ghế nghỉ và lối đi bộ.

## Quy mô dữ liệu mẫu

Nạp một lần ở mức vừa. Sử dụng tên Việt Nam hư cấu và phân bố giao dịch trong 3 tháng, với lượng khách cuối tuần cao hơn ngày thường.

| Dữ liệu | Số lượng mẫu |
| --- | ---: |
| Nhân viên | 20 |
| Khách hàng | 500 |
| Vé đã bán | 5.000 |
| Giao dịch thanh toán | 8.000 |
| Lượt chơi | 15.000 |
| Khách trong công viên vào ngày nạp | 150 |
| Khách trong số đó đang xếp hàng | 80 |

## Cách hoạt động đề xuất

Dùng số phút từ [dịch vụ trò chơi](../backend/app/services/ride_service.py) để bản đồ và danh sách luôn hiển thị cùng một ước tính. Mở luồng đặt lượt hiện có để khách kiểm tra phí và xác nhận.

Đề xuất khi Admin kéo một trò hoặc tiện ích, bản đồ đánh dấu các vị trí trống có lối đi trong vùng. Khi thả, ghim sẽ khớp với điểm hợp lệ gần nhất để Admin xem trước và lưu. Khi thay đổi có hiệu lực, ứng dụng cập nhật đường đi tới vị trí mới. Giữ điểm khi lưu trữ mềm, giải phóng khi xóa vĩnh viễn và kiểm tra trùng vị trí trên máy chủ.

[Dashboard](../web/src/main.tsx) lấy doanh thu và lượt vào cổng của ngày hiện tại từ [API thống kê](../backend/app/api/admin.py). Doanh thu ròng cộng các khoản chi bằng ví với tiền bán vé ngoài ví rồi trừ hoàn tiền. Nạp ví không làm tăng doanh thu. Khi qua ngày mới, giao dịch hôm qua vẫn còn trong lịch sử.

Danh mục [trò chơi mẫu](../backend/app/scripts/seed.py) có 6 trò thuộc 5 vùng. Giữ các trò này và thêm 9 trò. Đề xuất gắn ảnh bằng mã riêng cho từng trò trên Android và iPhone. Hiện cả hai ứng dụng chọn ảnh theo từ khóa nên “Cầu trượt nước” có thể nhận ảnh “Thác nước mạo hiểm”. Kiểm tra riêng cả 15 trò, kể cả khi ảnh không tải được.

Theo [quy trình gọi lượt](../backend/app/services/ride_service.py) và [xử lý hết hạn](../backend/app/services/sweeper.py), khách mẫu được gọi sẽ chiếm suất đến khi quét hoặc hết hạn tối đa 10 phút. Lượt đã gọi mà khách bỏ không được hoàn. Khi sang ngày mới, hệ thống hoàn lượt còn chờ và tự ghi nhận khách ra cổng. Vì chỉ nạp một lần, hàng chờ mẫu có thể trống vào hôm sau.

Đề xuất gắn nhãn dữ liệu mẫu và mã lô duy nhất để đối chiếu và tránh tạo trùng. Giữ nguyên số dư khách hiện hữu và cấu hình thụ hưởng. Không chuyển tiền, gọi cổng thanh toán hay gửi OTP khi tạo mẫu. Chụp bản đồ và Dashboard ngay sau khi có hàng chờ trong ngày.

Đề xuất phân công 15 nhân viên phụ trách 15 trò, 3 nhân viên ở cổng và 2 nhân viên ở quầy. Màn hình điều phối của chốt hiển thị mã khách mẫu để người trình diễn có thể tra đúng tài khoản theo lượt gọi. Chẳng hạn, nhân viên gọi KH042, người trình diễn đăng nhập tài khoản KH042 trên iPhone và mở QR để nhân viên quét trên Android. Chỉ hiển thị mã này với dữ liệu mẫu cho người có quyền điều phối.

Đề xuất lưu Excel tại `.venv/private/SmartPark-TaiKhoanMau.xlsx`, thư mục được Git bỏ qua và nằm ngoài phạm vi đóng gói Android, Web và Docker. Tách hai trang Nhân viên và Khách hàng có bộ lọc. Không đưa mật khẩu vào nhật ký, ảnh chụp, API hoặc gói ứng dụng. Cơ sở dữ liệu chỉ lưu mật khẩu đã băm. File phản ánh mật khẩu ban đầu và không tự cập nhật khi đổi mật khẩu.

## Kiểm tra khi bàn giao

Đối chiếu 520 dòng Excel với tài khoản mới. Kiểm tra mẫu đăng nhập ở từng chốt và một khách được gọi. Đối chiếu số chờ giữa bản đồ, danh sách và màn hình nhân viên. So sánh doanh thu trên Dashboard với giao dịch gốc và kiểm tra khởi động lại không phát sinh dữ liệu mẫu mới.
