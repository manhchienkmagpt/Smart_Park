"""Catalog lifecycle. Serialize final decisions with bookings, sales and incidents."""

from datetime import date
from fastapi import APIRouter
from pydantic import BaseModel, Field
from sqlalchemy import select, func, or_
from sqlalchemy.exc import IntegrityError
from app.api.admin import CatalogAdmin, DB
from app.core.errors import AppError, not_found
from app.core.timeutil import park_today, utcnow, park_day_bounds
from app.models import (
    User,
    Ride,
    TicketType,
    RideSlot,
    OperatingSchedule,
    Booking,
    QueueEntry,
    Ticket,
    TicketOrder,
    Wallet,
    WalletTransaction,
    PaymentIntent,
    LinkedPaymentMethod,
    GateLog,
    SeedExclusion,
    AuditLog,
)
from app.services.operations import coordinate
from app.services.auth_service import _revoke_all_for_user
from app.services.audit import audit
from app.services.events import emit
from app.services.ride_service import slot_out

router = APIRouter(prefix="/admin", tags=["catalog"])
models = {
    "users": User,
    "rides": Ride,
    "ticket-types": TicketType,
    "slots": RideSlot,
    "schedules": OperatingSchedule,
}


def describe(kind, x):
    if kind == "users":
        return x.email
    if kind == "slots":
        return x.ride.name + " · " + x.start_at.isoformat()
    if kind == "schedules":
        return str(x.day)
    return x.name


async def load(db, kind, key, archived=False):
    try:
        cls = models[kind]
        pk = date.fromisoformat(key) if cls is OperatingSchedule else int(key)
    except (ValueError, KeyError):
        raise not_found("Mục không tồn tại")
    row = await db.get(cls, pk, with_for_update={"of": cls}, populate_existing=True)
    if not row or bool(row.deleted_at) != archived:
        raise not_found("Mục không tồn tại")
    return row


async def impact(db, kind, x, admin):
    ident = getattr(x, "id", None)
    checks = []
    blocked = []
    busy = PaymentIntent.status.in_(("PENDING", "AWAITING_CONFIRM", "REVIEW"))
    if kind == "users":
        if ident == admin.id:
            blocked.append("Không thể xóa chính mình")
        if x.role == "ADMIN" and not await db.scalar(
            select(User.id)
            .where(User.role == "ADMIN", User.is_active, User.id != ident)
            .limit(1)
        ):
            blocked.append("Phải còn quản trị viên hoạt động")
        checks.extend(
            [
                (Ticket, Ticket.user_id == ident),
                (Booking, Booking.user_id == ident),
                (QueueEntry, QueueEntry.user_id == ident),
                (PaymentIntent, PaymentIntent.user_id == ident),
                (WalletTransaction, WalletTransaction.user_id == ident),
                (
                    TicketOrder,
                    or_(
                        TicketOrder.user_id == ident,
                        TicketOrder.created_by_staff_id == ident,
                    ),
                ),
                (GateLog, GateLog.staff_id == ident),
                (LinkedPaymentMethod, LinkedPaymentMethod.user_id == ident),
                (AuditLog, AuditLog.user_id == ident),
                (PaymentIntent, PaymentIntent.confirmed_by == ident),
            ]
        )
        if await db.scalar(select(Wallet.balance).where(Wallet.user_id == ident)):
            blocked.append("Ví còn số dư")
    if kind == "rides":
        if await db.scalar(
            select(User.id)
            .where(User.assigned_ride_id == ident, User.deleted_at.is_(None))
            .limit(1)
        ):
            blocked.append("Cần chuyển nhân viên sang chốt khác")
        checks.extend(
            [
                (QueueEntry, QueueEntry.ride_id == ident),
                (
                    Booking,
                    Booking.slot_id.in_(
                        select(RideSlot.id).where(RideSlot.ride_id == ident)
                    ),
                ),
            ]
        )
    if kind == "slots":
        checks.append((Booking, Booking.slot_id == ident))
    if kind == "ticket-types":
        checks.extend(
            [
                (Ticket, Ticket.ticket_type_id == ident),
                (
                    PaymentIntent,
                    PaymentIntent.order_payload.contains(
                        {"items": [{"ticket_type_id": ident}]}
                    ),
                ),
            ]
        )
    if kind == "schedules":
        start, end = park_day_bounds(x.day)
        checks.extend(
            [
                (Ticket, Ticket.visit_date == x.day),
                (PaymentIntent, PaymentIntent.visit_date == x.day),
                (
                    Booking,
                    Booking.slot_id.in_(
                        select(RideSlot.id).where(
                            RideSlot.start_at >= start, RideSlot.start_at < end
                        )
                    ),
                ),
                (
                    QueueEntry,
                    (QueueEntry.joined_at >= start) & (QueueEntry.joined_at < end),
                ),
            ]
        )
    live = {
        PaymentIntent: busy,
        Booking: (Booking.status == "BOOKED")
        & Booking.slot_id.in_(select(RideSlot.id).where(RideSlot.end_at > utcnow())),
        Ticket: (Ticket.visit_date >= park_today())
        & Ticket.status.in_(("ISSUED", "CHECKED_IN", "TEMP_OUT")),
        QueueEntry: QueueEntry.status.in_(("WAITING", "CALLED")),
    }
    history = 0
    for cls, condition in checks:
        history += await db.scalar(
            select(func.count()).select_from(cls).where(condition)
        )
        if cls in live and await db.scalar(
            select(cls.id).where(condition, live[cls]).limit(1)
        ):
            blocked.append(
                {
                    PaymentIntent: "Còn thanh toán cần xử lý",
                    Booking: "Còn khách đặt lịch",
                    Ticket: "Còn vé hiệu lực",
                    QueueEntry: "Còn khách trong hàng chờ",
                }[cls]
            )
    return dict(
        name=describe(kind, x),
        history=history,
        blocked=blocked,
        mode="archive" if history else "delete",
    )


@router.get("/archive")
async def archived(admin: CatalogAdmin, db: DB):
    return [
        dict(
            kind=k,
            key=getattr(x, "id", None) or str(x.day),
            name=describe(k, x),
            deleted_at=x.deleted_at,
        )
        for k, cls in models.items()
        for x in await db.scalars(select(cls).where(cls.deleted_at.is_not(None)))
    ]


@router.get("/{kind}/{key}/delete-impact")
async def preview(kind: str, key: str, admin: CatalogAdmin, db: DB):
    return await impact(db, kind, await load(db, kind, key), admin)


@router.delete("/{kind}/{key}")
async def remove(kind: str, key: str, admin: CatalogAdmin, db: DB, mode: str):
    await coordinate(db, exclusive=True)
    x = await load(db, kind, key)
    info = await impact(db, kind, x, admin)
    if info["blocked"] or info["mode"] != mode:
        raise AppError(
            409,
            "BUSY",
            ", ".join(info["blocked"]) or "Dữ liệu đã thay đổi, hãy kiểm tra lại",
        )
    if kind == "users":
        x.token_version += 1
        await _revoke_all_for_user(db, x.id)
    if mode == "archive":
        x.deleted_at = utcnow()
        x.deleted_by = admin.id
        if kind == "users":
            x.is_active = False
    else:
        seed = None
        if kind == "users" and x.email in (
            "visitor@park.local",
            "staff@park.local",
            "admin@park.local",
        ):
            seed = x.email
        if kind == "ticket-types":
            seed = "type:" + x.code
        if kind == "rides":
            seed = "ride:" + (x.seed_name or x.name)
        if kind == "slots":
            seed = f"slot:{x.ride_id}:{int(x.start_at.timestamp())}"
        if seed:
            await db.merge(SeedExclusion(key=seed))
        await db.delete(x)
    audit(db, "CATALOG_REMOVED", user_id=admin.id, kind=kind, target=key, mode=mode)
    emit(db, "MAP_UPDATED" if kind == "rides" else "STATS_UPDATED")
    try:
        await db.commit()
    except IntegrityError:
        raise AppError(409, "DEPENDENCY", "Mục còn dữ liệu liên quan")
    return info


@router.post("/archive/{kind}/{key}/restore")
async def restore(kind: str, key: str, admin: CatalogAdmin, db: DB):
    await coordinate(db, exclusive=True)
    x = await load(db, kind, key, True)
    if kind == "slots" and x.ride.deleted_at:
        raise AppError(409, "RIDE", "Khôi phục trò chơi trước")
    if kind == "schedules" and (await impact(db, kind, x, admin))["blocked"]:
        raise AppError(409, "BUSY", "Ngày đang có khách")
    if kind == "users":
        x.is_active = True
        x.assigned_station_type = x.assigned_ride_id = None
    x.deleted_at = x.deleted_by = None
    audit(db, "CATALOG_RESTORED", user_id=admin.id, kind=kind, target=key)
    emit(db, "MAP_UPDATED" if kind == "rides" else "STATS_UPDATED")
    await db.commit()
    return {"restored": True}


@router.get("/rides/{rid}/slots")
async def slots(rid: int, day: date, admin: CatalogAdmin, db: DB):
    start, end = park_day_bounds(day)
    return [
        slot_out(s)
        for s in await db.scalars(
            select(RideSlot)
            .where(
                RideSlot.ride_id == rid,
                RideSlot.deleted_at.is_(None),
                RideSlot.start_at >= start,
                RideSlot.start_at < end,
            )
            .order_by(RideSlot.start_at)
        )
    ]


class Capacity(BaseModel):
    capacity: int = Field(gt=0)


@router.patch("/slots/{sid}")
async def capacity(sid: int, data: Capacity, admin: CatalogAdmin, db: DB):
    await coordinate(db, exclusive=True)
    s = await load(db, "slots", str(sid))
    if (
        s.start_at <= utcnow()
        or s.ride.deleted_at
        or not s.booked_count
        <= data.capacity
        <= s.ride.capacity_per_run * s.ride.booking_quota_percent // 100
    ):
        raise AppError(409, "QUOTA", "Kiểm tra thời gian, số khách đã đặt và hạn mức")
    s.capacity = data.capacity
    audit(db, "SLOT_UPDATED", user_id=admin.id, slot=s.id)
    await db.commit()
    return slot_out(s)
