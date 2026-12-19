# Công viên giải trí thông minh tích hợp cơ chế bảo mật — ATBM Team 8

Khách và nhân viên hiện trường dùng Android hoặc Smart Park trên iPhone. Quản trị viên và nhân viên quầy dùng [Web Portal](https://localhost/). FastAPI, PostgreSQL 17 và Nginx chạy bằng Docker Compose.

Xem [hướng dẫn vận hành](docs/operations.md) để cấu hình chốt trực, cổng thanh toán, OTP và đối soát.

| Cơ chế | Hiện thực | Vị trí chính |
| --- | --- | --- |
| Băm mật khẩu Argon2id | `argon2-cffi` (m=64 MiB, t=3, p=4), rehash tự động | `backend/app/core/security.py` |
| JWT | Access HS256 15 phút + refresh 7 ngày xoay vòng, phát hiện dùng lại | `backend/app/core/tokens.py`, `services/auth_service.py` |
| HTTPS/TLS | Nginx TLS 1.2/1.3, CA nội bộ; app chỉ tin CA dự án | `infra/nginx/default.conf`, `android/core/network/.../ParkTrust.kt` |
| RBAC | VISITOR / STAFF / ADMIN → permission, kiểm ở mọi route | `backend/app/core/rbac.py`, `api/deps.py` |
| QR ký số chống replay | Ed25519, TTL 60 s, `jti` dùng một lần | `backend/app/core/qr.py`, `services/scan_service.py` |

Chi tiết: [docs/architecture.md](docs/architecture.md) · [docs/security.md](docs/security.md) ·
[docs/security-testing.md](docs/security-testing.md) · API: [docs/openapi.json](docs/openapi.json)
(Swagger UI tại `https://localhost/docs`).

## Khởi động trên Windows

Nhấp đúp [Start-Android.cmd](Start-Android.cmd) để chạy Docker Desktop, máy chủ, giả lập park35, ứng dụng Android và Web quản trị. Dùng [Start-SmartPark.cmd](Start-SmartPark.cmd) khi chỉ cần máy chủ và mã QR cài iPhone. Cả hai dùng môi trường chính.

## Chạy backend

Yêu cầu: Docker Desktop, Python 3 (chỉ để tạo file `.env`).

```bash
python infra/scripts/init_env.py      # sinh .env với bí mật ngẫu nhiên + in mật khẩu tài khoản demo
docker compose up -d --build          # db, init (sinh chứng chỉ), api, nginx, mailpit
curl --cacert infra/certs/ca.crt https://localhost/api/v1/health
```

Windows dùng `curl` Schannel thì thêm `--ssl-no-revoke` (CA nội bộ không có CRL).

| Dịch vụ | Địa chỉ |
| --- | --- |
| Web Portal | `https://localhost/` |
| API (HTTPS) | `https://localhost/api/v1` — HTTP 80 tự chuyển sang HTTPS |
| Swagger UI | `https://localhost/docs` |
| Hộp thư OTP (Mailpit) | `http://localhost:8025` |

Tài khoản demo (mật khẩu nằm trong `.env`): `admin@park.local`, `staff@park.local`, `visitor@park.local`.

Chạy bộ test backend (gồm test bảo mật và đồng thời trên PostgreSQL thật):

```bash
docker compose --profile test run --rm --build tests
```

## Chạy app Android

Yêu cầu: JDK 17, Android SDK (platform 35). Backend phải chạy trước để có `infra/certs/ca.crt`
(Gradle tự copy CA vào app).

```bash
cd android
./gradlew assembleDebug            # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest        # unit test + Compose UI test (Robolectric)
```

- Emulator: mặc định gọi `https://10.0.2.2/`.
- Máy thật: thêm `park.baseUrl=https://<IP-LAN>/` vào `android/local.properties`, và IP đó phải
  có trong chứng chỉ (`python infra/scripts/init_env.py --force --sans <IP-LAN>`, xoá `infra/certs`,
  rồi `docker compose up -d`).

## Cấu trúc

```
web/         React 19 + TypeScript, Vite, Tailwind CSS, SSE qua fetch
backend/     FastAPI (app/core: bảo mật, app/services: nghiệp vụ, app/api: router), Alembic, tests
android/     app + core:{model,security,network,data,designsystem} + feature:{auth,tickets,rides,wallet,staff,admin}
infra/       nginx, script sinh .env, SQL tạo DB test
docs/        kiến trúc, bảo mật, kết quả kiểm thử, OpenAPI
.claude/     29 skill có sẵn + 6 custom skill dùng để xây dựng dự án (xem .claude/skills/SOURCES.md)
```

### Smart Park trên iPhone

Chạy `Start-SmartPark.cmd` trên Windows để mở trang QR cài PWA. Máy chủ chạy tại [Web Portal](https://localhost/) và [ứng dụng di động](https://localhost/app/). Trên iPhone, dùng IP Wi-Fi hiển thị trong script. Xem [hướng dẫn chứng chỉ, cài đặt và tài khoản](docs/operations.md#cài-smart-park-lên-iphone).
