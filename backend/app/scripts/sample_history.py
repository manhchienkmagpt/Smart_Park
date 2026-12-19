"""Explicit, atomic demo import. No network providers or OTP are involved."""

import asyncio
import json
import random
import sys
from collections import Counter, defaultdict
from datetime import time, timedelta

from sqlalchemy import insert, select, text

from app.core.database import SessionLocal
from app.core.security import hash_password
from app.core.timeutil import park_datetime, park_now
from app.models import (
    GateLog,
    PaymentChannel,
    PaymentIntent,
    QueueEntry,
    Ride,
    SeedExclusion,
    Ticket,
    TicketOrder,
    TicketType,
    User,
    Wallet,
    WalletTransaction,
)
from app.services.park_map import DEFAULTS

BATCH = "history:smart-park-v1"


async def ids(db, model, rows):
    return list(
        await db.scalars(
            insert(model).returning(model.id, sort_by_parameter_order=True), rows
        )
    )


async def run(accounts):
    rng = random.Random(20261219)
    async with SessionLocal.begin() as db:
        await db.execute(text("select pg_advisory_xact_lock(6121901)"))
        if await db.get(SeedExclusion, BATCH):
            print("Lô dữ liệu mẫu đã tồn tại.")
            return
        now = park_now()
        today = now.date()
        dates = [today - timedelta(days=n) for n in range(89, 0, -1)]
        first = park_datetime(dates[0], time(0))
        rides = {
            r.seed_name: r
            for r in await db.scalars(select(Ride).where(Ride.deleted_at.is_(None)))
            if r.seed_name in DEFAULTS
        }
        assert len(rides) == 15
        types = {
            t.code: t
            for t in await db.scalars(
                select(TicketType).where(
                    TicketType.is_active, TicketType.deleted_at.is_(None)
                )
            )
        }
        users = []
        for code, name, email, pwd, role, station in accounts:
            users.append(
                {
                    "sample_code": code,
                    "full_name": name,
                    "email": email,
                    "password_hash": await hash_password(pwd),
                    "role": role,
                    "assigned_station_type": (
                        "RIDE"
                        if station in rides
                        else {"Cổng": "GATE", "Quầy": "COUNTER"}.get(station)
                    ),
                    "assigned_ride_id": rides[station].id if station in rides else None,
                    "created_at": first,
                }
            )
        user_ids = await ids(db, User, users)
        people = [u for u, row in zip(user_ids, users) if row["role"] == "VISITOR"]
        gate = [
            u
            for u, row in zip(user_ids, users)
            if row["assigned_station_type"] == "GATE"
        ]
        assert len(people) == 500 and len(gate) == 3
        channels = {
            c.provider: c.id
            for c in await db.scalars(
                select(PaymentChannel).order_by(PaymentChannel.id)
            )
        }
        methods = {"VIETQR": "BANK_VIETQR", "MOMO_QR": "MOMO", "VNPAY_QR": "VNPAY"}
        pay_options = ["WALLET"] * 4 + [
            m for m, p in methods.items() if p in channels
        ] * 2
        counts = Counter(
            rng.choices(
                dates, weights=[1.8 if d.weekday() >= 5 else 1 for d in dates], k=4850
            )
        )
        counts[today] = 150
        visits = []
        orders = []
        intents = []
        intent_positions = []
        for day, num in sorted(counts.items()):
            for uid in rng.sample(people, num):
                t = rng.choices(
                    [types[k] for k in ("ADULT", "CHILD", "VIP")], [61, 25, 14]
                )[0]
                arrival = park_datetime(day, time(8)) + timedelta(
                    minutes=rng.randrange(330), seconds=rng.randrange(60)
                )
                if day == today:
                    midnight = park_datetime(day, time(0))
                    earliest = max(
                        midnight,
                        min(park_datetime(day, time(8)), now - timedelta(minutes=40)),
                    )
                    arrival = earliest + (now - earliest) * rng.uniform(0.02, 0.35)
                sale = max(
                    park_datetime(day, time(0)),
                    arrival - timedelta(minutes=rng.randrange(5, 45)),
                )
                method = rng.choice(pay_options)
                row = {
                    "user_id": uid,
                    "visit_date": day,
                    "total_amount": t.price,
                    "payment_method": method,
                    "created_at": sale,
                }
                if method != "WALLET":
                    seq = len(intents) + 1
                    intents.append(
                        {
                            "reference_code": f"DEMO-HIST-{seq:05d}",
                            "user_id": uid,
                            "purpose": "TICKET_ORDER",
                            "method": method,
                            "amount": t.price,
                            "channel_id": channels[methods[method]],
                            "status": "SUCCEEDED",
                            "simulated": True,
                            "held_qty": 0,
                            "order_payload": {
                                "items": [
                                    {
                                        "ticket_type_id": t.id,
                                        "quantity": 1,
                                        "price": t.price,
                                        "quota": t.fast_pass_quota,
                                    }
                                ]
                            },
                            "visit_date": day,
                            "created_at": sale - timedelta(seconds=30),
                            "completed_at": sale,
                            "expires_at": sale + timedelta(minutes=10),
                            "external_tx_id": f"DEMO-RECEIPT-{seq:05d}",
                        }
                    )
                    intent_positions.append(len(orders))
                orders.append(row)
                visits.append((uid, t, arrival, day))
        if intents:
            for idx, iid in zip(
                intent_positions, await ids(db, PaymentIntent, intents)
            ):
                orders[idx]["payment_intent_id"] = iid
        order_ids = await ids(db, TicketOrder, orders)
        tickets = []
        logs = []
        charges = defaultdict(list)
        for (uid, t, arrival, day), order, oid in zip(visits, orders, order_ids):
            departure = arrival + timedelta(hours=4) if day < today else None
            tickets.append(
                {
                    "user_id": uid,
                    "ticket_type_id": t.id,
                    "order_id": oid,
                    "visit_date": day,
                    "price_paid": t.price,
                    "fast_pass_remaining": t.fast_pass_quota,
                    "created_at": order["created_at"],
                    "checked_in_at": arrival,
                    "checked_out_at": departure,
                    "status": "CHECKED_OUT" if departure else "CHECKED_IN",
                }
            )
            if order["payment_method"] == "WALLET":
                charges[uid].append(
                    (
                        order["created_at"],
                        -t.price,
                        "PAYMENT",
                        f"Mua vé đơn #{oid}",
                        "ORDER",
                        str(oid),
                    )
                )
        tids = await ids(db, Ticket, tickets)
        for tid, t in zip(tids, tickets):
            for key, action in [
                ("checked_in_at", "CHECK_IN"),
                ("checked_out_at", "CHECK_OUT"),
            ]:
                if t[key]:
                    logs.append(
                        {
                            "ticket_id": tid,
                            "staff_id": rng.choice(gate),
                            "action": action,
                            "created_at": t[key],
                        }
                    )
        await db.execute(insert(GateLog), logs)
        paid = [r for r in rides.values() if r.price > 0]
        free = [r for r in rides.values() if not r.price]
        ride_list = list(rides.values())
        history = [i for i, v in enumerate(visits) if v[3] < today]
        live = [i for i, v in enumerate(visits) if v[3] == today][:80]
        live_paid = sum(
            bool(ride_list[i % 15].price) and visits[idx][1].code != "VIP"
            for i, idx in enumerate(live)
        )
        # Assign at most four completed turns per historical admission, chronologically.
        schedule = history * 3 + rng.sample(history, 14920 - len(history) * 3)
        rng.shuffle(schedule)
        paid_positions = set(rng.sample(range(len(schedule)), 3000 - live_paid))
        sequence = Counter()
        turns = []
        names = []
        for i, idx in enumerate(schedule + live):
            uid, t, arrival, day = visits[idx]
            current = i >= len(schedule)
            rider = (
                ride_list[(i - len(schedule)) % 15]
                if current
                else rng.choice(paid if i in paid_positions else free)
            )
            vip = current and t.code == "VIP"
            cost = 0 if vip else rider.price
            joined = (
                arrival + (now - arrival) * rng.uniform(0.5, 0.95)
                if current
                else arrival
                + timedelta(minutes=12 + sequence[idx] * 50 + rng.randrange(12))
            )
            sequence[idx] += 1
            cancelled = not current and cost > 0 and i % 37 == 0
            status = "WAITING" if current else "CANCELLED" if cancelled else "RIDDEN"
            turns.append(
                {
                    "user_id": uid,
                    "ride_id": rider.id,
                    "price_paid": cost,
                    "joined_at": joined,
                    "status": status,
                    "called_at": None
                    if current or cancelled
                    else joined + timedelta(minutes=3),
                    "finished_at": None
                    if current
                    else joined
                    + timedelta(minutes=5 if cancelled else 3 + rider.duration_minutes),
                    "is_priority": vip,
                    "vip_pass_used": int(vip),
                    "vip_ticket_ids": [tids[idx]] if vip else [],
                }
            )
            if vip:
                await db.execute(
                    text(
                        "UPDATE tickets SET fast_pass_remaining=fast_pass_remaining-1 WHERE id=:id"
                    ),
                    {"id": tids[idx]},
                )
            names.append(rider.name)
        qids = await ids(db, QueueEntry, turns)
        for qid, turn, name in zip(qids, turns, names):
            cost = turn["price_paid"]
            if cost:
                events = charges[turn["user_id"]]
                events.append(
                    (turn["joined_at"], -cost, "PAYMENT", name, "QUEUE", str(qid))
                )
                if turn["status"] == "CANCELLED":
                    events.append(
                        (
                            turn["finished_at"],
                            cost,
                            "REFUND",
                            "Hoàn lượt " + name,
                            "QUEUE",
                            str(qid),
                        )
                    )
        ledger = []
        wallets = []
        for uid, row in zip(user_ids, users):
            balance = 0
            if row["role"] == "VISITOR":
                balance = (
                    -sum(c[1] for c in charges[uid] if c[1] < 0)
                    + rng.randrange(5, 30) * 10000
                )
                ledger.append(
                    {
                        "user_id": uid,
                        "type": "TOPUP",
                        "amount": balance,
                        "balance_after": balance,
                        "description": "Nạp ví mẫu",
                        "created_at": first,
                    }
                )
            for ts, amount, kind, label, ref, rid in sorted(charges[uid]):
                balance += amount
                ledger.append(
                    {
                        "user_id": uid,
                        "type": kind,
                        "amount": amount,
                        "balance_after": balance,
                        "description": label,
                        "reference_type": ref,
                        "reference_id": rid,
                        "created_at": ts,
                    }
                )
            wallets.append({"user_id": uid, "balance": balance})
        await db.execute(insert(Wallet), wallets)
        await db.execute(
            insert(WalletTransaction), sorted(ledger, key=lambda r: r["created_at"])
        )
        assert (
            len(tickets) == 5000
            and len(turns) == 15000
            and sum(x["type"] == "PAYMENT" for x in ledger) + len(intents) == 8000
        )
        db.add(SeedExclusion(key=BATCH))
    print("Đã nạp 520 tài khoản, 5.000 vé, 8.000 thanh toán và 15.000 lượt chơi.")


if __name__ == "__main__":
    asyncio.run(run(json.load(sys.stdin)))
