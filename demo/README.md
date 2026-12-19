# Trình diễn bảo mật trên Windows

Chạy `python -X utf8 demo/main.py` ở thư mục gốc. Bấm nút 1–5 để chạy riêng hoặc **Chạy tất cả** để ghi liền một lượt. Không cần chép token, nhập mật khẩu hoặc chọn cửa sổ để ghi hình.

- Giữ dấu chọn **Kèm giả lập ở mục 3–5** để xem app thực tế trên cửa sổ park35. Đặt cửa sổ này cạnh bảng kiểm thử và để chương trình tự bấm. Lần đầu mở giả lập và chạy Gradle có thể mất vài phút.
- Bỏ dấu chọn nếu chỉ muốn trình bày nhanh phần API và DB ở mục 3–5.
- **Dừng và lưu** chờ thao tác hiện tại kết thúc rồi đóng video. Chờ bảng hiện đường dẫn trước khi đóng cửa sổ lệnh. Bấm **Mở evidence** để vào thư mục vừa ghi.
- Nên chạy thử trước buổi trình bày, giữ Docker Desktop và park35 đang mở. Không chạy hai cửa sổ demo cùng lúc vì dùng chung dữ liệu thử, cổng và máy ảo.

## Nội dung được kiểm tra

| Nút | Bằng chứng |
|---|---|
| 1 · Argon2id | Swagger hiển thị mật khẩu mẫu `DemoArgon2@2026` cho cả A và B. Mỗi tài khoản thử được vô hiệu hóa ngay sau khi tạo. So sánh salt và giá trị băm Argon2id trong PostgreSQL. Thử đăng ký với `12345678` để kiểm tra lỗi 422. |
| 2 · JWT | Đọc claim cục bộ. So sánh SHA-256 của R1 với DB, đổi R1 sang R2, xác nhận R1 bị từ chối, kiểm tra cả hai đã bị thu hồi **trước khi** thử R2. Đối chiếu sự kiện audit mới của đúng người dùng. |
| 3 · TLS | Kiểm tra chuyển hướng 301, xác thực chứng chỉ, TLS 1.0–1.3, HSTS, X-Frame-Options và CSP. Trên giả lập, kiểm tra CA của OkHttp, so sánh hai kết nối rồi đăng nhập. |
| 4 · RBAC | VISITOR xem vé thành công, bị từ chối khi quét và xem thống kê. ADMIN xem được thống kê. Trên giả lập, so sánh trang chủ VISITOR với STAFF. |
| 5 · QR | Nạp đúng giá vé vào ví demo, mua vé trong ngày. Trên giả lập, xác nhận vùng QR bị che đen và bộ đếm bắt đầu lại. Dùng một QR mới cho cùng vé để kiểm tra ba phản hồi INVALID_SIGNATURE, OK, REPLAY. Đối chiếu jti và khóa chính của qr_nonces. |

## Nhập CA và thử kết nối ngay trong Demo 3

1. Bấm **3 TLS / Nhập CA** và giữ chọn **Đối chiếu với OkHttp trên giả lập park35**.
2. Bấm **CA nội bộ** để nạp `infra/certs/ca.crt`, rồi **Thử kết nối và ghi**. Khi thử xong, hộp thoại hiện lại kết quả.
3. Bấm **CA thử nghiệm** để tạo một CA khác rồi thử lại. Bạn cũng có thể chọn một tệp chứng chỉ CA công khai dạng PEM hoặc DER, hoặc dán toàn bộ PEM từ dòng `-----BEGIN CERTIFICATE-----` đến dòng `-----END CERTIFICATE-----`. Không dùng khóa riêng, chứng chỉ máy chủ hoặc tệp chứa nhiều chứng chỉ.

| CA được chọn | Python chỉ tin CA vừa nhập khi gọi API | OkHttp trên Android | App kết nối bằng CA tích hợp |
|---|---|---|---|
| CA nội bộ | HTTP 200 | Tin CA vừa nhập | HTTP 200 |
| CA thử nghiệm | Từ chối TLS | Không tin CA vừa nhập | HTTP 200 |

Python kiểm tra máy chủ demo tại `127.0.0.1:18443`. Trên giả lập, ứng dụng nhận dấu vân tay SHA-256 của CA vừa nhập, so sánh với CA của OkHttp và gọi cùng API tại `10.0.2.2:18443` bằng cấu hình gốc. Vì thế app vẫn có thể nhận HTTP 200 sau khi phép thử bằng CA lạ bị từ chối. Trình chạy không cài CA mới hoặc sửa tệp CA dự án.

Mỗi lượt ghi video và nhật ký riêng. Trong `result.json`, `result` cho biết phép thử có hoàn tất hay không. Xem `candidate.api` và `candidate.android` để biết kết quả kết nối và ứng dụng có tin CA đó hay không. Khi bỏ chọn giả lập, chỉ có kết quả kết nối từ Python.

## Chạy kịch bản đầy đủ để chứng minh OkHttp chỉ tin CA nội bộ

Chọn **Kèm giả lập ở mục 3–5**, bấm **3 TLS / Nhập CA** rồi **Chạy Demo 3 đầy đủ**. Kịch bản này dùng hai máy chủ định sẵn, độc lập với nội dung ô nhập CA. **Chạy tất cả** và lệnh `python demo/main.py --run 3` vẫn tự chạy kịch bản đầy đủ. Khi thấy màn hình **OkHttp tin CA nào?**, đối chiếu ba kết quả sau.

| Quan sát | Ý nghĩa |
|---|---|
| `CA tin cậy: 1` và SHA-256 trùng với `infra/certs/ca.crt` | Màn hình đọc danh sách CA trực tiếp từ `x509TrustManager.acceptedIssuers` của OkHttp dùng cho API. Trình chạy so sánh đủ 32 byte của dấu vân tay với tệp CA dự án. |
| `10.0.2.2:18443` → `HTTP 200` | OkHttp chấp nhận chứng chỉ của Nginx do CA nội bộ ký. |
| `10.0.2.2:18444` → `Trust anchor for certification path not found` | Cùng OkHttp gọi cùng đường dẫn `/api/v1/health`. Android từ chối chuỗi do CA thử nghiệm ký ngay khi bắt tay TLS. Lỗi mạng, sai IP hoặc lỗi TLS khác đều làm bước này thất bại. |

Trước đó Python đã xác minh chứng chỉ đối chứng đúng IP `10.0.2.2`, còn hạn và trả HTTP 200 khi tin CA thử nghiệm. OpenSSL tạo CA này cho từng lượt chạy. Máy chủ tạm chỉ lắng nghe ở `127.0.0.1:18444` trên máy tính. Chương trình dọn khóa tạm sau phép thử và không cài CA vào Android.

Để tự đối chiếu, chạy `openssl x509 -in infra/certs/ca.crt -noout -fingerprint -sha256` ở thư mục gốc, bỏ dấu `:` trong kết quả. Xem lại mục **Android / OkHttp** trong `steps.jsonl` hoặc video. Khi tắt giả lập, mục 3 chỉ kiểm tra máy chủ và Python, chưa xác minh được ứng dụng Android.

## Video ghi những gì?

MP4 1280×720, 8 khung hình/giây, không có âm thanh. Bạn thấy cùng nội dung trong cửa sổ trình chiếu và video. Chương trình không quay toàn bộ desktop.

- **Swagger UI** chạy trong Edge ở chế độ nền. Playwright mở trang /docs của FastAPI bằng HTTPS, dùng bộ JS và CSS đã tải về máy. Bạn thấy thao tác chọn endpoint, nhập tham số, bấm Try it out và Execute, sau đó xem mã HTTP và JSON thật. Các giá trị nhạy cảm được che khi hiển thị. Vai trò và phiên được gắn tự động khi gọi API. Một số bước chuẩn bị dữ liệu chạy trực tiếp qua HTTPS.
- **Terminal xterm.js** hiển thị log Nginx từ Docker, câu SQL và kết quả psql của đúng tài khoản, phiên và vé. Màu vàng là các dòng Nginx đã lọc, giờ UTC. Phần TLS dùng Python ssl và http.client để in các header và lỗi bắt tay của máy chủ. Không cài CA lạ hay proxy MITM vào Android.
- **Android** truyền hình trực tiếp từ app bằng ADB. Video tạm giữ khung hình khi nhập mật khẩu. Tới màn hình QR, FLAG_SECURE vẫn hoạt động. Xem mã thật trên giả lập. Video hiển thị kết quả chụp bị che đen, giá trị đếm ngược đọc bằng UI Automator và log yêu cầu QR mới.

Mỗi lần chạy tạo thư mục riêng trong `evidence/`. Tệp `demo.mp4` đi kèm `steps.jsonl` (thời điểm từng bước tính bằng giây từ đầu video) và `result.json` (kết quả từng mục). Một lỗi không biến những mục còn lại thành đạt. Trình chạy vẫn thử tiếp các mục độc lập khi có thể.

## Môi trường

- Windows, Microsoft Edge, OpenSSL trong PATH, Python có Tkinter, Pillow, OpenCV và NumPy. Máy trình bày đã cài các thư viện. Khi thiết lập máy khác, chạy các lệnh dưới đây ở thư mục gốc sau khi cài Node.js và tạo CA theo README của dự án.

```powershell
python -m pip install pillow opencv-python numpy
python -m pip install --target demo/.venv playwright==1.66.0 av==19.1.0
npm.cmd ci --prefix demo --ignore-scripts --no-audit --no-fund
```
- Docker Desktop với Compose hỗ trợ `!override`. Dùng các image của dự án và CA ở `infra/certs/ca.crt`. Tài khoản và khóa phiên riêng được tạo một lần trong `demo/.env`. Giữ tệp này cùng volume demo. Không đưa vào Git.
- Project Compose `park-evidence` có volume DB, khóa QR và mạng riêng. Các cổng 18080 và 18443 chỉ mở trên loopback. Giờ mở cửa demo bao phủ cả ngày để check-in khi trình bày buổi tối. Chương trình giữ container sau khi chạy để có thể kiểm tra DB. Tài khoản thử, vé và nhật ký tích lũy trong DB demo.
- Android dùng JDK 17, SDK 35 theo Gradle của dự án. Trình điều khiển sử dụng `%LOCALAPPDATA%\Android\Sdk`, AVD `%USERPROFILE%\.android\avd\park35.ini` và serial `emulator-5580`. Máy ảo được mở với -read-only -no-snapshot. Mỗi lần đăng nhập, chỉ dữ liệu của ứng dụng `vn.atbm.park.demo` được đặt lại. Cờ Gradle -PparkDemo=true chọn APK riêng và URL https://10.0.2.2:18443/.
- Nếu không thấy app, kiểm tra cửa sổ park35 có đang hiện hộp thoại hệ thống hay không. Nếu gặp 429, đợi một phút. Nếu chạy đúng lúc đổi ngày, có thể cần chạy lại mục vé sau nửa đêm.

## Lệnh chẩn đoán từ thư mục gốc

```powershell
python demo/main.py --run all
python demo/main.py --run 3 --no-emulator

# Sau lần mở demo đầu tiên
docker compose -p park-evidence --env-file demo/.env -f compose.yaml -f demo/compose.yaml ps
Push-Location android
.\gradlew.bat -PparkDemo=true :app:assembleDebug
Pop-Location

# Dừng riêng môi trường demo sau buổi trình bày, giữ dữ liệu
docker compose -p park-evidence --env-file demo/.env -f compose.yaml -f demo/compose.yaml stop
```
