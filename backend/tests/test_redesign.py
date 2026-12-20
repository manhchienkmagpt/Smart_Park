import asyncio
import json
import re
from binascii import crc_hqx
from datetime import timedelta

from app.core.database import SessionLocal
from app.core.timeutil import park_today, utcnow
from app.models import PaymentChannel, PaymentIntent, QueueEntry, TicketType
from app.services import events, mailer, sweeper
from app.services.gateways import signature

from tests.helpers import (
    account,
    buy_ticket,
    create_ride,
    create_ticket_type,
    idem,
    scan,
)

A = "/api/v1"


async def post(client, user, path, body=None, code=200, key=None):
    r = await client.post(A + path, json=body, headers={**user.headers, **(key or idem())})
    assert r.status_code == code, r.text
    return r.json()


async def test_cart_group_gate_and_quota(client):
    a = await account(client, "ADMIN")
    u = await account(client, balance=3000000)
    gate = await account(client, "STAFF", station="GATE")
    first = await create_ticket_type()
    second = await create_ticket_type()
    day = str(park_today())
    r = await client.put(
        A + "/admin/schedules/" + day,
        headers=a.headers,
        json=dict(open_time="00:00", close_time="23:59", daily_capacity=2),
    )
    assert r.status_code == 200, r.text
    cart = dict(visit_date=day, items=[dict(ticket_type_id=tid, quantity=1) for tid in (first, second)])
    results = await asyncio.gather(
        *(
            client.post(A + "/tickets/purchase", json=cart, headers={**u.headers, **idem()})
            for _ in range(2)
        )
    )
    assert sorted(r.status_code for r in results) == [201, 409]
    tickets = next(r.json() for r in results if r.status_code == 201)
    assert tickets[0]["order_id"] == tickets[1]["order_id"]
    ids = [t["id"] for t in tickets]
    token = (await post(client, u, "/tickets/batch-qr", {"ticket_ids": ids}))["qr_token"]
    assert (await scan(client, gate, token, "CHECK_IN"))["detail"]["party_size"] == 2
    assert (await scan(client, gate, token, "CHECK_IN"))["code"] == "REPLAY"
    # Vé đã check-in 1 lần không thể xuất QR cổng lại nữa
    again = await client.post(
        A + "/tickets/batch-qr", json={"ticket_ids": ids}, headers=u.headers
    )
    assert again.status_code == 409
    history = (
        await client.get(A + f"/staff/tickets/lookup?ticket_id={ids[0]}", headers=gate.headers)
    ).json()
    assert [l["action"] for l in history["gate_logs"]] == ["CHECK_IN"]
    stats = (await client.get(A + "/admin/stats", headers=a.headers)).json()
    assert stats["visitors_today"] == 2 and stats["visitors_in_park_now"] == 2


async def test_pos_incident_and_station(client):
    a = await account(client, "ADMIN")
    u = await account(client)
    counter = await account(client, "STAFF", station="COUNTER")
    staff = await account(client, "STAFF")
    top = dict(amount=10000, user_id=u.id)
    await post(client, staff, "/staff/pos/topup", top, 403)
    await post(client, counter, "/staff/pos/topup", top)
    day = str(park_today())
    await post(
        client,
        counter,
        "/staff/pos/orders",
        dict(user_id=u.id, visit_date=day, ticket_type_id=await create_ticket_type(), quantity=1),
        201,
    )
    path = A + "/admin/schedules/" + day
    preview = (await client.get(path + "/impact", headers=a.headers)).json()
    assert preview["refund_amount"] == 200000
    change = dict(open_time="08:00", close_time="22:00", is_closed=True)
    assert (await client.put(path, headers=a.headers, json=change)).status_code == 409
    r = await client.put(
        path,
        headers=a.headers,
        json=dict(**change, cancel_and_refund=True, impact_token=preview["impact_token"]),
    )
    assert r.status_code == 200, r.text
    assert (await client.get(A + "/wallet", headers=u.headers)).json()["balance"] == 210000
    assert (await client.get(A + "/admin/stats", headers=a.headers)).json()["revenue_today"] == 0


async def test_vip_and_expiry(client):
    a = await account(client, "ADMIN")
    u = await account(client, balance=1000000)
    rid, slot_id = await create_ride(price=50000, requires_booking=False)
    free_rid, _ = await create_ride(price=0, requires_booking=False)
    ride_staff = await account(client, "STAFF", station="RIDE", ride=rid)
    other_staff = await account(client, "STAFF", station="GATE")
    tt = await create_ticket_type()
    async with SessionLocal() as db:
        (await db.get(TicketType, tt)).fast_pass_quota = 3
        await db.commit()
    t = (await buy_ticket(client, u, tt))[0]
    token = (await client.get(A + f"/tickets/{t['id']}/qr", headers=u.headers)).json()["qr_token"]
    await scan(client, a, token, "CHECK_IN")

    # Trò không yêu cầu đặt lịch -> từ chối booking; trò miễn phí không cần mua lượt QR
    r_no_book = await client.post(
        A + "/bookings", json={"slot_id": slot_id}, headers={**u.headers, **idem()}
    )
    assert r_no_book.status_code == 409 and r_no_book.json()["error"]["code"] == "NO_BOOKING_REQUIRED"
    r_free = await client.post(
        A + f"/rides/{free_rid}/walk-up", json={}, headers={**u.headers, **idem()}
    )
    assert r_free.status_code == 409 and r_free.json()["error"]["code"] == "FREE_RIDE"

    # Nhân viên chốt RIDE cập nhật mức độ đông khách; nhân viên chốt khác bị 403
    assert (
        await client.patch(
            A + f"/staff/rides/{rid}/crowd-level",
            json={"crowd_level": "HIGH"},
            headers=other_staff.headers,
        )
    ).status_code == 403
    crowd_ok = await client.patch(
        A + f"/staff/rides/{rid}/crowd-level",
        json={"crowd_level": "HIGH"},
        headers=ride_staff.headers,
    )
    assert crowd_ok.status_code == 200 and crowd_ok.json()["crowd_level"] == "HIGH"

    # Mua lượt chơi trực tiếp bằng VIP Fast-Pass rồi hủy -> hoàn lượt VIP
    e = await post(client, u, f"/rides/{rid}/walk-up", dict(use_vip_pass=True), 201)
    assert e["is_priority"] and e["price_paid"] == 0
    assert (await client.delete(A + f"/queue/{e['id']}", headers=u.headers)).status_code == 204
    assert (await client.get(A + "/tickets", headers=u.headers)).json()[0]["fast_pass_remaining"] == 3

    # Mua lượt chơi trực tiếp trả tiền: có hiệu lực cả ngày (không hết hạn sau 10 phút), hủy được hoàn ví
    walk = await post(client, u, f"/rides/{rid}/walk-up", {}, 201)
    assert walk["price_paid"] == 50000
    async with SessionLocal() as db:
        (await db.get(QueueEntry, walk["id"])).called_at = utcnow() - timedelta(minutes=11)
        await db.commit()
        await sweeper.sweep(db)
        assert (await db.get(QueueEntry, walk["id"])).status == "CALLED"
    # Vẫn lấy được QR trong ngày
    qr_walk = await client.get(A + f"/queue/{walk['id']}/qr", headers=u.headers)
    assert qr_walk.status_code == 200
    # Hủy trước khi chơi -> hoàn 50.000đ về ví
    assert (await client.delete(A + f"/queue/{walk['id']}", headers=u.headers)).status_code == 204
    assert (await client.get(A + "/wallet", headers=u.headers)).json()["balance"] == 800000


async def channel(client, a):
    secret = "a-long-webhook-secret"
    c = await post(
        client,
        a,
        "/admin/payment-channels",
        dict(
            provider="BANK_VIETQR",
            display_name="MB",
            account_name="TEST",
            account_number="0123456789",
            bank_bin="970422",
            is_active=True,
            webhook_secret=secret,
        ),
    )
    assert secret not in str(c)
    async with SessionLocal() as db:
        assert secret not in (await db.get(PaymentChannel, c["id"])).config_encrypted
    return c["id"], secret


async def test_webhook_and_late_reconciliation(client):
    a = await account(client, "ADMIN")
    u = await account(client)
    cid, secret = await channel(client, a)
    for late in [False, True]:
        i = await post(
            client,
            u,
            "/payments/intents",
            dict(channel_id=cid, purpose="WALLET_TOPUP", amount=12345),
            201,
        )
        qr = i["qr_payload"]
        assert int(qr[-4:], 16) == crc_hqx(qr[:-4].encode(), 0xFFFF)
        if late:
            async with SessionLocal() as db:
                (await db.get(PaymentIntent, i["id"])).expires_at = utcnow() - timedelta(seconds=1)
                await db.commit()
        raw = json.dumps(
            dict(
                reference_code=i["reference_code"],
                amount=12345,
                status="SUCCEEDED",
                external_tx_id=str(i["id"]),
            )
        )
        path = A + "/payments/webhooks/bank_vietqr"
        assert (await client.post(path, content=raw)).status_code == 401
        for _ in range(2):
            r = await client.post(path, content=raw, headers={"X-Signature": signature(secret, raw)})
            assert r.status_code == 200, r.text
            assert r.json()["status"] == ("REVIEW" if late else "SUCCEEDED")
    assert (await client.get(A + "/wallet", headers=u.headers)).json()["balance"] == 12345
    await post(client, a, f"/staff/payment-intents/{i['id']}/approve", dict(external_tx_id=str(i["id"])))
    assert (await client.get(A + "/wallet", headers=u.headers)).json()["balance"] == 24690


async def test_linked_and_replay(client):
    a = await account(client, "ADMIN")
    u = await account(client)
    cid, _ = await channel(client, a)

    def otp():
        return re.search(r"OTP ([0-9]{6})", mailer.OUTBOX[-1]["body"])[1]

    m = await post(
        client, u, "/payments/linked-methods", dict(provider="MOMO", account_number="0901234567")
    )
    assert "0901234567" not in str(m)
    await post(client, u, f"/payments/linked-methods/{m['id']}/verify", dict(otp=otp()))
    for lock in (True, False):
        i = await post(
            client,
            u,
            "/payments/intents",
            dict(
                channel_id=cid,
                purpose="TICKET_ORDER",
                linked_method_id=m["id"],
                order=dict(
                    visit_date=str(park_today()), ticket_type_id=await create_ticket_type(), quantity=1
                ),
            ),
            201,
        )
        path = f"/payments/intents/{i['id']}/confirm-linked"
        if lock:
            for _ in range(5):
                await post(client, u, path, dict(otp="000000" if otp() != "000000" else "999999"), 400)
            await post(client, u, path, dict(otp=otp()), 409)
        else:
            key = idem()
            for _ in range(2):
                await post(client, u, path, dict(otp=otp()), key=key)
    assert len((await client.get(A + "/tickets", headers=u.headers)).json()) == 1


async def test_events_and_web_session(client):
    assert (await client.get(A + "/events/stream")).status_code == 401
    u = await account(client, "ADMIN")
    h = {"X-Park-Web": "1"}
    r = await client.post(A + "/auth/web/login", json=dict(email=u.email, password=u.password), headers=h)
    assert "HttpOnly" in r.headers["set-cookie"] and "refresh_token" not in r.json()
    assert (await client.post(A + "/auth/web/refresh", headers=h)).status_code == 200
    q = asyncio.Queue(3)
    events.subscriptions[q] = (1, "VISITOR", None, None)
    try:
        async with SessionLocal() as db:
            events.emit(db, "OTHER", 2)
            events.emit(db, "QUEUE_CALLED", 1, 3)
            assert q.empty()
            await db.commit()
            assert q.get_nowait()["type"] == "QUEUE_CALLED" and q.empty()
    finally:
        events.subscriptions.pop(q)


async def test_hold_blocks_sale_then_releases_and_cutoff(client, monkeypatch):
    from datetime import time

    from app.core.config import settings
    from app.core.timeutil import park_datetime
    from app.services import ticket_service

    a = await account(client, "ADMIN")
    u = await account(client, balance=500000)
    cid, _ = await channel(client, a)
    day = park_today()
    await client.put(
        A + f"/admin/schedules/{day}",
        headers=a.headers,
        json=dict(open_time="08:00", close_time="22:00", daily_capacity=1),
    )
    cart = dict(visit_date=str(day), ticket_type_id=await create_ticket_type(), quantity=1)
    i = await post(
        client, u, "/payments/intents", dict(channel_id=cid, purpose="TICKET_ORDER", order=cart), 201
    )
    await post(client, u, "/tickets/purchase", cart, 409)
    async with SessionLocal() as db:
        (await db.get(PaymentIntent, i["id"])).expires_at = utcnow() - timedelta(seconds=1)
        await db.commit()
        await sweeper.sweep(db)
    monkeypatch.setattr(settings, "PARK_ENFORCE_OPENING_HOURS", True)
    monkeypatch.setattr(ticket_service, "utcnow", lambda: park_datetime(day, time(21, 30)))
    assert (await post(client, u, "/tickets/purchase", cart, 409))["error"]["code"] == "SALES_CLOSED"
    monkeypatch.setattr(settings, "PARK_ENFORCE_OPENING_HOURS", False)
    await client.put(
        A + f"/admin/schedules/{day}",
        headers=a.headers,
        json=dict(open_time="00:00", close_time="23:59:59", daily_capacity=1),
    )
    tickets = await post(client, u, "/tickets/purchase", cart, 201)
    rid, slot = await create_ride(price=20000)
    await post(client, u, "/bookings", dict(slot_id=slot), 201)
    await post(client, u, f"/tickets/{tickets[0]['id']}/cancel")
    assert (await client.get(A + "/bookings", headers=u.headers)).json()[0]["status"] == "CANCELLED"
    assert (await client.get(A + "/wallet", headers=u.headers)).json()["balance"] == 500000


async def test_station_revocation_and_scanner_scope(client):
    a = await account(client, "ADMIN")
    rid, _ = await create_ride()
    other, _ = await create_ride()
    op = await account(client, "STAFF", station="RIDE", ride=rid)
    await post(client, op, "/staff/scan", dict(qr_token="x", action="CHECK_IN"), 403)
    await post(client, op, f"/staff/rides/{other}/call-next", None, 403)
    assert (await client.get(A + f"/staff/rides/{rid}/board", headers=op.headers)).status_code == 200
    assert (
        await client.patch(
            A + f"/admin/users/{op.id}", headers=a.headers, json=dict(assigned_station_type="COUNTER")
        )
    ).status_code == 200
    assert (await client.get(A + f"/staff/rides/{rid}/board", headers=op.headers)).status_code == 401


async def test_vip_first_group_ride_maintenance(client):
    a = await account(client, "ADMIN")
    rid, _ = await create_ride(price=25000)
    paid = await create_ticket_type()
    vip = await create_ticket_type()
    async with SessionLocal() as db:
        (await db.get(TicketType, vip)).fast_pass_quota = 3
        await db.commit()
    users = []
    for tt in [paid, vip]:
        u = await account(client, balance=1000000)
        users.append(u)
        tickets = await buy_ticket(client, u, tt, 2)
        token = await post(client, u, "/tickets/batch-qr", dict(ticket_ids=[t["id"] for t in tickets]))
        await scan(client, a, token["qr_token"], "CHECK_IN")
        entry = await post(
            client, u, "/queue", dict(ride_id=rid, use_vip_pass=tt == vip, party_size=2), 201
        )
        assert entry["price_paid"] == (0 if tt == vip else 50000)
    called = await post(client, a, f"/staff/rides/{rid}/call-next")
    assert len(called["called"]) == 1 and called["called"][0]["is_priority"]
    path = A + f"/admin/rides/{rid}"
    impact = (await client.get(path + "/impact", headers=a.headers)).json()
    assert impact["refund_amount"] == 50000 and impact["vip_passes"] == 2
    r = await client.patch(
        path,
        json=dict(status="MAINTENANCE", cancel_and_refund=True, impact_token=impact["impact_token"]),
        headers=a.headers,
    )
    assert r.status_code == 200, r.text
    for user in users:
        assert (await client.get(A + "/wallet", headers=user.headers)).json()["balance"] == 600000
    assert all(
        t["fast_pass_remaining"] == 3
        for t in (await client.get(A + "/tickets", headers=users[1].headers)).json()
    )


async def test_simultaneous_approval_and_callback(client):
    admin = await account(client, "ADMIN")
    u = await account(client)
    cid, key = await channel(client, admin)
    i = await post(
        client, u, "/payments/intents", dict(channel_id=cid, purpose="WALLET_TOPUP", amount=25000), 201
    )
    raw = json.dumps(
        dict(
            reference_code=i["reference_code"], amount=25000, status="SUCCEEDED", external_tx_id="abc123"
        )
    )
    approval, callback = await asyncio.gather(
        client.post(
            A + f"/staff/payment-intents/{i['id']}/approve",
            json=dict(external_tx_id="abc123"),
            headers={**admin.headers, **idem()},
        ),
        client.post(
            A + "/payments/webhooks/bank_vietqr",
            content=raw,
            headers={"X-Signature": signature(key, raw)},
        ),
    )
    assert callback.status_code == 200 and approval.status_code in (200, 409)
    assert (await client.get(A + "/wallet", headers=u.headers)).json()["balance"] == 25000
