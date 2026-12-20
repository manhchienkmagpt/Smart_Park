Dưới đây là giải thích **tường tận về mặt nguyên lý & cách hoạt động** của từng phương pháp bảo mật, đi kèm **tóm tắt ngắn gọn cách áp dụng trong dự án hiện tại**:

---

## 1. Băm mật khẩu bằng Argon2id

### Là gì?

**Băm (Hashing)** là phép biến đổi dữ liệu đầu vào (mật khẩu) thành một chuỗi có độ dài cố định (**hash**) theo **một chiều** — tức là tính xuôi được, nhưng không thể giải mã ngược về mật khẩu ban đầu.

**Argon2id** là thuật toán băm mật khẩu hiện đại chuẩn OWASP, thuộc nhóm **memory-hard** (cố tình đòi hỏi nhiều bộ nhớ RAM và thời gian CPU cho mỗi lần tính). Nó là sự kết hợp giữa hai nhánh:

- **Argon2i:** Chống tấn công kênh kề (*side-channel attack* — đoán dữ liệu qua thời gian/bộ nhớ CPU).
- **Argon2d:** Chống tấn công song song tốc độ cao bằng card đồ họa (GPU) và chip chuyên dụng (ASIC).

### Cách hoạt động

1. **Sinh Salt ngẫu nhiên:** Mỗi khi người dùng tạo mật khẩu, hệ thống tạo ra một chuỗi ngẫu nhiên duy nhất gọi là **salt** (ví dụ 16 byte). Salt đảm bảo 2 người đặt cùng một mật khẩu vẫn cho ra 2 chuỗi hash hoàn toàn khác nhau, vô hiệu hóa bảng tra cứu sẵn (*rainbow table*).
2. **Chiếm RAM và lặp nhiều vòng:** Argon2id nạp mật khẩu + salt vào một vùng nhớ RAM có kích thước cấu hình trước (`m`), chia thành nhiều luồng song song (`p`), và chạy nhiều vòng trộn dữ liệu (`t`) trên vùng nhớ đó để ra chuỗi kết quả cuối cùng.
   - Với người dùng bình thường: mất khoảng vài chục mili-giây cho 1 lần đăng nhập (gần như không cảm nhận được).
   - Với kẻ tấn công muốn dò hàng triệu mật khẩu/giây: bị tắc nghẽn ngay vì không đủ băng thông và dung lượng RAM.
3. **Lưu trữ & Xác minh:** Chuỗi lưu vào DB có dạng chuẩn chứa luôn cả thông số lẫn salt (`$argon2id$v=19$m=...,t=...,p=...$<salt>$<hash>`). Khi đăng nhập, hệ thống tách lấy salt và thông số cũ, băm lại mật khẩu người dùng vừa nhập rồi so khớp hai chuỗi hash.
4. **Auto-rehash:** Vì chuỗi hash tự mang theo thông số (`m, t, p`), nếu sau này hệ thống tăng độ khó lên cao hơn, hệ thống dễ dàng phát hiện hash nào đang dùng chuẩn cũ và tự động băm lại ngay khi user đăng nhập thành công.

### Áp dụng trong dự án (tổng quát)

- Cài đặt qua thư viện `argon2-cffi` tại [security.py](file:///d:/ATBM-Team8/backend/app/core/security.py) với cấu hình `m=64 MiB, t=3, p=4`, chạy ngoài event loop (trong threadpool) để tránh nghẽn server.
- [auth_service.py](file:///d:/ATBM-Team8/backend/app/services/auth_service.py) dùng hàm này khi đăng ký/đăng nhập, kết hợp tự động `rehash`, chính sách chặn mật khẩu yếu/phổ biến, và xác minh giả (`_dummy_hash`) khi email không tồn tại để chống dò tài khoản qua thời gian phản hồi.

---

## 2. Xác thực phiên bằng JWT + Refresh Token xoay vòng

### Là gì?

Giao thức HTTP là *stateless* (mỗi request độc lập, server không tự nhớ ai đã đăng nhập). Để duy trì phiên làm việc an toàn mà không phải gửi lại mật khẩu liên tục, hệ thống dùng cặp **Access Token (JWT)** + **Refresh Token**:

- **JWT (JSON Web Token):** Một chuỗi gồm 3 phần `Header.Payload.Signature`. Payload chứa thông tin phiên (ID người dùng, vai trò, thời điểm hết hạn…); Signature là chữ ký (ví dụ `HS256` — HMAC-SHA256 ký bằng khóa bí mật của server) để đảm bảo nội dung không bị chỉnh sửa.
- **Refresh Token:** Một chuỗi ngẫu nhiên có độ entropy cao dùng riêng cho việc xin cấp Access Token mới khi Access Token cũ hết hạn.

### Cách hoạt động

1. **Tách thời hạn sống:**
   - **Access Token sống rất ngắn** (15 phút) → gửi lên ở mọi API qua header `Authorization: Bearer <token>`. Server chỉ cần kiểm tra chữ ký và hạn `exp` là xác thực được. Nếu token này bị lộ, kẻ gian chỉ dùng được trong thời gian ngắn.
   - **Refresh Token sống dài hơn** (7 ngày) → chỉ được gửi tới đúng 1 endpoint duy nhất (`/refresh`), và server **chỉ lưu bản băm SHA-256** của nó trong DB (nếu lộ DB vẫn không lấy lại được token gốc).
2. **Xoay vòng (Refresh Token Rotation):**
   - Mỗi khi Access Token hết hạn, client gửi Refresh Token hiện tại (gọi là `R1`) lên server.
   - Server kiểm tra `R1` hợp lệ, lập tức **đánh dấu `R1` đã bị thu hồi**, và cấp một cặp mới (`Access mới` + `R2`) thuộc cùng một **chuỗi phiên (`family_id`)**.
3. **Phát hiện dùng lại (Reuse Detection):**
   - Vì mỗi Refresh Token chỉ được dùng đúng **1 lần**, nếu một token **đã bị thu hồi** (`R1`) lại xuất hiện lần nữa:
     - Hoặc kẻ trộm đã ăn cắp `R1` và dùng sau chủ thật.
     - Hoặc kẻ trộm dùng `R1` trước (đổi thành `R2`), rồi chủ thật mới dùng `R1`.
   - Trong cả hai trường hợp, server phát hiện ngay sự bất thường và **thu hồi toàn bộ chuỗi `family_id`**, buộc đăng nhập lại để cắt đứt quyền truy cập của kẻ tấn công.
4. **Thu hồi Access Token tức thì:** Vì JWT bản chất tự xác thực không cần tra danh sách, người ta thường gắn thêm một số phiên bản (`token_version`) trong JWT khớp với cột trong DB. Khi user đăng xuất hoặc đổi mật khẩu, chỉ cần tăng `token_version` trong DB lên 1 là mọi JWT cũ lập tức mất hiệu lực.

### Áp dụng trong dự án (tổng quát)

- Backend tạo/giải mã JWT (`HS256`, chặn `alg=none`, kiểm `iss`/`aud`/`tv`) tại [tokens.py](file:///d:/ATBM-Team8/backend/app/core/tokens.py) và quản lý xoay vòng, khóa hàng DB chống race condition, thu hồi `family_id` tại [auth_service.py](file:///d:/ATBM-Team8/backend/app/services/auth_service.py).
- App Android lưu cặp token đã mã hóa trong Android Keystore ([TokenStore.kt](file:///d:/ATBM-Team8/android/core/security/src/main/kotlin/vn/atbm/park/core/security/TokenStore.kt)), tự gắn Bearer token và tự động gọi `/refresh` khi gặp `401` ([AuthInterceptors.kt](file:///d:/ATBM-Team8/android/core/network/src/main/kotlin/vn/atbm/park/core/network/AuthInterceptors.kt)).

---

## 3. Mã hóa đường truyền HTTPS/TLS + CA Pinning

### Là gì?git

- **HTTPS (HTTP over TLS):** Lớp mã hóa giữa client và server giúp đảm bảo 3 tính chất: **bí mật** (không ai đọc lén được nội dung), **toàn vẹn** (không ai sửa được gói tin giữa đường), và **xác thực server** (đảm bảo đang kết nối đúng máy chủ thật).
- **CA (Certificate Authority):** Đơn vị cấp và ký số cho chứng chỉ TLS của server để xác nhận danh tính server.
- **CA Pinning (Ghim CA):** Kỹ thuật trên ứng dụng di động, trong đó app chỉ tin tưởng một chứng chỉ CA cụ thể được đóng gói sẵn, thay vì tin toàn bộ hàng trăm CA mặc định của hệ điều hành hoặc CA do người dùng tự cài thêm.

### Cách hoạt động

1. **Bắt tay TLS (TLS Handshake — TLS 1.2/1.3):**
   - Client kết nối tới server; server gửi về **Chứng chỉ số (Certificate)** kèm khóa công khai.
   - Client kiểm tra: chứng chỉ có còn hạn không, tên miền/IP có khớp không, và **chữ ký trên chứng chỉ có xuất phát từ một CA đáng tin hay không**.
   - Hai bên dùng thuật toán trao đổi khóa tạm thời (**ECDHE**) để thỏa thuận một khóa đối xứng dùng riêng cho phiên đó (tính chất **Forward Secrecy** — khóa phiên bị xóa sau khi kết thúc, nên kể cả sau này khóa server bị lộ cũng không giải mã được dữ liệu cũ).
   - Toàn bộ dữ liệu HTTP sau đó được mã hóa bằng các thuật toán AEAD (như `AES-GCM` hoặc `ChaCha20-Poly1305`).
2. **Tại sao cần thêm CA Pinning trên Mobile?**
   - Trong tấn công **MITM (Man-in-the-Middle)** trên thiết bị di động, kẻ tấn công (hoặc công cụ như Burp Suite/Charles) cài một CA giả vào điện thoại, rồi đứng giữa tự ký chứng chỉ giả để giải mã toàn bộ HTTPS.
   - Với **CA Pinning**, app bỏ qua danh sách CA của hệ điều hành và **chỉ đối chiếu với đúng CA được ghim trong code**. Chứng chỉ do proxy tạo ra không khớp CA ghim → quá trình bắt tay TLS bị hủy ngay lập tức, không có dữ liệu nào bị gửi ra ngoài.

### Áp dụng trong dự án (tổng quát)

- Phía server, Nginx ([default.conf](file:///d:/ATBM-Team8/infra/nginx/default.conf)) ép chuyển HTTP sang HTTPS, chỉ mở `TLSv1.2`/`TLSv1.3` với các cipher AEAD có Forward Secrecy, kèm header bảo mật (HSTS, CSP, `X-Frame-Options`).
- Phía Android, [ParkTrust.kt](file:///d:/ATBM-Team8/android/core/network/src/main/kotlin/vn/atbm/park/core/network/ParkTrust.kt) tạo `TrustManager` chỉ nạp duy nhất CA nội bộ (`park_ca.pem`) gắn vào `OkHttpClient` (cấm cleartext), kết hợp gia cố thêm trong [network_security_config.xml](file:///d:/ATBM-Team8/android/app/src/main/res/xml/network_security_config.xml).

---

## 4. Phân quyền theo vai trò — RBAC (Role-Based Access Control)

### Là gì?

**RBAC** là mô hình kiểm soát truy cập ở tầng server dựa trên hai tầng tách biệt: **Role (Vai trò)** và **Permission (Quyền thao tác cụ thể)**. Thay vì gắn quyền trực tiếp cho từng người dùng riêng lẻ hay kiểm tra vai trò rời rạc khắp nơi, mọi quyền được gán vào từng vai trò, và người dùng kế thừa quyền theo vai trò của mình.

### Cách hoạt động

1. **Tách Role và Permission:**
   - Định nghĩa danh sách các hành động cụ thể (ví dụ: đọc vé của mình, quét cổng, quản lý người dùng, đọc nhật ký kiểm toán).
   - Ánh xạ từng Role (`VISITOR`, `STAFF`, `ADMIN`) sang tập Permission mà nó được phép thực hiện theo nguyên tắc **đặc quyền tối thiểu (Least Privilege)** — chỉ cấp đúng quyền cần cho công việc.
2. **Từ chối mặc định (Deny by Default):** Bất kỳ vai trò lạ hoặc quyền không được khai báo tường minh đều mặc định bị từ chối.
3. **Thực thi bắt buộc ở Backend (Server-side Enforcement):**
   - Mọi request đi tới API bảo vệ đều đi qua một lớp trung gian (*middleware / dependency*) trước khi chạm vào logic nghiệp vụ.
   - Lớp này xác thực danh tính user, tra vai trò hiện tại của user từ DB (tránh dùng vai trò cũ trong token nếu quyền vừa bị hạ), kiểm tra xem vai trò đó có chứa Permission mà API yêu cầu hay không. Thiếu quyền → chặn ngay với HTTP `403 Forbidden`.
4. **Kiểm tra quyền sở hữu tài nguyên (chống IDOR):** Với các quyền thao tác dữ liệu cá nhân, câu truy vấn luôn ràng buộc thêm điều kiện `owner_id == current_user_id` để user A không thể sửa ID trên URL để đọc/sửa dữ liệu của user B.

### Áp dụng trong dự án (tổng quát)

- Toàn bộ 3 vai trò (`VISITOR`, `STAFF`, `ADMIN`) và 15 quyền (`Perm`) được định nghĩa tập trung tại [rbac.py](file:///d:/ATBM-Team8/backend/app/core/rbac.py).
- Dependency `require(perm)` trong [deps.py](file:///d:/ATBM-Team8/backend/app/api/deps.py) được gắn vào mọi route bảo vệ (như API khách, nhân viên, quản trị); các thao tác cá nhân lọc thêm theo `user_id` ở tầng service.

---

## 5. QR ký số bất đối xứng Ed25519 chống giả mạo & chống Replay

### Là gì?

Đây là mô hình vé điện tử động kết hợp 3 kỹ thuật mật mã và cơ sở dữ liệu:

- **Chữ ký số Ed25519:** Thuật toán chữ ký số khóa công khai (đường cong elliptic) rất nhanh và kích thước chữ ký nhỏ gọn (64 byte — rất hợp để nhét vào mã QR). Chỉ người giữ **Private Key** mới ký được, nhưng có thể xác minh bằng **Public Key**.
- **TTL (Time-To-Live) ngắn:** Thời gian sống giới hạn của mã QR (60 giây).
- **Nonce / `jti` (JWT/Token ID dùng một lần):** Một mã định danh ngẫu nhiên duy nhất cho từng lần sinh QR, dùng để đảm bảo mỗi mã chỉ có thể được tiêu thụ đúng 1 lần (**chống Replay Attack**).

### Cách hoạt động

1. **Phát hành QR có chữ ký:**
   - Server đóng gói payload chứa thông tin tối thiểu: loại QR (`typ`), ID tài nguyên (`rid`), ID chủ sở hữu (`uid`), thời điểm phát hành (`iat`), thời điểm hết hạn (`exp = iat + 60s`), và mã định danh duy nhất (`jti`).
   - Server mã hóa payload (Base64URL), rồi dùng **Private Key Ed25519** ký lên chuỗi đã mã hóa để tạo thành token `PREFIX.<payload>.<signature>`.
   - Vì chữ ký gắn chặt vào từng bit của payload, nếu kẻ gian sửa bất kỳ dữ liệu nào (ví dụ sửa ID vé hay kéo dài `exp`), chữ ký lập tức không còn hợp lệ.
2. **Hạn chế chia sẻ ảnh chụp:**
   - Do TTL chỉ 60 giây, client phải tự động xin mã QR mới (với `jti` mới và `exp` mới) trước khi mã cũ hết hạn. Ảnh chụp màn hình gửi cho người khác sẽ nhanh chóng mất hiệu lực.
3. **Xác minh & Chống Replay nguyên tử (Atomic):**
   - Khi quét, hệ thống kiểm tra tuần tự theo nguyên tắc an toàn: **kiểm tra định dạng → xác minh chữ ký Ed25519 trước khi parse JSON → kiểm tra hạn dùng `exp` → kiểm tra đúng loại điểm quét**.
   - Tiếp theo, để chống việc quét lại cùng một mã QR trong 60 giây (hoặc 2 máy quét đồng thời gây **race condition**), server chèn `jti` vào một bảng có ràng buộc **UNIQUE** trong DB bằng câu lệnh nguyên tử (*atomic insert*). Cơ sở dữ liệu đảm bảo chỉ duy nhất 1 request chèn thành công; mọi lần quét trùng đều bị từ chối với lỗi `REPLAY`.
   - Cuối cùng, toàn bộ quá trình (chèn `jti` + kiểm tra và cập nhật trạng thái vé có khóa hàng) nằm trong **1 transaction duy nhất**: nếu vé không hợp lệ về mặt nghiệp vụ (như sai ngày, chưa mở cửa), transaction sẽ `rollback` để không tiêu thụ oan `jti`.

### Áp dụng trong dự án (tổng quát)

- [qr.py](file:///d:/ATBM-Team8/backend/app/core/qr.py) chịu trách nhiệm quản lý cặp khóa Ed25519, phát hành token chuẩn `PK1.<payload>.<sig>` (TTL 60s) và xác minh chữ ký/thời hạn.
- [scan_service.py](file:///d:/ATBM-Team8/backend/app/services/scan_service.py) xử lý trọn gói 6 bước quét trong một transaction PostgreSQL (chèn `jti` vào bảng `qr_nonces` với `ON CONFLICT DO NOTHING`, khóa dòng tài nguyên, rollback nếu lỗi và ghi audit log). Phía Android dùng [DynamicQr.kt](file:///d:/ATBM-Team8/android/core/designsystem/src/main/kotlin/vn/atbm/park/core/designsystem/component/DynamicQr.kt) để tự làm mới mã sau mỗi 45 giây và bật chống chụp màn hình.
