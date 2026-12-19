"""Drive the project's FastAPI Swagger UI. Only its static CDN assets are served locally."""
import asyncio
import base64
import hashlib
import json
import re
import subprocess
from pathlib import Path
from urllib.parse import urlsplit

from park import ARGON2_DEMO_PASSWORD, ROOT, HIDDEN, check

ORIGIN = "https://127.0.0.1:18443"
MODULES = ROOT / "demo/node_modules"


def chromium_args():
    # Trust exactly the public key in the local server certificate in this temporary browser.
    pub = subprocess.check_output(["openssl", "x509", "-pubkey", "-noout", "-in",
                                  ROOT / "infra/certs/server/server.crt"], creationflags=HIDDEN)
    der = base64.b64decode(b"".join(pub.splitlines()[1:-1]))
    pin = base64.b64encode(hashlib.sha256(der).digest()).decode()
    return ["--ignore-certificate-errors-spki-list=" + pin, "--disable-background-networking"]


async def static_assets(route):
    url = urlsplit(route.request.url)
    if url.hostname == "cdn.jsdelivr.net" and Path(url.path).name in {"swagger-ui-bundle.js", "swagger-ui.css"}:
        asset = MODULES / "swagger-ui-dist" / Path(url.path).name
        if asset.suffix == ".css":
            await route.fulfill(body=asset.read_bytes() + STYLE.encode(), content_type="text/css")
        else:
            await route.fulfill(path=asset)
    elif route.request.url.startswith(ORIGIN + "/api/") or route.request.url==ORIGIN+"/docs":
        await route.continue_()
    else:
        await route.abort()


# The raw fields remain in Swagger's own state. Only the displayed text is masked.
STYLE = """
body {margin:0}
.swagger-ui .opblock .opblock-summary {position:sticky;top:0;z-index:10;background:#eff6ff}
.swagger-ui .opblock-summary-path, .swagger-ui .opblock-summary-description {font-size:18px!important}
.swagger-ui .opblock-body .opblock-section-header {min-height:30px;padding:7px 18px}
.swagger-ui .opblock-body .opblock-section-request-body .opblock-description-wrapper {padding:8px 20px}
.swagger-ui .opblock-body textarea {min-height:138px!important;height:138px;font:18px/1.3 Consolas}
.swagger-ui .responses-wrapper .curl-command, .swagger-ui .curl-command,
.swagger-ui .responses-wrapper .request-url, .swagger-ui .response-control-media-type {display:none!important}
.swagger-ui .responses-inner {padding:6px 18px!important}
.swagger-ui .responses-inner pre, .swagger-ui .responses-inner pre * {font:17px/1.3 Consolas!important}
.swagger-ui .responses-inner .response-col_status {font-size:23px;font-weight:bold}
.swagger-ui .responses-inner .response-col_description pre {max-height:295px}
.swagger-ui .execute-wrapper {padding:8px 20px!important}
.swagger-ui button:focus {outline:3px solid #fba529;outline-offset:3px}
.opblock:has([data-path^="/api/v1/auth/"]) textarea,
.opblock:has([data-path="/api/v1/staff/scan"]) textarea {color:transparent!important;caret-color:transparent}
.opblock textarea::selection {color:transparent!important}
.opblock:has([data-path^="/api/v1/auth/"]) pre:not(.redacted),
.opblock:has([data-path$="/qr"]) pre:not(.redacted),
.opblock:has([data-path="/api/v1/staff/scan"]) pre:not(.redacted) {visibility:hidden!important}
.private .masked-input {position:absolute;pointer-events:none;white-space:pre-wrap;
    padding:10px;font:18px/1.3 Consolas;color:#233456;z-index:3}
"""

class Swagger:
    def __init__(self, page):
        self.page = page
        self.operation = None
        self.roles = {}
        self.aliases = {}

    async def open(self):
        page = self.page
        page.set_default_timeout(8000)
        await page.route("**/*", static_assets)
        await page.goto(ORIGIN + "/docs", wait_until="domcontentloaded")
        await page.locator(".opblock").first.wait_for()
        await page.evaluate("""() => {
          const dot = document.createElement("div");
          dot.style.cssText = "position:fixed;pointer-events:none;z-index:9999;border-radius:50%;width:22px;height:22px;background:#fba529ac;border:2px solid #b86d02;display:none";
          document.body.append(dot);
          document.addEventListener("mousemove", e => Object.assign(dot.style, {
            display:"block", left:(e.clientX-13)+"px", top:(e.clientY-13)+"px"}));
          document.addEventListener("click", () => dot.animate([{transform:"scale(2)"},{transform:"scale(1)"}],400),true);
        }""")
        await asyncio.sleep(0.8)

    async def click(self, locator):
        await locator.scroll_into_view_if_needed()
        box = await locator.bounding_box()
        check(box, "Swagger không hiển thị nút thao tác.")
        await self.page.mouse.move(box["x"] + box["width"] * .5, box["y"] + box["height"] * .5, steps=6)
        await asyncio.sleep(.3)
        await locator.click()

    def masked(self, body, path=None):
        result = dict(body)
        for field in ("password", "refresh_token", "qr_token", "access_token"):
            value = result.get(field)
            if field == "password" and path == "/auth/register" and value in (ARGON2_DEMO_PASSWORD, "12345678"):
                continue
            if field == "qr_token" and path == "/staff/scan" and value == "demo":
                continue
            if value:
                if value not in self.aliases:
                    tag = {"password": "Mật khẩu", "qr_token": "QR", "access_token": "JWT",
                           "refresh_token": "Refresh"}[field]
                    self.aliases[value] = f"[{tag} ẩn · {len(self.aliases)+1}]"
                result[field] = self.aliases[value]
        return json.dumps(result, ensure_ascii=False, indent=2)

    async def execute(self, path, token, body, idem):
        page = self.page
        self.step = "Mở /docs"
        if self.operation is None:
            await self.open()
        if self.operation and await self.operation.locator(".opblock-summary-control").get_attribute("aria-expanded") == "true":
            await self.operation.locator("pre.redacted").evaluate_all("els=>els.forEach(e=>e.classList.remove('redacted'))")
            await self.operation.locator(".opblock-summary-control").click()
        self.step = "Chọn endpoint"
        method = "post" if body is not None else "get"
        full_path = "/api/v1" + path
        pattern = re.sub(r"/\d+/qr$", "/{ticket_id}/qr", full_path)
        block = page.locator(".opblock-" + method).filter(
            has=page.locator(f'.opblock-summary-path[data-path="{pattern}"]')).first
        await page.evaluate("""token => {
          ui.authActions.logout(["HTTPBearer"]);
          if (token) ui.preauthorizeApiKey("HTTPBearer", token)
        }""", token)
        await block.evaluate("el => el.scrollIntoView({block:'center'})")
        await self.click(block.locator(".opblock-summary-control"))
        self.operation = block
        await block.evaluate("el => el.scrollIntoView({block:'start'})")
        private = bool(body and any(k in body for k in ("password", "refresh_token", "qr_token"))) or path.endswith("/qr")
        await block.evaluate("(el,flag) => el.classList.toggle('private',flag)", private)
        self.step = "Try it out"
        if not await block.locator(".try-out__btn.cancel").count():
            await self.click(block.locator(".try-out__btn:not(.reset)"))
        clear = block.locator("button.btn-clear")
        if await clear.count():
            await clear.click()
            await block.locator(".live-responses-table").wait_for(state="detached")
            await block.evaluate("el => el.scrollIntoView({block:'start'})")
        self.step = "Nhập dữ liệu"
        if idem:
            await block.locator('input[placeholder="idempotency-key" i]').fill(idem)
        if pattern != full_path:
            await block.locator('input[placeholder="ticket_id"]').fill(path.split("/")[2])
        if body is not None:
            area = block.locator("textarea.body-param__text")
            await area.fill(json.dumps(body, ensure_ascii=False, indent=2))
            if private:
                await area.evaluate("""(el,text) => {
                   const parent=el.parentNode; parent.style.position='relative';
                   parent.querySelector('.masked-input')?.remove();
                   const view=document.createElement('div');view.className="masked-input";
                   view.style.top=el.offsetTop+'px';view.style.left=el.offsetLeft+'px';
                   view.textContent=text; parent.append(view);
                }""", self.masked(body, path))
        self.step = "Execute"
        button = block.locator(".execute")
        await button.evaluate("el => el.scrollIntoView({block:'end'})")
        await asyncio.sleep(2.5 if path == "/auth/register" else .85)
        async with page.expect_response(lambda r: r.url.partition("?")[0] == ORIGIN + full_path and
                                       r.request.method.lower() == method, timeout=15000) as pending:
            await self.click(button)
        self.step = "Đọc kết quả"
        response = await pending.value
        data = await response.json()
        if path == "/auth/register":
            check(response.request.post_data_json == body, "Dữ liệu Swagger gửi đi khác mẫu đăng ký.")
        if token:
            check(response.request.headers.get("authorization") == "Bearer " + token,
                  "Swagger chưa gắn đúng phiên.")
        if path == "/auth/login" and response.status == 200:
            self.roles[data["access_token"]] = data["user"]["role"]
            self.aliases[data["refresh_token"]] = "[R1 · đã ẩn]"
        if path == "/auth/refresh" and response.status == 200:
            self.aliases[data["refresh_token"]] = "[R2 · đã ẩn]"
        row = block.locator(".live-responses-table tr.response").first
        await row.wait_for()
        status = await row.locator(".response-col_status").inner_text()
        check(str(response.status) in status, "Swagger chưa hiển thị đúng HTTP status.")
        if private:
            code = row.locator(".response-col_description pre").first
            await code.wait_for(state="attached")
            # Replace sensitive fields for the projector only, after reading the original response.
            await code.evaluate("""(el,text) => {
                el.textContent=text;el.classList.add("redacted");
            }""", self.masked(data))
        await row.evaluate("el => window.scrollBy(0, el.getBoundingClientRect().top - 114)")
        await asyncio.sleep(1.4)
        return response.status, data
