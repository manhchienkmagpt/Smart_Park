"""UI automation limited to the disposable park35 emulator and demo app."""
import io
import os
import re
import subprocess
import threading
import time
import xml.etree.ElementTree as ET
from pathlib import Path

import av
import cv2
import numpy as np
from PIL import Image

from park import CA, ROOT, HIDDEN, Failure, check, account, command
from tls_control import control_server, fingerprint

APP = "vn.atbm.park.demo"
AVD = "park35"
SERIAL = "emulator-5580"
SDK = Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk"
AVDS = Path.home() / ".android/avd"
ADB = [str(SDK / "platform-tools/adb.exe"), "-s", SERIAL]
APK = ROOT / "android/app/build/demo/outputs/apk/debug/app-debug.apk"


def adb(*args, **opts):
    return command([*ADB, *args], "ADB không kết nối được với park35.", **opts)


def boot(show):
    show("Gradle", ":app:assembleDebug   •   parkDemo=true")
    command([str(ROOT / "android/gradlew.bat"), "--console=plain", "--max-workers=4",
             "-PparkDemo=true", ":app:assembleDebug"], "Không build được APK demo.", 600,
            cwd=ROOT / "android")
    show("Android  /  park35", "Kiểm tra Android SDK và máy ảo dùng riêng")
    check((AVDS / "park35.ini").exists() and Path(ADB[0]).exists(), "Thiếu AVD park35 hoặc SDK trong LocalAppData.")
    devices = command([ADB[0], "devices"], "Không khởi động được ADB.")
    if SERIAL not in devices:
        env = dict(os.environ, ANDROID_HOME=str(SDK), ANDROID_AVD_HOME=str(AVDS),
                   ANDROID_USER_HOME=str(AVDS.parent), ANDROID_EMULATOR_HOME=str(AVDS.parent))
        proc = subprocess.Popen([SDK / "emulator/emulator.exe", "-avd", AVD, "-port", "5580",
                                 "-read-only", "-no-snapshot", "-no-audio", "-no-boot-anim"],
                                env=env, creationflags=HIDDEN, stdout=subprocess.DEVNULL,
                                stderr=subprocess.DEVNULL)
        show("Đang mở giả lập", "Chờ Android khởi động   •   Giữ cửa sổ giả lập để xem QR trực tiếp")
        for _ in range(90):
            check(proc.poll() is None, "Giả lập không khởi động được.")
            try:
                if adb("shell", "getprop", "sys.boot_completed", timeout=5) == "1":
                    break
            except (Failure, subprocess.TimeoutExpired):
                pass
            time.sleep(2)
        else:
            raise Failure("Android khởi động quá lâu.")
    check(adb("emu", "avd", "name").splitlines()[0] == AVD, "Cổng 5580 đang được một AVD khác sử dụng.")
    check(adb("shell", "getprop", "sys.boot_completed") == "1", "Máy ảo chưa khởi động xong.")
    show("Cài bản demo riêng", "vn.atbm.park.demo   •   HTTPS qua 10.0.2.2:18443")
    check("Success" in adb("install", "-r", str(APK), timeout=100), "Cài APK demo thất bại.")
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")


def nodes():
    xml = adb("exec-out", "uiautomator", "dump", "/dev/tty", timeout=25)
    if "</hierarchy>" not in xml:
        return []
    tree = ET.fromstring(xml[:xml.index("</hierarchy>") + len("</hierarchy>")])
    visible=[n.attrib for n in tree.iter("node") if n.get("package")==APP]
    for node in visible:
        if not node.get("text") and node.get("content-desc") in {"Ví","Quét QR","Vé của tôi"}:
            node["text"]=node["content-desc"]
    return visible


def wait_for(text, timeout=35):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        ui = nodes()
        if any(n["text"].startswith(text) for n in ui):
            return ui
        time.sleep(0.4)
    raise Failure(f"Android chưa hiện «{text}». Kiểm tra cửa sổ park35.")


def tap(node):
    x, y, r, b = map(int, re.findall(r"\d+", node["bounds"]))
    adb("shell", "input", "tap", str((x + r) // 2), str((y + b) // 2))


def by_text(ui, text):
    return next(n for n in ui if n["text"] == text)


def screenshot():
    raw = subprocess.check_output([*ADB, "exec-out", "screencap", "-p"], timeout=20,
                                  creationflags=HIDDEN)
    return Image.open(io.BytesIO(raw)).convert("RGB")


def end_stream(run):
    stream = getattr(run, "stream", None)
    if stream:
        run.stream = None
        if stream.poll() is None:
            stream.terminate()
        stream.wait(timeout=5)
    run.live.mode_to("terminal")
    run.phone = None


def begin_stream(run):
    stream = subprocess.Popen([*ADB, "exec-out", "screenrecord", "--output-format=h264",
                               "--size", "432x960", "--bit-rate", "3000000", "-"],
                              stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, creationflags=HIDDEN)
    run.stream = stream
    run.hide_input = False
    run.stream_frames = 0

    def read():
        # ADB is a non-seekable byte stream. Decode Annex B packets without a file demuxer.
        try:
            decoder = av.CodecContext.create("h264", "r")
            decoder.thread_count = 1
            while chunk := stream.stdout.read1(32768):
                for packet in decoder.parse(chunk):
                    for frame in decoder.decode(packet):
                        if run.stream is not stream:
                            return
                        if not run.hide_input:
                            run.phone = frame.to_ndarray(format="bgr24")
                            run.stream_frames += 1
        except (av.FFmpegError, OSError):
            pass

    def backup():
        # Some AVD images lack a working H.264 encoder. Sample the actual display if it stalls.
        last = -1
        while run.stream is stream:
            if not run.hide_input and last == run.stream_frames:
                try:
                    shot = cv2.cvtColor(np.asarray(screenshot()), cv2.COLOR_RGB2BGR)
                    if run.stream is stream and not run.hide_input and last == run.stream_frames:
                        run.phone = shot
                        run.backup_frames += 1
                except (OSError, subprocess.SubprocessError):
                    pass
            last = run.stream_frames
            time.sleep(.35)

    run.backup_frames = 0
    threading.Thread(target=read, daemon=True).start()
    threading.Thread(target=backup, daemon=True).start()
    run.live.mode_to("android")
    run.live.terminal("$ adb -s emulator-5580 exec-out screenrecord --output-format=h264 …", 36)


def check_ca_results(labels, expected):
    check("CA tin cậy: 1" in labels, "OkHttp phải có đúng một CA tin cậy.")
    check(expected in labels, "SHA-256 của CA trong OkHttp khác infra/certs/ca.crt.")
    check("18443 → HTTP 200" in labels, "OkHttp chưa nhận HTTP 200 từ máy chủ nội bộ.")
    check("18444 → Từ chối · Trust anchor for certification path not found" in labels,
          "OkHttp chưa chứng minh được việc từ chối CA thử nghiệm.")


def launch_tls(run, *extras):
    check(adb("shell", "pm", "clear", APP) == "Success", "Không khởi tạo được app demo.")
    adb("shell", "am", "start", "-n", APP + "/vn.atbm.park.TlsDemoActivity", *extras)
    begin_stream(run)
    run.live.terminal("\nKiểm tra trực tiếp trên Android   •   OkHttp dùng cho API", 36)
    run.report("Android  /  OkHttp", "GET https://10.0.2.2:18443/api/v1/health")
    for _ in range(15):
        labels = {n["text"] for n in wait_for("CA tin cậy:")}
        if not any("Đang kết nối" in label for label in labels):
            run.hide_input = True
            run.phone = cv2.cvtColor(np.asarray(screenshot()), cv2.COLOR_RGB2BGR)
            return labels
    raise Failure("Hết thời gian chờ kết quả kết nối trên Android.")


def compare_ca(run, ca):
    # Only the public certificate digest goes to the demo activity.
    labels = launch_tls(run, "--es", "candidateSha256", ca.digest)
    expected = fingerprint(CA)
    check("CA tin cậy: 1" in labels and expected in labels, "Chưa xác minh được CA nội bộ của OkHttp.")
    verdict = "OkHttp tin CA vừa nhập" if ca.digest == expected else "OkHttp không tin CA vừa nhập"
    check(ca.digest in labels and verdict in labels, "Android chưa xác nhận dấu vân tay CA vừa nhập.")
    ca.android = verdict
    run.report("SHA-256 CA trong app", expected)
    run.report("SHA-256 CA vừa nhập", ca.digest)
    run.show("Danh sách CA của ứng dụng", verdict)
    check("18443 → HTTP 200" in labels, "Ứng dụng chưa kết nối được API bằng CA nội bộ.")
    ca.android += " · App dùng CA nội bộ nhận HTTP 200"
    run.show("Ứng dụng dùng CA nội bộ", "Kết nối thành công · HTTP 200")


def verify_ca(run):
    with control_server(run.show):
        labels = launch_tls(run)
        expected = fingerprint(CA)
        check_ca_results(labels, expected)
        run.show("Android  /  OkHttp tin đúng 1 CA", f"SHA-256 khớp infra/certs/ca.crt\nCA của OkHttp    {expected}")
        run.show("CA nội bộ", "    10.0.2.2:18443  →  Chấp nhận   •   HTTP 200")
        run.show("CA thử nghiệm", "10.0.2.2:18444  →  Từ chối khi bắt tay TLS\n"
                 "                   Trust anchor for certification path not found")
        run.live.terminal("\nKết quả   •   OkHttp chỉ tin CA nội bộ của dự án khi gọi API.", 32)
        run.wait(3)


def home(run, role):
    end_stream(run)
    show = run.show
    show("Đăng nhập trên Android", f"{role}   •   Kiểm tra giao diện bằng UI Automator")
    check(adb("shell", "pm", "clear", APP) == "Success", "Không khởi tạo được app demo.")
    adb("shell", "am", "start", "-n", APP + "/vn.atbm.park.MainActivity")
    ui = wait_for("Đăng nhập")
    begin_stream(run)
    show("Android  /  HTTPS", "Màn hình đăng nhập   •   10.0.2.2:18443")
    credentials = account(role)
    for index, key in enumerate(["email", "password"]):
        message = "Nhập email demo" if index == 0 else "Nhập mật khẩu demo   •   Ẩn nội dung"
        run.report(f"Android  /  {role}", message)
        fields = [n for n in ui if n["class"] == "android.widget.EditText"]
        check(len(fields) == 2 and fields[1]["password"] == "true", "Thiếu trường mật khẩu bảo mật.")
        tap(fields[index])
        time.sleep(0.6)
        value = credentials[key]
        check(re.fullmatch("[a-zA-Z0-9@.-]+", value), "Sai định dạng tài khoản demo.")
        # Keep credentials out of host command lines and evidence.
        run.hide_input = key == "password"
        adb("shell", "sh", input=f"input text {value}\n".encode())
        if index == 0:
            ui = wait_for("Đăng nhập")
    run.wait(1.8)
    if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
        adb("shell", "input", "keyevent", "BACK")
    run.hide_input = False
    tap(by_text(wait_for("Đăng nhập"), "Đăng nhập"))
    run.report("Đang xác minh đăng nhập", "POST /auth/login   •   Chờ trang chủ theo vai trò")
    ui = wait_for("Vé của tôi" if role == "VISITOR" else "Quét QR")
    labels = {n["text"] for n in ui}
    if role == "VISITOR":
        check("Ví" in labels and "Quét QR" not in labels and "Quản trị" not in labels,
              "Giao diện VISITOR không đúng quyền.")
        detail = "Vé của tôi   •   Ví   •   Không có nút Quét QR"
    else:
        check("Vé của tôi" not in labels and "Ví" not in labels, "Giao diện STAFF không đúng quyền.")
        detail = "Quét QR   •   Không có nút Ví"
    check(run.stream_frames > 3 or run.backup_frames > 3, "ADB chưa truyền được hình ảnh Android.")
    run.report("ADB", f"{run.stream_frames} khung H.264   •   {run.backup_frames} ảnh screencap bổ sung")
    run.hide_input = True
    run.phone = cv2.cvtColor(np.asarray(screenshot()), cv2.COLOR_RGB2BGR)
    show(f"Android  /  {role}", detail)
    run.hide_input = False
    return ui


def dynamic_qr(run, tid):
    show = run.show
    ui = home(run, "VISITOR")
    tap(by_text(ui, "Vé của tôi"))
    ui = wait_for("QR vào cổng")
    check(any(n["text"].endswith(f"Mã vé #{tid}") for n in ui), "Không tìm thấy vé mới trên Android.")
    run.hide_input = True
    run.phone = cv2.cvtColor(np.asarray(screenshot()), cv2.COLOR_RGB2BGR)
    show("Android  /  Vé của tôi", f"Vé #{tid}   •   QR vào cổng")
    end_stream(run)
    tap(by_text(ui, "QR vào cổng"))
    label = "Mã tự động đổi mới sau "
    ui = wait_for(label)
    shot = screenshot()
    w, h = shot.size
    check(shot.crop((w//8, h//4, 7*w//8, 3*h//4)).convert("L").getextrema()[1] < 10,
          "Vùng QR chưa được che. Bỏ ảnh khỏi bằng chứng.")
    run.phone = cv2.cvtColor(np.asarray(shot), cv2.COLOR_RGB2BGR)
    run.live.mode_to("android")
    show("FLAG_SECURE  /  adb screencap", "Vùng QR bị che đen   •   Xem mã trực tiếp trên giả lập")
    start = time.monotonic()
    previous = 60
    while time.monotonic() - start < 65:
        text = next(n["text"] for n in ui if n["text"].startswith(label))
        remaining = int(re.search(r"\d+", text).group())
        if remaining > previous + 10:
            show("Android  /  Đã tự làm mới QR", f"Bộ đếm trên app   •   {previous} → {remaining} giây")
            run.live.mode_to("terminal")
            run.phone = None
            return
        show("UI Automator", text)
        previous = remaining
        ui = wait_for(label, 12)
    raise Failure("Chưa thấy bộ đếm QR bắt đầu lại sau 65 giây.")
