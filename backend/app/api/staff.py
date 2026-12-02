"""API cho nhân viên: quét QR cổng / trò chơi, gọi lượt hàng đợi."""

from typing import Annotated

from fastapi import APIRouter, Depends, Query, Request

from app.api.deps import DB, require
from app.core.errors import AppError
from app.core.ratelimit import client_ip
from app.core.rbac import Perm, has_permission
from app.models import User
from app.schemas import QueueCallOut, RideQueueOut, ScanIn, ScanOut
from app.services import ride_service, scan_service

router = APIRouter(prefix="/staff", tags=["staff"])

GateStaff = Annotated[User, Depends(require(Perm.SCAN_GATE))]
QueueStaff = Annotated[User, Depends(require(Perm.QUEUE_MANAGE))]


@router.post("/scan", response_model=ScanOut)
async def scan(data: ScanIn, staff: GateStaff, db: DB, request: Request):
    # Quét tại trò chơi cần thêm quyền scan:ride
    if data.action == "RIDE" and not has_permission(staff.role, Perm.SCAN_RIDE):
        raise AppError(403, "FORBIDDEN", "Bạn không có quyền quét tại trò chơi")
    return await scan_service.scan(db, staff, data.qr_token, data.action, data.ride_id,
                                   client_ip(request))


@router.get("/rides/{ride_id}/queue", response_model=RideQueueOut)
async def ride_queue(ride_id: int, _: QueueStaff, db: DB):
    return await ride_service.queue_summary(db, ride_id)


@router.post("/rides/{ride_id}/call-next", response_model=QueueCallOut)
async def call_next(ride_id: int, staff: QueueStaff, db: DB,
                    count: Annotated[int | None, Query(ge=1, le=100)] = None):
    return await ride_service.call_next(db, staff, ride_id, count)
