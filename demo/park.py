"""Windows demo harness. Only the isolated, loopback Compose project is addressed."""
import base64
import hashlib
import http.client
import json
import re
import secrets
import ssl
import subprocess
import time
import uuid
from contextvars import ContextVar
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ENV = ROOT / "demo/.env"
COMPOSE = ["docker", "compose", "-p", "park-evidence", "--env-file", "demo/.env",
           "-f", "compose.yaml", "-f", "demo/compose.yaml"]
CA = ROOT / "infra/certs/ca.crt"
HIDDEN = getattr(subprocess, "CREATE_NO_WINDOW", 0)
presentation = ContextVar("presentation", default=None)
ARGON2_DEMO_PASSWORD = "DemoArgon2@2026"  # Public sample for two disposable visitors only.


class Failure(Exception):
    """Messages here must be safe to show on the projector."""


def check(condition, message):
    if not condition:
        raise Failure(message)


def command(args, problem, timeout=40, cwd=ROOT, **opts):
    result = subprocess.run(args, cwd=cwd, capture_output=True, timeout=timeout,
                            creationflags=HIDDEN, **opts)
    check(result.returncode == 0, problem)
    return result.stdout.decode("utf-8", "replace").strip()


def prepare():
    if ENV.exists():
        if not re.search(r"(?m)^PAYMENT_ENCRYPTION_KEY=", ENV.read_text(encoding="utf8")):
            with ENV.open("a", encoding="utf8") as f:
                f.write(f"\nPAYMENT_ENCRYPTION_KEY={secrets.token_hex(32)}\n")
        return
    # Different passwords and signing keys from the normal development project.
    values = {k: secrets.token_hex(32) for k in ("POSTGRES_PASSWORD", "JWT_SECRET", "OTP_PEPPER", "PAYMENT_ENCRYPTION_KEY")}
    for role in ("ADMIN", "STAFF", "VISITOR"):
        values[f"SEED_{role}_PASSWORD"] = "Demo-" + secrets.token_hex(10)
    with ENV.open("x", encoding="ascii") as f:
        for name, value in values.items():
            f.write(f"{name}={value}\n")


def start(report):
    prepare()
    report("Docker Desktop", "Kiểm tra Docker Engine và cấu hình demo")
    try:
        command(["docker", "info"], "Docker", timeout=12)
    except (Failure, subprocess.TimeoutExpired):
        report("Khởi động Docker Desktop", "Chờ Docker Engine sẵn sàng")
        command(["docker", "desktop", "start", "--timeout", "120"],
                "Hãy mở Docker Desktop rồi chạy lại.", 140)
    report("PostgreSQL  •  FastAPI  •  Nginx", "Khởi động môi trường riêng park-evidence")
    command([*COMPOSE, "up", "-d","--build", "--wait", "--wait-timeout", "150", "nginx"],
            "Compose lỗi. Kiểm tra Docker, cổng 18080/18443 và image park-api.", 300)
    for _ in range(25):
        try:
            if api("/health").get("status") == "ok":
                return
        except (OSError, Failure):
            pass
        time.sleep(0.4)
    raise Failure("API demo chưa sẵn sàng. Kiểm tra Nginx và infra/certs/ca.crt.")


def db(query):
    # All interpolations in queries are generated locally or parsed as numbers/UUIDs.
    raw = command([*COMPOSE, "exec", "-T", "db", "psql", "-XA", "-P", "footer=off", "-v", "ON_ERROR_STOP=1",
                   "-U", "park", "-d", "park", "-c", query], "Không đọc được PostgreSQL demo.")
    if live := presentation.get():
        live.sql(query, raw)
    return [line.split("|") for line in raw.splitlines()[1:]]


def context():
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    ctx.load_verify_locations(cafile=str(CA))
    return ctx


def health(ctx, *, show_headers=True):
    conn = (http.client.HTTPSConnection("127.0.0.1", 18443, context=ctx, timeout=7)
            if ctx else http.client.HTTPConnection("127.0.0.1", 18080, timeout=7))
    try:
        conn.request("GET", "/api/v1/health", headers={"Host": "localhost"})
        response = conn.getresponse()
        if show_headers and (live := presentation.get()):
            live.terminal(f"HTTP/1.1 {response.status} {response.reason}\n" + str(response.headers))
        return response.status, response.headers, response.read()
    finally:
        conn.close()


def api(path, token=None, body=None, expected=200, idem=False):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if idem:
        headers["Idempotency-Key"] = uuid.uuid4().hex
    live = presentation.get()
    if live and path not in ("/health", "/park/schedule", "/ticket-types", "/wallet"):
        status, data = live.execute(path, token, body, headers.get("Idempotency-Key"))
        check(status == expected, f"{path}  •  HTTP {status}, cần {expected}." +
              (" Chờ 60 giây rồi thử lại." if status == 429 else ""))
        return data
    conn = http.client.HTTPSConnection("127.0.0.1", 18443, context=context(), timeout=12)
    try:
        conn.request("GET" if body is None else "POST", "/api/v1" + path,
                     None if body is None else json.dumps(body), headers)
        res = conn.getresponse()
        hint = "  •  Chờ 60 giây rồi thử lại." if res.status == 429 else ""
        check(res.status == expected, f"{path}  •  HTTP {res.status}, cần {expected}.{hint}")
        return json.loads(res.read())
    finally:
        conn.close()


def account(role):
    env = dict(line.split("=", 1) for line in ENV.read_text().splitlines() if "=" in line and not line.startswith("#"))
    password = env.get("DEMO_LOGIN_PASSWORD") or env[f"SEED_{role}_PASSWORD"]
    return {"email": role.lower() + "@park.local", "password": password}


def login(role):
    data = api("/auth/login", body=account(role))
    check(data["user"]["role"] == role, "Vai trò đăng nhập không khớp.")
    return data


def decode(part):
    return json.loads(base64.urlsafe_b64decode(part + "=" * (-len(part) % 4)))


def passwords(show):
    password = ARGON2_DEMO_PASSWORD
    tag = secrets.token_hex(4)
    ids = []
    show("Mật khẩu mẫu dùng chung cho A và B", password)
    for letter in "ab":
        email = f"{letter}-{tag}@example.com"
        user = api("/auth/register", body=dict(email=email, password=password, full_name="Demo"),
                   expected=201)
        ids.append(int(user["id"]))
        # The password is public. Disable only the visitor just created in park-evidence.
        db(f"UPDATE users SET is_active = false WHERE id = {ids[-1]} "
           f"AND email = '{email}' AND role = 'VISITOR'")
        show(f"Tài khoản {letter.upper()}  •  HTTP 201", f"{email}  •  Mật khẩu mẫu = {password}")
    rows = db(f"SELECT password_hash FROM users WHERE id IN ({ids[0]},{ids[1]}) ORDER BY id")
    check(len(rows) == 2, "Không tìm đủ hai tài khoản vừa tạo.")
    salts, hashes = set(), set()
    for letter, (value,) in zip("AB", rows):
        prefix, salt, digest = value.rsplit("$", 2)
        check(prefix == "$argon2id$v=19$m=65536,t=3,p=4" and salt and digest,
              "Thông số Argon2id không khớp.")
        salts.add(salt)
        hashes.add(digest)
        show("PostgreSQL  /  users.password_hash", f"{letter}   {prefix}\nsalt  {salt[:12]}…   •   hash  {digest[:16]}…")
    check(len(salts) == len(hashes) == 2, "Salt hoặc hash trùng nhau.")
    show(f"A và B cùng dùng {password}", "Hai salt khác nhau  •  Hai giá trị băm khác nhau")
    error = api("/auth/register", body=dict(email=f"c-{tag}@example.com", password="12345678",
                                            full_name="Demo"), expected=422)
    check(error["error"]["code"] == "VALIDATION_ERROR", "Sai mã lỗi mật khẩu yếu.")
    show("Mật khẩu phổ biến bị từ chối", "POST /auth/register  →  422   •   VALIDATION_ERROR")


def jwt(show):
    data = login("VISITOR")
    head, claims, _ = data["access_token"].split(".")
    alg = decode(head)["alg"]
    c = decode(claims)
    uid = int(data["user"]["id"])
    ttl = c["exp"] - c["iat"]
    check((alg, ttl, c["role"], c["iss"], c["aud"]) ==
          ("HS256", 900, "VISITOR", "park-api", "park-app") and isinstance(c["tv"], int),
          "JWT khác cấu hình mong đợi.")
    show("Đăng nhập  /  JWT", f"200   •   {alg}   •   exp − iat = {ttl} s   •   role = VISITOR\n"
         f"tv = {c['tv']}   •   iss = park-api   •   aud = park-app")
    first = data["refresh_token"]
    h1 = hashlib.sha256(first.encode()).hexdigest()
    [[family]] = db(f"SELECT family_id FROM refresh_tokens WHERE user_id={uid} "
                    f"AND token_hash='{h1}' AND revoked_at IS NULL")
    family = str(uuid.UUID(family))
    show("PostgreSQL  /  refresh_tokens", f"R1   •   SHA-256 khớp {h1[:16]}…   •   chưa thu hồi\nfamily_id = {family}")
    second = api("/auth/refresh", body={"refresh_token": first})["refresh_token"]
    h2 = hashlib.sha256(second.encode()).hexdigest()
    query = f"SELECT token_hash, revoked_at FROM refresh_tokens WHERE family_id='{family}'"
    before = dict(db(query))
    check(h1 != h2 and before[h1] and before[h2] == "", "R1 hoặc R2 sai trạng thái sau khi xoay.")
    show("Đổi R1 lấy R2", "POST /auth/refresh  →  200   •   R1 bị thu hồi, R2 còn hiệu lực")
    [[marker]] = db("SELECT coalesce(max(id),0) FROM audit_logs")
    for label, value in [("R1", first), ("R2", second)]:
        error = api("/auth/refresh", body={"refresh_token": value}, expected=401)
        check(error["error"]["code"] == "INVALID_REFRESH_TOKEN", "Sai mã lỗi refresh.")
        show(f"Kiểm tra {label} sau khi xoay", "POST /auth/refresh  →  401   •   INVALID_REFRESH_TOKEN")
        if label == "R1":
            after = dict(db(query))
            check(after[h1] and after[h2], "R2 chưa bị thu hồi cùng R1.")
            logs = db(f"SELECT id FROM audit_logs WHERE id>{int(marker)} AND user_id={uid} "
                      "AND action='REFRESH_TOKEN_REUSE'")
            check(logs, "Thiếu audit khi dùng lại R1.")
            show("PostgreSQL  /  thu hồi cả chuỗi",
                 f"revoked_at (UTC)   R1 {after[h1][11:19]}   •   R2 {after[h2][11:19]}\n"
                 f"audit_logs #{logs[0][0]}   •   REFRESH_TOKEN_REUSE")


def tls(show):
    live = presentation.get()
    def probe(label):
        if live:
            live.probe(label + "   GET /api/v1/health")
    probe("HTTP 127.0.0.1:18080")
    status, headers, _ = health(None)
    location = headers.get("Location")
    check(status == 301 and location == "https://localhost/api/v1/health", "Sai chuyển hướng HTTP.")
    show("HTTP  /  Nginx", f"301   →   {location}")
    try:
        probe("HTTPS 127.0.0.1:18443   •   Không nạp CA")
        health(ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT))
    except ssl.SSLCertVerificationError as e:
        if live:
            live.terminal(str(e))
        check(e.verify_code in (19, 20, 21), "Lỗi chứng chỉ không phải do thiếu CA.")
        show("Chưa tin CA dự án", "CERTIFICATE_VERIFY_FAILED   •   Chuỗi chứng chỉ không được tin cậy")
    else:
        raise Failure("Kết nối vẫn thành công khi thiếu CA.")
    for version in (ssl.TLSVersion.TLSv1, ssl.TLSVersion.TLSv1_1,
                    ssl.TLSVersion.TLSv1_2, ssl.TLSVersion.TLSv1_3):
        ctx = context()
        ctx.minimum_version = ctx.maximum_version = version
        label = version.name.replace("_", ".")
        probe(label + "   •   CA = infra/certs/ca.crt")
        if version < ssl.TLSVersion.TLSv1_2:
            # Allow the local test client to send a legacy ClientHello to this Nginx only.
            ctx.set_ciphers("DEFAULT:@SECLEVEL=0")
            try:
                health(ctx)
            except ssl.SSLError as e:
                if live:
                    live.terminal(str(e))
                check(e.reason == "TLSV1_ALERT_PROTOCOL_VERSION", f"{label} chưa xác minh được lỗi từ máy chủ.")
                show(label + "  /  Nginx từ chối", "TLS alert   •   protocol version")
                continue
            raise Failure("Nginx vẫn nhận " + label)
        status, headers, body = health(ctx)
        check(status == 200 and json.loads(body)["status"] == "ok", "Health check lỗi.")
        show(label + "  /  CA dự án", "GET /api/v1/health  →  200   •   PostgreSQL sẵn sàng")
    hsts, frame, csp = (headers.get(k, "") for k in
                        ("Strict-Transport-Security", "X-Frame-Options", "Content-Security-Policy"))
    check("max-age=" in hsts and frame == "DENY" and "default-src 'none'" in csp, "Thiếu header.")
    show("Header bảo mật", f"HSTS   {hsts}   •   X-Frame-Options   {frame}\nCSP   {csp}")


def rbac(show):
    visitor = login("VISITOR")["access_token"]
    check(isinstance(api("/tickets", visitor), list), "Sai định dạng danh sách vé.")
    show("VISITOR  /  Vé của tôi", "GET /tickets  →  200   •   Đúng quyền")
    for path, body in [("/staff/scan", {"action": "CHECK_IN", "qr_token": "demo"}), ("/admin/stats", None)]:
        error = api(path, visitor, body, 403)
        check(error["error"]["code"] == "FORBIDDEN", "Không phải lỗi phân quyền.")
        show("VISITOR  /  Ngoài phạm vi được cấp", f"{'POST' if body else 'GET'} {path}  →  403   •   FORBIDDEN")
    stats = api("/admin/stats", login("ADMIN")["access_token"])
    show("ADMIN  /  Thống kê", f"GET /admin/stats  →  200   •   {int(stats['users'])} tài khoản")


def ticket(show):
    token = login("VISITOR")["access_token"]
    today = api("/park/schedule", token)["day"]
    adult = next(t for t in api("/ticket-types", token) if t["code"] == "ADULT")
    topup = api("/wallet/topup", token, {"amount": adult["price"]}, idem=True)
    item = api("/tickets/purchase", token, {"ticket_type_id": adult["id"], "visit_date": today,
                                           "quantity": 1}, 201, idem=True)[0]
    tid = int(item["id"])
    check(item["status"] == "ISSUED" and api("/wallet", token)["balance"] ==
          topup["balance_after"] - adult["price"], "Vé hoặc số dư không khớp.")
    show("Nạp ví và mua vé", f"201   •   Vé #{tid}   •   {today}   •   {adult['price']:,} đ")
    return token, tid


def qr(show, visitor, tid):
    staff = login("STAFF")["access_token"]
    data = api(f"/tickets/{tid}/qr", visitor)
    token = data["qr_token"]
    version, payload, signature = token.split(".")
    c = decode(payload)
    jti = c["jti"]
    check(version == "PK1" and re.fullmatch("[0-9a-f]{32}", jti) and c["rid"] == tid
          and c["exp"] - c["iat"] == 60 and 0 < data["ttl_seconds"] <= 60, "Sai thông tin QR.")
    show("QR vé  /  Ed25519", f"PK1.<payload>.<signature>   •   TTL {data['ttl_seconds']} s\njti = {jti}")
    altered = "A" if payload[0] != "A" else "B"
    sample = f"PK1.{altered}{payload[1:]}.{signature}"
    for name, value, expected in [("Thay 1 ký tự ở payload", sample, "INVALID_SIGNATURE"),
                                  ("Check-in bằng mã gốc", token, "OK"),
                                  ("Quét lại khi mã còn hạn", token, "REPLAY")]:
        result = api("/staff/scan", staff, {"action": "CHECK_IN", "qr_token": value})
        check(result["accepted"] is (expected == "OK") and result["code"] == expected,
              f"Kết quả quét khác kỳ vọng {expected}.")
        check(time.time() < c["exp"], "Mã vừa hết hạn.")
        show(name, f"POST /staff/scan  →  200   •   accepted = {str(result['accepted']).lower()}\n"
             f"{expected}   •   {result['message']}")
    rows = db(f"SELECT typ,resource_id,used_at FROM qr_nonces WHERE jti='{jti}'")
    check(len(rows) == 1 and rows[0][:2] == ["TICKET", str(tid)], "Số nonce của vé không bằng 1.")
    check(db("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE "
             "conrelid='qr_nonces'::regclass AND contype='p'") == [["PRIMARY KEY (jti)"]],
          "jti không phải khoá chính.")
    show("PostgreSQL  /  qr_nonces", f"PRIMARY KEY (jti)   •   {jti}\n"
         f"1 dòng   •   TICKET #{tid}   •   used_at {rows[0][2][:19]} UTC")
