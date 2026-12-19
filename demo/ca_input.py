"""Try one public CA against the demo API without changing the app's trust store."""
import hashlib
import json
import os
import re
import ssl
import tkinter as tk
from dataclasses import dataclass
from pathlib import Path
from tkinter import filedialog

import park

LIMIT = 65536


def read_ca(data):
    """Accept one PEM or DER certificate. Never pass a key or bundle to the recorder."""
    park.check(data and len(data) <= LIMIT, "Cần một chứng chỉ CA, tối đa 64 KiB.")
    if not data.startswith(b"\x30"):
        data = data.removeprefix(b"\xef\xbb\xbf").strip()
        park.check(re.fullmatch(rb"-----BEGIN CERTIFICATE-----[a-zA-Z0-9+/=\s]+-----END CERTIFICATE-----", data),
                   "Chỉ nhập một chứng chỉ CA công khai dạng PEM. Không nhập khóa riêng hoặc chuỗi chứng chỉ.")
        try:
            data = ssl.PEM_cert_to_DER_cert(data.decode("ascii"))
        except ValueError as exc:
            raise park.Failure("Nội dung PEM không hợp lệ.") from exc
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    try:
        ctx.load_verify_locations(cadata=data)
    except (ssl.SSLError, ValueError) as exc:
        raise park.Failure("Không đọc được chứng chỉ X.509.") from exc
    park.check(ctx.get_ca_certs(binary_form=True) == [data],
               "Cần đúng một chứng chỉ CA. Chứng chỉ máy chủ không dùng được ở đây.")
    return Candidate(ctx, hashlib.sha256(data).hexdigest().upper())


def sample_ca():
    return park.command(
        ["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:P-256",
         "-nodes", "-keyout", os.devnull, "-days", "1", "-subj", "/CN=Demo Sample CA",
         "-addext", "basicConstraints=critical,CA:TRUE", "-addext", "keyUsage=critical,keyCertSign"],
        "Không tạo được CA thử nghiệm. Kiểm tra OpenSSL.")


@dataclass
class Candidate:
    context: ssl.SSLContext
    digest: str
    api: str = "Chưa kiểm tra"
    android: str = "Chưa kiểm tra trên Android"

    def connect(self):
        try:
            status, _, body = park.health(self.context, show_headers=False)
        except ssl.SSLCertVerificationError as exc:
            if exc.verify_code in (19, 20, 21):
                self.api = "Từ chối TLS · CA này không xác thực được máy chủ"
            else:
                self.api = f"Lỗi chứng chỉ · {exc.verify_message}"
                raise park.Failure(self.api) from exc
        except OSError as exc:
            raise park.Failure("Không kết nối được API. Chưa thể kết luận về CA.") from exc
        else:
            park.check(status == 200 and json.loads(body).get("status") == "ok",
                       f"TLS thành công nhưng API chưa sẵn sàng (HTTP {status}).")
            self.api = "Kết nối thành công · HTTP 200"


class CaDialog(tk.Toplevel):
    def __init__(self, parent, mobile, start, button):
        super().__init__(parent, bg="#0c1420", padx=20, pady=14)
        self.title("Demo 3   •   Kiểm tra CA")
        self.transient(parent)
        self.start = start

        def label(text, size=10, color="#bdd4ea"):
            widget = tk.Label(self, text=text, bg="#0c1420", fg=color, anchor="w", justify="left",
                              font=("Segoe UI", size), wraplength=650)
            widget.pack(fill="x", pady=3)
            return widget

        label("CA này có kết nối được với API?", 16, "white")
        label("GET /api/v1/health   •   HTTPS cổng 18443   •   Chỉ thử một lần, không cài CA vào app.")
        row = tk.Frame(self, bg="#0c1420")
        row.pack(fill="x", pady=8)
        button(row, "CA nội bộ", lambda: self.load(park.CA))
        button(row, "CA thử nghiệm", self.sample)
        button(row, "Chọn tệp…", self.browse)
        button(row, "Xóa", lambda: self.replace(""))
        label("Dán một chứng chỉ PEM công khai bên dưới (Ctrl+V). Không dán khóa riêng.")
        self.pem = tk.Text(self, width=74, height=8, font=("Consolas", 11), bg="#14243a",
                           fg="white", insertbackground="white", wrap="none", padx=10, pady=7)
        self.pem.pack(fill="both", expand=True)
        self.pem.bind("<<Modified>>", self.edited)
        self.summary = label("", 11, "#79d9ff")
        self.summary.config(height=3)
        tk.Checkbutton(self, text="Đối chiếu với OkHttp trên giả lập park35", variable=mobile,
                       bg="#0c1420", fg="white", selectcolor="#203553", activebackground="#0c1420",
                       activeforeground="white", font=("Segoe UI", 10)).pack(anchor="w")
        actions = tk.Frame(self, bg="#0c1420")
        actions.pack(fill="x", pady=8)
        button(actions, "Thử kết nối và ghi", self.test, True)
        button(actions, "Chạy Demo 3 đầy đủ", self.full)
        button(actions, "Đóng", self.destroy)
        if park.CA.exists():
            self.load(park.CA)
        self.grab_set()

    def edited(self, event):
        if self.pem.edit_modified():
            self.summary.config(text="Bấm Thử kết nối để kiểm tra CA vừa nhập.", fg="#79d9ff")
            self.pem.edit_modified(False)

    def replace(self, text):
        self.pem.delete("1.0", "end")
        self.pem.insert("1.0", text)
        self.pem.edit_modified(False)
        self.summary.config(text="Bấm Thử kết nối để kiểm tra CA vừa nhập.", fg="#79d9ff")
        self.pem.tag_add("sel", "1.0", "end-1c")
        self.pem.focus_set()

    def load(self, path):
        try:
            with path.open("rb") as source:
                ca = read_ca(source.read(LIMIT + 1))
            self.replace(ssl.DER_cert_to_PEM_cert(ca.context.get_ca_certs(binary_form=True)[0]))
        except (OSError, park.Failure) as exc:
            self.replace("")
            self.error(str(exc) if isinstance(exc, park.Failure) else "Không mở được tệp CA.")

    def browse(self):
        path = filedialog.askopenfilename(parent=self, title="Chọn một chứng chỉ CA công khai",
                                          filetypes=[("Chứng chỉ", "*.crt *.pem *.cer *.der"), ("Tất cả", "*.*")])
        if path:
            self.load(Path(path))

    def sample(self):
        try:
            self.replace(sample_ca())
        except (OSError, park.Failure):
            self.replace("")
            self.error("Không tạo được CA thử nghiệm. Kiểm tra OpenSSL.")

    def error(self, message):
        self.summary.config(text=message, fg="#ffad94")

    def test(self):
        try:
            ca = read_ca(self.pem.get("1.0", "end-1c").encode("utf-8"))
        except park.Failure as exc:
            self.error(str(exc))
            return
        self.grab_release()
        self.withdraw()
        self.start([2], ca)

    def finish(self, ca, result):
        self.deiconify()
        self.grab_set()
        self.lift()
        self.summary.config(text=f"CA vừa nhập   •   {ca.api}\n{ca.android}\n{result}",
                            fg="#64e4ba" if ca.api.startswith("Kết nối") else "#ffad94")

    def full(self):
        self.destroy()
        self.start([2])
