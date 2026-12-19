"""A short-lived HTTPS health endpoint with a different CA, on loopback only."""
import hashlib
import http.client
import http.server
import socket
import ssl
import tempfile
import threading
from contextlib import contextmanager
from pathlib import Path

from park import CA, Failure, check, command, context, presentation

ADDRESS = ("127.0.0.1", 18444)


def fingerprint(ca):
    return hashlib.sha256(ssl.PEM_cert_to_DER_cert(ca.read_text("ascii"))).hexdigest().upper()


class Health(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200 if self.path == "/api/v1/health" else 404)
        self.end_headers()

    def log_message(self, *args):
        pass


class ControlServer(http.server.HTTPServer):
    def get_request(self):
        raw, addr = super().get_request()
        raw.settimeout(5)
        with raw:
            return self.tls.wrap_socket(raw, server_side=True), addr


def issue_certificates(folder):
    def openssl(*args):
        command(["openssl", *args], "Không tạo được chứng chỉ đối chứng bằng OpenSSL.", cwd=folder)

    req = ["req", "-new", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:P-256", "-nodes"]
    openssl(*req, "-x509", "-days", "1", "-subj", "/CN=Demo Control CA",
            "-addext", "basicConstraints=critical,CA:TRUE", "-addext", "keyUsage=critical,keyCertSign",
            "-keyout", "ca.key", "-out", "ca.crt")
    openssl(*req, "-subj", "/CN=10.0.2.2", "-keyout", "server.key", "-out", "server.csr")
    (folder / "server.ext").write_text(
        "basicConstraints=critical,CA:FALSE\nextendedKeyUsage=serverAuth\nsubjectAltName=IP:10.0.2.2\n",
        encoding="ascii")
    openssl("x509", "-req", "-in", "server.csr", "-CA", "ca.crt", "-CAkey", "ca.key",
            "-CAcreateserial", "-days", "1", "-extfile", "server.ext", "-out", "server.crt")


def probe(ctx):
    # Connect locally but validate the exact IP used by the emulator.
    with socket.create_connection(ADDRESS, timeout=5) as raw:
        with ctx.wrap_socket(raw, server_hostname="10.0.2.2") as tls:
            tls.sendall(b"GET /api/v1/health HTTP/1.1\r\nHost: 10.0.2.2:18444\r\nConnection: close\r\n\r\n")
            with http.client.HTTPResponse(tls) as response:
                response.begin()
                return response.status


@contextmanager
def control_server(show):
    if live := presentation.get():
        live.ca_comparison()
    with tempfile.TemporaryDirectory() as temp:
        folder = Path(temp)
        issue_certificates(folder)
        server = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        server.load_cert_chain(folder / "server.crt", folder / "server.key")
        control = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
        control.load_verify_locations(cafile=folder / "ca.crt")
        try:
            httpd = ControlServer(ADDRESS, Health)
        except OSError as exc:
            raise Failure("Không mở được máy chủ đối chứng tại 127.0.0.1:18444.") from exc
        with httpd:
            httpd.tls = server
            thread = threading.Thread(target=httpd.serve_forever, daemon=True)
            thread.start()
            try:
                check(probe(control) == 200, "Máy chủ đối chứng chưa trả HTTP 200.")
                show("Python tin CA thử nghiệm", "HTTP 200   •   Chứng chỉ đúng IP và còn hạn")
                try:
                    probe(context())
                except ssl.SSLCertVerificationError as exc:
                    check(exc.verify_code in (19, 20, 21), "Lỗi đối chứng không phải do CA.")
                    show("Python chỉ tin CA nội bộ", f"Từ chối   •   {exc.verify_message}\n\n"
                         f"SHA-256 của hai CA\n"
                         f"CA thử nghiệm    {fingerprint(folder / 'ca.crt')}\n"
                         f"CA nội bộ        {fingerprint(CA)}\n")
                else:
                    raise Failure("Python vẫn chấp nhận CA thử nghiệm.")
                yield
            finally:
                httpd.shutdown()
                thread.join()
