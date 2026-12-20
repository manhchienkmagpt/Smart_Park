"""Luồng nghiệp vụ đầy đủ: nạp ví → mua vé → check-in → đặt lịch/xếp hàng → quét lượt chơi → check-out."""

from tests.helpers import (
    account,
    buy_ticket,
    create_ride,
    create_ticket_type,
    idem,
    scan,
)

API = "/api/v1"


async def test_full_visit_flow(client):
    visitor = await account(client)
    staff = await account(client, role="STAFF", station="GATE")
    type_id = await create_ticket_type(price=200_000)
    ride_id, slot_id = await create_ride(price=30_000, slot_in_minutes=10)

    operator = await account(client, role="STAFF", station="RIDE", ride=ride_id)
    # Nạp ví giả lập
    r = await client.post(
        f"{API}/wallet/topup", json={"amount": 500_000}, headers={**visitor.headers, **idem()}
    )
    assert r.status_code == 200 and r.json()["balance_after"] == 500_000

    # Mua vé (client cố gửi giá 1đ → bị bỏ qua, server tính giá)
    r = await client.post(
        f"{API}/tickets/purchase",
        json={"ticket_type_id": type_id, "visit_date": _today(), "quantity": 1, "price": 1},
        headers={**visitor.headers, **idem()},
    )
    assert r.status_code == 201, r.text
    ticket = r.json()[0]
    assert ticket["price_paid"] == 200_000 and ticket["status"] == "ISSUED"
    assert (await client.get(f"{API}/wallet", headers=visitor.headers)).json()["balance"] == 300_000

    # Chưa check-in → không được xếp hàng
    r = await client.post(
        f"{API}/queue", json={"ride_id": ride_id}, headers={**visitor.headers, **idem()}
    )
    assert r.status_code == 409 and r.json()["error"]["code"] == "NOT_CHECKED_IN"

    # Check-in bằng QR
    qr = (await client.get(f"{API}/tickets/{ticket['id']}/qr", headers=visitor.headers)).json()
    assert qr["qr_token"].startswith("PK1.") and 0 < qr["ttl_seconds"] <= 60
    res = await scan(client, staff, qr["qr_token"], "CHECK_IN")
    assert res["accepted"] is True, res
    assert res["holder_name"].endswith("Test")

    # Đặt lịch (trừ phí trò chơi)
    r = await client.post(
        f"{API}/bookings", json={"slot_id": slot_id}, headers={**visitor.headers, **idem()}
    )
    assert r.status_code == 201, r.text
    booking = r.json()
    assert (await client.get(f"{API}/wallet", headers=visitor.headers)).json()["balance"] == 270_000

    # Quét QR lượt đặt tại trò chơi
    bqr = (await client.get(f"{API}/bookings/{booking['id']}/qr", headers=visitor.headers)).json()
    res = await scan(client, operator, bqr["qr_token"], "RIDE", ride_id)
    assert res["accepted"] is True, res

    # Xếp hàng ảo → nhân viên gọi lượt → quét QR hàng đợi
    r = await client.post(
        f"{API}/queue", json={"ride_id": ride_id}, headers={**visitor.headers, **idem()}
    )
    assert r.status_code == 201, r.text
    entry = r.json()
    assert entry["position"] == 1 and entry["estimated_wait_minutes"] == 7
    r = await client.get(f"{API}/queue/{entry['id']}/qr", headers=visitor.headers)
    assert r.status_code == 409  # chưa được gọi
    r = await client.post(f"{API}/staff/rides/{ride_id}/call-next", headers=operator.headers)
    assert r.status_code == 200 and len(r.json()["called"]) == 1
    qqr = (await client.get(f"{API}/queue/{entry['id']}/qr", headers=visitor.headers)).json()
    res = await scan(client, operator, qqr["qr_token"], "RIDE", ride_id)
    assert res["accepted"] is True, res

    # Sau khi check-in 1 lần: không cấp lại QR cổng và không hỗ trợ check-out/ra tạm
    qr_after = await client.get(f"{API}/tickets/{ticket['id']}/qr", headers=visitor.headers)
    assert qr_after.status_code == 409
    bad_checkout = await client.post(
        f"{API}/staff/scan",
        json={"qr_token": qr["qr_token"], "action": "CHECK_OUT"},
        headers=staff.headers,
    )
    assert bad_checkout.status_code == 422
    t = (await client.get(f"{API}/tickets/{ticket['id']}", headers=visitor.headers)).json()
    assert t["status"] == "CHECKED_IN"

    # Lịch sử giao dịch đầy đủ, mới nhất trước
    txs = (await client.get(f"{API}/wallet/transactions", headers=visitor.headers)).json()
    assert [tx["type"] for tx in txs] == ["PAYMENT", "PAYMENT", "PAYMENT", "TOPUP"]


async def test_cancel_future_ticket_refunds(client):
    from datetime import timedelta

    from app.core.timeutil import park_today

    visitor = await account(client, balance=300_000)
    type_id = await create_ticket_type(price=100_000)
    r = await client.post(
        f"{API}/tickets/purchase",
        json={
            "ticket_type_id": type_id,
            "quantity": 2,
            "visit_date": (park_today() + timedelta(days=3)).isoformat(),
        },
        headers={**visitor.headers, **idem()},
    )
    assert r.status_code == 201
    tid = r.json()[0]["id"]
    r = await client.post(f"{API}/tickets/{tid}/cancel", headers=visitor.headers)
    assert r.status_code == 200 and r.json()["status"] == "CANCELLED"
    assert (await client.get(f"{API}/wallet", headers=visitor.headers)).json()["balance"] == 200_000
    # QR không cấp cho vé ngày khác
    tid2 = r.json()["id"] + 1
    assert (await client.get(f"{API}/tickets/{tid2}/qr", headers=visitor.headers)).status_code == 409


async def test_admin_manages_catalog_and_roles(client):
    admin = await account(client, role="ADMIN")
    visitor = await account(client)
    r = await client.post(
        f"{API}/admin/rides",
        headers=admin.headers,
        json={
            "name": "Tháp Rơi Tự do",
            "duration_minutes": 3,
            "capacity_per_run": 12,
            "price": 25000,
            "image_url": "https://picsum.photos/seed/drop/800/500",
        },
    )
    assert r.status_code == 201, r.text
    ride_id = r.json()["id"]
    from datetime import timedelta

    from app.core.timeutil import park_today

    r = await client.post(
        f"{API}/admin/rides/{ride_id}/slots",
        headers=admin.headers,
        json={
            "day": (park_today() + timedelta(days=1)).isoformat(),
            "start_time": "09:00",
            "end_time": "10:00",
            "interval_minutes": 30,
            "capacity": 6,
        },
    )
    assert r.status_code == 201 and len(r.json()) == 2
    r = await client.put(
        f"{API}/admin/schedules/{(park_today() + timedelta(days=2)).isoformat()}",
        headers=admin.headers,
        json={"open_time": "09:00", "close_time": "18:00", "is_closed": True, "note": "Bảo trì"},
    )
    assert r.status_code == 200 and r.json()["is_closed"] is True

    # Cấp quyền STAFF → phiên cũ của người đó bị thu hồi
    r = await client.patch(
        f"{API}/admin/users/{visitor.id}", headers=admin.headers, json={"role": "STAFF"}
    )
    assert r.status_code == 200 and r.json()["role"] == "STAFF"
    assert (await client.get(f"{API}/users/me", headers=visitor.headers)).status_code == 401
    # Không tự hạ quyền
    r = await client.patch(
        f"{API}/admin/users/{admin.id}", headers=admin.headers, json={"role": "VISITOR"}
    )
    assert r.status_code == 409
    logs = (await client.get(f"{API}/admin/audit-logs?action=ROLE_CHANGED", headers=admin.headers)).json()
    assert len(logs) == 1 and logs[0]["detail"]["new"] == "STAFF"
    assert (await client.get(f"{API}/admin/stats", headers=admin.headers)).status_code == 200


def _today() -> str:
    from app.core.timeutil import park_today

    return park_today().isoformat()


async def test_buy_ticket_helper_and_list(client):
    visitor = await account(client, balance=1_000_000)
    type_id = await create_ticket_type()
    await buy_ticket(client, visitor, type_id, quantity=3)
    tickets = (await client.get(f"{API}/tickets", headers=visitor.headers)).json()
    assert len(tickets) == 3
