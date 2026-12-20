"""Detect local LAN IP, update server TLS SAN, and show QR codes for Android & iPhone."""

from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import ipaddress
import json
import re
import socket
import ssl
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import webbrowser
from pathlib import Path

try:
    from qr_terminal import render_terminal_qr
except ImportError:  # pragma: no cover - when imported as infra.scripts.connect_qr
    from infra.scripts.qr_terminal import render_terminal_qr  # type: ignore

ROOT = Path(__file__).resolve().parents[2]


def list_private_lan_ips() -> list[str]:
    """Return sorted private IPv4 addresses on this host (excluding loopback/link-local)."""
    found: set[str] = set()
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            try:
                addr = ipaddress.ip_address(ip)
            except ValueError:
                continue
            if addr.is_private and not addr.is_loopback and not addr.is_link_local and not addr.is_unspecified:
                found.add(ip)
    except OSError:
        pass
    return sorted(found)


def detect_lan_ip(explicit_ip: str | None = None) -> str:
    """Detect the active private IPv4 LAN address (or validate an explicit --ip)."""
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        if explicit_ip:
            sock.bind((explicit_ip, 0))
            ip = sock.getsockname()[0]
        else:
            sock.connect(("192.0.2.1", 9))
            ip = sock.getsockname()[0]
    addr = ipaddress.ip_address(ip)
    if not addr.is_private or addr.is_loopback or addr.is_unspecified:
        raise SystemExit(
            "Không tìm thấy IP Wi-Fi nội bộ. Chỉ định thủ công bằng: "
            "Start-SmartPark.cmd --ip 192.168.x.x"
        )
    return ip


def read_https_port(env_path: Path | None = None) -> int:
    path = env_path or (ROOT / ".env")
    if not path.exists():
        return 443
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("HTTPS_PORT="):
            raw = line.partition("=")[2].strip()
            if raw.isdigit():
                return int(raw)
    return 443


def format_origin(ip: str, port: int) -> str:
    return f"https://{ip}/" if port == 443 else f"https://{ip}:{port}/"


def format_localhost(port: int) -> str:
    return "https://localhost" if port == 443 else f"https://localhost:{port}"


def ca_sha256_hex(ca_path: Path) -> str:
    der = ssl.PEM_cert_to_DER_cert(ca_path.read_text(encoding="utf-8"))
    return hashlib.sha256(der).hexdigest()


def build_connect_info(
    ip: str, port: int, ca_fp: str, tunnel_url: str | None = None
) -> dict[str, object]:
    server_url = format_origin(ip, port)
    app_url = f"{server_url}app/"
    deep_link = "smartpark://connect?" + urllib.parse.urlencode(
        {"url": server_url, "fp": ca_fp}
    )
    info: dict[str, object] = {
        "server_url": server_url,
        "app_url": app_url,
        "deep_link": deep_link,
        "ca_sha256": ca_fp,
        "ip": ip,
        "port": port,
        "updated_at": dt.datetime.now(dt.timezone.utc)
        .replace(microsecond=0)
        .isoformat()
        .replace("+00:00", "Z"),
    }
    if tunnel_url:
        clean = tunnel_url.rstrip("/")
        info["tunnel_url"] = clean
        info["sepay_webhook_url"] = f"{clean}/api/v1/payments/webhooks/sepay"
    return info


_TRYCLOUDFLARE_RE = re.compile(r"https://[a-z0-9-]+\.trycloudflare\.com", re.IGNORECASE)


def detect_tunnel_url(wait_seconds: int = 12) -> str | None:
    """Read the public HTTPS Quick Tunnel URL from the cloudflared container logs."""
    deadline = time.monotonic() + max(0, wait_seconds)
    while True:
        try:
            running = subprocess.run(
                ["docker", "compose", "--profile", "tunnel", "ps", "--status", "running", "--services"],
                cwd=ROOT,
                capture_output=True,
                text=True,
                timeout=5,
            )
            if running.returncode != 0 or "tunnel" not in running.stdout.splitlines():
                return None
            logs = subprocess.run(
                ["docker", "compose", "--profile", "tunnel", "logs", "--no-color", "--tail", "150", "tunnel"],
                cwd=ROOT,
                capture_output=True,
                text=True,
                timeout=5,
            )
            matches = _TRYCLOUDFLARE_RE.findall(logs.stdout + "\n" + logs.stderr)
            if matches:
                return matches[-1].lower()
        except (OSError, subprocess.SubprocessError):
            return None
        if time.monotonic() >= deadline:
            return None
        time.sleep(1)


def _needs_san_update(exc: urllib.error.URLError) -> bool:
    reason = exc.reason
    if not isinstance(reason, ssl.SSLCertVerificationError):
        return False
    msg = str(reason).lower()
    return (
        getattr(reason, "verify_code", None) == 64
        or "ip address mismatch" in msg
        or "hostname mismatch" in msg
        or "doesn't match" in msg
    )


def ensure_tls_and_health(ip: str, port: int, ca_path: Path) -> None:
    """Verify HTTPS health with pinned CA; auto-add IP to server.crt SAN and reload nginx if needed."""
    ctx = ssl.create_default_context(cafile=str(ca_path))
    health_url = f"{format_origin(ip, port)}api/v1/health"
    opener = urllib.request.build_opener(
        urllib.request.ProxyHandler({}), urllib.request.HTTPSHandler(context=ctx)
    )
    try:
        with opener.open(health_url, timeout=6) as resp:
            if resp.status != 200:
                raise SystemExit(f"Máy chủ trả mã lỗi {resp.status} tại {health_url}")
        return
    except urllib.error.URLError as exc:
        if not _needs_san_update(exc):
            raise SystemExit(
                f"Không kiểm tra được máy chủ tại {health_url}: {exc.reason}\n"
                "Hãy đảm bảo Docker stack đang chạy (chạy Start-SmartPark.cmd trước)."
            ) from exc

    print(f"Đang cập nhật chứng chỉ TLS cho IP mới ({ip}) (giữ nguyên Root CA)...")
    subprocess.run(
        ["docker", "compose", "run", "--rm", "-e", f"PARK_EXTRA_IP={ip}", "init"],
        cwd=ROOT,
        check=True,
    )
    subprocess.run(
        ["docker", "compose", "exec", "-T", "nginx", "nginx", "-s", "reload"],
        cwd=ROOT,
        check=True,
    )
    time.sleep(1)
    with opener.open(health_url, timeout=6) as resp:
        if resp.status != 200:
            raise SystemExit(f"Máy chủ trả mã lỗi {resp.status} sau khi nạp lại chứng chỉ")


def write_runtime_info(info: dict[str, object], runtime_dir: Path | None = None) -> Path:
    target_dir = runtime_dir or (ROOT / "infra" / "runtime")
    target_dir.mkdir(parents=True, exist_ok=True)
    tmp = target_dir / "connect.json.tmp"
    dest = target_dir / "connect.json"
    tmp.write_text(json.dumps(info, indent=2) + "\n", encoding="utf-8")
    tmp.replace(dest)
    return dest


def main(argv: list[str] | None = None) -> int:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")

    parser = argparse.ArgumentParser(
        description="Cập nhật TLS SAN cho IP LAN mới và xuất mã QR kết nối điện thoại."
    )
    parser.add_argument("--ip", help="Chọn thủ công địa chỉ IPv4 LAN (vd. 192.168.1.20)")
    parser.add_argument("--no-browser", action="store_true", help="Không tự mở trình duyệt")
    parser.add_argument("--no-tunnel", action="store_true", help="Bỏ qua kiểm tra Cloudflare Tunnel")
    parser.add_argument("--build", action="store_true", help=argparse.SUPPRESS)
    parser.add_argument("--no-pause", action="store_true", help=argparse.SUPPRESS)
    parser.add_argument(
        "--deeplink",
        action="store_true",
        help="In QR dạng smartpark://connect trên terminal thay vì HTTPS chuẩn",
    )
    args = parser.parse_args(argv)

    ca_path = ROOT / "infra" / "certs" / "ca.crt"
    if not ca_path.is_file():
        raise SystemExit(
            f"Không tìm thấy {ca_path}. Hãy chạy Start-SmartPark.cmd để khởi tạo máy chủ trước."
        )

    ip = detect_lan_ip(args.ip)
    port = read_https_port()
    ensure_tls_and_health(ip, port, ca_path)

    ca_fp = ca_sha256_hex(ca_path)
    tunnel_url = None if args.no_tunnel else detect_tunnel_url(wait_seconds=12)
    info = build_connect_info(ip, port, ca_fp, tunnel_url=tunnel_url)
    write_runtime_info(info)

    server_url = str(info["server_url"])
    app_url = str(info["app_url"])
    deep_link = str(info["deep_link"])
    sepay_url = str(info["sepay_webhook_url"]) if "sepay_webhook_url" in info else None
    qr_payload = deep_link if args.deeplink else app_url
    qr_label = (
        "QR Deep Link (quét bằng Camera Android)"
        if args.deeplink
        else "QR kết nối (quét trong app Android hoặc Camera iPhone)"
    )

    install_url = f"{format_localhost(port)}/install?" + urllib.parse.urlencode(
        {"url": app_url, "fp": ca_fp}
    )

    print()
    print("=" * 64)
    print("  SMART PARK — KẾT NỐI ĐIỆN THOẠI QUA MÃ QR")
    print("=" * 64)
    print(f"  Máy chủ (Android/API): {server_url}")
    print(f"  Ứng dụng Web (iPhone): {app_url}")
    print(f"  CA SHA-256           : {ca_fp}")
    if sepay_url:
        print(f"  SePay Webhook (HTTPS): {sepay_url}")
    others = [cand for cand in list_private_lan_ips() if cand != ip]
    if others:
        print(f"  IP khác trên máy     : {', '.join(others)} (dùng --ip <IP> nếu đổi card mạng)")
    print("-" * 64)
    print(f"  {qr_label}:")
    print()
    print(render_terminal_qr(qr_payload, border=2, invert=True))
    print()
    print(f"  Trang QR trình duyệt : {install_url}")
    if sepay_url:
        print("  SePay: Dán URL Webhook trên vào my.sepay.vn (Chứng thực: API Key = Webhook secret)")
    print("  Mẹo: Khi đổi Wi-Fi/IP, chạy lại Start-SmartPark.cmd (thêm --build nếu muốn build lại Docker)")
    print("=" * 64)

    if not args.no_browser:
        webbrowser.open(install_url)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
