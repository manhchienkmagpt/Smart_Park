"""Run python demo/main.py --run all."""
import argparse
import asyncio
import os
import subprocess
import sys
import threading
import tkinter as tk
from tkinter import messagebox

from PIL import ImageTk

import park
from ca_input import CaDialog
from record import LABELS, OUT, TITLES, record
import android_ui as device
from tls_control import control_server


class Stopped(Exception):
    pass


def reason(error):
    if isinstance(error, park.Failure):
        return str(error)
    if isinstance(error, subprocess.TimeoutExpired):
        return "Hết thời gian chờ. Kiểm tra Docker, Gradle hoặc giả lập."
    if isinstance(error, FileNotFoundError):
        return "Thiếu công cụ hoặc tệp cấu hình. Xem demo/README.md."
    return f"{type(error).__name__}   •   Kiểm tra môi trường theo demo/README.md."


class Run:
    def __init__(self, selection, mobile, candidate=None):
        self.selection = selection
        self.mobile = mobile and any(i in selection for i in (2, 3, 4))
        self.stop = threading.Event()
        self.index = -1
        self.results = {TITLES[i]: "wait" for i in selection}
        self.phone = None
        self.android_ready = False
        self.candidate = candidate

    def tick(self):
        if self.stop.is_set():
            raise Stopped

    def wait(self, seconds):
        self.stop.wait(seconds)
        self.tick()

    def report(self, title, detail):
        self.tick()
        self.live.event(self.index, "run", title, detail)

    def show(self, title, detail):
        self.report(title, detail)
        self.wait(1.9)

    def android(self, tid):
        if not self.android_ready:
            self.live.mode_to("terminal")
            device.boot(self.report)
            self.android_ready = True
        try:
            if tid:
                device.dynamic_qr(self, tid)
            else:
                if self.index == 2:
                    device.verify_ca(self)
                device.home(self, "VISITOR")
                if self.index == 3:
                    device.home(self, "STAFF")
        finally:
            device.end_stream(self)

    def scenario(self, i):
        if i == 0:
            return park.passwords(self.show)
        if i == 1:
            return park.jwt(self.show)
        tid = None
        if i == 2:
            if self.candidate:
                return self.test_ca()
            park.tls(self.show)
            if not self.mobile:
                with control_server(self.show):
                    self.show("Chỉ kiểm tra bằng Python", "Bỏ qua OkHttp. Chọn «Kèm giả lập» để xác minh CA trên Android.")
        if i == 3:
            park.rbac(self.show)
        if i == 4:
            visitor, tid = park.ticket(self.show)
        error = None
        if self.mobile:
            try:
                self.android(tid)
            except Stopped:
                raise
            except Exception as exc:
                error = reason(exc)
                self.show("Lỗi bước Android", error)
        if i == 4:
            park.qr(self.show, visitor, tid)
        if error:
            raise park.Failure(error)

    def test_ca(self):
        ca = self.candidate
        self.live.probe("127.0.0.1:18443   GET /api/v1/health")
        self.report("SHA-256 CA vừa nhập", ca.digest)
        ca.connect()
        self.show("Kết nối bằng CA vừa nhập", ca.api)
        if self.mobile:
            device.boot(self.report)
            try:
                device.compare_ca(self, ca)
            finally:
                device.end_stream(self)
        else:
            self.show("Không dùng giả lập", ca.android)

    def run(self, live):
        self.live = live
        try:
            self.tick()
            park.start(self.report)
            live.call(live.follow())
            park.presentation.set(live)
            for i in self.selection:
                self.tick()
                self.index = i
                title = TITLES[i]
                live.event(i, "start", f"\n──── {i+1}. {title} ────", "park-evidence")
                try:
                    self.scenario(i)
                    self.results[title] = "pass"
                    if self.candidate:
                        live.event(i, "run", "Hoàn tất phép thử", self.candidate.api)
                    else:
                        live.event(i, "pass", title, "Các phản hồi khớp với kịch bản.")
                except Stopped:
                    raise
                except Exception as exc:
                    self.results[title] = "fail"
                    live.event(i, "fail", title, reason(exc))
                self.wait(1.4)
            result = "pass" if all(r == "pass" for r in self.results.values()) else "fail"
            if not self.candidate or result != "pass":
                live.event(-1, result, "Kết thúc", "   •   ".join(f"{t} {LABELS[r]}" for t,r in self.results.items()))
        except Stopped:
            result = "stop"
            live.event(self.index, result, "Dừng theo yêu cầu", "Lưu phần đã thực hiện.")
        except Exception as exc:
            result = "fail"
            live.event(-1, result, "Không thể tiếp tục", reason(exc))
        self.stop.wait(2.5)
        return result

    def save(self, preview):
        return asyncio.run(record(self, preview))


def gui():
    root = tk.Tk()
    root.title("ATBM Team 8   •   Swagger UI / Terminal / Android")
    root.configure(bg="#0c1420")
    width = max(700, min(1240, root.winfo_screenwidth()-50,
                         int((root.winfo_screenheight()-220)*16/9)))
    size = (width, width*9//16)
    active = latest = finished = None
    ca_dialog = None
    last_folder = OUT
    mobile = tk.BooleanVar(value=True)
    bar = tk.Frame(root, bg="#0c1420")
    bar.pack(fill="x", padx=10, pady=10)
    screen = tk.Frame(root, width=size[0], height=size[1], bg="#0c1420")
    screen.pack(pady=6)
    screen.pack_propagate(False)
    panel = tk.Label(screen, bg="#0c1420", fg="#79d9ff", font=("Segoe UI", 16),
                     text="Chọn tính năng để bắt đầu\n\nSwagger UI     /     Terminal     /     Android", bd=0)
    panel.pack(expand=True, fill="both")
    tools = tk.Frame(root, bg="#0c1420")
    tools.pack(fill="x", padx=14)
    status = tk.Label(root, bg="#0c1420", fg="#b9d2ec", font=("Segoe UI", 10),
                      text="Video MP4 và nhật ký được lưu tự động trong evidence.")
    status.pack(pady=8)

    def button(parent, name, action, primary=False):
        b = tk.Button(parent, text=name, command=action, relief="flat", cursor="hand2",
                      bg="#64e4ba" if primary else "#203553", fg="#0a1326" if primary else "white",
                      activebackground="#7dcaff", activeforeground="#0a1326", disabledforeground="#79889f",
                      font=("Segoe UI", 10, "bold"), padx=6, pady=7, bd=0)
        b.pack(side="left", expand=True, fill="x", padx=3)
        return b

    def preview(img):
        nonlocal latest
        latest = img

    def background(run):
        nonlocal finished
        try:
            finished = run.save(preview)
        except Exception as exc:
            run.stop.set()
            finished = (None, reason(exc))

    def toggle(busy):
        for b in [*actions, option]:
            b.configure(state="disabled" if busy else "normal")
        stop.configure(state="normal" if busy else "disabled")

    def start(indices, candidate=None):
        nonlocal active
        active = Run(indices, mobile.get(), candidate)
        toggle(True)
        status.config(text="Đang mở Edge và ghi MP4   •   Có thể dừng để lưu các bước đã chạy.")
        threading.Thread(target=background, args=(active,), daemon=True).start()

    def choose_ca():
        nonlocal ca_dialog
        ca_dialog = CaDialog(root, mobile, start, button)

    def cancel():
        if active:
            active.stop.set()
            status.config(text="Đang chờ thao tác hiện tại kết thúc và lưu video…")

    def poll():
        nonlocal active, latest, finished, last_folder
        img = latest
        if img is not None:
            latest = None
            panel.photo = ImageTk.PhotoImage(img.resize(size))
            panel.configure(image=panel.photo)
        if finished is not None:
            folder, result = finished
            if folder:
                last_folder = folder
                outcome = active.candidate.api if active.candidate and result == "pass" else LABELS[result]
                status.config(text=f"{outcome}   •   {folder / 'demo.mp4'}")
            else:
                status.config(text=result)
            if active.candidate:
                message = "Đã lưu video và nhật ký trong evidence." if result == "pass" else LABELS.get(result, result)
                ca_dialog.finish(active.candidate, message)
            finished = active = None
            toggle(False)
        root.after(60, poll)

    def open_folder():
        OUT.mkdir(exist_ok=True)
        os.startfile(last_folder)

    def close():
        if active:
            if messagebox.askyesno("Đang ghi", "Dừng kiểm thử và lưu video trước khi đóng?"):
                cancel()
        else:
            root.destroy()

    actions = [button(bar, "3   TLS / Nhập CA", choose_ca) if n == 2
               else button(bar, f"{n+1}   {name}", lambda n=n: start([n])) for n,name in enumerate(TITLES)]
    option = tk.Checkbutton(tools, text="Kèm giả lập ở mục 3–5", variable=mobile, font=("Segoe UI", 10),
                            bg="#0c1420", fg="white", selectcolor="#203553",
                            activebackground="#0c1420", activeforeground="white")
    option.pack(side="left", padx=5)
    actions.append(button(tools, "Chạy tất cả", lambda: start(range(5)), True))
    stop = button(tools, "Dừng và lưu", cancel)
    button(tools, "Mở evidence", open_folder)
    toggle(False)
    root.protocol("WM_DELETE_WINDOW", close)
    poll()
    root.mainloop()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--run", choices=["all", "1", "2", "3", "4", "5"])
    parser.add_argument("--no-emulator", action="store_true")
    args = parser.parse_args()
    if args.run:
        indices = range(5) if args.run == "all" else [int(args.run) - 1]
        path, result = Run(indices, not args.no_emulator).save(lambda _: None)
        print(result, path)
        sys.exit(result != "pass")
    gui()
