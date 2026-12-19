import asyncio
from tests.helpers import account, create_ride, create_ticket_type, idem
from app.core.timeutil import park_today

A = "/api/v1"
D = A + "/admin/settlement-account"
BANK = dict(bank_bin="970422", account_number="0000123456", account_name="TEST")


async def test_unique_destination_and_retirement(client):
    a = await account(client, "ADMIN")
    u = await account(client)
    assert (await client.put(D, headers=u.headers, json=BANK)).status_code == 403
    results = await asyncio.gather(
        *(client.put(D, headers=a.headers, json=BANK) for _ in range(2))
    )
    assert all(r.status_code == 200 for r in results)
    cid = results[0].json()["id"]
    assert results[1].json()["id"] == cid
    assert (
        len((await client.get(A + "/payments/methods", headers=u.headers)).json()) == 1
    )
    r = await client.post(
        A + "/payments/intents",
        headers={**u.headers, **idem()},
        json=dict(channel_id=cid, purpose="WALLET_TOPUP", amount=20000),
    )
    assert r.status_code == 201, r.text
    assert (
        await client.delete(D + f"?cid={cid}", headers=a.headers)
    ).status_code == 409
    assert (
        await client.put(
            D, headers=a.headers, json={**BANK, "account_number": "12345678"}
        )
    ).status_code == 409
    r = await client.post(
        A + f"/admin/payment-intents/{r.json()['id']}/simulate-webhook",
        headers=a.headers,
    )
    assert r.status_code == 200, r.text
    assert (
        await client.delete(D + f"?cid={cid}", headers=a.headers)
    ).status_code == 200
    assert not (await client.get(A + "/payments/methods", headers=u.headers)).json()
    archive = A + "/admin/settlement-archive"
    hidden = (await client.get(archive, headers=a.headers)).json()
    assert len(hidden) == 1 and BANK["account_number"] not in str(hidden)
    path = archive + "/" + str(hidden[0]["key"]) + "/restore"
    assert (await client.post(path, headers=a.headers)).status_code == 200
    assert not (await client.get(D, headers=a.headers)).json()["is_active"]
    assert (await client.put(D, headers=a.headers, json=BANK)).status_code == 200
    assert (await client.post(path, headers=a.headers)).status_code == 409


async def test_catalog_delete(client):
    a = await account(client, "ADMIN")
    s = await account(client, "STAFF")
    rid, sid = await create_ride()
    for resource in [
        f"slots/{sid}",
        f"rides/{rid}",
        f"ticket-types/{await create_ticket_type()}",
    ]:
        path = A + "/admin/" + resource
        assert (
            await client.delete(path + "?mode=delete", headers=s.headers)
        ).status_code == 403
        info = await client.get(path + "/delete-impact", headers=a.headers)
        assert info.json()["mode"] == "delete", info.text
        assert (
            await client.delete(path + "?mode=archive", headers=a.headers)
        ).status_code == 409
        r = await client.delete(path + "?mode=delete", headers=a.headers)
        assert r.status_code == 200, r.text
        assert (
            await client.get(path + "/delete-impact", headers=a.headers)
        ).status_code == 404


async def test_archive_user_restore(client):
    a = await account(client, "ADMIN")
    s = await account(client, "STAFF")
    path = A + "/admin/users/"
    assert (
        await client.delete(path + str(a.id) + "?mode=archive", headers=a.headers)
    ).status_code == 409
    r = await client.delete(path + str(s.id) + "?mode=archive", headers=a.headers)
    assert r.status_code == 200, r.text
    assert (await client.get(A + "/users/me", headers=s.headers)).status_code in (
        401,
        403,
    )
    assert all(
        x["id"] != s.id
        for x in (await client.get(A + "/admin/users", headers=a.headers)).json()
    )
    assert (await client.get(A + "/admin/archive", headers=a.headers)).json()[0][
        "key"
    ] == s.id
    assert (
        await client.post(A + f"/admin/archive/users/{s.id}/restore", headers=a.headers)
    ).status_code == 200


async def test_mobile_and_wallet_switch(client):
    a = await account(client, "ADMIN")
    u = await account(client, balance=1000000)
    r = await client.post(
        A + "/auth/mobile/login",
        headers={"X-Park-Web": "1"},
        json=dict(email=u.email, password=u.password),
    )
    assert (
        r.status_code == 200
        and "park_mobile" in r.cookies
        and "refresh_token" not in r.json()
    )
    path = A + "/admin/payment-methods/WALLET"
    assert (
        await client.patch(path, headers=a.headers, json={"enabled": False})
    ).status_code == 200
    order = dict(
        visit_date=str(park_today()),
        ticket_type_id=await create_ticket_type(),
        quantity=1,
    )
    assert (
        await client.post(
            A + "/tickets/purchase", headers={**u.headers, **idem()}, json=order
        )
    ).status_code == 409


async def test_delete_with_sales_and_holds(client):
    a = await account(client, "ADMIN")
    u = await account(client, balance=1000000)
    day = str(park_today())
    tid = await create_ticket_type()
    schedule = A + "/admin/schedules/" + day
    ticket = A + "/admin/ticket-types/" + str(tid)
    r = await client.put(
        schedule,
        headers=a.headers,
        json=dict(open_time="00:00", close_time="23:59", daily_capacity=10),
    )
    assert r.status_code == 200, r.text
    order = dict(visit_date=day, ticket_type_id=tid, quantity=1)
    cid = (await client.put(D, headers=a.headers, json=BANK)).json()["id"]
    intent = await client.post(
        A + "/payments/intents",
        headers={**u.headers, **idem()},
        json=dict(channel_id=cid, purpose="TICKET_ORDER", order=order),
    )
    assert intent.status_code == 201, intent.text
    for path in [schedule, ticket]:
        assert (await client.get(path + "/delete-impact", headers=a.headers)).json()[
            "blocked"
        ]
        assert (
            await client.delete(path + "?mode=archive", headers=a.headers)
        ).status_code == 409
    r = await client.post(
        A + f"/admin/payment-intents/{intent.json()['id']}/simulate-webhook",
        headers=a.headers,
    )
    assert r.status_code == 200, r.text
    for path in [schedule, ticket]:
        assert (
            await client.delete(path + "?mode=archive", headers=a.headers)
        ).status_code == 409
