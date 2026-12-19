"""Browser to API smoke test limited to the isolated park-evidence project."""

from datetime import date, timedelta
from uuid import uuid4
from test_portal import sync_playwright, chromium_args
from park import account, api
from swagger import ORIGIN


def run():
    suffix = uuid4().hex[:12]
    login = dict(email="pos-" + suffix + "@example.com", password=uuid4().hex)
    api("/auth/register", body=dict(**login, full_name="Khách POS"), expected=201)
    token = api("/auth/login", body=login)["access_token"]
    with sync_playwright() as pw:
        browser = pw.chromium.launch(
            channel="msedge", headless=True, args=chromium_args()
        )

        def signin(email, role):
            page = browser.new_page()
            page.set_default_timeout(25000)
            page.on("dialog", lambda dialog: dialog.accept())
            page.goto(ORIGIN)
            page.fill("[name=email]", email + "@park.local")
            page.fill("[name=password]", account(role)["password"])
            page.get_by_role("button", name="Đăng nhập").click()
            page.get_by_text("Trực tuyến", exact=False).wait_for()
            return page

        pos = signin("admin", "ADMIN")
        pos.locator("nav").get_by_role("button", name="Quầy POS").click()
        pos.fill("[name=q]", login["email"])
        pos.get_by_role("button", name="Tìm khách").click()
        pos.get_by_role("button", name="Chọn", exact=True).click()
        with pos.expect_response("**/staff/pos/topup") as response:
            pos.get_by_role("button", name="Nạp tiền mặt vào ví").click()
        assert response.value.status == 200
        assert api("/wallet", token)["balance"] == 100000
        pos.locator("input[type=number]").first.fill("2")
        with pos.expect_response("**/staff/pos/orders") as response:
            pos.get_by_role("button", name="Bán vé", exact=False).click()
        assert response.value.status == 201
        tickets = api("/tickets", token)
        assert len(tickets) == 2 and tickets[0]["order_id"] == tickets[1]["order_id"]
        print("POS -> wallet, cart and order OK")
        admin = signin("admin", "ADMIN")
        admin.locator("nav").get_by_role("button", name="Thanh toán").click()
        admin.get_by_role("heading", name="Đối soát chuyển khoản").wait_for()
        channels = api("/payments/channels", token)
        channel = next(
            c for c in channels if c["provider"] == "MOMO" and c["simulation_enabled"]
        )
        data = api(
            "/payments/intents",
            token,
            dict(channel_id=channel["id"], purpose="WALLET_TOPUP", amount=30000),
            201,
            True,
        )
        assert data["simulated"]
        line = admin.locator("tr").filter(has_text=data["reference_code"])
        with admin.expect_response("**/simulate-webhook") as callback:
            line.get_by_role("button", name="Giả lập").click()
        assert callback.value.status == 200
        assert api("/wallet", token)["balance"] == 130000
        print("SSE -> signed simulated payment OK")
        admin.locator("nav").get_by_role("button", name="Tài khoản").click()
        admin.get_by_role("button", name="Thêm mới").click()
        admin.fill("dialog [name=full_name]", "Staff " + suffix)
        admin.fill("dialog [name=email]", "staff-" + suffix + "@example.com")
        admin.fill("dialog [name=password]", uuid4().hex + "Aa1!")
        admin.select_option("dialog [name=role]", "STAFF")
        admin.select_option("dialog [name=assigned_station_type]", "GATE")
        with admin.expect_response("**/admin/users") as created:
            admin.locator("dialog").get_by_role("button", name="Xác nhận").click()
        assert (
            created.value.status == 201
            and created.value.json()["assigned_station_type"] == "GATE"
        )
        admin.get_by_placeholder("Tìm tên hoặc email").fill("Staff " + suffix)
        employee = admin.locator("tr").filter(has_text="Staff " + suffix)
        employee.get_by_role("button", name="Sửa").click()
        admin.select_option("dialog [name=assigned_station_type]", "COUNTER")
        with admin.expect_response(lambda r: r.request.method == "PATCH") as change:
            admin.locator("dialog").get_by_role("button", name="Xác nhận").click()
        assert (
            change.value.status == 200
            and change.value.json()["assigned_station_type"] == "COUNTER"
        )
        print("Staff -> GATE -> COUNTER OK")
        admin.locator("nav").get_by_role("button", name="Trò chơi").click()
        admin.get_by_role("button", name="Thêm mới").click()
        name = "Test " + suffix
        for k, v in dict(
            name=name, duration_minutes="10", capacity_per_run="20"
        ).items():
            admin.fill("dialog [name=" + k + "]", v)
        admin.locator("dialog").get_by_role("button", name="Xác nhận").click()
        if admin.get_by_placeholder("Lọc danh sách").count():
            admin.get_by_placeholder("Lọc danh sách").first.fill(name)
        ride = admin.locator("tr").filter(has_text=name)
        ride.get_by_role("button", name="Sinh lịch").click()
        first = date.fromisoformat(
            admin.locator("dialog [name=from_day]").input_value()
        )
        admin.fill("dialog [name=to_day]", (first + timedelta(days=1)).isoformat())
        with admin.expect_response("**/slots") as slots:
            admin.locator("dialog").get_by_role("button", name="Xác nhận").click()
        assert slots.value.status == 201
        assert len({s["start_at"][:10] for s in slots.value.json()}) == 2
        ride.get_by_role("button", name="Sửa").click()
        admin.locator("dialog select[name=status]").select_option("MAINTENANCE")
        admin.locator("dialog").get_by_role("button", name="Xác nhận").click()
        with admin.expect_response(lambda r: r.request.method == "PATCH") as patch:
            admin.get_by_role("button", name="Xác nhận hủy và hoàn tiền").click()
        assert patch.value.status == 200
        print("Catalog -> slots -> impact -> maintenance OK")
        browser.close()


if __name__ == "__main__":
    run()
