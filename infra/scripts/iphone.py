"""Show a verified LAN address on the local install page."""

import argparse
import hashlib
import ipaddress
import socket
import ssl
import subprocess
import urllib.parse
import urllib.request
import webbrowser
from pathlib import Path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--ip")
    parser.add_argument("--no-browser", action="store_true")
    args = parser.parse_args()
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        if args.ip:
            sock.bind((args.ip, 0))
        else:
            sock.connect(("192.0.2.1", 9))
        ip = sock.getsockname()[0]
    addr = ipaddress.ip_address(ip)
    if not addr.is_private or addr.is_loopback or addr.is_unspecified:
        raise SystemExit(
            "Chọn IP Wi-Fi nội bộ bằng Start-SmartPark.cmd --ip 192.168.x.x"
        )
    port = next(
        (
            int(x.split("=")[1])
            for x in Path(".env").read_text().splitlines()
            if x.startswith("HTTPS_PORT=")
        ),
        443,
    )
    ca = Path("infra/certs/ca.crt")
    ctx = ssl.create_default_context(cafile=str(ca))
    url = f"https://{ip}:{port}/app/"
    opener = urllib.request.build_opener(
        urllib.request.ProxyHandler({}), urllib.request.HTTPSHandler(context=ctx)
    )
    try:
        opener.open(url, timeout=6).close()
    except urllib.error.URLError as exc:
        if (
            not isinstance(exc.reason, ssl.SSLCertVerificationError)
            or exc.reason.verify_code != 64
        ):
            raise
        subprocess.run(
            ["docker", "compose", "run", "--rm", "-e", "PARK_EXTRA_IP=" + ip, "init"],
            check=True,
        )
        subprocess.run(
            ["docker", "compose", "exec", "-T", "nginx", "nginx", "-s", "reload"],
            check=True,
        )
        import time

        time.sleep(1)
        opener.open(url, timeout=6).close()
    print("Smart Park", url)
    print(
        "CA SHA256",
        hashlib.sha256(ssl.PEM_cert_to_DER_cert(ca.read_text())).hexdigest(),
    )
    target = f"https://localhost:{port}/install?" + urllib.parse.urlencode({"url": url})
    print(target)
    if not args.no_browser:
        webbrowser.open(target)


if __name__ == "__main__":
    main()
