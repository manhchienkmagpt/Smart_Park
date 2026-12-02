"""API quản trị — chỉ ADMIN (RBAC theo từng quyền)."""

from datetime import date, datetime, timedelta
from typing import Annotated

from fastapi import APIRouter, Depends, Query, Request, status
from sqlalchemy import func, or_, select, update
from sqlalchemy.exc import IntegrityError

from app.api.deps import DB, Limit, Offset, require
from app.core.errors import AppError, not_found
from app.core.ratelimit import client_ip
from app.core.rbac import Perm
from app.core.timeutil import park_datetime, park_day_bounds, park_today
from app.models import (
    AuditLog,
    OperatingSchedule,
    QueueEntry,
    RefreshToken,
    Ride,
    RideSlot,
    Ticket,
    TicketType,
    User,
    WalletTransaction,
)
from app.schemas import (
    AdminTicketOut,
    AdminTransactionOut,
    AdminUserOut,
    AdminUserPatch,
    AuditLogOut,
    RideIn,
    RideOut,
    RidePatch,
    ScheduleIn,
    ScheduleOut,
    SlotGenerateIn,
    SlotOut,
    StatsOut,
    TicketTypeIn,
    TicketTypeOut,
    TicketTypePatch,
)
from app.core.timeutil import utcnow
from app.services import ride_service, ticket_service
from app.services.audit import audit

router = APIRouter(prefix="/admin", tags=["admin"])

UserAdmin = Annotated[User, Depends(require(Perm.USER_MANAGE))]
CatalogAdmin = Annotated[User, Depends(require(Perm.CATALOG_MANAGE))]
TicketAdmin = Annotated[User, Depends(require(Perm.TICKET_READ_ALL))]
TxAdmin = Annotated[User, Depends(require(Perm.TRANSACTION_READ_ALL))]
AuditAdmin = Annotated[User, Depends(require(Perm.AUDIT_READ))]


# ------------------------------------------------------------------ Thống kê
@router.get("/stats", response_model=StatsOut)
async def stats(_: TicketAdmin, db: DB):
    today = park_today()
    start, end = park_day_bounds(today)
    scalar = lambda stmt: db.scalar(stmt)  # noqa: E731
    return StatsOut(
        users=await scalar(select(func.count()).select_from(User)),
        visitors_today=await scalar(select(func.count()).select_from(Ticket).where(
            Ticket.visit_date == today, Ticket.status.in_(("CHECKED_IN", "CHECKED_OUT")))),
        tickets_sold_today=await scalar(select(func.count()).select_from(Ticket).where(
            Ticket.created_at >= start, Ticket.created_at < end)),
        revenue_today=-(await scalar(select(func.coalesce(func.sum(WalletTransaction.amount), 0))
                                     .where(WalletTransaction.type == "PAYMENT",
                                            WalletTransaction.created_at >= start,
                                            WalletTransaction.created_at < end))),
        rides_open=await scalar(select(func.count()).select_from(Ride).where(Ride.status == "OPEN")),
        waiting_in_queues=await scalar(select(func.count()).select_from(QueueEntry)
                                       .where(QueueEntry.status == "WAITING")),
    )


# ------------------------------------------------------------------ Người dùng
@router.get("/users", response_model=list[AdminUserOut])
async def list_users(_: UserAdmin, db: DB, limit: Limit = 50, offset: Offset = 0,
                     search: Annotated[str | None, Query(max_length=100)] = None,
                     role: Annotated[str | None, Query(pattern="^(VISITOR|STAFF|ADMIN)$")] = None):
    stmt = select(User).order_by(User.id).limit(limit).offset(offset)
    if search:
        # Tham số hoá qua SQLAlchemy (ASVS 1.2.4); escape ký tự wildcard của LIKE
        pattern = "%" + search.lower().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        stmt = stmt.where(or_(User.email.like(pattern, escape="\\"),
                              func.lower(User.full_name).like(pattern, escape="\\")))
    if role:
        stmt = stmt.where(User.role == role)
    return (await db.execute(stmt)).scalars().all()


@router.patch("/users/{user_id}", response_model=AdminUserOut)
async def patch_user(user_id: int, data: AdminUserPatch, admin: UserAdmin, db: DB,
                     request: Request):
    target = (await db.execute(select(User).where(User.id == user_id).with_for_update())
              ).scalar_one_or_none()
    if target is None:
        raise not_found("Không tìm thấy người dùng")
    if target.id == admin.id and (data.role not in (None, "ADMIN") or data.is_active is False):
        raise AppError(409, "SELF_DEMOTION", "Không thể tự hạ quyền hoặc khoá chính mình")
    changed = False
    if data.role is not None and data.role != target.role:
        audit(db, "ROLE_CHANGED", user_id=admin.id, ip=client_ip(request), target=target.id,
              old=target.role, new=data.role)
        target.role = data.role
        changed = True
    if data.is_active is not None and data.is_active != target.is_active:
        audit(db, "USER_ACTIVATED" if data.is_active else "USER_DEACTIVATED", user_id=admin.id,
              ip=client_ip(request), target=target.id)
        target.is_active = data.is_active
        changed = True
    if data.unlock:
        target.locked_until = None
        target.failed_login_count = 0
        audit(db, "USER_UNLOCKED", user_id=admin.id, target=target.id)
    if changed:
        # Đổi vai trò/khoá → thu hồi mọi phiên đang có của người đó
        target.token_version += 1
        await db.execute(update(RefreshToken)
                         .where(RefreshToken.user_id == target.id, RefreshToken.revoked_at.is_(None))
                         .values(revoked_at=utcnow()))
    await db.commit()
    return target


# ------------------------------------------------------------------ Loại vé & vé
@router.get("/ticket-types", response_model=list[TicketTypeOut])
async def all_ticket_types(_: CatalogAdmin, db: DB):
    return await ticket_service.list_ticket_types(db, only_active=False)


@router.post("/ticket-types", response_model=TicketTypeOut, status_code=status.HTTP_201_CREATED)
async def create_ticket_type(data: TicketTypeIn, admin: CatalogAdmin, db: DB):
    tt = TicketType(**data.model_dump())
    db.add(tt)
    try:
        await db.flush()
    except IntegrityError as exc:
        raise AppError(409, "DUPLICATE_CODE", "Mã loại vé đã tồn tại") from exc
    audit(db, "TICKET_TYPE_CREATED", user_id=admin.id, ticket_type_id=tt.id)
    await db.commit()
    return tt


@router.patch("/ticket-types/{type_id}", response_model=TicketTypeOut)
async def patch_ticket_type(type_id: int, data: TicketTypePatch, admin: CatalogAdmin, db: DB):
    tt = await db.get(TicketType, type_id)
    if tt is None:
        raise not_found("Không tìm thấy loại vé")
    for k, v in data.model_dump(exclude_unset=True).items():
        if v is not None:
            setattr(tt, k, v)
    audit(db, "TICKET_TYPE_UPDATED", user_id=admin.id, ticket_type_id=tt.id)
    await db.commit()
    return tt


@router.get("/tickets", response_model=list[AdminTicketOut])
async def all_tickets(_: TicketAdmin, db: DB, limit: Limit = 50, offset: Offset = 0,
                      visit_date: date | None = None,
                      status_: Annotated[str | None, Query(alias="status",
                                         pattern="^(ISSUED|CHECKED_IN|CHECKED_OUT|CANCELLED)$")] = None):
    stmt = select(Ticket).order_by(Ticket.id.desc()).limit(limit).offset(offset)
    if visit_date:
        stmt = stmt.where(Ticket.visit_date == visit_date)
    if status_:
        stmt = stmt.where(Ticket.status == status_)
    tickets = (await db.execute(stmt)).scalars().all()
    return [AdminTicketOut(**ticket_service.ticket_out(t).model_dump(), user_id=t.user_id)
            for t in tickets]


# ------------------------------------------------------------------ Trò chơi & khung giờ
@router.post("/rides", response_model=RideOut, status_code=status.HTTP_201_CREATED)
async def create_ride(data: RideIn, admin: CatalogAdmin, db: DB):
    ride = Ride(**data.model_dump())
    db.add(ride)
    try:
        await db.flush()
    except IntegrityError as exc:
        raise AppError(409, "DUPLICATE_NAME", "Tên trò chơi đã tồn tại") from exc
    audit(db, "RIDE_CREATED", user_id=admin.id, ride_id=ride.id)
    await db.commit()
    return RideOut.model_validate(ride)


@router.patch("/rides/{ride_id}", response_model=RideOut)
async def patch_ride(ride_id: int, data: RidePatch, admin: CatalogAdmin, db: DB):
    ride = await ride_service.get_ride(db, ride_id)
    for k, v in data.model_dump(exclude_unset=True).items():
        if v is not None or k in ("image_url", "min_height_cm"):
            setattr(ride, k, v)
    audit(db, "RIDE_UPDATED", user_id=admin.id, ride_id=ride.id)
    await db.commit()
    return await ride_service.ride_detail(db, ride_id)


@router.post("/rides/{ride_id}/slots", response_model=list[SlotOut],
             status_code=status.HTTP_201_CREATED)
async def generate_slots(ride_id: int, data: SlotGenerateIn, admin: CatalogAdmin, db: DB):
    ride = await ride_service.get_ride(db, ride_id)
    created: list[RideSlot] = []
    cur = park_datetime(data.day, data.start_time)
    last = park_datetime(data.day, data.end_time)
    step = timedelta(minutes=data.interval_minutes)
    duration = timedelta(minutes=ride.duration_minutes)
    existing = set((await db.execute(select(RideSlot.start_at).where(
        RideSlot.ride_id == ride_id, RideSlot.start_at >= cur, RideSlot.start_at <= last))).scalars())
    while cur + duration <= last and len(created) < 200:
        if cur not in existing:
            slot = RideSlot(ride_id=ride_id, start_at=cur, end_at=cur + duration,
                            capacity=data.capacity, booked_count=0)
            db.add(slot)
            created.append(slot)
        cur += step
    await db.flush()
    audit(db, "SLOTS_GENERATED", user_id=admin.id, ride_id=ride_id, count=len(created))
    await db.commit()
    return [ride_service.slot_out(s) for s in created]


# ------------------------------------------------------------------ Lịch hoạt động
@router.get("/schedules", response_model=list[ScheduleOut])
async def schedules(_: CatalogAdmin, db: DB, start: date | None = None,
                    days: Annotated[int, Query(ge=1, le=62)] = 14):
    first = start or park_today()
    return [await ticket_service.get_schedule(db, first + timedelta(days=i)) for i in range(days)]


@router.put("/schedules/{day}", response_model=ScheduleOut)
async def put_schedule(day: date, data: ScheduleIn, admin: CatalogAdmin, db: DB):
    s = await db.get(OperatingSchedule, day)
    if s is None:
        s = OperatingSchedule(day=day, **data.model_dump())
        db.add(s)
    else:
        for k, v in data.model_dump().items():
            setattr(s, k, v)
    audit(db, "SCHEDULE_UPDATED", user_id=admin.id, day=day.isoformat())
    await db.commit()
    return await ticket_service.get_schedule(db, day)


# ------------------------------------------------------------------ Giao dịch & audit
@router.get("/transactions", response_model=list[AdminTransactionOut])
async def transactions(_: TxAdmin, db: DB, limit: Limit = 50, offset: Offset = 0,
                       user_id: int | None = None):
    stmt = (select(WalletTransaction)
            .order_by(WalletTransaction.created_at.desc(), WalletTransaction.id.desc())
            .limit(limit).offset(offset))
    if user_id:
        stmt = stmt.where(WalletTransaction.user_id == user_id)
    return (await db.execute(stmt)).scalars().all()


@router.get("/audit-logs", response_model=list[AuditLogOut])
async def audit_logs(_: AuditAdmin, db: DB, limit: Limit = 50, offset: Offset = 0,
                     action: Annotated[str | None, Query(pattern="^[A-Z_]{2,40}$")] = None,
                     user_id: int | None = None, since: datetime | None = None):
    stmt = select(AuditLog).order_by(AuditLog.id.desc()).limit(limit).offset(offset)
    if action:
        stmt = stmt.where(AuditLog.action == action)
    if user_id:
        stmt = stmt.where(AuditLog.user_id == user_id)
    if since:
        stmt = stmt.where(AuditLog.created_at >= since)
    return (await db.execute(stmt)).scalars().all()
