"""Mobile smoke test against the isolated demo, never live payment endpoints."""

from uuid import uuid4
from test_portal import sync_playwright, chromium_args
from park import account, api, ROOT
from swagger import ORIGIN


def run(engine="msedge"):
    login = dict(email="pwa-" + uuid4().hex[:12] + "@example.com", password=uuid4().hex)
    api("/auth/register", body=dict(**login, full_name="Khách iPhone"), expected=201)
    token = api("/auth/login", body=login)["access_token"]
    api("/wallet/topup", token, dict(amount=1000000), 200, True)
    with sync_playwright() as pw:
        b = (
            pw.webkit.launch()
            if engine == "webkit"
            else pw.chromium.launch(channel="msedge", args=chromium_args())
        )
        p = b.new_page(
            viewport=dict(width=375, height=812),
            has_touch=True,
            is_mobile=True,
            ignore_https_errors=engine == "webkit",
        )
        p.set_default_timeout(25000)
        errors = []
        p.on("pageerror", lambda e: errors.append(str(e)))
        p.on("dialog", lambda d: d.accept())
        p.on(
            "response",
            lambda r: (
                print(r.status, r.url.split("?")[0])
                if r.status >= 400 and "refresh" not in r.url
                else None
            ),
        )

        def click(label):
            p.get_by_role("button", name=label, exact=True).first.click()

        def signin(creds):
            p.goto(ORIGIN + "/app/")
            p.locator("[name=email]").wait_for()
            p.screenshot(path=str(ROOT / "evidence" / ("pwa-login-" + engine + ".png")))
            p.fill("[name=email]", creds["email"])
            p.fill("[name=password]", creds["password"])
            click("Đăng nhập")
            p.get_by_text("Trực tuyến", exact=False).wait_for()

        gate = None
        if engine == "msedge":
            gate = b.new_page(viewport=dict(width=375, height=812))
            gate.goto(ORIGIN + "/app/")
            for k, v in account("STAFF").items():
                gate.fill("[name=" + k + "]", v)
            gate.get_by_role("button", name="Đăng nhập").click()
            gate.locator("footer").get_by_role("button", name="Quét QR").click()
        signin(login)
        p.reload()
        p.get_by_text("Trò chơi nổi bật").wait_for()
        p.wait_for_timeout(700)
        assert p.evaluate("document.documentElement.scrollWidth<=innerWidth")
        p.screenshot(path=str(ROOT / "evidence" / ("pwa-" + engine + ".png")))
        for width in (320, 430, 375):
            p.set_viewport_size(dict(width=width, height=812))
            assert p.evaluate("document.documentElement.scrollWidth<=innerWidth")
        p.get_by_role("switch").click()
        p.locator("html[data-park=dark]").wait_for()
        p.screenshot(path=str(ROOT / "evidence" / ("pwa-dark-" + engine + ".png")))
        p.get_by_role("switch").click()
        click("Mua vé")
        p.locator("input.qty").first.fill("2")
        p.select_option("[name=method]", "wallet")
        p.locator("button.primary").first.click()
        p.get_by_text("Mua vé thành công").wait_for()
        click("Vé của tôi")
        p.get_by_role("checkbox").nth(0).check()
        p.get_by_role("checkbox").nth(1).check()
        p.get_by_text("QR nhóm", exact=False).click()
        p.locator("canvas").wait_for()
        if gate:
            # Feed the guest QR to the real jsQR decoder via a local canvas stream.
            image = p.locator("canvas").evaluate("el=>el.toDataURL()")
            gate.evaluate(
                """async url=>{
                const img=new Image();img.src=url;await img.decode();
                const canvas=document.createElement('canvas');canvas.width=canvas.height=576;
                const ctx=canvas.getContext('2d');ctx.imageSmoothingEnabled=false;
                navigator.mediaDevices.getUserMedia=async()=>{
                    const stream=canvas.captureStream(5);
                    const timer=setInterval(()=>{if(!stream.active)clearInterval(timer);else ctx.drawImage(img,0,0,576,576)},100)
                    return stream
                }
            }""",
                image,
            )
            with gate.expect_response("**/staff/scan") as scan:
                gate.locator("section").get_by_role("button", name="Quét QR").click()
            assert scan.value.json()["accepted"]
            print("Camera stream -> QR decoder -> batch check-in OK")
            gate.close()
        click("Đóng mã")
        click("Trò chơi")
        p.get_by_placeholder("Tìm trò chơi hoặc khu vực").fill("Tàu lượn")
        click("Đang mở")
        click("Chọn lượt")
        p.locator("[name=mode]").first.wait_for()
        click("Ví")
        p.locator("[name=method] option").nth(1).wait_for(state="attached")
        click("Chi tiêu")
        p.get_by_text("Lịch sử giao dịch").wait_for()
        click("Tài khoản")
        click("Đăng xuất")
        p.locator("[name=email]").wait_for()
        signin(account("STAFF"))
        p.locator("footer").get_by_role("button", name="Quét QR").click()
        p.get_by_text("Máy quét QR", exact=True).wait_for()
        assert not errors, errors
        print(
            engine,
            "mobile login, refresh, wallet order, group QR, rides, wallet, logout and gate OK",
        )
        b.close()


if __name__ == "__main__":
    import sys

    run(*sys.argv[1:])
