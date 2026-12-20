"""Kiểm thử tự động làm mới dữ liệu mẫu hàng ngày + cửa sổ trượt 90 ngày."""

from datetime import time, timedelta

import pytest
from sqlalchemy import func, select, text
from sqlalchemy.exc import DBAPIError

from app.core.database import SessionLocal
from app.core.timeutil import park_datetime, park_today
from app.models import (
    Booking,
    GateLog,
    PaymentChannel,
    PaymentIntent,
    QueueEntry,
    Ride,
    RideSlot,
    Ticket,
    TicketOrder,
    TicketType,
    User,
    Wallet,
    WalletTransaction,
)
from app.scripts.refresh_sample_live import RETENTION_DAYS, refresh_live


async def _seed_minimal_catalog(db, sample_visitors: int = 40):
    types = [
        TicketType(code="ADULT", name="Vé người lớn", price=250_000, fast_pass_quota=0),
        TicketType(code="CHILD", name="Vé trẻ em", price=150_000, fast_pass_quota=0),
        TicketType(code="VIP", name="Vé VIP", price=500_000, fast_pass_quota=3),
    ]
    db.add_all(types)
    rides = [
        Ride(
            seed_name="Tàu lượn Siêu tốc",
            name="Tàu lượn Siêu tốc",
            zone="Vùng Phiêu lưu",
            duration_minutes=5,
            capacity_per_run=24,
            price=30_000,
            requires_booking=False,
        ),
        Ride(
            seed_name="Vòng quay Ngựa gỗ",
            name="Vòng quay Ngựa gỗ",
            zone="Vùng Gia đình",
            duration_minutes=5,
            capacity_per_run=30,
            price=0,
            requires_booking=False,
        ),
        Ride(
            seed_name="Rạp phim 5D",
            name="Rạp phim 5D",
            zone="Vùng Bí ẩn",
            duration_minutes=12,
            capacity_per_run=32,
            price=15_000,
            requires_booking=True,
        ),
    ]
    db.add_all(rides)
    ch = PaymentChannel(
        provider="BANK_VIETQR", display_name="VietQR", is_active=True, bank_bin="970422"
    )
    db.add(ch)
    await db.flush()

    gate = User(
        sample_code="G001",
        email="gate.sample@park.local",
        password_hash="x",
        full_name="NV Cổng Mẫu",
        role="STAFF",
        assigned_station_type="GATE",
    )
    db.add(gate)
    users = []
    for i in range(sample_visitors):
        u = User(
            sample_code=f"V{i:04d}",
            email=f"sample{i}@park.local",
            password_hash="x",
            full_name=f"Khách Mẫu {i}",
            role="VISITOR",
        )
        users.append(u)
    db.add_all(users)
    await db.flush()
    db.add_all([Wallet(user_id=u.id, balance=2_000_000) for u in users])
    await db.flush()
    return types, rides, ch, users, gate


async def test_skip_when_no_sample_users():
    today = park_today()
    async with SessionLocal.begin() as db:
        u = User(
            email="real@park.local",
            password_hash="x",
            full_name="Khách Thật",
            role="VISITOR",
        )
        db.add(u)
        await db.flush()
        db.add(Wallet(user_id=u.id, balance=500_000))
        res = await refresh_live(db, now=park_datetime(today, time(14, 0)))
        assert res["status"] == "no_sample_users"
        assert await db.scalar(select(func.count()).select_from(Ticket)) == 0


async def test_refresh_live_populates_today_and_is_idempotent():
    today = park_today()
    now = park_datetime(today, time(14, 30))

    async with SessionLocal.begin() as db:
        _, rides, _, _, _ = await _seed_minimal_catalog(db, sample_visitors=45)
        res = await refresh_live(db, now=now)
        assert res["status"] == "refreshed"
        assert res["added"]["tickets"] > 0
        assert res["added"]["turns"] > 0
        assert res["added"]["bookings"] > 0

        checked_in = await db.scalar(
            select(func.count())
            .select_from(Ticket)
            .where(Ticket.visit_date == today, Ticket.status == "CHECKED_IN")
        )
        assert checked_in == res["added"]["tickets"]

        # Không có vé hoặc giao dịch nào sinh trong tương lai
        future_tickets = await db.scalar(
            select(func.count()).select_from(Ticket).where(Ticket.checked_in_at > now)
        )
        assert future_tickets == 0

        # Các suất Rạp phim 5D sắp tới đã có khách đặt nhưng vẫn chừa >= 4 ghế trống
        cinema = next(r for r in rides if r.requires_booking)
        upcoming_slots = list(
            await db.scalars(
                select(RideSlot).where(
                    RideSlot.ride_id == cinema.id, RideSlot.end_at > now
                )
            )
        )
        assert len(upcoming_slots) > 0
        assert any(s.booked_count > 0 for s in upcoming_slots)
        assert all(s.capacity - s.booked_count >= 4 for s in upcoming_slots)

        # Kiểm tra idempotent + không ghi đè chỉnh sửa crowd_level thủ công trong cùng ngày
        carousel = next(r for r in rides if r.name == "Vòng quay Ngựa gỗ")
        carousel.crowd_level = "HIGH"

    async with SessionLocal.begin() as db:
        res2 = await refresh_live(db, now=now + timedelta(minutes=10))
        assert res2["status"] == "already_current"
        carousel_db = await db.scalar(
            select(Ride).where(Ride.name == "Vòng quay Ngựa gỗ")
        )
        assert carousel_db.crowd_level == "HIGH"


async def test_rolling_window_prunes_old_sample_preserves_real_and_ledger_trigger():
    today = park_today()
    now = park_datetime(today, time(14, 0))
    old_day = today - timedelta(days=RETENTION_DAYS + 5)
    old_ts = park_datetime(old_day, time(10, 0))

    async with SessionLocal.begin() as db:
        types, rides, ch, sample_users, gate = await _seed_minimal_catalog(
            db, sample_visitors=35
        )
        adult = types[0]
        coaster = rides[0]
        cinema = rides[2]
        sample_u = sample_users[0]

        real_u = User(
            email="real.vip@park.local",
            password_hash="x",
            full_name="Khách Thật VIP",
            role="VISITOR",
        )
        db.add(real_u)
        await db.flush()
        db.add(Wallet(user_id=real_u.id, balance=500_000))
        db.add(
            WalletTransaction(
                user_id=real_u.id,
                type="TOPUP",
                amount=500_000,
                balance_after=500_000,
                description="Nạp thật",
                created_at=old_ts,
            )
        )

        # Tạo 2 slot cũ (> 90 ngày): 1 chỉ có booking mẫu (phải xóa), 1 có booking thật (phải giữ)
        old_slot_sample = RideSlot(
            ride_id=cinema.id,
            start_at=old_ts,
            end_at=old_ts + timedelta(minutes=30),
            capacity=16,
            booked_count=1,
        )
        old_slot_real = RideSlot(
            ride_id=cinema.id,
            start_at=old_ts + timedelta(minutes=30),
            end_at=old_ts + timedelta(minutes=60),
            capacity=16,
            booked_count=1,
        )
        db.add_all([old_slot_sample, old_slot_real])
        await db.flush()

        # Bản ghi cũ của user mẫu (> 90 ngày)
        pi_sample = PaymentIntent(
            reference_code="DEMO-HIST-99999",
            user_id=sample_u.id,
            purpose="TICKET_ORDER",
            method="VIETQR",
            amount=adult.price,
            channel_id=ch.id,
            status="SUCCEEDED",
            simulated=True,
            held_qty=0,
            visit_date=old_day,
            created_at=old_ts,
            completed_at=old_ts,
            expires_at=old_ts + timedelta(minutes=15),
            external_tx_id="DEMO-RECEIPT-99999",
        )
        db.add(pi_sample)
        await db.flush()
        ord_sample = TicketOrder(
            user_id=sample_u.id,
            visit_date=old_day,
            total_amount=adult.price,
            payment_method="VIETQR",
            payment_intent_id=pi_sample.id,
            created_at=old_ts,
        )
        db.add(ord_sample)
        await db.flush()
        t_sample = Ticket(
            user_id=sample_u.id,
            ticket_type_id=adult.id,
            order_id=ord_sample.id,
            visit_date=old_day,
            price_paid=adult.price,
            status="CHECKED_OUT",
            created_at=old_ts,
            checked_in_at=old_ts,
            checked_out_at=old_ts + timedelta(hours=3),
        )
        db.add(t_sample)
        await db.flush()
        db.add(
            GateLog(
                ticket_id=t_sample.id,
                staff_id=gate.id,
                action="CHECK_IN",
                created_at=old_ts,
            )
        )
        db.add(
            QueueEntry(
                user_id=sample_u.id,
                ride_id=coaster.id,
                entry_mode="WALK_UP",
                status="RIDDEN",
                price_paid=coaster.price,
                joined_at=old_ts,
                called_at=old_ts,
                finished_at=old_ts + timedelta(minutes=6),
            )
        )
        db.add(
            Booking(
                user_id=sample_u.id,
                slot_id=old_slot_sample.id,
                status="USED",
                price_paid=cinema.price,
                created_at=old_ts,
                used_at=old_ts,
            )
        )

        # Bản ghi cũ của user thật (> 90 ngày) — phải giữ nguyên 100%
        ord_real = TicketOrder(
            user_id=real_u.id,
            visit_date=old_day,
            total_amount=adult.price,
            payment_method="WALLET",
            created_at=old_ts,
        )
        db.add(ord_real)
        await db.flush()
        t_real = Ticket(
            user_id=real_u.id,
            ticket_type_id=adult.id,
            order_id=ord_real.id,
            visit_date=old_day,
            price_paid=adult.price,
            status="CHECKED_OUT",
            created_at=old_ts,
            checked_in_at=old_ts,
            checked_out_at=old_ts + timedelta(hours=3),
        )
        db.add(t_real)
        await db.flush()
        db.add(
            GateLog(
                ticket_id=t_real.id,
                staff_id=gate.id,
                action="CHECK_IN",
                created_at=old_ts,
            )
        )
        db.add(
            QueueEntry(
                user_id=real_u.id,
                ride_id=coaster.id,
                entry_mode="WALK_UP",
                status="RIDDEN",
                price_paid=coaster.price,
                joined_at=old_ts,
                called_at=old_ts,
                finished_at=old_ts + timedelta(minutes=6),
            )
        )
        db.add(
            Booking(
                user_id=real_u.id,
                slot_id=old_slot_real.id,
                status="USED",
                price_paid=cinema.price,
                created_at=old_ts,
                used_at=old_ts,
            )
        )
        await db.flush()

        res = await refresh_live(db, now=now)
        assert res["status"] == "refreshed"
        assert res["pruned"]["tickets"] == 1
        assert res["pruned"]["gate_logs"] == 1
        assert res["pruned"]["bookings"] == 1
        assert res["pruned"]["queue_entries"] == 1
        assert res["pruned"]["ticket_orders"] == 1
        assert res["pruned"]["payment_intents"] == 1
        assert res["pruned"]["ride_slots"] == 1

        # Dữ liệu mẫu cũ đã bị dọn sạch
        assert await db.get(Ticket, t_sample.id) is None
        assert await db.get(TicketOrder, ord_sample.id) is None
        assert await db.get(PaymentIntent, pi_sample.id) is None
        assert await db.get(RideSlot, old_slot_sample.id) is None

        # Dữ liệu người dùng thật vẫn còn nguyên 100%
        assert await db.get(Ticket, t_real.id) is not None
        assert await db.get(TicketOrder, ord_real.id) is not None
        assert await db.get(RideSlot, old_slot_real.id) is not None

    # Trigger bất biến trên wallet_transactions vẫn hoạt động tuyệt đối
    async with SessionLocal() as db:
        with pytest.raises(DBAPIError):
            await db.execute(text("DELETE FROM wallet_transactions"))
        await db.rollback()
