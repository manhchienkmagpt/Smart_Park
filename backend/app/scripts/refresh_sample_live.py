"""Tự động làm mới dữ liệu mẫu theo ngày hiện tại (append-only + cửa sổ trượt 90 ngày).

- Chỉ thao tác trên nhóm tài khoản mẫu (users.sample_code IS NOT NULL).
- Tuyệt đối không chạm vào dữ liệu người dùng thật (sample_code IS NULL).
- Giữ nguyên 100% tính bất biến của bảng wallet_transactions (chỉ INSERT, không UPDATE/DELETE).
- Tự động dọn dữ liệu mẫu cũ hơn 90 ngày ở các bảng nghiệp vụ để dung lượng DB luôn ổn định.
- Idempotent theo ngày thông qua SeedExclusion(key='live-sample:YYYY-MM-DD').
"""

import asyncio
import random
import sys
from collections import defaultdict
from datetime import date, datetime, time, timedelta

from sqlalchemy import delete, func, insert, or_, select, text

from app.core.database import SessionLocal
from app.core.timeutil import PARK_TZ, park_datetime, park_day_bounds, park_now
from app.models import (
    Booking,
    GateLog,
    OperatingSchedule,
    PaymentChannel,
    PaymentIntent,
    QueueEntry,
    Ride,
    RideSlot,
    SeedExclusion,
    Ticket,
    TicketOrder,
    TicketType,
    User,
    Wallet,
    WalletTransaction,
)

LOCK_KEY = 6122001
RETENTION_DAYS = 90
MAX_GAP_DAYS = 30
KEY_PREFIX = "live-sample:"

# Mức độ đông khách mặc định cho các trò chơi phổ biến (xoay nhẹ theo ngày)
HIGH_CROWD_RIDES = {
    "Tàu lượn Siêu tốc",
    "Tháp rơi tự do",
    "Thuyền vượt sóng",
    "Rạp phim 5D",
}
MEDIUM_CROWD_RIDES = {
    "Đĩa bay",
    "Thác nước Mạo hiểm",
    "Nhà ma Bí ẩn",
    "Cầu trượt nước",
    "Đu quay Khổng lồ",
    "Khinh khí cầu",
}


async def _insert_ids(db, model, rows: list[dict]) -> list[int]:
    if not rows:
        return []
    return list(
        await db.scalars(
            insert(model).returning(model.id, sort_by_parameter_order=True),
            rows,
        )
    )


def _pick_crowd_level(ride: Ride, today: date, rng: random.Random) -> str:
    label = ride.seed_name or ride.name
    if label in HIGH_CROWD_RIDES:
        # Luôn giữ phần lớn trò cảm giác mạnh / rạp 5D ở mức Đang đông
        return "HIGH" if rng.random() < 0.85 else "MEDIUM"
    if label in MEDIUM_CROWD_RIDES:
        return "MEDIUM" if rng.random() < 0.75 else rng.choice(("LOW", "HIGH"))
    return "LOW" if rng.random() < 0.80 else "MEDIUM"


async def _prune_old_sample_data(db, cutoff: date) -> dict[str, int]:
    """Dọn toàn bộ bản ghi nghiệp vụ mẫu cũ hơn cửa sổ 90 ngày (không đụng user thật và sổ cái ví)."""
    cutoff_start = park_day_bounds(cutoff)[0]
    sample_uids = select(User.id).where(User.sample_code.is_not(None))
    old_ticket_ids = select(Ticket.id).where(
        Ticket.user_id.in_(sample_uids), Ticket.visit_date < cutoff
    )
    old_slot_ids = select(RideSlot.id).where(RideSlot.start_at < cutoff_start)

    counts: dict[str, int] = {}

    res = await db.execute(delete(GateLog).where(GateLog.ticket_id.in_(old_ticket_ids)))
    counts["gate_logs"] = res.rowcount or 0

    res = await db.execute(
        delete(Ticket).where(
            Ticket.user_id.in_(sample_uids), Ticket.visit_date < cutoff
        )
    )
    counts["tickets"] = res.rowcount or 0

    res = await db.execute(
        delete(Booking).where(
            Booking.user_id.in_(sample_uids), Booking.slot_id.in_(old_slot_ids)
        )
    )
    counts["bookings"] = res.rowcount or 0

    res = await db.execute(
        delete(QueueEntry).where(
            QueueEntry.user_id.in_(sample_uids), QueueEntry.joined_at < cutoff_start
        )
    )
    counts["queue_entries"] = res.rowcount or 0

    referenced_orders = select(Ticket.order_id).where(Ticket.order_id.is_not(None))
    res = await db.execute(
        delete(TicketOrder).where(
            TicketOrder.user_id.in_(sample_uids),
            TicketOrder.visit_date < cutoff,
            ~TicketOrder.id.in_(referenced_orders),
        )
    )
    counts["ticket_orders"] = res.rowcount or 0

    referenced_intents = select(TicketOrder.payment_intent_id).where(
        TicketOrder.payment_intent_id.is_not(None)
    )
    res = await db.execute(
        delete(PaymentIntent).where(
            PaymentIntent.user_id.in_(sample_uids),
            PaymentIntent.created_at < cutoff_start,
            or_(
                PaymentIntent.reference_code.like("DEMO-HIST-%"),
                PaymentIntent.reference_code.like("LIVE-SAMPLE-%"),
            ),
            ~PaymentIntent.id.in_(referenced_intents),
        )
    )
    counts["payment_intents"] = res.rowcount or 0

    referenced_slots = select(Booking.slot_id)
    res = await db.execute(
        delete(RideSlot).where(
            RideSlot.end_at < cutoff_start,
            ~RideSlot.id.in_(referenced_slots),
        )
    )
    counts["ride_slots"] = res.rowcount or 0

    # Dọn các khóa đánh dấu live-sample cũ quá 90 ngày
    old_keys = [
        k
        for k in await db.scalars(
            select(SeedExclusion.key).where(SeedExclusion.key.like(f"{KEY_PREFIX}%"))
        )
        if k[len(KEY_PREFIX) :] < cutoff.isoformat()
    ]
    if old_keys:
        await db.execute(
            delete(SeedExclusion).where(SeedExclusion.key.in_(old_keys))
        )

    return counts


async def _ensure_slots_for_day(db, rides: list[Ride], day: date) -> None:
    """Bảo đảm các trò requires_booking có RideSlot trong ngày mục tiêu."""
    skip = set(await db.scalars(select(SeedExclusion.key)))
    for ride in rides:
        if not ride.requires_booking or ride.status != "OPEN":
            continue
        cap = ride.capacity_per_run * ride.booking_quota_percent // 100
        if cap <= 0:
            continue
        day_start, day_end = park_day_bounds(day)
        existing = set(
            await db.scalars(
                select(RideSlot.start_at).where(
                    RideSlot.ride_id == ride.id,
                    RideSlot.start_at >= day_start,
                    RideSlot.start_at < day_end,
                )
            )
        )
        cur = park_datetime(day, time(8, 0))
        end = park_datetime(day, time(22, 0))
        to_add = []
        while cur < end:
            if (
                f"slot:{ride.id}:{int(cur.timestamp())}" not in skip
                and cur not in existing
            ):
                to_add.append(
                    RideSlot(
                        ride_id=ride.id,
                        start_at=cur,
                        end_at=cur + timedelta(minutes=30),
                        capacity=cap,
                    )
                )
            cur += timedelta(minutes=30)
        if to_add:
            db.add_all(to_add)
    await db.flush()


async def _populate_day(
    db,
    day: date,
    now: datetime,
    is_today: bool,
    visitors: list[int],
    gate_staff: list[int],
    types: dict[str, TicketType],
    open_rides: list[Ride],
    channels: dict[str, int],
    charges: dict[int, list[tuple]],
) -> dict[str, int]:
    """Sinh dữ liệu mẫu cho 1 ngày (quá khứ hoặc hôm nay)."""
    sched = await db.get(OperatingSchedule, day)
    if sched and sched.is_closed:
        return {"tickets": 0, "turns": 0, "bookings": 0}

    rng = random.Random(day.toordinal() * 31 + (7 if is_today else 1))
    type_pool = [types[k] for k in ("ADULT", "CHILD", "VIP") if k in types]
    if not type_pool:
        type_pool = list(types.values())
    weight_map = {"ADULT": 60, "CHILD": 25, "VIP": 15}
    type_weights = [weight_map.get(t.code, 20) for t in type_pool]

    methods = {"VIETQR": "BANK_VIETQR", "MOMO_QR": "MOMO", "VNPAY_QR": "VNPAY"}
    pay_options = ["WALLET"] * 4 + [m for m, p in methods.items() if p in channels] * 2

    if is_today:
        visitor_count = min(len(visitors), rng.randint(95, 125))
    elif day.weekday() >= 5:
        visitor_count = min(len(visitors), rng.randint(85, 115))
    else:
        visitor_count = min(len(visitors), rng.randint(50, 72))

    # Không sinh trùng cho user mẫu đã có vé trong ngày đó
    existing_sample_day = set(
        await db.scalars(
            select(Ticket.user_id).where(
                Ticket.visit_date == day, Ticket.user_id.in_(visitors)
            )
        )
    )
    available_visitors = [u for u in visitors if u not in existing_sample_day]
    if not available_visitors:
        return {"tickets": 0, "turns": 0, "bookings": 0}
    chosen_users = rng.sample(
        available_visitors, min(visitor_count, len(available_visitors))
    )

    day_midnight = park_datetime(day, time(0, 0))
    now_local = now.astimezone(PARK_TZ)
    latest_ts = max(day_midnight + timedelta(minutes=5), now_local - timedelta(minutes=2))

    visits: list[tuple[int, TicketType, datetime]] = []
    orders: list[dict] = []
    intents: list[dict] = []
    intent_positions: list[int] = []
    day_tag = day.strftime("%Y%m%d")

    for uid in chosen_users:
        t = rng.choices(type_pool, weights=type_weights, k=1)[0]
        if is_today:
            earliest = max(
                day_midnight + timedelta(minutes=2),
                min(park_datetime(day, time(8, 0)), latest_ts - timedelta(minutes=25)),
            )
            span = max(60.0, (latest_ts - earliest).total_seconds())
            arrival = earliest + timedelta(seconds=rng.uniform(0.05, 0.72) * span)
            sale = max(
                day_midnight + timedelta(minutes=1),
                arrival - timedelta(minutes=rng.randint(3, 25)),
            )
        else:
            arrival = park_datetime(day, time(8, 0)) + timedelta(
                minutes=rng.randrange(360), seconds=rng.randrange(60)
            )
            sale = max(
                day_midnight,
                arrival - timedelta(minutes=rng.randint(5, 40)),
            )

        method = rng.choice(pay_options)
        order_row = {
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
                    "reference_code": f"LIVE-SAMPLE-{day_tag}-{seq:04d}",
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
                    "created_at": sale - timedelta(seconds=20),
                    "completed_at": sale,
                    "expires_at": sale + timedelta(minutes=15),
                    "external_tx_id": f"LIVE-RCPT-{day_tag}-{seq:04d}",
                }
            )
            intent_positions.append(len(orders))
        orders.append(order_row)
        visits.append((uid, t, arrival))

    if intents:
        intent_ids = await _insert_ids(db, PaymentIntent, intents)
        for pos, iid in zip(intent_positions, intent_ids):
            orders[pos]["payment_intent_id"] = iid

    order_ids = await _insert_ids(db, TicketOrder, orders)

    tickets_rows: list[dict] = []
    for (uid, t, arrival), order, oid in zip(visits, orders, order_ids):
        departure = None if is_today else arrival + timedelta(hours=rng.randint(3, 5))
        tickets_rows.append(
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
                "status": "CHECKED_IN" if is_today else "CHECKED_OUT",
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

    ticket_ids = await _insert_ids(db, Ticket, tickets_rows)
    gate_logs = []
    for tid, t_row in zip(ticket_ids, tickets_rows):
        staff_id = rng.choice(gate_staff) if gate_staff else None
        gate_logs.append(
            {
                "ticket_id": tid,
                "staff_id": staff_id,
                "action": "CHECK_IN",
                "created_at": t_row["checked_in_at"],
            }
        )
        if t_row["checked_out_at"]:
            gate_logs.append(
                {
                    "ticket_id": tid,
                    "staff_id": staff_id,
                    "action": "CHECK_OUT",
                    "created_at": t_row["checked_out_at"],
                }
            )
    if gate_logs:
        await db.execute(insert(GateLog), gate_logs)

    # Trò chơi có phụ phí vào tự do (WALK_UP)
    paid_walkup_rides = [
        r for r in open_rides if not r.requires_booking and r.price > 0
    ]
    turns_rows: list[dict] = []
    turns_ride_names: list[str] = []
    vip_decrements: dict[int, int] = defaultdict(int)
    ticket_by_uid = {
        uid: (tid, t_type)
        for (uid, t_type, _), tid in zip(visits, ticket_ids)
    }

    if paid_walkup_rides and visits:
        # 1) Lượt đã chơi (RIDDEN) -> lên báo cáo Top trò chơi & doanh thu phụ phí
        ridden_count = rng.randint(55, 75) if is_today else rng.randint(45, 70)
        for _ in range(ridden_count):
            uid, t_type, arrival = rng.choice(visits)
            ride = rng.choice(paid_walkup_rides)
            tid, _ = ticket_by_uid[uid]
            can_vip = t_type.fast_pass_quota - vip_decrements[tid] > 0
            use_vip = can_vip and rng.random() < 0.35
            cost = 0 if use_vip else ride.price
            if is_today:
                avail = max(60.0, (latest_ts - arrival).total_seconds())
                joined = arrival + timedelta(seconds=rng.uniform(0.1, 0.75) * avail)
                finished = min(
                    latest_ts,
                    joined + timedelta(minutes=min(ride.duration_minutes, 6)),
                )
                if finished <= joined:
                    joined = max(day_midnight, finished - timedelta(minutes=2))
            else:
                joined = arrival + timedelta(minutes=rng.randint(15, 180))
                finished = joined + timedelta(minutes=ride.duration_minutes + 2)
            if use_vip:
                vip_decrements[tid] += 1
            turns_rows.append(
                {
                    "user_id": uid,
                    "ride_id": ride.id,
                    "entry_mode": "WALK_UP",
                    "party_size": 1,
                    "price_paid": cost,
                    "joined_at": joined,
                    "called_at": joined,
                    "finished_at": finished,
                    "status": "RIDDEN",
                    "is_priority": use_vip,
                    "vip_pass_used": int(use_vip),
                    "vip_ticket_ids": [tid] if use_vip else [],
                }
            )
            turns_ride_names.append(ride.name)

        # 2) Nếu là hôm nay: thêm 14-20 vé lượt WALK_UP đang CALLED chờ quét tại cổng trò chơi
        if is_today:
            existing_active_pairs = set(
                (
                    await db.execute(
                        select(QueueEntry.ride_id, QueueEntry.user_id).where(
                            QueueEntry.status.in_(("WAITING", "CALLED"))
                        )
                    )
                ).all()
            )
            used_pairs = set(existing_active_pairs)
            called_target = min(len(visits), rng.randint(14, 20))
            for uid, t_type, arrival in rng.sample(visits, called_target):
                ride = rng.choice(paid_walkup_rides)
                if (ride.id, uid) in used_pairs:
                    continue
                used_pairs.add((ride.id, uid))
                tid, _ = ticket_by_uid[uid]
                can_vip = t_type.fast_pass_quota - vip_decrements[tid] > 0
                use_vip = can_vip and rng.random() < 0.3
                cost = 0 if use_vip else ride.price
                joined = max(
                    arrival,
                    latest_ts - timedelta(minutes=rng.randint(2, 35)),
                )
                if use_vip:
                    vip_decrements[tid] += 1
                turns_rows.append(
                    {
                        "user_id": uid,
                        "ride_id": ride.id,
                        "entry_mode": "WALK_UP",
                        "party_size": 1,
                        "price_paid": cost,
                        "joined_at": joined,
                        "called_at": joined,
                        "finished_at": None,
                        "status": "CALLED",
                        "is_priority": use_vip,
                        "vip_pass_used": int(use_vip),
                        "vip_ticket_ids": [tid] if use_vip else [],
                    }
                )
                turns_ride_names.append(ride.name)

    qids = await _insert_ids(db, QueueEntry, turns_rows)
    for qid, turn, rname in zip(qids, turns_rows, turns_ride_names):
        if turn["price_paid"] > 0:
            charges[turn["user_id"]].append(
                (
                    turn["joined_at"],
                    -turn["price_paid"],
                    "PAYMENT",
                    rname,
                    "QUEUE",
                    str(qid),
                )
            )

    # Suất giờ cố định (requires_booking = true, vd. Rạp phim 5D)
    scheduled_rides = [r for r in open_rides if r.requires_booking]
    bookings_rows: list[dict] = []
    bookings_ride_names: list[str] = []
    if scheduled_rides and visits:
        await _ensure_slots_for_day(db, scheduled_rides, day)
        day_start, day_end = park_day_bounds(day)
        slots = list(
            await db.scalars(
                select(RideSlot)
                .where(
                    RideSlot.ride_id.in_([r.id for r in scheduled_rides]),
                    RideSlot.deleted_at.is_(None),
                    RideSlot.start_at >= day_start,
                    RideSlot.start_at < day_end,
                )
                .order_by(RideSlot.start_at)
            )
        )
        ride_by_id = {r.id: r for r in scheduled_rides}
        for slot in slots:
            ride = ride_by_id.get(slot.ride_id)
            if not ride:
                continue
            existing_slot_users = set(
                await db.scalars(
                    select(Booking.user_id).where(
                        Booking.slot_id == slot.id, Booking.status != "CANCELLED"
                    )
                )
            )
            past_slot = (not is_today) or (slot.end_at <= now_local)
            # Với suất sắp tới: luôn chừa >= 25% sức chứa (tối thiểu 4 chỗ) cho khách thật test đặt suất
            min_reserve = 0 if past_slot else max(4, slot.capacity // 4)
            max_target = max(0, slot.capacity - min_reserve)
            if max_target <= slot.booked_count:
                continue
            ratio = rng.uniform(0.45, 0.80) if past_slot else rng.uniform(0.30, 0.72)
            desired_total = min(max_target, max(slot.booked_count, int(slot.capacity * ratio)))
            seats_to_add = desired_total - slot.booked_count
            if seats_to_add <= 0:
                continue

            eligible = [v for v in visits if v[0] not in existing_slot_users]
            rng.shuffle(eligible)
            added = 0
            for uid, t_type, arrival in eligible:
                if added >= seats_to_add:
                    break
                party = min(seats_to_add - added, rng.choices([1, 2, 3], [55, 35, 10])[0])
                tid, _ = ticket_by_uid[uid]
                cost = ride.price * party
                used_at = (
                    min(latest_ts, slot.start_at + timedelta(minutes=5))
                    if past_slot
                    else None
                )
                created_at = min(latest_ts, max(day_midnight, arrival))
                if used_at is not None and created_at > used_at:
                    created_at = max(day_midnight, slot.start_at - timedelta(minutes=10))
                bookings_rows.append(
                    {
                        "user_id": uid,
                        "slot_id": slot.id,
                        "party_size": party,
                        "status": "USED" if past_slot else "BOOKED",
                        "price_paid": cost,
                        "vip_pass_used": 0,
                        "vip_ticket_ids": [],
                        "created_at": created_at,
                        "used_at": used_at,
                    }
                )
                bookings_ride_names.append(ride.name)
                added += party
            if added > 0:
                slot.booked_count += added

    bids = await _insert_ids(db, Booking, bookings_rows)
    for bid, b_row, rname in zip(bids, bookings_rows, bookings_ride_names):
        if b_row["price_paid"] > 0:
            charges[b_row["user_id"]].append(
                (
                    b_row["created_at"],
                    -b_row["price_paid"],
                    "PAYMENT",
                    f"Đặt suất {rname}",
                    "BOOKING",
                    str(bid),
                )
            )

    for tid, dec in vip_decrements.items():
        await db.execute(
            text(
                "UPDATE tickets SET fast_pass_remaining = GREATEST(0, fast_pass_remaining - :dec) WHERE id = :tid"
            ),
            {"dec": dec, "tid": tid},
        )

    return {
        "tickets": len(ticket_ids),
        "turns": len(qids),
        "bookings": len(bids),
    }


async def refresh_live(
    db,
    *,
    now: datetime | None = None,
    force_crowd: bool = False,
) -> dict:
    """Làm mới dữ liệu mẫu tới thời điểm hiện tại + dọn dữ liệu mẫu quá 90 ngày."""
    await db.execute(text(f"SELECT pg_advisory_xact_lock({LOCK_KEY})"))
    now = now or park_now()
    today = now.astimezone(PARK_TZ).date()
    day_key = f"{KEY_PREFIX}{today.isoformat()}"

    open_rides = list(
        await db.scalars(
            select(Ride)
            .where(Ride.deleted_at.is_(None), Ride.status == "OPEN")
            .order_by(Ride.id)
        )
    )

    if await db.get(SeedExclusion, day_key):
        if force_crowd and open_rides:
            rng = random.Random(today.toordinal() + int(now.timestamp()) // 3600)
            for ride in open_rides:
                ride.crowd_level = _pick_crowd_level(ride, today, rng)
            return {"status": "crowd_refreshed", "day": today.isoformat()}
        return {"status": "already_current", "day": today.isoformat()}

    # Chỉ hoạt động khi DB có tập tài khoản mẫu (sample_code IS NOT NULL)
    visitors = list(
        await db.scalars(
            select(User.id)
            .where(
                User.sample_code.is_not(None),
                User.role == "VISITOR",
                User.deleted_at.is_(None),
            )
            .order_by(User.id)
        )
    )
    if not visitors:
        return {"status": "no_sample_users", "day": today.isoformat()}

    gate_staff = list(
        await db.scalars(
            select(User.id)
            .where(
                User.sample_code.is_not(None),
                User.assigned_station_type == "GATE",
                User.deleted_at.is_(None),
            )
            .order_by(User.id)
        )
    )
    types = {
        t.code: t
        for t in await db.scalars(
            select(TicketType).where(
                TicketType.is_active.is_(True), TicketType.deleted_at.is_(None)
            )
        )
    }
    if not types:
        return {"status": "no_ticket_types", "day": today.isoformat()}

    channels = {
        c.provider: c.id
        for c in await db.scalars(select(PaymentChannel).order_by(PaymentChannel.id))
    }

    max_sample_day = await db.scalar(
        select(func.max(Ticket.visit_date)).where(Ticket.user_id.in_(visitors))
    )
    if max_sample_day is None:
        days_to_fill = [today]
    elif max_sample_day >= today:
        days_to_fill = []
    else:
        start_gap = max(max_sample_day + timedelta(days=1), today - timedelta(days=MAX_GAP_DAYS))
        days_to_fill = [
            start_gap + timedelta(days=offset)
            for offset in range((today - start_gap).days + 1)
        ]

    charges: dict[int, list[tuple]] = defaultdict(list)
    totals = {"days": len(days_to_fill), "tickets": 0, "turns": 0, "bookings": 0}
    for d in days_to_fill:
        res = await _populate_day(
            db=db,
            day=d,
            now=now,
            is_today=(d == today),
            visitors=visitors,
            gate_staff=gate_staff,
            types=types,
            open_rides=open_rides,
            channels=channels,
            charges=charges,
        )
        for k in ("tickets", "turns", "bookings"):
            totals[k] += res[k]

    # Ghi sổ cái ví theo chuẩn append-only (chỉ INSERT, không UPDATE/DELETE wallet_transactions)
    if charges:
        wallets = {
            w.user_id: w
            for w in await db.scalars(
                select(Wallet)
                .where(Wallet.user_id.in_(list(charges.keys())))
                .with_for_update()
            )
        }
        ledger_rows: list[dict] = []
        for uid, events in charges.items():
            wallet = wallets.get(uid)
            if wallet is None:
                wallet = Wallet(user_id=uid, balance=0)
                db.add(wallet)
                await db.flush()
                wallets[uid] = wallet
            balance = wallet.balance
            events_sorted = sorted(events, key=lambda e: e[0])
            total_needed = -sum(e[1] for e in events_sorted if e[1] < 0)
            if balance < total_needed:
                # Nạp 1 lô lớn (5.000.000 đ) để tránh phát sinh nhiều dòng TOPUP hàng ngày
                topup_amt = max(5_000_000, total_needed - balance + 1_000_000)
                balance += topup_amt
                ledger_rows.append(
                    {
                        "user_id": uid,
                        "type": "TOPUP",
                        "amount": topup_amt,
                        "balance_after": balance,
                        "description": "Nạp ví mẫu định kỳ",
                        "reference_type": "SAMPLE_AUTO",
                        "reference_id": today.isoformat(),
                        "created_at": events_sorted[0][0] - timedelta(seconds=5),
                    }
                )
            for ts, amount, kind, label, ref_type, ref_id in events_sorted:
                balance += amount
                ledger_rows.append(
                    {
                        "user_id": uid,
                        "type": kind,
                        "amount": amount,
                        "balance_after": balance,
                        "description": label,
                        "reference_type": ref_type,
                        "reference_id": ref_id,
                        "created_at": ts,
                    }
                )
            wallet.balance = balance
        if ledger_rows:
            await db.execute(
                insert(WalletTransaction),
                sorted(ledger_rows, key=lambda r: r["created_at"]),
            )

    # Phân bổ mức độ đông/vắng (crowd_level) thực tế cho ngày mới
    crowd_rng = random.Random(today.toordinal() * 17 + 13)
    for ride in open_rides:
        ride.crowd_level = _pick_crowd_level(ride, today, crowd_rng)

    # Dọn dữ liệu mẫu quá 90 ngày (giữ tổng dung lượng gọn trong cửa sổ 90 ngày)
    cutoff = today - timedelta(days=RETENTION_DAYS - 1)
    pruned = await _prune_old_sample_data(db, cutoff)

    db.add(SeedExclusion(key=day_key))
    return {
        "status": "refreshed",
        "day": today.isoformat(),
        "added": totals,
        "pruned": pruned,
    }


async def main(argv: list[str] | None = None) -> int:
    args = argv if argv is not None else sys.argv[1:]
    force_crowd = "--force-crowd" in args
    async with SessionLocal.begin() as db:
        result = await refresh_live(db, force_crowd=force_crowd)
    status = result["status"]
    if status == "refreshed":
        added = result["added"]
        pruned = result["pruned"]
        print(
            f"Live sample refreshed ({result['day']}): "
            f"+{added['tickets']} tickets, +{added['turns']} turns, +{added['bookings']} bookings "
            f"(pruned >{RETENTION_DAYS}d: -{pruned['tickets']} tickets, -{pruned['queue_entries']} turns, -{pruned['ride_slots']} slots)."
        )
    elif status == "crowd_refreshed":
        print(f"Live sample crowd levels refreshed ({result['day']}).")
    elif status == "already_current":
        print(f"Live sample already up to date ({result['day']}).")
    else:
        print(f"Live sample skipped ({status}).")
    return 0


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
