"""Thanh toán trùng, chi vượt số dư, overbooking dưới tải đồng thời."""

import asyncio
import uuid

from app.core.database import SessionLocal
from app.models import Booking, RideSlot, Ticket, Wallet, WalletTransaction
from sqlalchemy import func, select

from tests.helpers import account, buy_ticket, create_ride, create_ticket_type, idem

API = "/api/v1"


def _today() -> str:
    from app.core.timeutil import park_today

    return park_today().isoformat()


async def _balance(uid: int) -> int:
    async with SessionLocal() as db:
        return (await db.get(Wallet, uid)).balance


async def test_same_idempotency_key_charges_once(client):
    visitor = await account(client, balance=1_000_000)
    type_id = await create_ticket_type(price=200_000)
    headers = {**visitor.headers, "Idempotency-Key": uuid.uuid4().hex}
    body = {"ticket_type_id": type_id, "visit_date": _today(), "quantity": 1}
    results = await asyncio.gather(
        *[client.post(f"{API}/tickets/purchase", json=body, headers=headers) for _ in range(5)]
    )
    assert all(r.status_code == 201 for r in results)
    assert len({r.json()[0]["id"] for r in results}) == 1  # cùng một kết quả
    assert await _balance(visitor.id) == 800_000
    async with SessionLocal() as db:
        assert await db.scalar(select(func.count()).select_from(Ticket)) == 1


async def test_idempotency_key_reuse_with_different_body(client):
    visitor = await account(client)
    headers = {**visitor.headers, "Idempotency-Key": "fixed-key-123456"}
    r1 = await client.post(f"{API}/wallet/topup", json={"amount": 50_000}, headers=headers)
    r2 = await client.post(f"{API}/wallet/topup", json={"amount": 50_000}, headers=headers)
    r3 = await client.post(f"{API}/wallet/topup", json={"amount": 90_000}, headers=headers)
    assert r1.status_code == r2.status_code == 200 and r1.json() == r2.json()
    assert r2.headers.get("idempotent-replayed") == "true"
    assert r3.status_code == 422
    assert await _balance(visitor.id) == 50_000


async def test_missing_idempotency_key_rejected(client):
    visitor = await account(client)
    r = await client.post(f"{API}/wallet/topup", json={"amount": 50_000}, headers=visitor.headers)
    assert r.status_code == 400


async def test_concurrent_spending_never_negative(client):
    visitor = await account(client, balance=500_000)
    type_id = await create_ticket_type(price=200_000)
    body = {"ticket_type_id": type_id, "visit_date": _today(), "quantity": 1}
    results = await asyncio.gather(
        *[
            client.post(f"{API}/tickets/purchase", json=body, headers={**visitor.headers, **idem()})
            for _ in range(10)
        ]
    )
    ok = [r for r in results if r.status_code == 201]
    rejected = [r for r in results if r.status_code == 409]
    assert len(ok) == 2 and len(rejected) == 8
    assert all(r.json()["error"]["code"] == "INSUFFICIENT_FUNDS" for r in rejected)
    assert await _balance(visitor.id) == 100_000
    async with SessionLocal() as db:
        ledger = await db.scalar(
            select(func.coalesce(func.sum(WalletTransaction.amount), 0)).where(
                WalletTransaction.user_id == visitor.id
            )
        )
    assert ledger == -400_000  # sổ cái khớp số dư


async def test_concurrent_booking_no_overbooking(client):
    type_id = await create_ticket_type(price=10_000)
    ride_id, slot_id = await create_ride(slot_capacity=5)
    visitors = [await account(client, balance=100_000) for _ in range(12)]
    for v in visitors:
        await buy_ticket(client, v, type_id)
    results = await asyncio.gather(
        *[
            client.post(f"{API}/bookings", json={"slot_id": slot_id}, headers={**v.headers, **idem()})
            for v in visitors
        ]
    )
    codes = sorted(r.status_code for r in results)
    assert codes.count(201) == 5 and codes.count(409) == 7
    async with SessionLocal() as db:
        slot = await db.get(RideSlot, slot_id)
        n = await db.scalar(
            select(func.count())
            .select_from(Booking)
            .where(Booking.slot_id == slot_id, Booking.status == "BOOKED")
        )
    assert slot.booked_count == 5 and n == 5


async def test_double_booking_same_slot_rejected(client):
    type_id = await create_ticket_type(price=10_000)
    _, slot_id = await create_ride()
    v = await account(client, balance=100_000)
    await buy_ticket(client, v, type_id)
    r1 = await client.post(f"{API}/bookings", json={"slot_id": slot_id}, headers={**v.headers, **idem()})
    r2 = await client.post(f"{API}/bookings", json={"slot_id": slot_id}, headers={**v.headers, **idem()})
    assert r1.status_code == 201 and r2.status_code == 409


async def test_concurrent_call_next_no_duplicates(client):
    from app.core.timeutil import utcnow
    from app.models import QueueEntry

    ride_id, _ = await create_ride(capacity_per_run=3)
    staff1 = await account(client, role="STAFF", station="RIDE", ride=ride_id)
    staff2 = await account(client, role="STAFF", station="RIDE", ride=ride_id)
    async with SessionLocal() as db:
        for _ in range(6):
            from tests.helpers import create_user

            uid, _ = await create_user()
            db.add(QueueEntry(ride_id=ride_id, user_id=uid, joined_at=utcnow()))
        await db.commit()
    r1, r2 = await asyncio.gather(
        client.post(f"{API}/staff/rides/{ride_id}/call-next", headers=staff1.headers),
        client.post(f"{API}/staff/rides/{ride_id}/call-next", headers=staff2.headers),
    )
    ids1 = {e["id"] for e in r1.json()["called"]}
    ids2 = {e["id"] for e in r2.json()["called"]}
    assert not ids1 & ids2 and len(ids1 | ids2) == 2


async def test_ledger_is_append_only(client):
    import pytest
    from sqlalchemy import text
    from sqlalchemy.exc import DBAPIError

    visitor = await account(client)
    await client.post(
        f"{API}/wallet/topup", json={"amount": 50_000}, headers={**visitor.headers, **idem()}
    )
    async with SessionLocal() as db:
        with pytest.raises(DBAPIError):
            await db.execute(text("UPDATE wallet_transactions SET amount = 999999999"))
        await db.rollback()
        with pytest.raises(DBAPIError):
            await db.execute(text("DELETE FROM wallet_transactions"))
