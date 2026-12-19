"""Read-only screen checks against the local HTTPS portal, using the demo Edge setup."""

import sys
from pathlib import Path

from park import ROOT
from swagger import chromium_args

sys.path.insert(0, str(Path(__file__).parent / ".venv"))
from playwright.sync_api import sync_playwright


def check_portal():
    env = dict(line.split("=", 1) for line in (ROOT / ".env").read_text().splitlines() if "=" in line)
    origin = "https://localhost:" + env.get("HTTPS_PORT", "443")
    with sync_playwright() as pw:
        browser = pw.chromium.launch(channel="msedge", headless=True, args=chromium_args())
        for role, screens in [
            (
                "admin",
                [
                    "Tổng quan",
                    "Tài khoản",
                    "Hạng vé",
                    "Trò chơi",
                    "Lịch mở cửa",
                    "Đơn hàng & vé",
                    "Thanh toán",
                    "Sổ giao dịch",
                    "Nhật ký",
                    "Quầy POS",
                    "Tra cứu vé",
                    "Điều phối",
                    "Đã lưu trữ",
                ],
            ),

            ("staff", ["Tra cứu vé"]),
        ]:
            page = browser.new_page()
            errors = []
            page.on("pageerror", lambda err: errors.append(str(err)))
            page.on(
                "response",
                lambda r: (
                    errors.append((r.status, r.url.split("?")[0]))
                    if r.status >= 400 and not r.url.endswith("/web/refresh")
                    else None
                ),
            )
            page.set_default_timeout(10000)
            response = page.goto(origin)
            assert "default-src 'self'" in response.headers["content-security-policy"]
            page.fill("[name=email]", role + "@park.local")
            page.fill(
                "[name=password]",
                env["SEED_ADMIN_PASSWORD" if role == "admin" else "SEED_STAFF_PASSWORD"],
            )
            page.get_by_role("button", name="Đăng nhập").click()
            page.get_by_text("Trực tuyến", exact=False).wait_for()
            for screen in screens:
                page.locator("nav").get_by_role("button", name=screen, exact=True).click()
                page.get_by_role("heading", level=1, name=screen, exact=True).wait_for()
                page.wait_for_timeout(350)
                if screen == "Tổng quan":
                    page.screenshot(path=str(ROOT / "evidence" / "portal.png"))
                if screen == "Quầy POS":
                    page.fill("[name=q]", "visitor@park.local")
                    page.get_by_role("button", name="Tìm khách").click()
                    page.get_by_role("button", name="Chọn", exact=True).click()
                    page.get_by_role("button", name="Nạp tiền mặt vào ví").wait_for()
            page.reload()
            page.get_by_text("Trực tuyến", exact=False).wait_for()
            page.wait_for_timeout(1300)
            page.get_by_role("button", name="Đăng xuất").click()
            page.locator("[name=email]").wait_for()
            assert not errors, errors
            print(role, len(screens), "ok")
            page.close()
        browser.close()


if __name__ == "__main__":
    (ROOT / "evidence").mkdir(exist_ok=True)
    check_portal()
