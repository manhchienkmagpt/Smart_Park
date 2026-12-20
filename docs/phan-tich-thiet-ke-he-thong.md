# Phân Tích Thiết Kế Hệ Thống Smart Park (ATBM-Team8)

Tài liệu này phân tích tổng thể kiến trúc, mô hình dữ liệu, phân quyền bảo mật và chi tiết từng luồng nghiệp vụ của hệ thống **Smart Park** — hệ thống quản lý và trải nghiệm công viên giải trí thông minh tích hợp bảo mật (Argon2id, JWT + Refresh Token Rotation, HTTPS/TLS + CA Pinning, RBAC theo vai trò & chốt trực, QR ký số Ed25519 chống phát lại, Thanh toán VietQR/SePay qua Cloudflare Tunnel và đồng bộ thời gian thực SSE).

---

## 1. Tổng quan kiến trúc hệ thống

### 1.1. Mô hình triển khai và ranh giới mạng

Hệ thống được triển khai theo mô hình đa nền tảng với một Backend API hợp nhất, chạy trong cụm Docker Compose và tách biệt rõ ranh giới giữa mạng LAN nội bộ và cổng nhận Webhook từ Internet:

```mermaid
flowchart TB
    subgraph Clients["Tầng Client (Mạng LAN / Wi-Fi)"]
        AND["Android App (Kotlin + Compose)\nCA Pinning + Keystore AES-GCM"]
        PWA["Mobile Web / PWA (/app/)\niPhone & Trình duyệt · Cookie HttpOnly"]
        WEB["Web Portal (React)\nADMIN / STAFF · Cookie HttpOnly"]
    end

    subgraph Internet["Mạng Internet (Bên ngoài)"]
        SEPAY["SePay / Ngân hàng\n(Webhook tiền vào)"]
        GW["Cổng thanh toán\nMoMo / VNPay Sandbox"]
    end

    subgraph Host["Máy chủ vận hành (Windows / Docker Compose)"]
        SCRIPT["Start-SmartPark.cmd +\ninfra/scripts/connect_qr.py\n(Phát hiện IP LAN, cập nhật SAN, sinh QR)"]
        TUNNEL["cloudflared (profile: tunnel)\nQuick Tunnel HTTPS"]
        NGINX["Nginx Reverse Proxy\n:443 HTTPS (TLS 1.2/1.3, HSTS, limit_req)\n:8081 Nội bộ (chỉ /payments/webhooks/)"]
        API["FastAPI Backend :8000\nREST API + SSE + Sweeper nền"]
        DB[("PostgreSQL 17\nSổ cái bất biến, Advisory Lock, Nonce")]
        MAIL["Mailpit (SMTP)\nGửi OTP quên mật khẩu & mô phỏng"]
    end

    AND -- "HTTPS TLS 1.2/1.3\nBearer JWT + CA Pinning" --> NGINX
    PWA -- "HTTPS REST + SSE\nCookie park_mobile" --> NGINX
    WEB -- "HTTPS REST + SSE\nCookie park_session" --> NGINX

    SEPAY -- "HTTPS POST\nAuthorization: Apikey" --> TUNNEL
    GW -- "Webhook / IPN" --> TUNNEL
    TUNNEL -- "HTTP nội bộ :8081\n(Chặn mọi path khác 404)" --> NGINX

    NGINX --> API
    API --> DB
    API --> MAIL
    SCRIPT -. "Cập nhật cert SAN &\nruntime/connect.json" .-> NGINX
```

### 1.2. Kiến trúc phân tầng (Layered Architecture)

| Thành phần | Phân tầng chính | Trách nhiệm cốt lõi |
| :--- | :--- | :--- |
| **Backend (`backend/app`)** | `api/` (Routers) | Tiếp nhận HTTP `/api/v1/*`, xác thực JWT/Cookie, kiểm tra RBAC (`require(Perm.*)`), áp dụng `Idempotency-Key`, rate limit. |
| | `services/` (Business) | Toàn bộ nghiệp vụ: xác thực, ví, vé, đặt suất giờ cố định / mua vé lượt trò chơi / cập nhật mật độ khách, quét QR vào cổng 1 lần & trò chơi, thanh toán/đối soát, xử lý sự cố, phát sự kiện SSE, quét quá hạn nền (`sweeper.py`). |
| | `core/` (Security & Infra) | Argon2id (`security.py`), JWT/HMAC (`tokens.py`), Ed25519 QR (`qr.py`), AES-GCM mã hóa cấu hình cổng thanh toán (`crypto.py`), VietQR EMVCo (`vietqr.py`), RBAC (`rbac.py`), chuẩn hóa lỗi (`errors.py`). |
| | `models.py` + PostgreSQL | Ánh xạ ORM SQLAlchemy Async, khóa giao dịch (`pg_advisory_xact_lock`, `FOR UPDATE`), ràng buộc `CHECK`, `UNIQUE`, partial index và trigger chặn `UPDATE/DELETE` trên sổ cái ví. |
| **Android (`android/`)** | `feature:*` (6 module) | UI Jetpack Compose + ViewModel (MVVM + UDF: `StateFlow` cho trạng thái, `Channel` cho hiệu ứng một lần). |
| | `core:data` | Repository ánh xạ ngoại lệ mạng sang `DataError`, Room cache (`ParkDatabase`), lắng nghe SSE (`ParkEvents`). |
| | `core:network` | Retrofit/OkHttp, `ParkTrust` (CA Pinning chỉ tin `park_ca.pem`), `DynamicBaseUrlInterceptor` (đổi IP LAN động), `AuthInterceptor` + `TokenAuthenticator` (tự làm mới JWT khi 401). |
| | `core:security` | Lưu cặp token mã hóa bằng Android Keystore AES-GCM (`TokenStore`, `SecretCipher`), kiểm tra toàn vẹn thiết bị (`DeviceIntegrity`). |
| **Web & PWA (`web/src`)** | React SPA + Vite | Dùng chung mã nguồn cho Web Portal Quản trị/Nhân viên (`main.tsx`, `Reports.tsx`, `ParkMap.tsx`) và Mobile PWA (`Mobile.tsx`) tại `/app/`. |

### 1.3. Kiến trúc dữ liệu cốt lõi (ER Diagram)

```mermaid
erDiagram
    users ||--|| wallets : "sở hữu (1-1)"
    wallets ||--o{ wallet_transactions : "sổ cái bất biến"
    users ||--o{ refresh_tokens : "chuỗi phiên family_id"
    users ||--o{ password_reset_otps : "OTP đặt lại MK"
    users ||--o{ audit_logs : "nhật ký kiểm toán"
    users ||--o{ ticket_orders : "đặt mua"
    ticket_orders ||--o{ tickets : "gồm nhiều vé"
    ticket_types ||--o{ tickets : "phân loại"
    tickets ||--o{ gate_logs : "lịch sử qua cổng"
    rides ||--o{ ride_slots : "khung giờ cố định (requires_booking)"
    rides ||--o| map_points : "vị trí bản đồ"
    ride_slots ||--o{ bookings : "đặt suất cố định"
    users ||--o{ bookings : "giữ chỗ suất cố định"
    rides ||--o{ queue_entries : "vé lượt trò có phí (WALK_UP)"
    users ||--o{ queue_entries : "mua vé lượt trong ngày"
    payment_channels ||--o| settlement_accounts : "tài khoản thụ hưởng"
    payment_channels ||--o{ payment_intents : "lệnh thanh toán"
    users ||--o{ linked_payment_methods : "nguồn liên kết demo"
    payment_intents ||--o| ticket_orders : "hoàn tất đơn vé"
```

### 1.4. Mô hình phân quyền RBAC theo Vai trò và Chốt trực

Quyền thực thi được tính động ở tầng server qua hàm `effective(user)` trong `backend/app/core/rbac.py` theo nguyên tắc **Deny by Default** và **Đặc quyền tối thiểu (Least Privilege)**:

| Vai trò | Chốt trực (`assigned_station_type`) | Tập quyền hiệu lực (`Perm`) |
| :--- | :--- | :--- |
| `VISITOR` | — | `profile:manage`, `tickets:purchase`, `tickets:own`, `rides:read`, `bookings:own`, `queue:own`, `wallet:own` |
| `STAFF` | Chưa phân chốt | `profile:manage`, `rides:read` |
| `STAFF` | `GATE` (Cổng vào — check-in 1 lần) | Quyền cơ bản + `scan:gate`, `tickets:lookup` |
| `STAFF` | `RIDE` (Trò chơi cụ thể `assigned_ride_id`) | Quyền cơ bản + `scan:ride`, `queue:manage` (cập nhật mật độ đông/vắng & soát QR đúng trò được giao, chặn chéo sang trò chơi khác) |
| `STAFF` | `COUNTER` (Quầy vé / Thu ngân) | Quyền cơ bản + `pos:sell`, `pos:topup`, `tickets:lookup`, `payments:reconcile` |
| `ADMIN` | — | Toàn bộ 21 quyền hệ thống (bao gồm `users:manage`, `catalog:manage`, `payments:config`, `tickets:refund_manual`, `audit:read`, v.v.) |

### 1.5. Vòng đời trạng thái vé tham quan (Check-in 1 lần)

Mỗi vé tham quan chỉ thực hiện **check-in vào cổng 1 lần duy nhất** (`ISSUED → CHECKED_IN`); khách không cần mở điện thoại quét check-out hay ra tạm. Nếu cố quét lại vé đã `CHECKED_IN`, hệ thống từ chối ngay với mã `ALREADY_USED`. Sang ngày mới, tác vụ nền `sweeper` tự động đóng phiên về `CHECKED_OUT`.

```mermaid
stateDiagram-v2
    direction LR
    [*] --> ISSUED : Mua vé (Ví / VietQR / POS)
    ISSUED --> CANCELLED : Khách hủy / Admin hoàn / Sự cố
    ISSUED --> CHECKED_IN : Quét CHECK_IN (1 lần duy nhất) hoặc Manual Check-in
    CHECKED_IN --> CHECKED_OUT : Sweeper tự đóng khi sang ngày mới (AUTO_CHECKOUT)
    CHECKED_OUT --> [*]
    CANCELLED --> [*]
```

---

## 2. Phân tích chi tiết từng chức năng bằng Biểu đồ tuần tự

---

### Nhóm 1: Khởi tạo hạ tầng & Kết nối mạng LAN bằng mã QR

#### 1.1. Phát hiện IP LAN, gia hạn TLS SAN, bật Cloudflare Tunnel & Ghép nối thiết bị

- **Mục tiêu:** Giúp máy chủ vận hành linh hoạt khi đổi Wi-Fi/mạng LAN mà không cần build lại app Android; đồng thời mở một đường hầm HTTPS công khai chỉ dành riêng cho Webhook thanh toán.
- **Thành phần tham gia:** `Start-SmartPark.cmd`, `infra/scripts/connect_qr.py`, Docker Compose (`nginx`, `api`, `tunnel`), App Android (`ServerConnectDialog.kt`, `DynamicBaseUrlInterceptor.kt`), Trình duyệt iPhone/Web.

```mermaid
sequenceDiagram
    autonumber
    actor Op as Quản trị vận hành
    participant Cmd as Start-SmartPark.cmd
    participant Docker as Docker Compose
    participant Py as connect_qr.py
    participant Nginx as Nginx (:443 & :8081)
    participant Mobile as Android / iPhone

    Op->>Cmd: Chạy Start-SmartPark.cmd
    Cmd->>Docker: docker compose up -d (db, api, nginx, mailpit)
    opt Không truyền --no-tunnel
        Cmd->>Docker: docker compose --profile tunnel up -d tunnel
        Docker-->>Cmd: cloudflared kết nối tới nginx:8081
    end
    Cmd->>Py: Chạy connect_qr.py
    Py->>Py: Phát hiện IPv4 LAN hiện tại (UDP socket probe)
    Py->>Nginx: Kiểm tra HTTPS /api/v1/health bằng CA nội bộ
    alt Chứng chỉ thiếu SAN cho IP mới
        Py->>Docker: Chạy init sinh lại server.crt kèm SAN IP mới
        Py->>Docker: Reload Nginx
    end
    Py->>Docker: Đọc logs container tunnel lấy URL *.trycloudflare.com
    Py->>Py: Tính SHA-256 của ca.crt & ghi infra/runtime/connect.json
    Py-->>Op: In mã QR trên terminal, mở trang /install (cho phép tải ảnh QR PNG)

    alt Thiết bị Android
        Mobile->>Mobile: Quét QR bằng Camera, chọn ảnh QR từ thư viện, hoặc dùng Camera mặc định (smartpark://connect?url=...&fp=...)
        Mobile->>Mobile: So khớp fp với SHA-256 CA ghim sẵn (park_ca.pem)
        Mobile->>Nginx: GET /api/v1/health (HTTPS CA Pinning)
        Nginx-->>Mobile: 200 OK -> Lưu Base URL mới & tự nối lại SSE
    else Thiết bị iPhone / Trình duyệt
        Mobile->>Nginx: Quét QR chuẩn mở https://<IP>/app/
        Nginx-->>Mobile: Tải Mobile PWA
    end
```

> **Cải tiến lưu ảnh QR thanh toán:** Khi tạo lệnh VietQR trên App Android (`PaymentFlowScreens.kt`), người dùng bấm **Lưu ảnh QR vào thư viện** để ghi thẳng file PNG vào `Pictures/SmartPark` qua `MediaStore` (không bật hộp thoại chia sẻ ứng dụng ngoài); trên Mobile Web/iPhone PWA, mã QR hiển thị dạng `<img>` cho phép nhấn giữ lưu vào Ảnh hoặc bấm tải trực tiếp.

---

### Nhóm 2: Xác thực, Quản lý phiên & Bảo mật tài khoản

#### 2.1. Đăng ký tài khoản mới (`POST /api/v1/auth/register`)

- **Cơ chế bảo mật:** Kiểm tra chính sách mật khẩu (độ dài, chặn danh sách mật khẩu phổ biến `common_passwords.txt`), băm bằng **Argon2id** (`m=64 MiB, t=3, p=4`) ngoài event loop, khởi tạo sẵn bản ghi `Wallet(balance=0)` và ghi nhật ký `AuditLog` trong cùng một transaction.

```mermaid
sequenceDiagram
    autonumber
    actor User as Khách tham quan
    participant Client as Android / PWA
    participant Nginx as Nginx (limit_req auth)
    participant API as Auth API & Service
    participant DB as PostgreSQL

    User->>Client: Nhập email, mật khẩu, họ tên, SĐT
    Client->>Nginx: POST /api/v1/auth/register
    Nginx->>API: Chuyển tiếp (kiểm tra rate limit 2 tầng)
    API->>API: Validate schema + password_policy_error()
    alt Mật khẩu yếu / phổ biến
        API-->>Client: 422 WEAK_PASSWORD
    else Hợp lệ
        API->>DB: SELECT users WHERE email = lower(email)
        alt Email đã tồn tại
            DB-->>API: Tìm thấy user
            API-->>Client: 409 EMAIL_EXISTS
        else Chưa tồn tại
            API->>API: hash_password() bằng Argon2id (threadpool)
            API->>DB: INSERT users (role='VISITOR')
            API->>DB: INSERT wallets (user_id, balance=0)
            API->>DB: INSERT audit_logs (action='REGISTER')
            API->>DB: COMMIT
            API-->>Client: 201 Created (UserOut)
        end
    end
```

#### 2.2. Đăng nhập đa nền tảng (`POST /auth/login`, `/auth/web/login`, `/auth/mobile/login`)

- **Cơ chế bảo mật:** Khóa dòng user (`SELECT ... FOR UPDATE`), dùng `_dummy_hash` khi email không tồn tại để chống dò tài khoản qua thời gian phản hồi (timing attack), khóa tài khoản tạm thời (`423 ACCOUNT_LOCKED`) khi sai quá ngưỡng, tự động `rehash` nếu tham số Argon2id được nâng cấp. Web Portal chặn vai trò `VISITOR` và lưu Refresh Token trong Cookie `HttpOnly; Secure; SameSite=Strict`.

```mermaid
sequenceDiagram
    autonumber
    actor Actor as Người dùng
    participant Client as Android / Web / PWA
    participant API as Auth API & auth_service
    participant DB as PostgreSQL

    Actor->>Client: Nhập email & mật khẩu
    Client->>API: POST /auth/login (hoặc /web/login, /mobile/login + X-Park-Web: 1)
    API->>DB: SELECT * FROM users WHERE email = :email FOR UPDATE
    alt Không tồn tại email
        API->>API: verify_password(dummy_hash, password) (chống timing attack)
        API->>DB: ROLLBACK & ghi audit LOGIN_FAILED (unknown_email)
        API-->>Client: 401 INVALID_CREDENTIALS
    else Tài khoản đang bị khóa (locked_until > now)
        API->>DB: ROLLBACK
        API-->>Client: 423 ACCOUNT_LOCKED
    else Kiểm tra mật khẩu Argon2id
        API->>API: verify_password(user.password_hash, password)
        alt Sai mật khẩu
            API->>DB: Tăng failed_login_count (nếu đạt ngưỡng -> đặt locked_until + audit ACCOUNT_LOCKED)
            API->>DB: INSERT audit_logs (LOGIN_FAILED) & COMMIT
            API-->>Client: 401 INVALID_CREDENTIALS
        else Tài khoản bị vô hiệu hóa (is_active = false)
            API->>DB: ROLLBACK
            API-->>Client: 403 ACCOUNT_DISABLED
        else Hợp lệ
            opt needs_rehash(password_hash)
                API->>API: Băm lại mật khẩu theo cấu hình Argon2id mới
            end
            API->>API: Ký Access JWT (HS256, TTL 15p, sub, role, tv) & tạo Refresh Token ngẫu nhiên
            API->>DB: Reset failed_login_count=0, INSERT refresh_tokens (SHA-256 hash, family_id mới)
            API->>DB: INSERT audit_logs (LOGIN_SUCCESS) & COMMIT
            alt Web Portal (/web/login) nhưng role == VISITOR
                API->>DB: Thu hồi ngay refresh token vừa cấp
                API-->>Client: 403 MOBILE (Yêu cầu dùng App/PWA)
            else Web / PWA
                API-->>Client: 200 OK (Access Token + Set-Cookie HttpOnly Strict: park_session/park_mobile)
            else Android App
                API-->>Client: 200 OK (Access Token + Refresh Token -> lưu Android Keystore AES-GCM)
            end
        end
    end
```

#### 2.3. Xoay vòng Refresh Token & Phát hiện dùng lại (Reuse Detection)

- **Cơ chế bảo mật:** Mỗi Refresh Token chỉ dùng đúng 1 lần. Trên Android, `TokenAuthenticator` dùng khóa đồng bộ (`synchronized(lock)`) để nhiều request bị `401` cùng lúc chỉ gọi `/refresh` duy nhất 1 lần. Nếu một token đã bị thu hồi (`revoked_at IS NOT NULL`) được gửi lại, backend lập tức thu hồi toàn bộ chuỗi `family_id` và ghi cảnh báo `REFRESH_TOKEN_REUSE`.

```mermaid
sequenceDiagram
    autonumber
    participant Client as Android (OkHttp TokenAuthenticator) / Web
    participant API as Auth API & auth_service
    participant DB as PostgreSQL

    Client->>API: Gọi API nghiệp vụ với Access Token đã hết hạn
    API-->>Client: 401 Unauthorized
    Client->>Client: Vào khóa đồng bộ (chống gọi refresh song song)
    Client->>API: POST /api/v1/auth/refresh (hoặc /web/refresh, /mobile/refresh)
    API->>DB: SELECT * FROM refresh_tokens WHERE token_hash = sha256(raw) FOR UPDATE

    alt Không tìm thấy hoặc đã hết hạn
        API-->>Client: 401 INVALID_REFRESH_TOKEN
        Client->>Client: Xóa TokenStore & chuyển về màn hình Đăng nhập
    else Token đã từng bị thu hồi (revoked_at IS NOT NULL)
        Note over API,DB: Phát hiện tấn công tái sử dụng Refresh Token!
        API->>DB: UPDATE refresh_tokens SET revoked_at = now WHERE family_id = rt.family_id
        API->>DB: INSERT audit_logs (action='REFRESH_TOKEN_REUSE')
        API->>DB: COMMIT
        API-->>Client: 401 INVALID_REFRESH_TOKEN
        Client->>Client: Buộc đăng xuất phiên
    else Token hợp lệ & user.is_active == true
        API->>DB: UPDATE refresh_tokens SET revoked_at = now WHERE id = rt.id
        API->>API: Sinh cặp Access JWT mới + Refresh Token mới (cùng family_id)
        API->>DB: INSERT refresh_tokens (hash mới, family_id cũ) & COMMIT
        API-->>Client: 200 OK (Cặp token mới)
        Client->>Client: Lưu token mới vào Keystore / Cookie
        Client->>API: Tự động gửi lại request nghiệp vụ ban đầu với Bearer mới
        API-->>Client: 200 OK (Dữ liệu nghiệp vụ)
    end
```

#### 2.4. Quên mật khẩu & Đặt lại mật khẩu qua OTP Email

- **Cơ chế bảo mật:** API `/forgot-password` luôn trả `202 Accepted` với thông điệp giống hệt nhau và gửi mail trong `BackgroundTasks` để chống dò email tồn tại. Mã OTP 6 chữ số được băm bằng `HMAC-SHA256(OTP_PEPPER, user_id:otp)`, hiệu lực 10 phút, tự hủy sau số lần nhập sai tối đa (`OTP_MAX_ATTEMPTS`). Khi đổi thành công, tăng `token_version` và thu hồi mọi Refresh Token.

```mermaid
sequenceDiagram
    autonumber
    actor User as Người dùng
    participant Client as App / Web
    participant API as Auth API & Service
    participant DB as PostgreSQL
    participant Mail as Mailpit (SMTP)

    User->>Client: Yêu cầu quên mật khẩu (email)
    Client->>API: POST /api/v1/auth/forgot-password
    API->>DB: Tìm user theo email
    opt User tồn tại và đang hoạt động
        API->>DB: Đánh dấu đã dùng các OTP cũ chưa dùng
        API->>API: Sinh OTP 6 số & tính HMAC-SHA256(pepper)
        API->>DB: INSERT password_reset_otps (expires_at = +10p) + audit
        API->>DB: COMMIT
        API-->>Mail: (BackgroundTask) Gửi email chứa mã OTP
    end
    API-->>Client: 202 Accepted (Thông điệp trung tính)

    User->>Client: Nhập mã OTP 6 số
    Client->>API: POST /api/v1/auth/verify-reset-code {email, otp}
    API->>DB: Khóa user & OTP mới nhất FOR UPDATE, so sánh hằng thời gian
    alt Sai OTP
        API->>DB: Tăng attempts (đạt max -> khóa OTP), audit PASSWORD_RESET_FAILED & COMMIT
        API-->>Client: 400 INVALID_OTP
    else Đúng OTP
        API->>DB: ROLLBACK (chưa tiêu thụ OTP)
        API-->>Client: 200 OK (Mở bước nhập mật khẩu mới)
    end

    User->>Client: Nhập mật khẩu mới
    Client->>API: POST /api/v1/auth/reset-password {email, otp, new_password}
    API->>DB: Kiểm tra lại OTP FOR UPDATE & đánh dấu used_at = now
    API->>API: Băm mật khẩu mới bằng Argon2id
    API->>DB: Cập nhật password_hash, tăng token_version += 1, mở khóa lockout
    API->>DB: Thu hồi toàn bộ refresh_tokens của user + audit PASSWORD_RESET & COMMIT
    API-->>Client: 200 OK (Yêu cầu đăng nhập lại)
```

#### 2.5. Đăng xuất & Đổi mật khẩu (Thu hồi phiên tức thì)

```mermaid
sequenceDiagram
    autonumber
    actor User as Người dùng
    participant Client as App / Web
    participant API as Auth / Me API
    participant DB as PostgreSQL

    alt Đăng xuất
        User->>Client: Bấm Đăng xuất
        Client->>API: POST /auth/logout (hoặc /web/logout, /mobile/logout)
        API->>DB: Thu hồi family_id của refresh_token hiện tại
        API->>DB: UPDATE users SET token_version = token_version + 1
        API->>DB: INSERT audit_logs (LOGOUT) & COMMIT
        API-->>Client: 204 / 200 OK (Xóa Cookie / Keystore)
    else Đổi mật khẩu
        User->>Client: Nhập mật khẩu cũ & mới
        Client->>API: POST /users/me/change-password (hoặc /auth/mobile/change-password)
        API->>API: Verify mật khẩu cũ + kiểm tra chính sách mật khẩu mới
        API->>DB: Cập nhật password_hash, tăng token_version += 1, thu hồi mọi refresh_tokens cũ
        API->>DB: Cấp cặp token mới + audit PASSWORD_CHANGED & COMMIT
        API-->>Client: 200 OK (Cập nhật phiên mới — các thiết bị khác lập tức bị 401)
    end
```

---

### Nhóm 3: Ví nội bộ & Thanh toán đa kênh (VietQR / SePay / MoMo / VNPay)

#### 3.1. Tạo lệnh thanh toán (`POST /api/v1/payments/intents`)

- **Mục tiêu:** Cho phép khách tạo lệnh nạp ví (`WALLET_TOPUP`) hoặc mua vé trực tiếp (`TICKET_ORDER`) qua VietQR, MoMo, VNPay hoặc nguồn liên kết mô phỏng.
- **Cơ chế an toàn:** Bắt buộc `Idempotency-Key` chống tạo trùng; dùng `coordinate(db, day=visit_date)` để giữ chỗ sức chứa ngày (`held_qty`) với thời hạn tối đa 15 phút (hoặc tới giờ cắt bán); gắn cố định phiên bản `settlement_id` hiện hành.

```mermaid
sequenceDiagram
    autonumber
    actor Visitor as Khách tham quan
    participant Client as Android / PWA
    participant API as Payments API & Service
    participant DB as PostgreSQL
    participant GW as VietQR / MoMo / VNPay

    Visitor->>Client: Chọn Nạp ví hoặc Giỏ vé + chọn kênh thanh toán
    Client->>API: POST /api/v1/payments/intents (Idempotency-Key)
    API->>DB: INSERT idempotency_records ON CONFLICT DO NOTHING
    alt Trùng Idempotency-Key
        API-->>Client: Trả lại response đã lưu (Idempotent-Replayed: true)
    else Yêu cầu mới
        API->>DB: coordinate(db) & kiểm tra SettlementAccount hiện hành + PaymentChannel FOR SHARE
        opt purpose == TICKET_ORDER
            API->>DB: ticket_service.quote(): khóa ngày, kiểm tra lịch mở cửa, giờ cắt bán & sức chứa còn lại
        end
        API->>API: Sinh mã tham chiếu duy nhất (VD: SPK + 12 hex)
        API->>DB: INSERT payment_intents (status=PENDING, held_qty, order_payload, expires_at=+15p)
        alt Thanh toán VietQR / MoMo / VNPay
            API->>GW: gateways.checkout() sinh chuỗi EMVCo VietQR hoặc URL checkout Sandbox
        else Thanh toán bằng nguồn liên kết (Chế độ mô phỏng)
            API->>DB: Khóa LinkedPaymentMethod, đặt status=AWAITING_CONFIRM
            API->>API: Sinh & gửi OTP 6 số (hiệu lực 3 phút) qua Mailpit
        end
        API->>DB: Cập nhật response vào idempotency_records, audit PAYMENT_CREATED, emit SSE PAYMENT_PENDING & COMMIT
        API-->>Client: 201 Created (PaymentOut: qr_payload / checkout_url / reference_code)
    end
```

#### 3.2. Tự động cộng tiền / xuất vé qua SePay Webhook & Cloudflare Tunnel

- **Mục tiêu:** Khi khách quét mã VietQR chuyển khoản ngân hàng thực tế, SePay đẩy biến động số dư qua Cloudflare Quick Tunnel vào cổng nội bộ `nginx:8081` (chỉ mở duy nhất `/api/v1/payments/webhooks/`), Backend xác thực API Key, đối chiếu tài khoản thụ hưởng, bóc tách mã `SPK...`, kiểm tra đúng số tiền rồi tự động hoàn tất lệnh và đẩy SSE tới thiết bị khách.

```mermaid
sequenceDiagram
    autonumber
    actor Visitor as Khách tham quan
    participant Bank as Ứng dụng Ngân hàng
    participant SePay as Hệ thống SePay
    participant Tunnel as Cloudflare Tunnel -> Nginx:8081
    participant API as Payments API & payment_service
    participant DB as PostgreSQL
    participant Client as Android / PWA (SSE)

    Visitor->>Bank: Quét mã VietQR & chuyển đúng số tiền + nội dung SPKxxxxxxxxxxxx
    Bank-->>SePay: Biến động số dư tiền vào
    SePay->>Tunnel: POST /api/v1/payments/webhooks/sepay<br/>Header: Authorization: Apikey <webhook_secret>
    Tunnel->>API: Chuyển tiếp (Nginx kiểm tra path & rate limit webhook)
    API->>DB: Lấy PaymentChannel BANK_VIETQR hiện hành & giải mã config_encrypted (AES-GCM)
    API->>API: _verify_sepay_auth() so khớp hằng thời gian (hmac.compare_digest)
    alt Sai API Key hoặc kênh tắt
        API->>DB: audit WEBHOOK_REJECTED & COMMIT
        API-->>SePay: 403 WEBHOOK_DENIED
    else Đúng API Key
        API->>API: Kiểm tra transferType=='in', khớp số tài khoản, trích xuất mã ref (SPK + 12 hex)
        API->>DB: lock_intent(ref=ref) (SELECT ... FOR UPDATE)
        alt Sai số tiền (transferAmount != intent.amount)
            API->>DB: audit WEBHOOK_AMOUNT_MISMATCH & COMMIT
            API-->>SePay: 200 OK {ignored: "amount_mismatch"}
        else Khớp hoàn toàn
            API->>API: payment_service.complete(db, intent, "SEPAY-" + tx_id)
            alt Lệnh còn hạn (status == PENDING)
                alt purpose == WALLET_TOPUP
                    API->>DB: Khóa Wallet FOR UPDATE, cộng số dư, INSERT wallet_transactions (TOPUP)
                else purpose == TICKET_ORDER
                    API->>DB: issue_order(): INSERT ticket_orders + tickets (cấp Fast Pass)
                end
                API->>DB: Đặt intent.status = 'SUCCEEDED', completed_at = now
            else Lệnh đã quá hạn / đã hủy (late receipt)
                API->>DB: Đặt intent.status = 'REVIEW' (chờ nhân viên đối soát thủ công)
            end
            API->>DB: INSERT audit_logs + chuẩn bị SSE event & COMMIT
            API-->>SePay: 200 OK {success: true, status: ...}
            API--)Client: Đẩy SSE PAYMENT_SUCCEEDED (+ TICKETS_UPDATED nếu mua vé)
            Client->>Visitor: Cập nhật số dư ví / hiển thị vé ngay lập tức
        end
    end
```

#### 3.3. Đối soát thủ công tại quầy & Xử lý lệnh trễ (`REVIEW`)

```mermaid
sequenceDiagram
    autonumber
    actor Cashier as Nhân viên Quầy (COUNTER)
    participant Web as Web Portal
    participant API as Payments API & Service
    participant DB as PostgreSQL
    participant Visitor as App Khách (SSE)

    Cashier->>Web: Mở danh sách lệnh chờ / cần đối soát
    Web->>API: GET /api/v1/staff/payment-intents
    API-->>Web: Danh sách lệnh PENDING / REVIEW

    alt Duyệt thanh toán
        Cashier->>Web: Nhập mã giao dịch ngân hàng (external_tx_id) & bấm Duyệt
        Web->>API: POST /api/v1/staff/payment-intents/{id}/approve (Idempotency-Key)
        API->>DB: lock_intent() FOR UPDATE & kiểm tra không trùng external_tx_id
        API->>DB: complete(): nếu trễ hạn -> cộng vào Ví khách, nếu còn hạn -> cộng Ví hoặc xuất Vé
        API->>DB: audit PAYMENT_SUCCEEDED, emit SSE & COMMIT
        API-->>Web: 200 OK (PaymentOut)
        API--)Visitor: SSE PAYMENT_SUCCEEDED
    else Từ chối lệnh PENDING
        Cashier->>Web: Bấm Từ chối
        Web->>API: POST /api/v1/staff/payment-intents/{id}/reject
        API->>DB: Đặt status = 'CANCELLED', audit PAYMENT_REJECTED & COMMIT
        API-->>Web: 200 OK
        API--)Visitor: SSE PAYMENT_CANCELLED (Giải phóng chỗ giữ held_qty)
    end
```

#### 3.4. Liên kết nguồn tiền & Thanh toán xác thực OTP (Chế độ mô phỏng)

```mermaid
sequenceDiagram
    autonumber
    actor Visitor as Khách tham quan
    participant Client as Android / PWA
    participant API as Payments API & Service
    participant DB as PostgreSQL
    participant Mail as Mailpit

    Visitor->>Client: Thêm tài khoản ngân hàng / MoMo liên kết
    Client->>API: POST /api/v1/payments/linked-methods
    API->>DB: Lưu LinkedPaymentMethod (chỉ lưu masked_account & token_hash, status=PENDING_VERIFY)
    API->>Mail: Gửi OTP 6 số (hiệu lực 3 phút)
    API-->>Client: 200 OK (PENDING_VERIFY)

    Visitor->>Client: Nhập OTP xác minh liên kết
    Client->>API: POST /api/v1/payments/linked-methods/{id}/verify
    API->>DB: Xác minh HMAC-OTP, chuyển status = ACTIVE & COMMIT
    API-->>Client: 200 OK (ACTIVE)

    Note over Visitor,Client: Khi thanh toán bằng nguồn liên kết
    Visitor->>Client: Tạo lệnh thanh toán (linked_method_id) -> nhận OTP mới qua Mailpit
    Visitor->>Client: Nhập OTP xác nhận giao dịch
    Client->>API: POST /api/v1/payments/intents/{id}/confirm-linked (Idempotency-Key)
    API->>DB: Khóa intent FOR UPDATE, kiểm tra OTP (sai 5 lần -> FAILED & xóa idempotency mở)
    API->>DB: complete(): cộng ví hoặc xuất vé, audit, emit SSE & COMMIT
    API-->>Client: 200 OK (SUCCEEDED)
```

---

### Nhóm 4: Mua vé, Hủy vé & Xuất mã QR động ký số Ed25519

#### 4.1. Mua vé bằng Ví nội bộ (`POST /api/v1/tickets/purchase`)

- **Cơ chế an toàn:** `Idempotency-Key` + `coordinate(db, day=visit_date)` chống bán vượt sức chứa ngày (`daily_capacity - sold - held`) + khóa dòng `Wallet FOR UPDATE` + sổ cái bất biến `wallet_transactions` (trigger DB chặn `UPDATE`/`DELETE`).

```mermaid
sequenceDiagram
    autonumber
    actor Visitor as Khách tham quan
    participant Client as Android / PWA
    participant API as Park API & ticket_service
    participant Wallet as wallet_service
    participant DB as PostgreSQL

    Visitor->>Client: Chọn ngày tham quan, loại vé & số lượng
    Client->>API: POST /api/v1/tickets/purchase (Idempotency-Key)
    API->>DB: Ghi khóa IdempotencyRecord
    API->>DB: Kiểm tra PaymentSwitch('WALLET').enabled
    API->>DB: coordinate(db, day=visit_date) (PostgreSQL advisory lock theo ngày)
    API->>DB: Kiểm tra ngày <= 60 ngày, lịch mở cửa, giờ cắt bán (trước đóng cửa 30p), số vé còn lại
    alt Hết vé / Ngày nghỉ / Quá giờ cắt bán
        API->>DB: ROLLBACK (xóa luôn bản ghi idempotency)
        API-->>Client: 409 CAPACITY / PARK_CLOSED / SALES_CLOSED
    else Đủ điều kiện
        API->>DB: INSERT ticket_orders (payment_method='WALLET')
        API->>DB: INSERT các bản ghi tickets (status='ISSUED', fast_pass_remaining=quota)
        API->>Wallet: debit(user_id, total_amount, 'ORDER', order.id)
        Wallet->>DB: SELECT wallets WHERE user_id=:uid FOR UPDATE
        alt Số dư không đủ
            Wallet-->>API: Raise 409 INSUFFICIENT_FUNDS
            API->>DB: ROLLBACK toàn bộ đơn vé & idempotency
            API-->>Client: 409 INSUFFICIENT_FUNDS
        else Đủ số dư
            Wallet->>DB: UPDATE wallets SET balance = balance - total
            Wallet->>DB: INSERT wallet_transactions (type='PAYMENT', amount=-total)
            API->>DB: Lưu response vào idempotency_records, audit TICKET_PURCHASED, emit TICKETS_UPDATED & COMMIT
            API-->>Client: 201 Created (Danh sách TicketOut)
        end
    end
```

#### 4.2. Hủy vé & Hoàn tiền liên hoàn (`POST /api/v1/tickets/{id}/cancel`)

- **Quy tắc nghiệp vụ:** Chỉ hủy được vé `ISSUED` còn hạn (`visit_date >= today`). Tiền vé được hoàn thẳng vào Ví (`REFUND`). Nếu sau khi hủy khách không còn vé hợp lệ nào cho ngày đó, hệ thống tự động hủy và hoàn tiền/hoàn suất đặt cho mọi `Booking` ở trạng thái `BOOKED` trong ngày đó.

```mermaid
sequenceDiagram
    autonumber
    actor Visitor as Khách tham quan
    participant Client as Android / PWA
    participant API as Park API & ticket_service
    participant DB as PostgreSQL

    Visitor->>Client: Chọn vé & bấm Hủy vé
    Client->>API: POST /api/v1/tickets/{id}/cancel
    API->>DB: coordinate(db, user=user.id)
    API->>DB: SELECT tickets WHERE id=:tid AND user_id=:uid FOR UPDATE (chống IDOR)
    alt Không thuộc sở hữu hoặc trạng thái != ISSUED hoặc quá ngày
        API-->>Client: 404 / 409 CANNOT_CANCEL
    else Hợp lệ
        API->>DB: UPDATE tickets SET status = 'CANCELLED'
        API->>DB: wallet_service.credit(REFUND, price_paid) -> cập nhật ví & sổ cái
        API->>DB: Đếm vé còn hiệu lực khác của user trong cùng visit_date
        opt Không còn vé nào cho ngày này
            API->>DB: Khóa các Booking (status='BOOKED') cùng ngày FOR UPDATE
            loop Từng Booking bị ảnh hưởng
                API->>DB: Chuyển CANCELLED, trừ booked_count trên RideSlot, hoàn Fast Pass & hoàn tiền vào ví
            end
        end
        API->>DB: audit TICKET_CANCELLED, emit SSE & COMMIT
        API-->>Client: 200 OK (TicketOut đã hủy)
    end
```

#### 4.3. Cấp & Tự động làm mới mã QR động ký số Ed25519 (Đơn lẻ & Nhóm)

- **Cơ chế bảo mật:** Cấu trúc token `PK1.<base64url(payload)>.<base64url(sig_Ed25519)>`, payload mang `jti` (UUIDv4 32 hex chống phát lại), `iat`, `exp` (TTL 60 giây). Trên Android, màn hình hiển thị QR bật `FLAG_SECURE` chống chụp màn hình và tự động gọi lại API sau ~45 giây.

```mermaid
sequenceDiagram
    autonumber
    actor Visitor as Khách tham quan
    participant Client as Android (FLAG_SECURE + ZXing) / PWA
    participant API as Park API & ticket_service
    participant Signer as QrSigner (Ed25519)
    participant DB as PostgreSQL

    Visitor->>Client: Mở mã QR của vé ISSUED hôm nay (hoặc chọn tối đa 10 vé ISSUED hôm nay)
    loop Mỗi ~45 giây khi màn hình QR đang mở
        alt QR 1 vé
            Client->>API: GET /api/v1/tickets/{id}/qr
        else QR nhóm (Batch)
            Client->>API: POST /api/v1/tickets/batch-qr {ticket_ids}
        end
        API->>DB: Kiểm tra chủ sở hữu, đúng ngày hôm nay & tất cả vé ở trạng thái ISSUED
        alt Không hợp lệ (đã CHECKED_IN / sai ngày / đã hủy)
            API-->>Client: 409 QR_NOT_AVAILABLE
        else Hợp lệ
            API->>Signer: issue("TICKET" hoặc "TICKET_BATCH", rid/rids, uid, ttl=60s)
            Signer->>Signer: Tạo jti ngẫu nhiên & ký Ed25519 trên "PK1.<payload_b64>"
            Signer-->>API: (qr_token, expires_at)
            API-->>Client: 200 OK {qr_token, expires_at, ttl_seconds}
            Client->>Client: Vẽ mã QR mới & bắt đầu đếm ngược TTL
        end
    end
```

---

### Nhóm 5: Trò chơi thực tế (3 chế độ), Nạp nhanh VietQR & Cập nhật mật độ khách

Hệ thống loại bỏ hàng chờ ảo và phân loại trò chơi theo 2 thuộc tính **`requires_booking`** (suất giờ cố định) và **`price`** (miễn phí hay phụ phí), kết hợp trạng thái **`crowd_level`** (`LOW`: Đang vắng, `MEDIUM`: Vừa phải, `HIGH`: Đang đông):

| Chế độ trò chơi | Điều kiện dữ liệu | Trải nghiệm thực tế |
| :--- | :--- | :--- |
| **1. Miễn phí, vào tự do** | `requires_booking = false`, `price = 0` *(đa số trò phổ thông)* | Khách đã check-in tự xem nhãn **Đang vắng / Vừa phải / Đang đông** rồi vào xếp hàng trực tiếp tại chỗ — **không cần đặt lịch hay quét QR**. |
| **2. Tính phụ phí, vào tự do** | `requires_booking = false`, `price > 0` *(vd. Tàu lượn, Tháp rơi tự do…)* | Khách bấm **Mua lượt chơi · Nhận QR** (`POST /rides/{id}/walk-up`) bằng ví hoặc VIP Fast-Pass; vé lượt **có hiệu lực cả ngày hôm nay** (không hết hạn sau 10 phút), hủy trước khi quét được hoàn tiền/VIP. |
| **3. Suất giờ cố định** | `requires_booking = true` *(vd. **Rạp phim 5D**)* | Khách chọn ngày và **khung giờ cố định (`RideSlot`)**, đặt qua `POST /bookings` (tối đa 5 lượt/ngày, hủy trước 30 phút được hoàn tiền/VIP). |

> **Nạp nhanh VietQR ngay tại màn trò chơi:** Khi mua vé lượt có phí hoặc đặt suất cố định mà số dư ví không đủ, cả Android (`RideDetailScreen.kt` gọi `PaymentFlow`) và Mobile Web (`Mobile.tsx` gọi `<Checkout />`) tự tính số tiền thiếu và cho phép tạo lệnh nạp nhanh VietQR ngay tại màn hình trò chơi; khi SePay đẩy webhook cộng tiền thành công qua SSE, số dư tự cập nhật để khách xác nhận mua ngay mà không phải thoát trang.

#### 5.1. Đặt suất giờ cố định (`POST /api/v1/bookings`)

- **Quy tắc & đồng bộ:** Chỉ áp dụng cho trò chơi có `requires_booking = true` (ngược lại trả `409 BOOKING_NOT_REQUIRED`). Khóa advisory theo `(ride, user)`; kiểm tra vé hợp lệ trong ngày (`ISSUED` hoặc `CHECKED_IN`), tối đa 5 lượt đặt/ngày, không trùng khung giờ; giữ chỗ nguyên tử bằng `UPDATE ride_slots SET booked_count = booked_count + size WHERE booked_count + size <= capacity RETURNING id` để tuyệt đối không overbook; hỗ trợ trừ lượt VIP Fast Pass (`fast_pass_remaining`) hoặc trừ ví.

```mermaid
sequenceDiagram
    autonumber
    actor Visitor as Khách tham quan
    participant Client as Android / PWA
    participant API as Park API & ride_service
    participant DB as PostgreSQL

    Visitor->>Client: Chọn trò chơi suất cố định (vd. Rạp phim 5D), khung giờ, số người & tùy chọn VIP
    opt Không dùng VIP và số dư ví < tổng phí
        Client->>Visitor: Hiện nút "Nạp nhanh <thiếu> qua VietQR" ngay tại màn chi tiết
        Visitor->>Client: Nạp nhanh VietQR -> SSE PAYMENT_SUCCEEDED cập nhật số dư ví
    end
    Client->>API: POST /api/v1/bookings (Idempotency-Key)
    API->>DB: Khóa IdempotencyRecord + coordinate(db, ride=ride_id, user=user.id)
    API->>DB: Kiểm tra ride.requires_booking == true, trạng thái OPEN, giờ mở cửa, không trùng lịch & <= 5 lượt/ngày
    API->>DB: allocate(): Khóa vé hợp lệ của khách FOR UPDATE (nếu dùng VIP -> trừ fast_pass_remaining)
    API->>DB: UPDATE ride_slots SET booked_count = booked_count + size<br/>WHERE id=:sid AND booked_count + size <= capacity RETURNING id
    alt Hết chỗ (không có dòng trả về)
        API->>DB: ROLLBACK
        API-->>Client: 409 SLOT_FULL
    else Giữ chỗ thành công
        API->>DB: INSERT bookings (status='BOOKED', vip_ticket_ids, price_paid)
        opt Không dùng VIP và ride.price > 0
            API->>DB: wallet_service.debit(ride.price * size)
        end
        API->>DB: Lưu idempotency, audit BOOKING_CREATED, emit BOOKING_UPDATED & COMMIT
        API-->>Client: 201 Created (BookingOut)
    end
```

#### 5.2. Mua vé lượt trò chơi có phí dùng cả ngày (`POST /api/v1/rides/{id}/walk-up`)

- **Quy tắc nghiệp vụ:** Chỉ áp dụng cho trò chơi **không đặt khung giờ nhưng có phụ phí** (`requires_booking = false`, `price > 0`, `status = OPEN`). Khách **bắt buộc đã `CHECKED_IN`** hôm nay. Hệ thống phát hành ngay `QueueEntry(entry_mode='WALK_UP', status='CALLED')` **có hiệu lực xuyên suốt ngày hôm nay** (không bị giới hạn 10 phút). Nếu khách đổi ý trước khi quét QR, `DELETE /api/v1/queue/{id}` sẽ hủy vé lượt và **hoàn đủ tiền hoặc lượt VIP về ví**.

```mermaid
sequenceDiagram
    autonumber
    actor Visitor as Khách tham quan
    participant Client as Android / PWA
    participant API as Park API & ride_service
    participant DB as PostgreSQL

    Visitor->>Client: Mở trò chơi có phụ phí -> chọn số người & tùy chọn VIP
    opt Không dùng VIP và số dư ví < tổng phí
        Client->>Visitor: Hiện nút "Nạp nhanh <thiếu> qua VietQR" ngay tại màn chi tiết
        Visitor->>Client: Nạp nhanh VietQR -> SSE PAYMENT_SUCCEEDED cập nhật ví tức thì
    end
    Visitor->>Client: Bấm "Mua lượt chơi · Nhận QR"
    Client->>API: POST /api/v1/rides/{id}/walk-up (Idempotency-Key)
    API->>DB: coordinate(db, user=user.id, ride=ride_id)
    API->>DB: Kiểm tra OPEN, !requires_booking, price > 0, công viên mở cửa, có vé CHECKED_IN hôm nay
    API->>DB: allocate(): Khóa vé CHECKED_IN (nếu dùng VIP -> trừ fast_pass_remaining, is_priority=true)
    API->>DB: INSERT queue_entries (entry_mode='WALK_UP', status='CALLED', called_at=now)
    opt Có phí trò chơi (price_paid > 0)
        API->>DB: wallet_service.debit(price_paid)
    end
    API->>DB: audit QUEUE_JOINED, emit QUEUE_CALLED & COMMIT
    API-->>Client: 201 Created (QueueEntryOut — mở thẳng màn QR lượt chơi dùng cả ngày)

    Visitor->>API: GET /api/v1/queue/{entry_id}/qr (khi tới cổng trò chơi)
    API->>DB: Kiểm tra status == 'CALLED' & cùng ngày hôm nay (không giới hạn 10 phút với WALK_UP)
    API-->>Visitor: 200 OK (QR động Ed25519, typ='QUEUE', TTL 60s)
```

#### 5.3. Nhân viên cập nhật mật độ khách 1 chạm (`PATCH /api/v1/staff/rides/{ride_id}/crowd-level`)

- **Mục tiêu:** Thay vì điều phối hàng chờ ảo, nhân viên chốt trò chơi chỉ cần quan sát thực tế và bấm 1 chạm (**Đang vắng** / **Vừa phải** / **Đang đông**) để toàn bộ khách hàng trên App, PWA và Bản đồ nhìn thấy ngay.

```mermaid
sequenceDiagram
    autonumber
    actor Staff as Nhân viên Trò chơi (RIDE) / Admin
    participant Portal as App Staff / Web Điều phối
    participant API as Staff API & ride_service
    participant DB as PostgreSQL
    participant Clients as Toàn bộ App / PWA / ParkMap (SSE)

    Staff->>Portal: Bấm chọn mức độ khách (LOW / MEDIUM / HIGH)
    Portal->>API: PATCH /api/v1/staff/rides/{ride_id}/crowd-level {crowd_level}
    API->>API: check_ride(): Xác minh quyền QUEUE_MANAGE & đúng assigned_ride_id (ADMIN được qua)
    API->>DB: SELECT rides WHERE id=:rid FOR UPDATE -> UPDATE crowd_level
    API->>DB: INSERT audit_logs (RIDE_CROWD_UPDATED), emit RIDE_STATUS_CHANGED & COMMIT
    API-->>Portal: 200 OK (RideOut mới)
    API--)Clients: SSE RIDE_STATUS_CHANGED (cập nhật nhãn Đông/Vắng trên danh sách & Bản đồ)
```

---

### Nhóm 6: Kiểm soát vào cổng (1 lần) & Quét QR tại trò chơi

#### 6.1. Quét QR tại Cổng (`action = "CHECK_IN"`) & Check-in thủ công

- **Pipeline 6 bước kiểm tra nghiêm ngặt trong 1 transaction:**
  1. Kiểm tra định dạng `PK1.<payload>.<sig>` và độ dài `<= 1024`.
  2. Xác minh chữ ký số **Ed25519** trên chuỗi ASCII `"PK1.<payload_b64>"`.
  3. Kiểm tra thời hạn `iat` / `exp` (có dung sai đồng hồ `QR_CLOCK_SKEW_SECONDS`).
  4. Kiểm tra loại QR (`TICKET` / `TICKET_BATCH`) khớp với chốt cổng (`action = CHECK_IN`, đã loại bỏ `TEMP_EXIT` và `CHECK_OUT`).
  5. Tiêu thụ chống phát lại nguyên tử: `INSERT INTO qr_nonces ... ON CONFLICT DO NOTHING` — nếu đã tồn tại thì từ chối ngay với mã `REPLAY`.
  6. Khóa vé `FOR UPDATE`, kiểm tra đúng ngày hôm nay và trạng thái phải là `ISSUED` (nếu đã `CHECKED_IN` → từ chối ngay với mã **`ALREADY_USED`**); chuyển `ISSUED → CHECKED_IN` và ghi `gate_logs`. Nếu bị từ chối ở bất kỳ bước nào: **rollback toàn bộ** và ghi `audit_now("QR_SCAN_REJECTED")` trên session riêng.

```mermaid
sequenceDiagram
    autonumber
    actor Staff as Nhân viên Cổng (GATE)
    participant Scanner as CameraX + ML Kit / Web
    participant API as Staff API & scan_service
    participant Signer as QrSigner (Ed25519)
    participant DB as PostgreSQL
    participant Visitor as App Khách (SSE)

    Staff->>Scanner: Quét mã QR vé đơn hoặc QR nhóm trên máy khách (chế độ Vào cổng)
    Scanner->>API: POST /api/v1/staff/scan {qr_token, action: "CHECK_IN"}
    API->>API: Kiểm tra quyền Perm.SCAN_GATE
    API->>Signer: verify(qr_token) (Định dạng -> Chữ ký Ed25519 -> Hạn exp)
    alt Sai chữ ký / Hết hạn / Sai định dạng / Sai loại QR
        API->>DB: audit_now('QR_SCAN_REJECTED', reason=code)
        API-->>Scanner: 200 {accepted: false, code: INVALID_SIGNATURE/EXPIRED/WRONG_TYPE}
    else Chữ ký & hạn hợp lệ
        API->>DB: coordinate(db, user=payload.uid)
        API->>DB: INSERT qr_nonces(jti, ...) ON CONFLICT DO NOTHING RETURNING jti
        alt jti đã tồn tại
            API->>DB: ROLLBACK & audit_now('QR_SCAN_REJECTED', reason='REPLAY')
            API-->>Scanner: 200 {accepted: false, code: REPLAY}
        else jti mới (chưa dùng)
            API->>DB: SELECT tickets WHERE id IN (...) AND user_id=:uid FOR UPDATE
            API->>DB: Kiểm tra ngày tham quan == hôm nay, giờ mở cửa & trạng thái == ISSUED
            alt Vé đã check-in trước đó (CHECKED_IN)
                API->>DB: ROLLBACK & audit_now('QR_SCAN_REJECTED', reason='ALREADY_USED')
                API-->>Scanner: 200 {accepted: false, code: ALREADY_USED}
            else Sai ngày / Đã hủy / Ngoài giờ
                API->>DB: ROLLBACK & audit_now('QR_SCAN_REJECTED', reason=code)
                API-->>Scanner: 200 {accepted: false, code: INVALID_STATE/WRONG_DATE}
            else Hợp lệ (ISSUED)
                API->>DB: Cập nhật status = 'CHECKED_IN', checked_in_at = now + INSERT gate_logs (CHECK_IN)
                API->>DB: Che tên chủ vé (_mask_name), audit QR_SCAN_OK, emit TICKET_SCANNED & COMMIT
                API-->>Scanner: 200 {accepted: true, holder_name, detail: {party_size, groups}}
                API--)Visitor: SSE TICKET_SCANNED (Vé chuyển "Đã vào cổng", ẩn nút QR cổng)
            end
        end
    end
```

#### 6.2. Quét QR tại Trò chơi (`action = "RIDE"` cho `BOOKING` và `WALK_UP`)

```mermaid
sequenceDiagram
    autonumber
    actor Staff as Nhân viên Trò chơi (RIDE)
    participant Scanner as App / Web Staff
    participant API as Staff API & scan_service
    participant DB as PostgreSQL
    participant Visitor as App Khách (SSE)

    Staff->>Scanner: Quét mã QR Suất đặt trước (BOOKING) hoặc Vé lượt trả phí (WALK_UP)
    Scanner->>API: POST /api/v1/staff/scan {qr_token, action: "RIDE", ride_id}
    API->>API: check_ride(): Xác minh staff.assigned_ride_id == ride_id (ADMIN được qua)
    API->>API: Verify chữ ký Ed25519 + kiểm tra typ in (BOOKING, QUEUE)
    API->>DB: coordinate(db, user=uid, ride=ride_id) + tiêu thụ qr_nonces(jti)
    alt typ == BOOKING (Suất giờ cố định)
        API->>DB: Khóa Booking FOR UPDATE, kiểm tra đúng ride_id, status=='BOOKED', trong khung [start-15p, end]
        API->>DB: check_party(): Trò chơi OPEN & khách có đủ party_size vé đang CHECKED_IN
        API->>DB: Đặt Booking.status = 'USED', used_at = now, emit BOOKING_SCANNED
    else typ == QUEUE (Vé lượt trả phí WALK_UP)
        API->>DB: Khóa QueueEntry FOR UPDATE, kiểm tra đúng ride_id, status=='CALLED' & cùng ngày hôm nay
        API->>DB: check_party(): Trò chơi OPEN & khách có đủ party_size vé đang CHECKED_IN
        API->>DB: Đặt QueueEntry.status = 'RIDDEN', finished_at = now, emit QUEUE_UPDATED
    end
    API->>DB: audit QR_SCAN_OK & COMMIT
    API-->>Scanner: 200 {accepted: true, detail: {party_size, is_priority, min_height_cm}}
    API--)Visitor: SSE BOOKING_SCANNED / QUEUE_UPDATED
```

---

### Nhóm 7: Nghiệp vụ Quầy POS tại công viên

#### 7.1. Tra cứu khách hàng, Bán vé tiền mặt & Nạp ví tại quầy

```mermaid
sequenceDiagram
    autonumber
    actor Cashier as Nhân viên Quầy (COUNTER)
    participant Web as Web Portal POS
    participant API as Staff API
    participant DB as PostgreSQL
    participant Visitor as App Khách (SSE)

    Cashier->>Web: Tìm khách theo email hoặc SĐT
    Web->>API: GET /api/v1/staff/customers?search=...
    API->>DB: Truy vấn VISITOR khớp chính xác email/phone (tối đa 10 kết quả)
    API-->>Web: Danh sách khách

    alt Bán vé tiền mặt tại quầy
        Cashier->>Web: Chọn ngày, hạng vé, số lượng & thu tiền mặt
        Web->>API: POST /api/v1/staff/pos/orders (Idempotency-Key)
        API->>DB: ticket_service.purchase_order(..., method='POS_CASH', staff_id)
        API->>DB: Kiểm tra sức chứa ngày, tạo TicketOrder + Tickets, audit & emit TICKETS_UPDATED
        API-->>Web: 201 Created (Vé mới)
        API--)Visitor: SSE TICKETS_UPDATED (Vé xuất hiện ngay trên máy khách)
    else Nạp tiền vào Ví tại quầy
        Cashier->>Web: Nhập số tiền & thu tiền mặt
        Web->>API: POST /api/v1/staff/pos/topup (Idempotency-Key)
        API->>DB: wallet_service.credit(TOPUP, ref_type='POS', ref_id=staff.id)
        API->>DB: audit POS_TOPUP, emit WALLET_UPDATED & COMMIT
        API-->>Web: 200 OK (TransactionOut)
        API--)Visitor: SSE WALLET_UPDATED (Số dư ví tăng ngay lập tức)
    end
```

---

### Nhóm 8: Bản đồ tương tác công viên & Đồng bộ thời gian thực (SSE)

#### 8.1. Xem bản đồ tương tác & Quản trị điểm tiện ích / vị trí trò chơi

```mermaid
sequenceDiagram
    autonumber
    actor User as Khách / Admin
    participant Client as Android (ParkMapScreen) / Web (ParkMap.tsx)
    participant API as Map API & park_map
    participant DB as PostgreSQL
    participant Others as Các Client đang mở (SSE)

    User->>Client: Mở Bản đồ công viên
    Client->>API: GET /api/v1/park/map
    API->>DB: Tải danh sách Ride kèm trạng thái mở/đóng, mật độ khách (crowd_level), giá & loại trò chơi (requires_booking)
    API->>DB: Tải bảng map_points gắn với đồ thị lối đi (NODES, EDGES)
    API-->>Client: 200 OK {nodes, edges, points, reserved}
    Client->>Client: Hiển thị bản đồ tương tác (popup Đông/Vắng + nút Đặt khung giờ/Mua lượt chơi/Xem trò chơi) & tìm đường ngắn nhất

    opt Admin thêm / di chuyển / xóa điểm trên bản đồ
        User->>Client: Chọn nút lối đi & chỉnh sửa điểm tiện ích / vị trí trò chơi
        Client->>API: POST/PUT/DELETE /api/v1/admin/map/{node}
        API->>DB: coordinate(db, exclusive=True), kiểm tra nút lối đi hợp lệ & không trùng vị trí
        API->>DB: Cập nhật map_points (nếu là ride -> đồng bộ zone & image_url trên bảng rides)
        API->>DB: audit MAP_SAVED/MAP_REMOVED, emit MAP_UPDATED & COMMIT
        API-->>Client: 200 / 204
        API--)Others: SSE MAP_UPDATED -> Tự động làm mới bản đồ
    end
```

#### 8.2. Cơ chế đồng bộ thời gian thực Server-Sent Events (`GET /api/v1/events/stream`)

- **Thiết kế nổi bật:** Sự kiện chỉ được đẩy ra hàng đợi của subscriber trong hook `after_commit` của SQLAlchemy (nếu transaction rollback, `after_rollback` xóa sạch hàng đợi tạm -> **không bao giờ phát dữ liệu ma**). Hàng đợi đầy 64 phần tử sẽ gộp thành sự kiện `RESYNC`. Mỗi tối đa 15 giây vòng lặp SSE kiểm tra lại `User.is_active` và `User.token_version` trong DB để ngắt kết nối ngay nếu phiên bị thu hồi.

```mermaid
sequenceDiagram
    autonumber
    participant Client as Android (ParkEventClient) / Web / PWA
    participant Nginx as Nginx (proxy_buffering off)
    participant SSE as events.py (/events/stream)
    participant DB as PostgreSQL + SQLAlchemy Hooks
    participant Writer as Bất kỳ API ghi dữ liệu nào

    Client->>Nginx: GET /api/v1/events/stream (Authorization: Bearer <JWT>)
    Nginx->>SSE: Mở kết nối giữ dài (proxy_read_timeout 3600s)
    SSE->>SSE: Đăng ký asyncio.Queue(64) theo (user_id, role, station, assigned_ride_id)
    SSE-->>Client: SSE event: {"type":"RESYNC"}

    par Tác vụ nghiệp vụ bất kỳ diễn ra
        Writer->>DB: Thực thi giao dịch & gọi emit(db, kind, uid, ride)
        Writer->>DB: COMMIT
        DB->>SSE: Hook after_commit() kích hoạt dispatch()
        SSE->>SSE: Lọc người nhận đúng vai trò/chủ sở hữu/chốt trực & đẩy vào Queue
        SSE->>DB: Xác minh lại user.is_active & user.token_version
        alt Phiên vẫn hợp lệ & chưa quá hạn JWT
            SSE-->>Client: SSE event: {"type":"...", ...}
            Client->>Client: Kích hoạt tải lại dữ liệu REST tương ứng
        else Tài khoản bị khóa / đổi quyền / đăng xuất
            SSE-->>Client: Đóng luồng SSE ngay lập tức
        end
    and Nhịp tim định kỳ (mỗi 15 giây không có sự kiện)
        SSE->>DB: Kiểm tra lại is_active & token_version
        SSE-->>Client: SSE comment: heartbeat
    end
```

---

### Nhóm 9: Quản trị hệ thống, Xử lý sự cố, Lưu trữ an toàn & Tác vụ nền

#### 9.1. Đóng trò chơi / Đóng ngày khẩn cấp có kiểm duyệt ảnh hưởng (`impact_token`)

- **Cơ chế an toàn hai pha (Optimistic Concurrency via Hash):** Khi Admin muốn đóng một trò chơi (`CLOSED`/`MAINTENANCE`) hoặc đóng cả công viên trong một ngày (`is_closed=true`), hệ thống không hủy mù quáng. Bước 1 trả về thống kê ảnh hưởng (số vé, booking, hàng đợi, lệnh giữ chỗ, tổng tiền hoàn, số lượt VIP) kèm `impact_token = SHA-256(fingerprint)`. Bước 2 khóa độc quyền `coordinate(db, exclusive=True)`, tính lại `impact_token` — nếu có khách mới vừa đặt trong lúc Admin đang xem, mã token lệch và API trả `409 IMPACT_CHANGED` buộc Admin xem lại trước khi xác nhận hoàn tiền hàng loạt.

```mermaid
sequenceDiagram
    autonumber
    actor Admin as Quản trị viên (ADMIN)
    participant Web as Web Portal
    participant API as Admin API & incidents.py
    participant DB as PostgreSQL
    participant Visitors as Các Khách bị ảnh hưởng (SSE)

    Admin->>Web: Chọn đóng trò chơi hoặc đóng ngày hoạt động
    Web->>API: GET /api/v1/admin/rides/{id}/impact (hoặc /schedules/{day}/impact)
    API->>DB: Quét toàn bộ Ticket ISSUED, Booking BOOKED, Queue WAITING/CALLED, PaymentIntent giữ chỗ
    API->>API: Tính tổng tiền hoàn & tạo impact_token = SHA-256(danh sách ID + trạng thái)
    API-->>Web: 200 OK (ImpactPreviewOut kèm impact_token)

    Admin->>Web: Xác nhận "Hủy và hoàn tiền"
    Web->>API: PATCH /admin/rides/{id} (hoặc PUT /admin/schedules/{day})<br/>{cancel_and_refund: true, impact_token}
    API->>DB: coordinate(db, exclusive=True) (Khóa toàn cục tạm thời để chốt sự cố)
    API->>DB: Tính lại fingerprint & impact_token trong giao dịch
    alt Dữ liệu vừa thay đổi (token không khớp)
        API->>DB: ROLLBACK
        API-->>Web: 409 IMPACT_CHANGED (Yêu cầu xem lại ảnh hưởng)
    else Token khớp
        API->>DB: Hoàn tiền & hoàn Fast Pass cho tất cả Booking, QueueEntry, Ticket bị ảnh hưởng
        API->>DB: Hủy các PaymentIntent đang giữ chỗ (status='CANCELLED')
        API->>DB: Cập nhật trạng thái Ride / OperatingSchedule
        API->>DB: audit INCIDENT_CONFIRMED, emit SSE hàng loạt & COMMIT
        API-->>Web: 200 OK
        API--)Visitors: SSE thông báo hủy/hoàn tiền & cập nhật trạng thái trò chơi
    end
```

#### 9.2. Quản trị vòng đời danh mục: Kiểm tra ảnh hưởng, Xóa / Lưu trữ & Khôi phục

- **Quy tắc dữ liệu:** Áp dụng cho 5 nhóm (`users`, `rides`, `ticket-types`, `slots`, `schedules`). Nếu đối tượng còn giao dịch/vé/lượt chơi đang sống (`blocked`), hệ thống từ chối xóa. Nếu đã có lịch sử (`history > 0`), chỉ cho phép **Lưu trữ mềm (`mode=archive`)** để bảo toàn toàn vẹn kiểm toán và báo cáo tài chính; nếu chưa có lịch sử (`history == 0`), cho phép **Xóa vĩnh viễn (`mode=delete`)** và ghi vào bảng `seed_exclusions` để script seed không tạo lại dữ liệu mẫu đã xóa.

```mermaid
sequenceDiagram
    autonumber
    actor Admin as Quản trị viên
    participant Web as Web Portal
    participant API as Archive API (archive.py)
    participant DB as PostgreSQL

    Admin->>Web: Chọn xóa một mục (users / rides / ticket-types / slots / schedules)
    Web->>API: GET /api/v1/admin/{kind}/{key}/delete-impact
    API->>DB: Khóa bản ghi, đếm lịch sử tham chiếu & kiểm tra dữ liệu đang hoạt động (live)
    API-->>Web: 200 OK {history, blocked[], mode: "archive" | "delete"}

    alt blocked rỗng -> Admin xác nhận thao tác
        Web->>API: DELETE /api/v1/admin/{kind}/{key}?mode=archive|delete
        API->>DB: coordinate(db, exclusive=True) & tính lại impact trong giao dịch
        alt Trạng thái vừa thay đổi hoặc bị chặn
            API-->>Web: 409 BUSY
        else mode == "archive"
            API->>DB: Đặt deleted_at = now, deleted_by = admin.id (nếu user: tăng token_version, thu hồi phiên, is_active=false)
        else mode == "delete"
            API->>DB: Nếu là dữ liệu mẫu -> MERGE vào seed_exclusions rồi DELETE bản ghi
        end
        API->>DB: audit CATALOG_REMOVED, emit MAP_UPDATED/STATS_UPDATED & COMMIT
        API-->>Web: 200 OK
    end

    opt Khôi phục từ Kho lưu trữ
        Admin->>Web: Chọn mục trong Kho lưu trữ & bấm Khôi phục
        Web->>API: POST /api/v1/admin/archive/{kind}/{key}/restore
        API->>DB: coordinate(db, exclusive=True), kiểm tra điều kiện khôi phục, xóa deleted_at & COMMIT
        API-->>Web: 200 OK {restored: true}
    end
```

#### 9.3. Quản trị người dùng & Phân chốt nhân viên (`POST/PATCH /api/v1/admin/users`)

```mermaid
sequenceDiagram
    autonumber
    actor Admin as Quản trị viên
    participant Web as Web Portal
    participant API as Admin API
    participant DB as PostgreSQL

    Admin->>Web: Tạo nhân viên mới hoặc cập nhật vai trò / chốt trực / khóa tài khoản
    Web->>API: PATCH /api/v1/admin/users/{user_id}
    API->>DB: SELECT users WHERE id=:uid FOR UPDATE
    alt Admin tự hạ quyền hoặc tự khóa chính mình
        API-->>Web: 409 SELF_DEMOTION
    else Hợp lệ
        API->>DB: Cập nhật role, is_active, unlock hoặc phân chốt (GATE / RIDE + ride_id / COUNTER)
        opt Có thay đổi quyền, trạng thái hoạt động hoặc chốt trực
            API->>DB: Tăng token_version += 1 & thu hồi toàn bộ refresh_tokens của user đó
        end
        API->>DB: Ghi AuditLog (ROLE_CHANGED / STATION_ASSIGNED / USER_DEACTIVATED) & COMMIT
        API-->>Web: 200 OK (AdminUserOut — người bị sửa quyền buộc đăng nhập lại ngay)
    end
```

#### 9.4. Thống kê thời gian thực & Báo cáo phân tích đa kỳ (`GET /admin/stats`, `/admin/analytics`)

```mermaid
sequenceDiagram
    autonumber
    actor Admin as Quản trị viên
    participant Web as Web Portal (Reports.tsx)
    participant API as Admin & Analytics API
    participant DB as PostgreSQL

    Admin->>Web: Mở Dashboard hoặc chọn kỳ báo cáo (7 / 30 / 90 ngày)
    par Thống kê tức thời trong ngày
        Web->>API: GET /api/v1/admin/stats
        API->>DB: Tổng hợp doanh thu thuần = PAYMENT(ví) + TicketOrder(ngoài ví) - REFUND(ví)
        API->>DB: Đếm khách đang trong công viên (CHECKED_IN), vé bán, trò chơi mở, người đang chờ
        API-->>Web: 200 OK (StatsOut)
    and Báo cáo phân tích chuỗi thời gian
        Web->>API: GET /api/v1/admin/analytics?days=30
        API->>DB: Truy vấn gộp theo múi giờ công viên (Asia/Ho_Chi_Minh)<br/>chuỗi doanh thu, hoàn tiền, lượt khách, phương thức, hạng vé, top 5 trò chơi
        API-->>Web: 200 OK (Dữ liệu biểu đồ & 8 giao dịch gần nhất)
    end
```

#### 9.5. Tác vụ quét quá hạn tự động (`sweeper.py`)

Chạy nền liên tục trong vòng đời FastAPI (`lifespan`), lặp lại mỗi **30 giây** với khóa `coordinate(db, exclusive=True)` để bảo đảm nhất quán dữ liệu toàn hệ thống:

```mermaid
sequenceDiagram
    autonumber
    participant Loop as Sweeper Background Task (30s)
    participant DB as PostgreSQL
    participant SSE as Event Dispatcher (after_commit)

    loop Mỗi 30 giây
        Loop->>DB: Mở phiên mới & coordinate(db, exclusive=True)
        Loop->>DB: 1. Quét QueueEntry quá ngày (WALK_UP hết hạn khi sang ngày mới; lượt QUEUE thường quá 10p -> EXPIRED)
        Loop->>DB: 2. Quét Ticket quá ngày đang CHECKED_IN<br/>-> Chuyển CHECKED_OUT (auto_checked_out=true) + ghi GateLog AUTO_CHECKOUT
        Loop->>DB: 3. Quét PaymentIntent PENDING / AWAITING_CONFIRM đã qua expires_at<br/>-> Chuyển EXPIRED (giải phóng held_qty sức chứa ngày)
        Loop->>DB: COMMIT
        DB->>SSE: Đẩy SSE (QUEUE_EXPIRED, TICKETS_UPDATED, PAYMENT_EXPIRED) tới client liên quan
    end
```

---

## 3. Tổng hợp các quyết định thiết kế kỹ thuật & bảo mật trọng yếu

### 3.1. Cơ chế kiểm soát đồng thời & toàn vẹn giao dịch

| Vấn đề đồng thời | Giải pháp thiết kế trong hệ thống | Vị trí cài đặt |
| :--- | :--- | :--- |
| Chống trừ tiền / tạo lệnh / bán vé hai lần do bấm đúp hoặc lỗi mạng | Bảng `idempotency_records` với `UNIQUE (user_id, key)`, chèn `ON CONFLICT DO NOTHING` trong cùng transaction nghiệp vụ; kiểm tra `request_hash`. | `backend/app/services/idempotency.py` |
| Chống âm số dư / tranh chấp ví | `SELECT ... FOR UPDATE` trên bảng `wallets` + ràng buộc `CHECK (balance >= 0)` + trigger DB cấm `UPDATE`/`DELETE` trên `wallet_transactions`. | `backend/app/services/wallet_service.py`, `models.py` |
| Chống bán vượt khung giờ trò chơi (overbooking) | Câu lệnh nguyên tử `UPDATE ride_slots SET booked_count = booked_count + size WHERE booked_count + size <= capacity RETURNING id` + ràng buộc `CHECK`. | `backend/app/services/ride_service.py` |
| Chống xung đột giữa xử lý sự cố / sửa danh mục / sweeper với luồng khách | PostgreSQL Transaction Advisory Locks (`pg_advisory_xact_lock` dùng chế độ shared cho thao tác thường và exclusive cho sự cố/lưu trữ/sweeper, cộng thêm khóa theo `day`, `ride`, `user`). | `backend/app/services/operations.py` |
| Chống dùng lại mã QR (Replay Attack) | Bảng `qr_nonces` khóa chính `jti`, chèn `ON CONFLICT DO NOTHING` trong cùng transaction chuyển trạng thái vé/lượt chơi. | `backend/app/services/scan_service.py` |

### 3.2. Các lớp phòng thủ bảo mật chuyên sâu (Defense in Depth)

1. **Mật khẩu & Xác thực:** Argon2id (`64 MiB, t=3, p=4`), chặn mật khẩu yếu/phổ biến, dummy verify cân bằng thời gian, khóa tạm tài khoản khi đăng nhập sai nhiều lần, rate limiting 2 tầng (Nginx + FastAPI).
2. **Quản lý phiên:** Access JWT ngắn hạn (15 phút, `HS256`, chặn `alg=none`, kiểm tra `iss`/`aud`/`tv`), Refresh Token chỉ lưu hash SHA-256 kèm xoay vòng + phát hiện tái sử dụng thu hồi cả `family_id`, `token_version` thu hồi Access Token tức thì; Web/PWA dùng Cookie `HttpOnly; Secure; SameSite=Strict` + header chống CSRF `X-Park-Web: 1`; Android dùng Keystore AES-GCM.
3. **Đường truyền & Hạ tầng:** Ép HTTP→HTTPS (`301`), chỉ bật `TLSv1.2`/`TLSv1.3` cipher AEAD có Forward Secrecy, HSTS, CSP, `X-Frame-Options: DENY`, `Cache-Control: no-store`; Android ghim CA nội bộ (`ParkTrust.kt`); Cloudflare Tunnel bị cô lập vào cổng nội bộ Nginx `:8081` chỉ cho phép `/api/v1/payments/webhooks/`.
4. **Phân quyền & Chống IDOR:** RBAC kiểm tra ở server theo từng quyền chi tiết (`Perm.*`) và chốt trực (`GATE`/`RIDE`/`COUNTER`); mọi truy vấn tài nguyên cá nhân đều lọc bắt buộc theo `user_id == current_user.id` (trả 404 nếu không khớp).
5. **Mã hóa & Ký số nghiệp vụ:** QR động ký số bất đối xứng **Ed25519** (TTL 60 giây + `jti` dùng một lần + `FLAG_SECURE` trên Android); bí mật cổng thanh toán (`webhook_secret`, `secret_key`, `hash_secret`) mã hóa **AES-GCM** trong `payment_channels.config_encrypted`; OTP băm bằng **HMAC-SHA256** kèm pepper.
