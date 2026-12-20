"""API cho nhân viên: quét QR cổng / trò chơi, gọi lượt hàng đợi."""

from typing import Annotated

from fastapi import APIRouter, Depends, Header, Query, Request
from sqlalchemy import or_, select

from app.api.deps import DB, CurrentUser, require
from app.core.errors import AppError, not_found
from app.core.ratelimit import client_ip
from app.core.rbac import Perm, effective
from app.models import GateLog, Ticket, User
from app.schemas import (
    CrowdLevelIn,
    PosOrderIn,
    PosTopupIn,
    QueueCallOut,
    RideOperationalOut,
    RideOut,
    RideQueueOut,
    ScanIn,
    ScanOut,
    TransactionOut,
)
from app.services import ride_service, scan_service, ticket_service, wallet_service
from app.services.audit import audit
from app.services.events import emit
from app.services.idempotency import run_idempotent

router = APIRouter(prefix="/staff", tags=["staff"])

GateStaff = Annotated[User, Depends(require(Perm.SCAN_GATE))]
QueueStaff = Annotated[User, Depends(require(Perm.QUEUE_MANAGE))]


@router.post("/scan", response_model=ScanOut)
async def scan(data: ScanIn, staff: CurrentUser, db: DB, request: Request):
    # Quét tại trò chơi cần thêm quyền scan:ride
    if data.action == "RIDE":
        check_ride(staff, data.ride_id)
    elif Perm.SCAN_GATE not in effective(staff):
        raise AppError(403, "FORBIDDEN", "Bạn không có quyền quét tại trò chơi")
    return await scan_service.scan(
        db, staff, data.qr_token, data.action, data.ride_id, client_ip(request)
    )


@router.get("/rides/{ride_id}/queue", response_model=RideQueueOut)
async def ride_queue(ride_id: int, staff: QueueStaff, db: DB):
    check_ride(staff, ride_id)
    return await ride_service.queue_summary(db, ride_id)


@router.post("/rides/{ride_id}/call-next", response_model=QueueCallOut)
async def call_next(
    ride_id: int,
    staff: QueueStaff,
    db: DB,
    count: Annotated[int | None, Query(ge=1, le=100)] = None,
):
    check_ride(staff, ride_id)
    return await ride_service.call_next(db, staff, ride_id, count)


Counter = Annotated[User, Depends(require(Perm.POS_SELL))]
Lookup = Annotated[User, Depends(require(Perm.TICKET_LOOKUP))]


def check_ride(staff, rid):
    if Perm.SCAN_RIDE not in effective(staff) or (
        staff.role != "ADMIN" and staff.assigned_ride_id != rid
    ):
        raise AppError(403, "FORBIDDEN", "Sai chốt trò chơi")


@router.get("/rides/{ride_id}/board", response_model=RideOperationalOut)
async def board(ride_id: int, staff: QueueStaff, db: DB):
    check_ride(staff, ride_id)
    return await ride_service.board(db, ride_id)


@router.patch("/rides/{ride_id}/crowd-level", response_model=RideOut)
async def update_crowd_level(
    ride_id: int, data: CrowdLevelIn, staff: CurrentUser, db: DB
):
    check_ride(staff, ride_id)
    return await ride_service.set_crowd_level(db, staff, ride_id, data.crowd_level)


@router.get("/customers")
async def customers(search: str, staff: Counter, db: DB):
    if not search.strip():
        return []
    users = await db.scalars(
        select(User)
        .where(
            User.role == "VISITOR",
            User.deleted_at.is_(None),
            or_(User.email == search.strip().lower(), User.phone == search.strip()),
        )
        .limit(10)
    )
    return [
        dict(id=u.id, full_name=u.full_name, email=u.email, phone=u.phone)
        for u in users
    ]


@router.get("/tickets/lookup")
async def lookup(staff: Lookup, db: DB, ticket_id: int):
    t = await db.get(Ticket, ticket_id)
    if not t:
        raise not_found("Không tìm thấy vé")
    return dict(
        ticket=ticket_service.ticket_out(t),
        gate_logs=(
            await db.scalars(
                select(GateLog)
                .where(GateLog.ticket_id == ticket_id)
                .order_by(GateLog.id)
            )
        ).all(),
    )


@router.post("/tickets/{ticket_id}/manual-checkin")
async def manual(ticket_id: int, staff: GateStaff, db: DB):
    try:
        return await scan_service.manual(db, staff, ticket_id)
    except scan_service.ScanRejected as exc:
        raise AppError(409, exc.code, exc.message) from exc


async def customer(db, uid):
    u = await db.get(User, uid)
    if not u or u.role != "VISITOR" or not u.is_active:
        raise not_found("Khách không hợp lệ")


@router.post("/pos/orders", status_code=201)
async def sell(
    data: PosOrderIn,
    staff: Counter,
    db: DB,
    request: Request,
    idempotency_key: str | None = Header(None),
):
    async def handle():
        await customer(db, data.user_id)
        return await ticket_service.purchase_order(db, data.user_id, data, staff.id)

    return await run_idempotent(
        db, request, staff.id, idempotency_key, data.model_dump(), handle, 201
    )


@router.post("/pos/topup")
async def topup(
    data: PosTopupIn,
    staff: Annotated[User, Depends(require(Perm.POS_TOPUP))],
    db: DB,
    request: Request,
    idempotency_key: str | None = Header(None),
):
    async def handle():
        await customer(db, data.user_id)
        tx = await wallet_service.credit(
            db,
            data.user_id,
            data.amount,
            "TOPUP",
            "Nạp tiền tại quầy",
            "POS",
            str(staff.id),
        )
        audit(
            db, "POS_TOPUP", user_id=staff.id, customer=data.user_id, amount=data.amount
        )
        emit(db, "WALLET_UPDATED", data.user_id)
        return TransactionOut.model_validate(tx)

    return await run_idempotent(
        db, request, staff.id, idempotency_key, data.model_dump(), handle
    )
