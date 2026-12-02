"""Trò chơi, đặt lịch theo khung giờ và xếp hàng ảo (skill booking-and-queue)."""

import math
from datetime import date, timedelta

from sqlalchemy import and_, func, or_, select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import AppError, not_found
from app.core.qr import get_qr_signer
from app.core.timeutil import park_date_of, park_day_bounds, park_today, utcnow
from app.models import Booking, QueueEntry, Ride, RideSlot, Ticket, User
from app.schemas import BookingOut, QrOut, QueueCallOut, QueueEntryOut, RideOut, RideQueueOut, SlotOut
from app.services import wallet_service
from app.services.audit import audit

MAX_ACTIVE_BOOKINGS_PER_DAY = 5
MAX_ACTIVE_QUEUES = 2
CALLED_TIMEOUT = timedelta(minutes=10)
CANCEL_BEFORE = timedelta(minutes=30)


def estimate_wait(position: int, ride: Ride) -> int:
    if position <= 0:
        return 0
    return math.ceil(position / ride.capacity_per_run) * ride.duration_minutes


async def _waiting_counts(db: AsyncSession) -> dict[int, int]:
    rows = await db.execute(
        select(QueueEntry.ride_id, func.count())
        .where(QueueEntry.status == "WAITING").group_by(QueueEntry.ride_id)
    )
    return dict(rows.all())


def _ride_out(ride: Ride, waiting: int) -> RideOut:
    out = RideOut.model_validate(ride)
    out.waiting_count = waiting
    out.estimated_wait_minutes = estimate_wait(waiting, ride)
    return out


async def list_rides(db: AsyncSession) -> list[RideOut]:
    rides = (await db.execute(select(Ride).order_by(Ride.id))).scalars().all()
    counts = await _waiting_counts(db)
    return [_ride_out(r, counts.get(r.id, 0)) for r in rides]


async def get_ride(db: AsyncSession, ride_id: int) -> Ride:
    ride = await db.get(Ride, ride_id)
    if ride is None:
        raise not_found("Không tìm thấy trò chơi")
    return ride


async def ride_detail(db: AsyncSession, ride_id: int) -> RideOut:
    ride = await get_ride(db, ride_id)
    return _ride_out(ride, (await _waiting_counts(db)).get(ride.id, 0))


def slot_out(s: RideSlot) -> SlotOut:
    return SlotOut(id=s.id, ride_id=s.ride_id, start_at=s.start_at, end_at=s.end_at,
                   capacity=s.capacity, booked_count=s.booked_count,
                   available=s.capacity - s.booked_count)


async def list_slots(db: AsyncSession, ride_id: int, day: date) -> list[SlotOut]:
    await get_ride(db, ride_id)
    start, end = park_day_bounds(day)
    stmt = (
        select(RideSlot)
        .where(RideSlot.ride_id == ride_id, RideSlot.start_at >= max(start, utcnow()),
               RideSlot.start_at < end)
        .order_by(RideSlot.start_at)
    )
    return [slot_out(s) for s in (await db.execute(stmt)).scalars().all()]


async def _has_ticket(db: AsyncSession, user_id: int, day: date, statuses: tuple[str, ...]) -> bool:
    stmt = select(func.count()).select_from(Ticket).where(
        Ticket.user_id == user_id, Ticket.visit_date == day, Ticket.status.in_(statuses)
    )
    return (await db.execute(stmt)).scalar_one() > 0


# ---------------------------------------------------------------- Booking
def booking_out(b: Booking) -> BookingOut:
    return BookingOut(id=b.id, slot_id=b.slot_id, ride_id=b.slot.ride_id, ride_name=b.slot.ride.name,
                      start_at=b.slot.start_at, end_at=b.slot.end_at, status=b.status,
                      price_paid=b.price_paid, created_at=b.created_at)


async def book(db: AsyncSession, user: User, slot_id: int) -> BookingOut:
    slot = await db.get(RideSlot, slot_id)
    if slot is None:
        raise not_found("Không tìm thấy khung giờ")
    ride = slot.ride
    if ride.status != "OPEN":
        raise AppError(409, "RIDE_NOT_OPEN", "Trò chơi đang tạm ngừng hoạt động")
    if slot.start_at <= utcnow():
        raise AppError(409, "SLOT_STARTED", "Khung giờ đã bắt đầu")
    day = park_date_of(slot.start_at)
    if not await _has_ticket(db, user.id, day, ("ISSUED", "CHECKED_IN")):
        raise AppError(409, "NO_VALID_TICKET", "Bạn cần vé tham quan hợp lệ cho ngày này")
    start, end = park_day_bounds(day)
    active_today = (await db.execute(
        select(func.count()).select_from(Booking).join(RideSlot, Booking.slot_id == RideSlot.id)
        .where(Booking.user_id == user.id, Booking.status == "BOOKED",
               RideSlot.start_at >= start, RideSlot.start_at < end)
    )).scalar_one()
    if active_today >= MAX_ACTIVE_BOOKINGS_PER_DAY:
        raise AppError(409, "BOOKING_LIMIT", "Mỗi ngày chỉ được giữ tối đa 5 lượt đặt")

    # Giữ chỗ nguyên tử: không đọc-rồi-ghi, DB đảm bảo không overbook
    reserved = (await db.execute(
        update(RideSlot)
        .where(RideSlot.id == slot_id, RideSlot.booked_count < RideSlot.capacity)
        .values(booked_count=RideSlot.booked_count + 1)
        .returning(RideSlot.id)
    )).scalar_one_or_none()
    if reserved is None:
        raise AppError(409, "SLOT_FULL", "Khung giờ đã hết chỗ")

    booking = Booking(user_id=user.id, slot_id=slot_id, price_paid=ride.price)
    db.add(booking)
    try:
        await db.flush()
    except IntegrityError as exc:
        raise AppError(409, "ALREADY_BOOKED", "Bạn đã đặt khung giờ này") from exc
    if ride.price > 0:
        await wallet_service.debit(db, user.id, ride.price,
                                   f"Đặt lịch {ride.name} {slot.start_at.isoformat()}",
                                   "BOOKING", str(booking.id))
    audit(db, "BOOKING_CREATED", user_id=user.id, booking_id=booking.id, slot_id=slot_id)
    await db.refresh(booking, ["slot", "created_at"])
    return booking_out(booking)


async def my_bookings(db: AsyncSession, user_id: int, limit: int, offset: int) -> list[BookingOut]:
    stmt = (
        select(Booking).join(RideSlot, Booking.slot_id == RideSlot.id)
        .where(Booking.user_id == user_id)
        .order_by(RideSlot.start_at.desc()).limit(limit).offset(offset)
    )
    return [booking_out(b) for b in (await db.execute(stmt)).scalars().unique().all()]


async def get_own_booking(db: AsyncSession, user_id: int, booking_id: int,
                          for_update: bool = False) -> Booking:
    stmt = select(Booking).where(Booking.id == booking_id, Booking.user_id == user_id)
    if for_update:
        stmt = stmt.with_for_update(of=Booking)
    b = (await db.execute(stmt)).unique().scalar_one_or_none()
    if b is None:
        raise not_found("Không tìm thấy lượt đặt")
    return b


async def cancel_booking(db: AsyncSession, user: User, booking_id: int) -> BookingOut:
    b = await get_own_booking(db, user.id, booking_id, for_update=True)
    if b.status != "BOOKED" or b.slot.start_at - utcnow() < CANCEL_BEFORE:
        raise AppError(409, "CANNOT_CANCEL", "Chỉ huỷ được lượt đặt trước giờ chơi ít nhất 30 phút")
    b.status = "CANCELLED"
    await db.execute(
        update(RideSlot).where(RideSlot.id == b.slot_id, RideSlot.booked_count > 0)
        .values(booked_count=RideSlot.booked_count - 1)
    )
    if b.price_paid > 0:
        await wallet_service.credit(db, user.id, b.price_paid, "REFUND",
                                    f"Hoàn tiền lượt đặt #{b.id}", "BOOKING", str(b.id))
    audit(db, "BOOKING_CANCELLED", user_id=user.id, booking_id=b.id)
    await db.commit()
    return booking_out(b)


async def booking_qr(db: AsyncSession, user: User, booking_id: int) -> QrOut:
    b = await get_own_booking(db, user.id, booking_id)
    if b.status != "BOOKED" or b.slot.end_at <= utcnow():
        raise AppError(409, "QR_NOT_AVAILABLE", "Lượt đặt không còn hiệu lực")
    token, exp = get_qr_signer().issue("BOOKING", b.id, user.id)
    return QrOut(qr_token=token, expires_at=exp, ttl_seconds=max(0, exp - int(utcnow().timestamp())))


# ---------------------------------------------------------------- Hàng đợi ảo
async def _position(db: AsyncSession, e: QueueEntry) -> int:
    stmt = select(func.count()).select_from(QueueEntry).where(
        QueueEntry.ride_id == e.ride_id, QueueEntry.status == "WAITING",
        or_(QueueEntry.joined_at < e.joined_at,
            and_(QueueEntry.joined_at == e.joined_at, QueueEntry.id < e.id)),
    )
    return (await db.execute(stmt)).scalar_one() + 1


async def queue_out(db: AsyncSession, e: QueueEntry) -> QueueEntryOut:
    position = await _position(db, e) if e.status == "WAITING" else None
    return QueueEntryOut(
        id=e.id, ride_id=e.ride_id, ride_name=e.ride.name, status=e.status, joined_at=e.joined_at,
        called_at=e.called_at, position=position,
        estimated_wait_minutes=estimate_wait(position, e.ride) if position else None,
    )


async def join_queue(db: AsyncSession, user: User, ride_id: int) -> QueueEntryOut:
    ride = await get_ride(db, ride_id)
    if ride.status != "OPEN":
        raise AppError(409, "RIDE_NOT_OPEN", "Trò chơi đang tạm ngừng hoạt động")
    if not await _has_ticket(db, user.id, park_today(), ("CHECKED_IN",)):
        raise AppError(409, "NOT_CHECKED_IN", "Bạn cần check-in vào công viên trước khi xếp hàng")
    active = (await db.execute(
        select(func.count()).select_from(QueueEntry)
        .where(QueueEntry.user_id == user.id, QueueEntry.status.in_(("WAITING", "CALLED")))
    )).scalar_one()
    if active >= MAX_ACTIVE_QUEUES:
        raise AppError(409, "QUEUE_LIMIT", "Chỉ được xếp hàng tối đa 2 trò chơi cùng lúc")
    entry = QueueEntry(ride_id=ride_id, user_id=user.id)
    db.add(entry)
    try:
        await db.flush()
    except IntegrityError as exc:
        raise AppError(409, "ALREADY_IN_QUEUE", "Bạn đã ở trong hàng đợi trò chơi này") from exc
    await db.refresh(entry, ["joined_at", "ride"])
    out = await queue_out(db, entry)
    audit(db, "QUEUE_JOINED", user_id=user.id, ride_id=ride_id)
    await db.commit()
    return out


async def my_queue(db: AsyncSession, user_id: int) -> list[QueueEntryOut]:
    stmt = (
        select(QueueEntry)
        .where(QueueEntry.user_id == user_id, QueueEntry.status.in_(("WAITING", "CALLED")))
        .order_by(QueueEntry.joined_at)
    )
    return [await queue_out(db, e) for e in (await db.execute(stmt)).scalars().all()]


async def get_own_entry(db: AsyncSession, user_id: int, entry_id: int,
                        for_update: bool = False) -> QueueEntry:
    stmt = select(QueueEntry).where(QueueEntry.id == entry_id, QueueEntry.user_id == user_id)
    if for_update:
        stmt = stmt.with_for_update(of=QueueEntry)
    e = (await db.execute(stmt)).scalar_one_or_none()
    if e is None:
        raise not_found("Không tìm thấy lượt xếp hàng")
    return e


async def leave_queue(db: AsyncSession, user: User, entry_id: int) -> None:
    e = await get_own_entry(db, user.id, entry_id, for_update=True)
    if e.status not in ("WAITING", "CALLED"):
        raise AppError(409, "CANNOT_LEAVE", "Lượt xếp hàng đã kết thúc")
    e.status = "CANCELLED"
    e.finished_at = utcnow()
    await db.commit()


async def queue_qr(db: AsyncSession, user: User, entry_id: int) -> QrOut:
    e = await get_own_entry(db, user.id, entry_id)
    if e.status != "CALLED":
        raise AppError(409, "QR_NOT_AVAILABLE", "Chưa tới lượt của bạn")
    token, exp = get_qr_signer().issue("QUEUE", e.id, user.id)
    return QrOut(qr_token=token, expires_at=exp, ttl_seconds=max(0, exp - int(utcnow().timestamp())))


async def queue_summary(db: AsyncSession, ride_id: int) -> RideQueueOut:
    ride = await get_ride(db, ride_id)
    rows = dict((await db.execute(
        select(QueueEntry.status, func.count()).where(QueueEntry.ride_id == ride_id)
        .group_by(QueueEntry.status)
    )).all())
    waiting = rows.get("WAITING", 0)
    return RideQueueOut(ride_id=ride_id, waiting_count=waiting, called_count=rows.get("CALLED", 0),
                        estimated_wait_minutes=estimate_wait(waiting, ride))


async def call_next(db: AsyncSession, staff: User, ride_id: int, count: int | None) -> QueueCallOut:
    ride = await get_ride(db, ride_id)
    now = utcnow()
    # Người được gọi quá 10 phút không tới → hết lượt
    await db.execute(
        update(QueueEntry)
        .where(QueueEntry.ride_id == ride_id, QueueEntry.status == "CALLED",
               QueueEntry.called_at < now - CALLED_TIMEOUT)
        .values(status="EXPIRED", finished_at=now)
    )
    n = count or ride.capacity_per_run
    # SKIP LOCKED: hai nhân viên gọi cùng lúc không gọi trùng người
    entries = (await db.execute(
        select(QueueEntry)
        .where(QueueEntry.ride_id == ride_id, QueueEntry.status == "WAITING")
        .order_by(QueueEntry.joined_at, QueueEntry.id)
        .limit(n)
        .with_for_update(of=QueueEntry, skip_locked=True)
    )).scalars().all()
    for e in entries:
        e.status = "CALLED"
        e.called_at = now
    await db.flush()
    called = [await queue_out(db, e) for e in entries]
    audit(db, "QUEUE_CALLED", user_id=staff.id, ride_id=ride_id, count=len(entries))
    await db.commit()
    waiting = (await queue_summary(db, ride_id)).waiting_count
    return QueueCallOut(ride_id=ride_id, called=called, waiting_count=waiting)
