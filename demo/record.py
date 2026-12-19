"""Capture the browser, xterm.js and ADB streams without recording the Windows desktop."""
import asyncio
from datetime import datetime
import json
from pathlib import Path
import re
import sys
import time

import cv2
import numpy as np
from PIL import Image

from park import COMPOSE, HIDDEN, ROOT, Failure, check, command
from swagger import MODULES, Swagger, chromium_args

sys.path.insert(0, str(Path(__file__).parent / ".venv"))
from playwright.async_api import async_playwright

OUT = ROOT / "evidence"
SIZE = (1280, 720)
FPS = 8
TITLES = ["Argon2id", "JWT", "TLS", "RBAC", "QR"]
LABELS = {"pass": "ĐẠT", "fail": "LỖI", "stop": "ĐÃ DỪNG"}
CLEAR = "\x1b[2J\x1b[H"


class Live:
    """Browser operations run on the asyncio loop, test steps on a worker thread."""

    def __init__(self, run):
        self.run = run
        self.loop = asyncio.get_running_loop()
        self.mode = "terminal"
        self.image = None
        self.logs = None
        self.started = time.monotonic()
        self.revision = 0

    def call(self, coro):
        return asyncio.run_coroutine_threadsafe(coro, self.loop).result(timeout=55)

    async def setup(self, browser):
        self.console = await browser.new_page(viewport={"width": 1280, "height": 720})
        await self.console.set_content('<body style="background:#0c1420;margin:10px"><div id="term"></div></body>')
        await self.console.add_style_tag(path=MODULES / "@xterm/xterm/css/xterm.css")
        await self.console.add_script_tag(path=MODULES / "@xterm/xterm/lib/xterm.js")
        await self.console.evaluate("""() => {
            window.term = new Terminal({fontFamily:'Consolas, monospace',fontSize:18,
                cols:124,rows:32,convertEol:true,scrollback:0,
                theme:{background:'#0c1420',foreground:'#e5ecf5',cyan:'#79d9ff',green:'#71f7bf',yellow:'#ffd080'}});
            term.open(document.querySelector('#term'));
        }""")
        self.page = await browser.new_page(viewport={"width":1280, "height":520})
        self.swagger = Swagger(self.page)
        await self.write("ATBM  /  park-evidence   •   " + datetime.now().astimezone().isoformat(timespec="seconds"), 36)

    async def change(self, mode):
        if mode != self.mode:
            cols, rows = {"swagger": (122, 8), "terminal": (122, 31), "android": (89, 31)}[mode]
            await self.console.evaluate("([x,y]) => {term.resize(x,y); term.scrollToBottom()}", [cols, rows])
            self.mode = mode
            self.revision += 1

    async def write(self, text, color=0):
        await self.console.evaluate("s => new Promise(ok => term.write(s,()=>{term.scrollToBottom();ok()}))",
                                    f"\x1b[{color}m{text.rstrip()}\x1b[0m\n")
        self.revision += 1

    def terminal(self, text, color=0):
        self.call(self.write(text, color))

    def mode_to(self, mode):
        self.call(self.change(mode))

    def probe(self, text):
        self.mode_to("terminal")
        self.terminal(CLEAR + "Python ssl / http.client   >   " + text, 36)

    def ca_comparison(self):
        self.mode_to("terminal")
        self.terminal(CLEAR + "03   /   TLS      •      Đối chứng chứng chỉ trên cùng địa chỉ IP", 36)
        self.terminal("\n1   Kiểm tra máy chủ thử nghiệm   •   10.0.2.2:18444   •   GET /api/v1/health\n", 36)

    def sql(self, query, raw):
        self.mode_to("terminal")
        # Keep the SQL output associated with the exact rows checked, masking digests on screen.
        def mask(text):
            text = re.sub(r"(?<![a-f0-9])[a-f0-9]{64}(?![a-f0-9])", lambda m:m[0][:20]+"…", text)
            return re.sub(r"(\$argon2id\$[^$]+\$[^$]+\$)([^$]+)\$(\S+)",
                          lambda m:m[1]+m[2][:12]+"…$"+m[3][:16]+"…", text)
        self.terminal("\npark=> " + mask(query) + ";", 36)
        self.terminal(mask(raw))
        self.run.wait(.8)

    def execute(self, path, token, body, idem):
        self.run.tick()
        role = self.swagger.roles.get(token, "")
        self.mode_to("swagger")
        self.terminal(f"\n{role}   {'POST' if body is not None else 'GET'}  /api/v1{path}", 36)
        try:
            return self.call(self.swagger.execute(path, token, body, idem))
        except Exception as exc:
            if isinstance(exc, Failure):
                raise
            raise Failure(f"Swagger {path}  •  {type(exc).__name__}  •  {self.swagger.step}") from exc

    async def follow(self):
        container = await asyncio.to_thread(command, [*COMPOSE, "ps", "-q", "nginx"],
                                            "Không tìm thấy Nginx demo.")
        check(re.fullmatch("[0-9a-f]{12,64}", container), "Không tìm thấy Nginx demo.")
        self.logs = await asyncio.create_subprocess_exec(
            "docker", "logs", "--tail=0", "-f", container,
            cwd=ROOT, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.STDOUT, creationflags=HIDDEN)
        self.log_task = asyncio.create_task(self.read_logs())
        await self.write("$ docker logs --tail=0 -f " + container[:12] + "   # nginx", 36)

    async def read_logs(self):
        async for line in self.logs.stdout:
            # Project only timestamp, method/path (without query), protocol and HTTP result.
            m = re.search(rb'\[([^\]]+)\] "(GET|POST) (/api/v1/[\w/-]+)(?:\?[^ ]*)? (HTTP/[\d.]+)" (\d+) (\d+)', line)
            if m:
                stamp, method, path, version, status, size = (x.decode() for x in m.groups())
                await self.write(f"nginx | {stamp[12:20]} UTC   {method} {path} {version}  {status}  {size} B", 33)

    def event(self, index, state, title, detail):
        item = dict(seconds=round(time.monotonic()-self.started, 2), section=max(0, index+1),
                    state=state, title=title, detail=detail)
        self.log.write(json.dumps(item, ensure_ascii=False) + "\n")
        self.log.flush()
        if state in ("pass", "fail", "stop", "start"):
            self.mode_to("terminal")
        color = {"pass":32, "fail":91, "start":36, "stop":33}.get(state, 0)
        prefix = LABELS.get(state, "")
        self.terminal(f"{prefix}  {title}  |  {detail}".strip(), color)

    async def frame(self):
        mode = self.mode
        rev = self.revision
        w, h = {"swagger": (1280, 200), "terminal": SIZE, "android": (944, 720)}[mode]
        if self.image is None or rev != self.image_rev:
            self.image = await capture(self.console, clip=dict(x=0, y=0, width=w, height=h))
            self.image_rev = rev
        if mode == "swagger":
            return np.vstack([await capture(self.page), self.image])
        if mode == "android":
            phone = self.run.phone
            if phone is not None:
                return np.hstack([self.image, cv2.resize(phone, (336, 720), interpolation=cv2.INTER_AREA)])
            return np.hstack([self.image, np.zeros((720, 336, 3), np.uint8)])
        return self.image

    async def record(self, writer, preview):
        self.started = time.monotonic()
        count = 0
        work = asyncio.create_task(asyncio.to_thread(self.run.run, self))
        try:
            while True:
                frame = await self.frame()
                elapsed = time.monotonic() - self.started
                preview(Image.fromarray(cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)))
                while count <= int(elapsed * FPS):
                    writer.write(frame)
                    count += 1
                if work.done():
                    return await work, count
                await asyncio.sleep(max(0, self.started + count/FPS - time.monotonic()))
        finally:
            self.run.stop.set()
            if self.logs:
                self.log_task.cancel()
                if self.logs.returncode is None:
                    self.logs.terminate()
                    await self.logs.wait()


async def capture(page, **kwargs):
    data = await page.screenshot(type="jpeg", quality=92, timeout=12000, **kwargs)
    return cv2.imdecode(np.frombuffer(data, np.uint8), cv2.IMREAD_COLOR)


async def record(run, preview):
    started = datetime.now().astimezone()
    folder = OUT / started.strftime("%Y-%m-%d_%H-%M-%S_%f")
    folder.mkdir(parents=True)
    path = str(folder / "demo.mp4")
    async with async_playwright() as pw:
        browser = await pw.chromium.launch(channel="msedge", args=chromium_args())
        live = Live(run)
        await live.setup(browser)
        writer = cv2.VideoWriter(path, cv2.CAP_MSMF, cv2.VideoWriter_fourcc(*"H264"), FPS, SIZE)
        if not writer.isOpened():
            writer = cv2.VideoWriter(path, cv2.VideoWriter_fourcc(*"mp4v"), FPS, SIZE)
        check(writer.isOpened(), "Không mở được bộ ghi MP4.")
        try:
            with (folder / "steps.jsonl").open("w", encoding="utf-8") as live.log:
                result, count = await live.record(writer, preview)
        finally:
            writer.release()
            await browser.close()
    cap = cv2.VideoCapture(path)
    try:
        check(cap.isOpened() and cap.read()[0] and cap.get(cv2.CAP_PROP_FRAME_COUNT) >= count - 2,
              "Không đọc lại được MP4. Vẫn có nhật ký trong evidence.")
    finally:
        cap.release()
    summary = dict(start=started.isoformat(), android=run.mobile, result=result, checks=run.results)
    if run.candidate:
        ca = run.candidate
        summary["candidate"] = dict(sha256=ca.digest, api=ca.api, android=ca.android)
    (folder / "result.json").write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    return folder, result
