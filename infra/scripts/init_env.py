"""Tạo file .env với bí mật ngẫu nhiên (chỉ dùng thư viện chuẩn).

    python infra/scripts/init_env.py            # tạo .env nếu chưa có
    python infra/scripts/init_env.py --sans 192.168.1.10   # thêm IP LAN vào chứng chỉ TLS
"""

import argparse
import secrets
import socket
import string
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def _password() -> str:
    # Mật khẩu demo đủ mạnh, không nằm trong danh sách phổ biến
    alphabet = string.ascii_letters + string.digits
    return "Demo-" + "".join(secrets.choice(alphabet) for _ in range(14))


def _lan_ips() -> list[str]:
    ips = set()
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if not ip.startswith("127."):
                ips.add(ip)
    except OSError:
        pass
    return sorted(ips)


def main() -> None:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")  # console Windows mặc định cp1252
    parser = argparse.ArgumentParser()
    parser.add_argument("--sans", default="", help="Tên/IP bổ sung cho chứng chỉ, cách nhau dấu phẩy")
    parser.add_argument("--force", action="store_true", help="Ghi đè .env đã có")
    args = parser.parse_args()

    env_path = ROOT / ".env"
    if env_path.exists() and not args.force:
        print(f"{env_path} đã tồn tại — giữ nguyên (dùng --force để tạo lại)")
        return

    sans = ["localhost", "127.0.0.1", "10.0.2.2", *_lan_ips()]
    sans += [s.strip() for s in args.sans.split(",") if s.strip()]
    values = {
        "POSTGRES_PASSWORD": secrets.token_hex(24),
        "PAYMENT_ENCRYPTION_KEY":secrets.token_hex(32),
        "JWT_SECRET": secrets.token_urlsafe(48),
        "OTP_PEPPER": secrets.token_urlsafe(48),
        "SEED_ADMIN_PASSWORD": _password(),
        "SEED_STAFF_PASSWORD": _password(),
        "SEED_VISITOR_PASSWORD": _password(),
        "CERT_SANS": ",".join(dict.fromkeys(sans)),
        "HTTP_PORT": "80",
        "HTTPS_PORT": "443",
        "PARK_DEFAULT_OPEN": "08:00",
        "PARK_DEFAULT_CLOSE": "22:00",
    }
    env_path.write_text("".join(f"{k}={v}\n" for k, v in values.items()), encoding="utf-8")
    print(f"Đã tạo {env_path}")
    print("Tài khoản demo (mật khẩu lưu trong .env):")
    print(f"  admin@park.local   / {values['SEED_ADMIN_PASSWORD']}")
    print(f"  staff@park.local   / {values['SEED_STAFF_PASSWORD']}")
    print(f"  visitor@park.local / {values['SEED_VISITOR_PASSWORD']}")
    print(f"Chứng chỉ TLS sẽ hợp lệ cho: {values['CERT_SANS']}")


if __name__ == "__main__":
    main()
