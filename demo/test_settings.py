"""Exercise destructive UI actions only on fixtures in the loopback demo."""

from uuid import uuid4
from test_portal import sync_playwright, chromium_args
from park import account
from swagger import ORIGIN


def run():
    with sync_playwright() as pw:
        b = pw.chromium.launch(channel="msedge", args=chromium_args())
        p = b.new_page()
        p.set_default_timeout(12000)
        p.on("dialog", lambda d: d.accept())
        p.goto(ORIGIN)
        for k, v in account("ADMIN").items():
            p.fill("[name=" + k + "]", v)

        def click(label):
            p.get_by_role("button", name=label, exact=True).first.click()

        click("Đăng nhập")
        p.get_by_text("Trực tuyến", exact=False).wait_for()
        with p.expect_response("**/admin/settlement-account") as cur:
            click("Thanh toán")
        assert cur.value.status == 200
        if cur.value.json() is None:
            click("Thêm tài khoản nhận tiền")
            p.fill("dialog [name=bank]", "MB")
            p.fill("dialog [name=account_number]", "00000123456")
            p.fill("dialog [name=account_name]", "TEST ONLY")
            click("Xem trước QR")
            click("Lưu thay đổi")
            p.get_by_text("TEST ONLY", exact=True).wait_for()
            click("Xóa tài khoản")
            p.get_by_text("Thêm tài khoản nhận tiền", exact=True).wait_for()
            print("Preview, destination and deletion OK")
        click("Hạng vé")
        click("Thêm mới")
        code = "T" + uuid4().hex[:6].upper()
        for k, v in dict(code=code, name=code, price="20000").items():
            p.fill("dialog [name=" + k + "]", v)
        click("Xác nhận")
        row = p.locator("tr").filter(has_text=code)
        row.get_by_role("button", name="Xóa").click()
        click("Hủy")
        row.get_by_role("button", name="Xóa").click()
        click("Xác nhận xóa")
        row.wait_for(state="detached")
        print("Catalog confirmation, cancel and permanent delete OK")
        b.close()


if __name__ == "__main__":
    run()
