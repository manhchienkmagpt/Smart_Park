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
from app.schemas import (
    BookingOut,
    QrOut,
    QueueCallOut,
    QueueEntryOut,
    RideOut,
    RideQueueOut,
    SlotOut,
)
from app.services import ticket_service, wallet_service
from app.services.audit import audit
from app.services.events import emit
from app.services.operations import coordinate

MAX_ACTIVE_BOOKINGS_PER_DAY = 5
MAX_ACTIVE_QUEUES = 2
CALLED_TIMEOUT = timedelta(minutes=10)
CANCEL_BEFORE = timedelta(minutes=30)


def queue_capacity(ride):
    return (
        ride.capacity_per_run
        - ride.capacity_per_run * ride.booking_quota_percent // 100
    )


async def allocate(db, uid, day, size, vip, booking=False):
    states = ("ISSUED", "CHECKED_IN") if booking else ("CHECKED_IN",)
    tickets = (
        await db.scalars(
            select(Ticket)
            .where(
                Ticket.user_id == uid,
                Ticket.visit_date == day,
                Ticket.status.in_(states),
            )
            .order_by(Ticket.id)
            .with_for_update(of=Ticket)
        )
    ).all()
    if len(tickets) < size:
        raise AppError(
            409,
            "NO_VALID_TICKET" if booking else "NOT_CHECKED_IN",
            "Không đủ vé hợp lệ cho nhóm",
        )
    if not vip:
        return []
    chosen = [t for t in tickets if t.fast_pass_remaining > 0][:size]
    if len(chosen) < size:
        raise AppError(409, "VIP_LIMIT", "Không đủ vé còn lượt ưu tiên")
    for t in chosen:
        t.fast_pass_remaining -= 1
    return [t.id for t in chosen]


async def refund_ride(db, e):
    booking = isinstance(e, Booking)
    if e.status not in ("BOOKED", "WAITING", "CALLED"):
        return
    e.status = "CANCELLED"
    if booking:
        ride = e.slot.ride_id
        await db.execute(
            update(RideSlot)
            .where(RideSlot.id == e.slot_id)
            .values(booked_count=RideSlot.booked_count - e.party_size)
        )
    else:
        ride = e.ride_id
        e.finished_at = utcnow()
    if e.vip_ticket_ids:
        for t in (
            await db.scalars(
                select(Ticket)
                .where(Ticket.id.in_(e.vip_ticket_ids))
                .order_by(Ticket.id)
                .with_for_update(of=Ticket)
            )
        ).all():
            t.fast_pass_remaining += 1
    if e.price_paid:
        await wallet_service.credit(
            db,
            e.user_id,
            e.price_paid,
            "REFUND",
            f"Hoàn lượt chơi #{e.id}",
            "BOOKING" if booking else "QUEUE",
            str(e.id),
        )
    emit(db, "BOOKING_UPDATED" if booking else "QUEUE_UPDATED", e.user_id, ride)


async def clear_waiting(db, uid):
    for e in (
        await db.scalars(
            select(QueueEntry)
            .where(QueueEntry.user_id == uid, QueueEntry.status == "WAITING")
            .with_for_update(of=QueueEntry)
        )
    ).all():
        await refund_ride(db, e)


def estimate_wait(position: int, ride: Ride) -> int:
    if position <= 0:
        return 0
    return math.ceil(position / max(1, queue_capacity(ride))) * (
        ride.duration_minutes + ride.boarding_minutes
    )


async def _waiting_counts(db: AsyncSession, status="WAITING") -> dict[int, int]:
    rows = await db.execute(
        select(QueueEntry.ride_id, func.sum(QueueEntry.party_size))
        .where(QueueEntry.status == status)
        .group_by(QueueEntry.ride_id)
    )
    return dict(rows.all())


def _ride_out(ride: Ride, waiting: int, called: int = 0) -> RideOut:
    out = RideOut.model_validate(ride)
    out.waiting_count = waiting
    out.estimated_wait_minutes = estimate_wait(waiting + called, ride)
    out.walk_up_available = (
        ride.status == "OPEN" and not ride.requires_booking and ride.price > 0
    )
    return out


async def set_crowd_level(
    db: AsyncSession, staff: User, ride_id: int, crowd_level: str
) -> RideOut:
    await coordinate(db, ride=ride_id)
    ride = await get_ride(db, ride_id)
    ride.crowd_level = crowd_level
    audit(
        db,
        "RIDE_CROWD_UPDATED",
        user_id=staff.id,
        ride_id=ride_id,
        crowd_level=crowd_level,
    )
    emit(db, "RIDE_STATUS_CHANGED", ride=ride_id)
    await db.commit()
    return await ride_detail(db, ride_id)


async def list_rides(db: AsyncSession) -> list[RideOut]:
    rides = (
        (
            await db.execute(
                select(Ride).where(Ride.deleted_at.is_(None)).order_by(Ride.id)
            )
        )
        .scalars()
        .all()
    )
    counts = await _waiting_counts(db)
    called = await _waiting_counts(db, "CALLED")
    return [_ride_out(r, counts.get(r.id, 0), called.get(r.id, 0)) for r in rides]


async def get_ride(db: AsyncSession, ride_id: int) -> Ride:
    ride = await db.get(Ride, ride_id)
    if ride is None or ride.deleted_at:
        raise not_found("Không tìm thấy trò chơi")
    return ride


async def ride_detail(db: AsyncSession, ride_id: int) -> RideOut:
    ride = await get_ride(db, ride_id)
    return _ride_out(
        ride, await people(db, ride_id, "WAITING"), await people(db, ride_id, "CALLED")
    )


def slot_out(s: RideSlot) -> SlotOut:
    return SlotOut(
        id=s.id,
        ride_id=s.ride_id,
        start_at=s.start_at,
        end_at=s.end_at,
        capacity=s.capacity,
        booked_count=s.booked_count,
        available=s.capacity - s.booked_count,
    )


async def list_slots(db: AsyncSession, ride_id: int, day: date) -> list[SlotOut]:
    await get_ride(db, ride_id)
    from app.core.timeutil import park_datetime

    schedule = await ticket_service.get_schedule(db, day)
    if schedule.is_closed:
        return []
    start, end = (
        park_datetime(day, schedule.open_time),
        park_datetime(day, schedule.close_time),
    )
    stmt = (
        select(RideSlot)
        .where(
            RideSlot.deleted_at.is_(None),
            RideSlot.ride_id == ride_id,
            RideSlot.start_at >= max(start, utcnow()),
            RideSlot.end_at <= end,
        )
        .order_by(RideSlot.start_at)
    )
    return [slot_out(s) for s in (await db.execute(stmt)).scalars().all()]


async def _has_ticket(
    db: AsyncSession, user_id: int, day: date, statuses: tuple[str, ...]
) -> bool:
    stmt = (
        select(func.count())
        .select_from(Ticket)
        .where(
            Ticket.user_id == user_id,
            Ticket.visit_date == day,
            Ticket.status.in_(statuses),
        )
    )
    return (await db.execute(stmt)).scalar_one() > 0


# ---------------------------------------------------------------- Booking
def booking_out(b: Booking) -> BookingOut:
    return BookingOut(
        id=b.id,
        party_size=b.party_size,
        vip_pass_used=b.vip_pass_used,
        is_priority=bool(b.vip_pass_used),
        slot_id=b.slot_id,
        ride_id=b.slot.ride_id,
        ride_name=b.slot.ride.name,
        start_at=b.slot.start_at,
        end_at=b.slot.end_at,
        status=b.status,
        price_paid=b.price_paid,
        created_at=b.created_at,
    )


async def book(
    db: AsyncSession, user: User, slot_id: int, size=1, vip=False
) -> BookingOut:
    await coordinate(db)
    slot = await db.get(RideSlot, slot_id)
    if slot is None or slot.deleted_at:
        raise not_found("Không tìm thấy khung giờ")
    await coordinate(db, ride=slot.ride_id, user=user.id)
    await db.refresh(slot)
    ride = slot.ride
    if ride.deleted_at:
        raise not_found("Trò chơi đã lưu trữ")
    await db.refresh(ride)
    if ride.status != "OPEN":
        raise AppError(409, "RIDE_NOT_OPEN", "Trò chơi đang tạm ngừng hoạt động")
    if not ride.requires_booking:
        raise AppError(
            409,
            "NO_BOOKING_REQUIRED",
            "Trò chơi này vào chơi trực tiếp, không cần đặt khung giờ trước",
        )
    if ride.capacity_per_run * ride.booking_quota_percent // 100 == 0:
        raise AppError(409, "SLOT_FULL", "Trò chơi không nhận đặt lịch")
    if slot.start_at <= utcnow():
        raise AppError(409, "SLOT_STARTED", "Khung giờ đã bắt đầu")
    day = park_date_of(slot.start_at)
    if not await _has_ticket(db, user.id, day, ("ISSUED", "CHECKED_IN")):
        raise AppError(
            409, "NO_VALID_TICKET", "Bạn cần vé tham quan hợp lệ cho ngày này"
        )
    start, end = park_day_bounds(day)
    schedule = await ticket_service.get_schedule(db, day)
    from app.core.timeutil import park_datetime

    if (
        schedule.is_closed
        or slot.start_at < park_datetime(day, schedule.open_time)
        or slot.end_at > park_datetime(day, schedule.close_time)
    ):
        raise AppError(409, "PARK_CLOSED", "Khung giờ ngoài giờ mở cửa")
    if await db.scalar(
        select(Booking.id)
        .join(RideSlot)
        .where(
            Booking.user_id == user.id,
            Booking.status == "BOOKED",
            RideSlot.start_at < slot.end_at,
            RideSlot.end_at > slot.start_at,
        )
        .limit(1)
    ):
        raise AppError(409, "OVERLAP", "Trùng giờ đã đặt")
    ids = await allocate(db, user.id, day, size, vip, True)
    active_today = (
        await db.execute(
            select(func.count())
            .select_from(Booking)
            .join(RideSlot, Booking.slot_id == RideSlot.id)
            .where(
                Booking.user_id == user.id,
                Booking.status == "BOOKED",
                RideSlot.start_at >= start,
                RideSlot.start_at < end,
            )
        )
    ).scalar_one()
    if active_today >= MAX_ACTIVE_BOOKINGS_PER_DAY:
        raise AppError(409, "BOOKING_LIMIT", "Mỗi ngày chỉ được giữ tối đa 5 lượt đặt")

    # Giữ chỗ nguyên tử: không đọc-rồi-ghi, DB đảm bảo không overbook
    reserved = (
        await db.execute(
            update(RideSlot)
            .where(
                RideSlot.id == slot_id,
                RideSlot.booked_count + size <= RideSlot.capacity,
            )
            .values(booked_count=RideSlot.booked_count + size)
            .returning(RideSlot.id)
        )
    ).scalar_one_or_none()
    if reserved is None:
        raise AppError(409, "SLOT_FULL", "Khung giờ đã hết chỗ")

    booking = Booking(
        user_id=user.id,
        slot_id=slot_id,
        party_size=size,
        vip_pass_used=len(ids),
        vip_ticket_ids=ids,
        price_paid=0 if vip else ride.price * size,
    )
    db.add(booking)
    try:
        await db.flush()
    except IntegrityError as exc:
        raise AppError(409, "ALREADY_BOOKED", "Bạn đã đặt khung giờ này") from exc
    emit(db, "BOOKING_UPDATED", user.id, ride.id)
    if booking.price_paid > 0:
        await wallet_service.debit(
            db,
            user.id,
            booking.price_paid,
            f"Đặt lịch {ride.name} {slot.start_at.isoformat()}",
            "BOOKING",
            str(booking.id),
        )
    audit(
        db, "BOOKING_CREATED", user_id=user.id, booking_id=booking.id, slot_id=slot_id
    )
    await db.refresh(booking, ["slot", "created_at"])
    return booking_out(booking)


async def my_bookings(
    db: AsyncSession, user_id: int, limit: int, offset: int
) -> list[BookingOut]:
    stmt = (
        select(Booking)
        .join(RideSlot, Booking.slot_id == RideSlot.id)
        .where(Booking.user_id == user_id)
        .order_by(RideSlot.start_at.desc())
        .limit(limit)
        .offset(offset)
    )
    return [booking_out(b) for b in (await db.execute(stmt)).scalars().unique().all()]


async def get_own_booking(
    db: AsyncSession, user_id: int, booking_id: int, for_update: bool = False
) -> Booking:
    stmt = select(Booking).where(Booking.id == booking_id, Booking.user_id == user_id)
    if for_update:
        stmt = stmt.with_for_update(of=Booking)
    b = (await db.execute(stmt)).unique().scalar_one_or_none()
    if b is None:
        raise not_found("Không tìm thấy lượt đặt")
    return b


async def cancel_booking(db: AsyncSession, user: User, booking_id: int) -> BookingOut:
    await coordinate(db, user=user.id)
    b = await get_own_booking(db, user.id, booking_id, for_update=True)
    if b.status != "BOOKED" or b.slot.start_at - utcnow() < CANCEL_BEFORE:
        raise AppError(
            409, "CANNOT_CANCEL", "Chỉ huỷ được lượt đặt trước giờ chơi ít nhất 30 phút"
        )
    await refund_ride(db, b)
    audit(db, "BOOKING_CANCELLED", user_id=user.id, booking_id=b.id)
    await db.commit()
    return booking_out(b)


async def booking_qr(db: AsyncSession, user: User, booking_id: int) -> QrOut:
    b = await get_own_booking(db, user.id, booking_id)
    if b.status != "BOOKED" or b.slot.end_at <= utcnow():
        raise AppError(409, "QR_NOT_AVAILABLE", "Lượt đặt không còn hiệu lực")
    token, exp = get_qr_signer().issue("BOOKING", b.id, user.id)
    return QrOut(
        qr_token=token,
        expires_at=exp,
        ttl_seconds=max(0, exp - int(utcnow().timestamp())),
    )


# ---------------------------------------------------------------- Hàng đợi ảo
async def people(db, rid, status):
    return await db.scalar(
        select(func.coalesce(func.sum(QueueEntry.party_size), 0)).where(
            QueueEntry.ride_id == rid, QueueEntry.status == status
        )
    )


async def _position(db, e):
    ahead = await db.scalar(
        select(func.coalesce(func.sum(QueueEntry.party_size), 0)).where(
            QueueEntry.ride_id == e.ride_id,
            QueueEntry.status == "WAITING",
            or_(
                and_(QueueEntry.is_priority, not e.is_priority),
                and_(
                    QueueEntry.is_priority == e.is_priority,
                    or_(
                        QueueEntry.joined_at < e.joined_at,
                        and_(QueueEntry.joined_at == e.joined_at, QueueEntry.id < e.id),
                    ),
                ),
            ),
        )
    )
    return ahead + 1


async def queue_out(db: AsyncSession, e: QueueEntry) -> QueueEntryOut:
    position = await _position(db, e) if e.status == "WAITING" else None
    called = await people(db, e.ride_id, "CALLED") if position else 0
    return describe_entry(e, position, called)


def describe_entry(e, position, called):
    return QueueEntryOut(
        id=e.id,
        party_size=e.party_size,
        vip_pass_used=e.vip_pass_used,
        is_priority=e.is_priority,
        entry_mode=e.entry_mode,
        price_paid=e.price_paid,
        ride_id=e.ride_id,
        ride_name=e.ride.name,
        status=e.status,
        joined_at=e.joined_at,
        called_at=e.called_at,
        position=position,
        estimated_wait_minutes=estimate_wait(
            position + e.party_size - 1 + called, e.ride
        )
        if position
        else None,
    )


async def join_queue(
    db: AsyncSession, user: User, ride_id: int, data, walk=False
) -> QueueEntryOut:
    await coordinate(db, user=user.id, ride=ride_id)
    ride = await get_ride(db, ride_id)
    if ride.status != "OPEN":
        raise AppError(409, "RIDE_NOT_OPEN", "Trò chơi đang tạm ngừng hoạt động")
    if not await _has_ticket(db, user.id, park_today(), ("CHECKED_IN",)):
        raise AppError(
            409, "NOT_CHECKED_IN", "Bạn cần check-in vào công viên trước khi chơi"
        )
    if not await ticket_service.park_open_now(db):
        raise AppError(409, "PARK_CLOSED", "Công viên đóng cửa")
    size = data.party_size
    if walk:
        if ride.requires_booking:
            raise AppError(
                409,
                "BOOKING_REQUIRED",
                "Trò chơi này chạy theo suất cố định, vui lòng đặt khung giờ",
            )
        if ride.price == 0:
            raise AppError(
                409,
                "FREE_RIDE",
                "Trò chơi miễn phí — sau khi vào cổng bạn có thể vào chơi trực tiếp không cần mua lượt QR",
            )
        if size > ride.capacity_per_run:
            raise AppError(409, "GROUP_LIMIT", "Số người vượt sức chứa trò chơi")
    else:
        active = (
            await db.execute(
                select(func.count())
                .select_from(QueueEntry)
                .where(
                    QueueEntry.user_id == user.id,
                    QueueEntry.status.in_(("WAITING", "CALLED")),
                    QueueEntry.entry_mode != "WALK_UP",
                )
            )
        ).scalar_one()
        if active >= MAX_ACTIVE_QUEUES:
            raise AppError(
                409, "QUEUE_LIMIT", "Chỉ được xếp hàng tối đa 2 trò chơi cùng lúc"
            )
        if size > queue_capacity(ride):
            raise AppError(409, "GROUP_LIMIT", "Nhóm vượt sức chứa hàng chờ")
    ids = await allocate(db, user.id, park_today(), size, data.use_vip_pass)
    entry = QueueEntry(
        ride_id=ride_id,
        user_id=user.id,
        party_size=size,
        vip_pass_used=len(ids),
        vip_ticket_ids=ids,
        is_priority=bool(ids),
        price_paid=0 if ids else ride.price * size,
        entry_mode="WALK_UP" if walk else "QUEUE",
        status="CALLED" if walk else "WAITING",
        called_at=utcnow() if walk else None,
    )
    db.add(entry)
    try:
        await db.flush()
    except IntegrityError as exc:
        raise AppError(
            409, "ALREADY_IN_QUEUE", "Bạn đã ở trong hàng đợi trò chơi này"
        ) from exc
    if entry.price_paid:
        await wallet_service.debit(
            db, user.id, entry.price_paid, ride.name, "QUEUE", str(entry.id)
        )
    emit(db, "QUEUE_CALLED" if walk else "QUEUE_UPDATED", user.id, ride_id)
    await db.refresh(entry, ["joined_at", "ride"])
    out = await queue_out(db, entry)
    audit(db, "QUEUE_JOINED", user_id=user.id, ride_id=ride_id)
    return out


async def my_queue(db: AsyncSession, user_id: int) -> list[QueueEntryOut]:
    stmt = (
        select(QueueEntry)
        .where(
            QueueEntry.user_id == user_id, QueueEntry.status.in_(("WAITING", "CALLED"))
        )
        .order_by(QueueEntry.joined_at)
    )
    return [await queue_out(db, e) for e in (await db.execute(stmt)).scalars().all()]


async def get_own_entry(
    db: AsyncSession, user_id: int, entry_id: int, for_update: bool = False
) -> QueueEntry:
    stmt = select(QueueEntry).where(
        QueueEntry.id == entry_id, QueueEntry.user_id == user_id
    )
    if for_update:
        stmt = stmt.with_for_update(of=QueueEntry)
    e = (await db.execute(stmt)).scalar_one_or_none()
    if e is None:
        raise not_found("Không tìm thấy lượt xếp hàng")
    return e


async def leave_queue(db: AsyncSession, user: User, entry_id: int) -> None:
    await coordinate(db, user=user.id)
    e = await get_own_entry(db, user.id, entry_id, for_update=True)
    if e.status not in ("WAITING", "CALLED"):
        raise AppError(409, "CANNOT_LEAVE", "Lượt xếp hàng đã kết thúc")
    if e.status == "WAITING" or (e.entry_mode == "WALK_UP" and e.status == "CALLED"):
        await refund_ride(db, e)
    else:
        e.status = "CANCELLED"
        e.finished_at = utcnow()
        emit(db, "QUEUE_UPDATED", user.id, e.ride_id)
    await db.commit()


async def queue_qr(db: AsyncSession, user: User, entry_id: int) -> QrOut:
    e = await get_own_entry(db, user.id, entry_id)
    if e.entry_mode == "WALK_UP":
        if e.status != "CALLED" or park_date_of(e.joined_at) != park_today():
            raise AppError(409, "QR_NOT_AVAILABLE", "Vé lượt trò chơi không còn hiệu lực")
    elif (
        e.status != "CALLED"
        or not e.called_at
        or e.called_at + CALLED_TIMEOUT <= utcnow()
    ):
        raise AppError(409, "QR_NOT_AVAILABLE", "Chưa tới lượt của bạn")
    token, exp = get_qr_signer().issue("QUEUE", e.id, user.id)
    return QrOut(
        qr_token=token,
        expires_at=exp,
        ttl_seconds=max(0, exp - int(utcnow().timestamp())),
    )


async def queue_summary(db: AsyncSession, ride_id: int) -> RideQueueOut:
    ride = await get_ride(db, ride_id)
    rows = dict(
        (
            await db.execute(
                select(QueueEntry.status, func.sum(QueueEntry.party_size))
                .where(QueueEntry.ride_id == ride_id)
                .group_by(QueueEntry.status)
            )
        ).all()
    )
    waiting = rows.get("WAITING", 0)
    return RideQueueOut(
        ride_id=ride_id,
        waiting_count=waiting,
        called_count=rows.get("CALLED", 0),
        estimated_wait_minutes=estimate_wait(waiting + rows.get("CALLED", 0), ride),
    )


async def call_next(
    db: AsyncSession, staff: User, ride_id: int, count: int | None
) -> QueueCallOut:
    await coordinate(db, ride=ride_id)
    ride = await get_ride(db, ride_id)
    if ride.status != "OPEN" or not await ticket_service.park_open_now(db):
        raise AppError(409, "CLOSED", "Chưa mở cửa")
    now = utcnow()
    for expired in (
        await db.scalars(
            select(QueueEntry)
            .where(
                QueueEntry.ride_id == ride_id,
                QueueEntry.status == "CALLED",
                QueueEntry.called_at <= now - CALLED_TIMEOUT,
            )
            .with_for_update(of=QueueEntry)
        )
    ).all():
        expired.status = "EXPIRED"
        expired.finished_at = now
        emit(db, "QUEUE_EXPIRED", expired.user_id, ride_id)
    free = queue_capacity(ride) - await people(db, ride_id, "CALLED")
    if count:
        free = min(count, free)
    entries = (
        await db.scalars(
            select(QueueEntry)
            .where(QueueEntry.ride_id == ride_id, QueueEntry.status == "WAITING")
            .order_by(
                QueueEntry.is_priority.desc(), QueueEntry.joined_at, QueueEntry.id
            )
            .with_for_update(of=QueueEntry)
        )
    ).all()
    called = []
    for e in entries:
        if e.party_size > free:
            break
        free -= e.party_size
        e.status = "CALLED"
        e.called_at = now
        called.append(await queue_out(db, e))
        emit(db, "QUEUE_CALLED", e.user_id, ride_id, entry_id=e.id)
    audit(db, "QUEUE_CALLED", user_id=staff.id, ride_id=ride_id, count=len(called))
    waiting = await people(db, ride_id, "WAITING")
    await db.commit()
    return QueueCallOut(ride_id=ride_id, called=called, waiting_count=waiting)


async def board(db, rid):
    entries = (
        await db.scalars(
            select(QueueEntry)
            .where(
                QueueEntry.ride_id == rid, QueueEntry.status.in_(("WAITING", "CALLED"))
            )
            .order_by(
                QueueEntry.is_priority.desc(), QueueEntry.joined_at, QueueEntry.id
            )
        )
    ).all()
    bookings = (
        await db.scalars(
            select(Booking)
            .join(RideSlot)
            .where(
                RideSlot.ride_id == rid,
                Booking.status == "BOOKED",
                RideSlot.end_at > utcnow(),
                RideSlot.start_at < park_day_bounds(park_today())[1],
            )
            .order_by(RideSlot.start_at)
        )
    ).all()
    summary = await queue_summary(db, rid)
    rows = []
    position = 1
    codes = dict(
        (
            await db.execute(
                select(User.id, User.sample_code).where(
                    User.id.in_({e.user_id for e in entries})
                )
            )
        ).all()
    )
    for e in entries:
        waiting = e.status == "WAITING"
        rows.append(
            describe_entry(e, position if waiting else None, summary.called_count)
        )
        rows[-1].sample_code = codes.get(e.user_id)
        if waiting:
            position += e.party_size
    return dict(
        summary=summary,
        entries=rows,
        bookings=[booking_out(b) for b in bookings],
    )
