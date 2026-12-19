"""Vé tham quan và lịch hoạt động (skill park-business-rules)."""

from datetime import date, timedelta

from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import settings
from app.core.errors import AppError, not_found
from app.core.qr import get_qr_signer
from app.core.timeutil import (
    park_datetime,
    park_day_bounds,
    park_now,
    park_today,
    utcnow,
)
from app.models import (
    Booking,
    OperatingSchedule,
    PaymentIntent,
    RideSlot,
    Ticket,
    TicketOrder,
    TicketType,
    User,
)
from app.schemas import PurchaseItemIn, QrOut, ScheduleOut, TicketOut
from app.services import wallet_service
from app.services.audit import audit
from app.services.events import emit
from app.services.operations import coordinate

MAX_DAYS_AHEAD = 60


async def get_schedule(db: AsyncSession, day: date) -> ScheduleOut:
    s = await db.get(OperatingSchedule, day)
    if s and s.deleted_at:
        s = None
    sold = await db.scalar(
        select(func.count())
        .select_from(Ticket)
        .where(Ticket.visit_date == day, Ticket.status != "CANCELLED")
    )
    held = await db.scalar(
        select(func.coalesce(func.sum(PaymentIntent.held_qty), 0)).where(
            PaymentIntent.visit_date == day,
            PaymentIntent.status.in_(("PENDING", "AWAITING_CONFIRM")),
            PaymentIntent.expires_at > utcnow(),
        )
    )
    capacity = s.daily_capacity if s else 2000
    remaining = max(0, capacity - sold - held)
    if s is None:
        return ScheduleOut(
            day=day,
            open_time=settings.PARK_DEFAULT_OPEN,
            close_time=settings.PARK_DEFAULT_CLOSE,
            is_closed=False,
            note="",
            available=remaining,
            is_default=True,
        )
    return ScheduleOut(
        day=s.day,
        open_time=s.open_time,
        close_time=s.close_time,
        is_closed=s.is_closed,
        note=s.note,
        daily_capacity=capacity,
        available=0 if s.is_closed else remaining,
    )


async def park_open_now(db: AsyncSession) -> bool:
    now = park_now()
    s = await get_schedule(db, now.date())
    if s.is_closed:
        return False
    if not settings.PARK_ENFORCE_OPENING_HOURS:
        return True
    return s.open_time <= now.time() <= s.close_time


def ticket_out(t: Ticket) -> TicketOut:
    status = t.status
    if status == "ISSUED" and t.visit_date < park_today():
        status = "EXPIRED"
    return TicketOut(
        id=t.id,
        order_id=t.order_id,
        fast_pass_remaining=t.fast_pass_remaining,
        auto_checked_out=t.auto_checked_out,
        ticket_type_id=t.ticket_type_id,
        ticket_type_name=t.ticket_type.name,
        visit_date=t.visit_date,
        status=status,
        price_paid=t.price_paid,
        checked_in_at=t.checked_in_at,
        checked_out_at=t.checked_out_at,
        created_at=t.created_at,
    )


async def list_ticket_types(
    db: AsyncSession, only_active: bool = True
) -> list[TicketType]:
    stmt = (
        select(TicketType)
        .where(TicketType.deleted_at.is_(None))
        .order_by(TicketType.price)
    )
    if only_active:
        stmt = stmt.where(TicketType.is_active.is_(True))
    return list((await db.execute(stmt)).scalars().all())


async def quote(db, data):
    day = data.visit_date
    await coordinate(db, day=day)
    if not park_today() <= day <= park_today() + timedelta(days=MAX_DAYS_AHEAD):
        raise AppError(422, "INVALID_VISIT_DATE", "Chọn ngày trong 60 ngày tới")
    schedule = await get_schedule(db, day)
    if schedule.is_closed:
        raise AppError(409, "PARK_CLOSED", "Ngày nghỉ")
    cutoff = (
        park_datetime(day, schedule.close_time) - timedelta(minutes=30)
        if settings.PARK_ENFORCE_OPENING_HOURS
        else None
    )
    if cutoff and utcnow() >= cutoff:
        raise AppError(409, "SALES_CLOSED", "Đã ngừng bán vé")
    items = data.items or [
        PurchaseItemIn(ticket_type_id=data.ticket_type_id, quantity=data.quantity)
    ]
    if sum(i.quantity for i in items) > schedule.available:
        raise AppError(409, "CAPACITY", "Không còn đủ vé")
    lines = []
    for i in items:
        tt = await db.get(TicketType, i.ticket_type_id)
        if not tt or tt.deleted_at or not tt.is_active:
            raise not_found("Hạng vé ngừng bán")
        lines.append(
            dict(
                ticket_type_id=tt.id,
                quantity=i.quantity,
                price=tt.price,
                quota=tt.fast_pass_quota,
            )
        )
    return lines, sum(l["quantity"] * l["price"] for l in lines), cutoff


async def issue_order(db, uid, day, lines, total, method, staff=None, intent=None):
    order = TicketOrder(
        user_id=uid,
        visit_date=day,
        total_amount=total,
        payment_method=method,
        created_by_staff_id=staff,
        payment_intent_id=intent,
    )
    db.add(order)
    await db.flush()
    result = []
    for line in lines:
        tt = await db.get(TicketType, line["ticket_type_id"])
        for _ in range(line["quantity"]):
            t = Ticket(
                user_id=uid,
                ticket_type=tt,
                visit_date=day,
                order_id=order.id,
                price_paid=line["price"],
                fast_pass_remaining=line["quota"],
            )
            db.add(t)
            result.append(t)
    await db.flush()
    if method == "WALLET":
        await wallet_service.debit(
            db, uid, total, f"Mua vé đơn #{order.id}", "ORDER", str(order.id)
        )
    audit(
        db,
        "TICKET_PURCHASED",
        user_id=staff or uid,
        order_id=order.id,
        total=total,
        customer=uid,
        method=method,
    )
    emit(db, "TICKETS_UPDATED", uid, order_id=order.id)
    return [ticket_out(t) for t in result]


async def purchase_order(db, uid, data, staff=None):
    from app.models import PaymentSwitch

    switch = await db.get(PaymentSwitch, "WALLET")
    if not staff and switch and not switch.enabled:
        raise AppError(409, "OFF", "Đã tắt mua vé bằng ví")
    lines, total, _ = await quote(db, data)
    return await issue_order(
        db, uid, data.visit_date, lines, total, "POS_CASH" if staff else "WALLET", staff
    )


async def list_orders(db, uid, limit, offset):
    stmt = (
        select(TicketOrder).order_by(TicketOrder.id.desc()).limit(limit).offset(offset)
    )
    if uid:
        stmt = stmt.where(TicketOrder.user_id == uid)
    return (await db.scalars(stmt)).all()


async def batch_ticket_qr(db, user, ids):
    if len(set(ids)) != len(ids):
        raise AppError(422, "DUPLICATE", "Vé bị trùng")
    tickets = (
        await db.scalars(
            select(Ticket).where(
                Ticket.id.in_(ids),
                Ticket.user_id == user.id,
                Ticket.visit_date == park_today(),
            )
        )
    ).all()
    states = {t.status for t in tickets}
    if len(tickets) != len(ids) or not (
        states <= {"ISSUED", "TEMP_OUT"} or states == {"CHECKED_IN"}
    ):
        raise AppError(409, "QR_NOT_AVAILABLE", "Chọn vé hôm nay cùng chiều qua cổng")
    token, exp = get_qr_signer().issue_batch(ids, user.id)
    return QrOut(
        qr_token=token,
        expires_at=exp,
        ttl_seconds=max(0, exp - int(utcnow().timestamp())),
    )


async def my_tickets(
    db: AsyncSession, user_id: int, limit: int, offset: int
) -> list[TicketOut]:
    stmt = (
        select(Ticket)
        .where(Ticket.user_id == user_id)
        .order_by(Ticket.visit_date.desc(), Ticket.id.desc())
        .limit(limit)
        .offset(offset)
    )
    return [ticket_out(t) for t in (await db.execute(stmt)).scalars().all()]


async def get_own_ticket(
    db: AsyncSession, user_id: int, ticket_id: int, for_update: bool = False
) -> Ticket:
    # Lọc theo chủ sở hữu → vé người khác trả 404 (chống IDOR, ASVS 8.2.2)
    stmt = select(Ticket).where(Ticket.id == ticket_id, Ticket.user_id == user_id)
    if for_update:
        stmt = stmt.with_for_update(of=Ticket)
    t = (await db.execute(stmt)).scalar_one_or_none()
    if t is None:
        raise not_found("Không tìm thấy vé")
    return t


async def refund_ticket(db, t, actor):
    if t.status != "ISSUED" or t.visit_date < park_today():
        raise AppError(409, "CANNOT_CANCEL", "Chỉ hủy vé chưa sử dụng còn hạn")
    t.status = "CANCELLED"
    await wallet_service.credit(
        db, t.user_id, t.price_paid, "REFUND", f"Hoàn vé #{t.id}", "TICKET", str(t.id)
    )
    audit(db, "TICKET_CANCELLED", user_id=actor, ticket_id=t.id)
    emit(db, "TICKETS_UPDATED", t.user_id, ticket_id=t.id)


async def cancel(db, user, ticket_id, manual=False):
    from app.services.ride_service import refund_ride

    uid = (
        await db.scalar(select(Ticket.user_id).where(Ticket.id == ticket_id))
        if manual
        else user.id
    )
    if not uid:
        raise not_found("Không tìm thấy vé")
    await coordinate(db, user=uid)
    t = await get_own_ticket(db, uid, ticket_id, True)
    await refund_ticket(db, t, user.id)
    remaining = await db.scalar(
        select(Ticket.id)
        .where(
            Ticket.user_id == uid,
            Ticket.visit_date == t.visit_date,
            Ticket.status.in_(("ISSUED", "CHECKED_IN", "TEMP_OUT")),
        )
        .limit(1)
    )
    if not remaining:
        start, end = park_day_bounds(t.visit_date)
        for b in (
            await db.scalars(
                select(Booking)
                .join(RideSlot)
                .where(
                    Booking.user_id == uid,
                    Booking.status == "BOOKED",
                    RideSlot.start_at >= start,
                    RideSlot.start_at < end,
                )
                .with_for_update(of=Booking)
            )
        ).all():
            await refund_ride(db, b)
    await db.commit()
    return ticket_out(t)


async def ticket_qr(db: AsyncSession, user: User, ticket_id: int) -> QrOut:
    t = await get_own_ticket(db, user.id, ticket_id)
    if t.visit_date != park_today() or t.status not in (
        "ISSUED",
        "CHECKED_IN",
        "TEMP_OUT",
    ):
        raise AppError(
            409,
            "QR_NOT_AVAILABLE",
            "Chỉ tạo QR cho vé còn hiệu lực trong ngày tham quan",
        )
    token, exp = get_qr_signer().issue("TICKET", t.id, user.id)
    return QrOut(
        qr_token=token,
        expires_at=exp,
        ttl_seconds=max(0, exp - int(utcnow().timestamp())),
    )
