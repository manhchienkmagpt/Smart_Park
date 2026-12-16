"""Vé tham quan và lịch hoạt động (skill park-business-rules)."""

from datetime import date, timedelta

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import settings
from app.core.errors import AppError, not_found
from app.core.qr import get_qr_signer
from app.core.timeutil import park_now, park_today, utcnow
from app.models import OperatingSchedule, Ticket, TicketType, User
from app.schemas import QrOut, ScheduleOut, TicketOut
from app.services import wallet_service
from app.services.audit import audit

MAX_DAYS_AHEAD = 60


async def get_schedule(db: AsyncSession, day: date) -> ScheduleOut:
    s = await db.get(OperatingSchedule, day)
    if s is None:
        return ScheduleOut(day=day, open_time=settings.PARK_DEFAULT_OPEN,
                           close_time=settings.PARK_DEFAULT_CLOSE, is_closed=False, note="",
                           is_default=True)
    return ScheduleOut(day=s.day, open_time=s.open_time, close_time=s.close_time,
                       is_closed=s.is_closed, note=s.note)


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
        id=t.id, ticket_type_id=t.ticket_type_id, ticket_type_name=t.ticket_type.name,
        visit_date=t.visit_date, status=status, price_paid=t.price_paid,
        checked_in_at=t.checked_in_at, checked_out_at=t.checked_out_at, created_at=t.created_at,
    )


async def list_ticket_types(db: AsyncSession, only_active: bool = True) -> list[TicketType]:
    stmt = select(TicketType).order_by(TicketType.price)
    if only_active:
        stmt = stmt.where(TicketType.is_active.is_(True))
    return list((await db.execute(stmt)).scalars().all())


async def purchase(db: AsyncSession, user: User, ticket_type_id: int, visit_date: date,
                   quantity: int) -> list[TicketOut]:
    today = park_today()
    if visit_date < today or visit_date > today + timedelta(days=MAX_DAYS_AHEAD):
        raise AppError(422, "INVALID_VISIT_DATE",
                       f"Ngày tham quan phải từ hôm nay đến {MAX_DAYS_AHEAD} ngày tới")
    if (await get_schedule(db, visit_date)).is_closed:
        raise AppError(409, "PARK_CLOSED", "Công viên đóng cửa vào ngày đã chọn")
    tt = await db.get(TicketType, ticket_type_id)
    if tt is None or not tt.is_active:
        raise not_found("Loại vé không tồn tại")

    tickets = [
        Ticket(user_id=user.id, ticket_type_id=tt.id, visit_date=visit_date, price_paid=tt.price)
        for _ in range(quantity)
    ]
    db.add_all(tickets)
    await db.flush()
    total = tt.price * quantity  # giá do server tính
    ids = ",".join(str(t.id) for t in tickets)
    await wallet_service.debit(db, user.id, total,
                               f"Mua {quantity} {tt.name} ngày {visit_date:%d/%m/%Y}",
                               "TICKET", ids)
    audit(db, "TICKET_PURCHASED", user_id=user.id, ticket_ids=ids, total=total)
    for t in tickets:
        t.ticket_type = tt
    return [ticket_out(t) for t in tickets]


async def my_tickets(db: AsyncSession, user_id: int, limit: int, offset: int) -> list[TicketOut]:
    stmt = (
        select(Ticket).where(Ticket.user_id == user_id)
        .order_by(Ticket.visit_date.desc(), Ticket.id.desc()).limit(limit).offset(offset)
    )
    return [ticket_out(t) for t in (await db.execute(stmt)).scalars().all()]


async def get_own_ticket(db: AsyncSession, user_id: int, ticket_id: int,
                         for_update: bool = False) -> Ticket:
    # Lọc theo chủ sở hữu → vé người khác trả 404 (chống IDOR, ASVS 8.2.2)
    stmt = select(Ticket).where(Ticket.id == ticket_id, Ticket.user_id == user_id)
    if for_update:
        stmt = stmt.with_for_update(of=Ticket)
    t = (await db.execute(stmt)).scalar_one_or_none()
    if t is None:
        raise not_found("Không tìm thấy vé")
    return t


async def cancel(db: AsyncSession, user: User, ticket_id: int) -> TicketOut:
    t = await get_own_ticket(db, user.id, ticket_id, for_update=True)
    if t.status != "ISSUED" or t.visit_date <= park_today():
        raise AppError(409, "CANNOT_CANCEL", "Chỉ huỷ được vé chưa sử dụng trước ngày tham quan")
    t.status = "CANCELLED"
    await wallet_service.credit(db, user.id, t.price_paid, "REFUND", f"Hoàn tiền vé #{t.id}",
                                "TICKET", str(t.id))
    audit(db, "TICKET_CANCELLED", user_id=user.id, ticket_id=t.id)
    await db.commit()
    return ticket_out(t)


async def ticket_qr(db: AsyncSession, user: User, ticket_id: int) -> QrOut:
    t = await get_own_ticket(db, user.id, ticket_id)
    if t.visit_date != park_today() or t.status not in ("ISSUED", "CHECKED_IN"):
        raise AppError(409, "QR_NOT_AVAILABLE",
                       "Chỉ tạo QR cho vé còn hiệu lực trong ngày tham quan")
    token, exp = get_qr_signer().issue("TICKET", t.id, user.id)
    return QrOut(qr_token=token, expires_at=exp, ttl_seconds=max(0, exp - int(utcnow().timestamp())))
