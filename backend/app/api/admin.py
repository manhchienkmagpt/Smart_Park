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
from app.core.security import hash_password
from app.core.timeutil import park_datetime, park_day_bounds, park_today, utcnow
from app.models import (
    AuditLog,
    Booking,
    MapPoint,
    OperatingSchedule,
    QueueEntry,
    RefreshToken,
    Ride,
    RideSlot,
    Ticket,
    TicketOrder,
    TicketType,
    User,
    Wallet,
    WalletTransaction,
)
from app.schemas import (
    AdminTicketOut,
    AdminTransactionOut,
    AdminUserOut,
    AdminUserPatch,
    AuditLogOut,
    CreateEmployee,
    ImpactPreviewOut,
    OrderOut,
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
from app.services import incidents, ride_service, ticket_service
from app.services.audit import audit
from app.services.events import emit
from app.services.operations import coordinate
from app.services.park_map import NODES, place_ride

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
    payments = await scalar(
        select(func.coalesce(func.sum(-WalletTransaction.amount), 0)).where(
            WalletTransaction.type == "PAYMENT",
            WalletTransaction.created_at >= start,
            WalletTransaction.created_at < end,
        )
    )
    external = await scalar(
        select(func.coalesce(func.sum(TicketOrder.total_amount), 0)).where(
            TicketOrder.payment_method != "WALLET",
            TicketOrder.created_at >= start,
            TicketOrder.created_at < end,
        )
    )
    refunds = await scalar(
        select(func.coalesce(func.sum(WalletTransaction.amount), 0)).where(
            WalletTransaction.type == "REFUND",
            WalletTransaction.created_at >= start,
            WalletTransaction.created_at < end,
        )
    )
    net = payments + external - refunds
    return StatsOut(
        net_revenue_today=net,
        refunds_today=refunds,
        visitors_in_park_now=await scalar(
            select(func.count())
            .select_from(Ticket)
            .where(Ticket.visit_date == today, Ticket.status == "CHECKED_IN")
        ),
        users=await scalar(
            select(func.count()).select_from(User).where(User.deleted_at.is_(None))
        ),
        visitors_today=await scalar(
            select(func.count())
            .select_from(Ticket)
            .where(Ticket.visit_date == today, Ticket.checked_in_at.is_not(None))
        ),
        tickets_sold_today=await scalar(
            select(func.count())
            .select_from(Ticket)
            .where(
                Ticket.status != "CANCELLED",
                Ticket.created_at >= start,
                Ticket.created_at < end,
            )
        ),
        revenue_today=net,
        rides_open=await scalar(
            select(func.count())
            .select_from(Ride)
            .where(Ride.status == "OPEN", Ride.deleted_at.is_(None))
        ),
        waiting_in_queues=await scalar(
            select(func.coalesce(func.sum(QueueEntry.party_size), 0)).where(
                QueueEntry.status == "WAITING"
            )
        ),
    )


# ------------------------------------------------------------------ Người dùng
@router.get("/users", response_model=list[AdminUserOut])
async def list_users(
    _: UserAdmin,
    db: DB,
    limit: Limit = 50,
    offset: Offset = 0,
    search: Annotated[str | None, Query(max_length=100)] = None,
    role: Annotated[str | None, Query(pattern="^(VISITOR|STAFF|ADMIN)$")] = None,
):
    stmt = (
        select(User)
        .where(User.deleted_at.is_(None))
        .order_by(User.id)
        .limit(limit)
        .offset(offset)
    )
    if search:
        # Tham số hoá qua SQLAlchemy (ASVS 1.2.4); escape ký tự wildcard của LIKE
        pattern = (
            "%"
            + search.lower()
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
            + "%"
        )
        stmt = stmt.where(
            or_(
                User.email.like(pattern, escape="\\"),
                func.lower(User.full_name).like(pattern, escape="\\"),
            )
        )
    if role:
        stmt = stmt.where(User.role == role)
    return (await db.execute(stmt)).scalars().all()


@router.patch("/users/{user_id}", response_model=AdminUserOut)
async def patch_user(
    user_id: int, data: AdminUserPatch, admin: UserAdmin, db: DB, request: Request
):
    target = (
        await db.execute(select(User).where(User.id == user_id).with_for_update())
    ).scalar_one_or_none()
    if target is None or target.deleted_at:
        raise not_found("Không tìm thấy người dùng")
    if target.id == admin.id and (
        data.role not in (None, "ADMIN") or data.is_active is False
    ):
        raise AppError(
            409, "SELF_DEMOTION", "Không thể tự hạ quyền hoặc khoá chính mình"
        )
    changed = False
    if data.role is not None and data.role != target.role:
        audit(
            db,
            "ROLE_CHANGED",
            user_id=admin.id,
            ip=client_ip(request),
            target=target.id,
            old=target.role,
            new=data.role,
        )
        target.role = data.role
        changed = True
    if data.is_active is not None and data.is_active != target.is_active:
        audit(
            db,
            "USER_ACTIVATED" if data.is_active else "USER_DEACTIVATED",
            user_id=admin.id,
            ip=client_ip(request),
            target=target.id,
        )
        target.is_active = data.is_active
        changed = True
    if data.unlock:
        target.locked_until = None
        target.failed_login_count = 0
        audit(db, "USER_UNLOCKED", user_id=admin.id, target=target.id)
    if {"assigned_station_type", "assigned_ride_id", "role"} & data.model_fields_set:
        station = (
            data.assigned_station_type
            if "assigned_station_type" in data.model_fields_set
            else target.assigned_station_type
        )
        rid = (
            data.assigned_ride_id
            if "assigned_ride_id" in data.model_fields_set
            else target.assigned_ride_id
        )
        await assign(db, target, station, rid)
        audit(
            db,
            "STATION_ASSIGNED",
            user_id=admin.id,
            target=target.id,
            station=target.assigned_station_type,
            ride_id=target.assigned_ride_id,
        )
        changed = True
    if changed:
        # Đổi vai trò/khoá → thu hồi mọi phiên đang có của người đó
        target.token_version += 1
        await db.execute(
            update(RefreshToken)
            .where(RefreshToken.user_id == target.id, RefreshToken.revoked_at.is_(None))
            .values(revoked_at=utcnow())
        )
    await db.commit()
    return target


# ------------------------------------------------------------------ Loại vé & vé
@router.get("/ticket-types", response_model=list[TicketTypeOut])
async def all_ticket_types(_: CatalogAdmin, db: DB):
    return await ticket_service.list_ticket_types(db, only_active=False)


@router.post(
    "/ticket-types", response_model=TicketTypeOut, status_code=status.HTTP_201_CREATED
)
async def create_ticket_type(data: TicketTypeIn, admin: CatalogAdmin, db: DB):
    tt = TicketType(**data.model_dump())
    db.add(tt)
    try:
        await db.flush()
    except IntegrityError as exc:
        raise AppError(409, "DUPLICATE_CODE", "Mã loại vé đã tồn tại") from exc
    emit(db, "STATS_UPDATED")
    audit(db, "TICKET_TYPE_CREATED", user_id=admin.id, ticket_type_id=tt.id)
    await db.commit()
    return tt


@router.patch("/ticket-types/{type_id}", response_model=TicketTypeOut)
async def patch_ticket_type(
    type_id: int, data: TicketTypePatch, admin: CatalogAdmin, db: DB
):
    tt = await db.get(TicketType, type_id)
    if tt is None or tt.deleted_at:
        raise not_found("Không tìm thấy loại vé")
    for k, v in data.model_dump(exclude_unset=True).items():
        if v is not None or k in ("min_height_cm", "max_height_cm"):
            setattr(tt, k, v)
    emit(db, "STATS_UPDATED")
    audit(db, "TICKET_TYPE_UPDATED", user_id=admin.id, ticket_type_id=tt.id)
    await db.commit()
    return tt


@router.get("/tickets", response_model=list[AdminTicketOut])
async def all_tickets(
    _: TicketAdmin,
    db: DB,
    limit: Limit = 50,
    offset: Offset = 0,
    visit_date: date | None = None,
    status_: Annotated[
        str | None,
        Query(
            alias="status",
            pattern="^(ISSUED|CHECKED_IN|TEMP_OUT|CHECKED_OUT|CANCELLED)$",
        ),
    ] = None,
):
    stmt = select(Ticket).order_by(Ticket.id.desc()).limit(limit).offset(offset)
    if visit_date:
        stmt = stmt.where(Ticket.visit_date == visit_date)
    if status_:
        stmt = stmt.where(Ticket.status == status_)
    tickets = (await db.execute(stmt)).scalars().all()
    return [
        AdminTicketOut(**ticket_service.ticket_out(t).model_dump(), user_id=t.user_id)
        for t in tickets
    ]


# ------------------------------------------------------------------ Trò chơi & khung giờ
@router.post("/rides", response_model=RideOut, status_code=status.HTTP_201_CREATED)
async def create_ride(data: RideIn, admin: CatalogAdmin, db: DB):
    await coordinate(db, exclusive=True)
    ride = Ride(**data.model_dump())
    db.add(ride)
    try:
        await db.flush()
    except IntegrityError as exc:
        raise AppError(409, "DUPLICATE_NAME", "Tên trò chơi đã tồn tại") from exc
    emit(db, "RIDE_STATUS_CHANGED", ride=ride.id)
    await place_ride(db, ride)
    audit(db, "RIDE_CREATED", user_id=admin.id, ride_id=ride.id)
    await db.commit()
    return RideOut.model_validate(ride)


@router.patch("/rides/{ride_id}", response_model=RideOut)
async def patch_ride(ride_id: int, data: RidePatch, admin: CatalogAdmin, db: DB):
    await coordinate(db, exclusive=True)
    ride = await ride_service.get_ride(db, ride_id)
    if data.status in ("CLOSED", "MAINTENANCE"):
        await incidents.impact(db, ride=ride_id, decision=data, actor=admin.id)
    emit(db, "RIDE_STATUS_CHANGED", ride=ride_id)
    for k, v in data.model_dump(
        exclude_unset=True, exclude={"cancel_and_refund", "impact_token"}
    ).items():
        if v is not None or k in ("image_url", "min_height_cm"):
            setattr(ride, k, v)
    if "zone" in data.model_fields_set:

        point = await db.scalar(select(MapPoint).where(MapPoint.ride_id == ride.id))
        if point and NODES[point.node]["zone"] != ride.zone:
            await db.delete(point)
            await db.flush()
            point = None
        if not point:
            await place_ride(db, ride)
    # Recompute future capacity without invalidating outstanding bookings.
    quota = ride.capacity_per_run * ride.booking_quota_percent // 100
    slots = (
        await db.scalars(
            select(RideSlot).where(
                RideSlot.ride_id == ride.id, RideSlot.start_at > utcnow()
            )
        )
    ).all()
    for slot in (
        slots
        if {"capacity_per_run", "booking_quota_percent"} & data.model_fields_set
        else []
    ):
        if slot.booked_count > quota:
            raise AppError(409, "QUOTA", "Quota thấp hơn số khách đã đặt")
        if quota:
            slot.capacity = quota
        elif not await db.scalar(
            select(Booking.id).where(Booking.slot_id == slot.id).limit(1)
        ):
            await db.delete(slot)
    audit(db, "RIDE_UPDATED", user_id=admin.id, ride_id=ride.id)
    await db.commit()
    return await ride_service.ride_detail(db, ride_id)


@router.post(
    "/rides/{ride_id}/slots",
    response_model=list[SlotOut],
    status_code=status.HTTP_201_CREATED,
)
async def generate_slots(
    ride_id: int, data: SlotGenerateIn, admin: CatalogAdmin, db: DB
):
    await coordinate(db, ride=ride_id)
    ride = await ride_service.get_ride(db, ride_id)
    first = data.from_day or data.day
    last = data.to_day or first
    if (
        not first
        or not first <= last <= first + timedelta(days=60)
        or data.interval_minutes < 30
    ):
        raise AppError(422, "RANGE", "Chọn tối đa 61 ngày, bước tối thiểu 30 phút")
    quota = ride.capacity_per_run * ride.booking_quota_percent // 100
    cap = data.capacity or quota
    if not 0 < cap <= quota:
        raise AppError(422, "QUOTA", "Vượt quota đặt lịch")
    created = []
    for i in range((last - first).days + 1):
        day = first + timedelta(days=i)
        schedule = await ticket_service.get_schedule(db, day)
        if schedule.is_closed:
            continue
        cur = park_datetime(day, max(data.start_time, schedule.open_time))
        end = park_datetime(day, min(data.end_time, schedule.close_time))
        duration = timedelta(minutes=30)
        existing = (
            await db.scalars(
                select(RideSlot).where(
                    RideSlot.ride_id == ride_id,
                    RideSlot.start_at < end,
                    RideSlot.end_at > cur,
                )
            )
        ).all()
        while cur + duration <= end:
            if not any(
                x.start_at < cur + duration and x.end_at > cur for x in existing
            ):
                slot = RideSlot(
                    ride_id=ride_id, start_at=cur, end_at=cur + duration, capacity=cap
                )
                db.add(slot)
                created.append(slot)
            cur += timedelta(minutes=data.interval_minutes)
    await db.flush()
    audit(db, "SLOTS_GENERATED", user_id=admin.id, ride_id=ride_id, count=len(created))
    await db.commit()
    return [ride_service.slot_out(s) for s in created]


# ------------------------------------------------------------------ Lịch hoạt động
@router.get("/schedules", response_model=list[ScheduleOut])
async def schedules(
    _: CatalogAdmin,
    db: DB,
    start: date | None = None,
    days: Annotated[int, Query(ge=1, le=62)] = 14,
):
    first = start or park_today()
    return [
        await ticket_service.get_schedule(db, first + timedelta(days=i))
        for i in range(days)
    ]


@router.put("/schedules/{day}", response_model=ScheduleOut)
async def put_schedule(day: date, data: ScheduleIn, admin: CatalogAdmin, db: DB):
    await coordinate(db, exclusive=True)
    if data.is_closed:
        await incidents.impact(db, day=day, decision=data, actor=admin.id)
    current = await ticket_service.get_schedule(db, day)
    if (
        not data.is_closed
        and not current.is_closed
        and data.daily_capacity < current.daily_capacity - current.available
    ):
        raise AppError(409, "CAPACITY", "Sức chứa nhỏ hơn số vé đã bán hoặc giữ chỗ")
    emit(db, "STATS_UPDATED")
    s = await db.get(OperatingSchedule, day)
    if s and s.deleted_at:
        raise AppError(409, "ARCHIVED", "Khôi phục lịch đã lưu trữ trước")
    if s is None:
        s = OperatingSchedule(
            day=day, **data.model_dump(exclude={"impact_token", "cancel_and_refund"})
        )
        db.add(s)
    else:
        for k, v in data.model_dump(
            exclude={"impact_token", "cancel_and_refund"}
        ).items():
            setattr(s, k, v)
    audit(db, "SCHEDULE_UPDATED", user_id=admin.id, day=day.isoformat())
    await db.commit()
    return await ticket_service.get_schedule(db, day)


# ------------------------------------------------------------------ Giao dịch & audit
@router.get("/transactions", response_model=list[AdminTransactionOut])
async def transactions(
    _: TxAdmin,
    db: DB,
    limit: Limit = 50,
    offset: Offset = 0,
    user_id: int | None = None,
):
    stmt = (
        select(WalletTransaction)
        .order_by(WalletTransaction.created_at.desc(), WalletTransaction.id.desc())
        .limit(limit)
        .offset(offset)
    )
    if user_id:
        stmt = stmt.where(WalletTransaction.user_id == user_id)
    return (await db.execute(stmt)).scalars().all()


@router.get("/audit-logs", response_model=list[AuditLogOut])
async def audit_logs(
    _: AuditAdmin,
    db: DB,
    limit: Limit = 50,
    offset: Offset = 0,
    action: Annotated[str | None, Query(pattern="^[A-Z_]{2,40}$")] = None,
    user_id: int | None = None,
    since: datetime | None = None,
):
    stmt = select(AuditLog).order_by(AuditLog.id.desc()).limit(limit).offset(offset)
    if action:
        stmt = stmt.where(AuditLog.action == action)
    if user_id:
        stmt = stmt.where(AuditLog.user_id == user_id)
    if since:
        stmt = stmt.where(AuditLog.created_at >= since)
    return (await db.execute(stmt)).scalars().all()


async def assign(db, user, station, rid):
    if user.role != "STAFF":
        station = None
    if station == "RIDE" and (
        not rid
        or not await db.scalar(
            select(Ride.id).where(Ride.id == rid, Ride.deleted_at.is_(None))
        )
    ):
        raise AppError(422, "STATION", "Thiếu trò chơi hợp lệ")
    user.assigned_station_type = station
    user.assigned_ride_id = rid if station == "RIDE" else None


@router.post("/users", response_model=AdminUserOut, status_code=201)
async def create_user(data: CreateEmployee, admin: UserAdmin, db: DB):
    user = User(
        email=data.email,
        full_name=data.full_name,
        phone=data.phone,
        role=data.role,
        password_hash=await hash_password(data.password),
    )
    await assign(db, user, data.assigned_station_type, data.assigned_ride_id)
    db.add(user)
    try:
        await db.flush()
    except IntegrityError as exc:
        raise AppError(409, "DUPLICATE", "Email đã sử dụng") from exc
    db.add(Wallet(user_id=user.id, balance=0))
    audit(db, "EMPLOYEE_CREATED", user_id=admin.id, target=user.id)
    await db.commit()
    return user


@router.get("/rides/{ride_id}/impact", response_model=ImpactPreviewOut)
async def ride_impact(ride_id: int, admin: CatalogAdmin, db: DB):
    await ride_service.get_ride(db, ride_id)
    return await incidents.impact(db, ride=ride_id)


@router.get("/schedules/{day}/impact", response_model=ImpactPreviewOut)
async def schedule_impact(day: date, admin: CatalogAdmin, db: DB):
    return await incidents.impact(db, day=day)


@router.get("/orders", response_model=list[OrderOut])
async def orders(
    admin: TicketAdmin,
    db: DB,
    limit: Limit = 50,
    offset: Offset = 0,
    user_id: int | None = None,
):
    return await ticket_service.list_orders(db, user_id, limit, offset)


@router.post("/tickets/{ticket_id}/refund")
async def refund(
    ticket_id: int,
    admin: Annotated[User, Depends(require(Perm.TICKET_REFUND_MANUAL))],
    db: DB,
):
    return await ticket_service.cancel(db, admin, ticket_id, True)
