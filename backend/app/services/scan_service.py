"""Quét QR tại cổng và tại trò chơi (skill secure-qr-ticketing).

Thứ tự kiểm tra: định dạng → chữ ký → thời hạn → loại → jti chưa dùng → trạng thái tài nguyên.
Tất cả trong một transaction; bị từ chối → rollback (nonce không bị tiêu thụ) và ghi audit riêng.
"""

from datetime import timedelta

from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.qr import QrError, get_qr_signer
from app.core.timeutil import park_today, utcnow
from app.models import Booking, QrNonce, QueueEntry, Ticket, User
from app.schemas import ScanOut
from app.services.audit import audit, audit_now
from app.services.ride_service import CALLED_TIMEOUT
from app.services.ticket_service import park_open_now

BOOKING_EARLY = timedelta(minutes=15)
_EXPECTED_TYPES = {"CHECK_IN": ("TICKET",), "CHECK_OUT": ("TICKET",), "RIDE": ("BOOKING", "QUEUE")}


class ScanRejected(Exception):
    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message


def _mask_name(name: str) -> str:
    parts = name.split()
    return " ".join(p[0] + "*" * (len(p) - 1) if i < len(parts) - 1 else p
                    for i, p in enumerate(parts))


async def _consume_nonce(db: AsyncSession, payload: dict, staff_id: int) -> None:
    inserted = (await db.execute(
        insert(QrNonce)
        .values(jti=payload["jti"], typ=payload["typ"], resource_id=payload["rid"],
                scanned_by=staff_id)
        .on_conflict_do_nothing(index_elements=[QrNonce.jti])
        .returning(QrNonce.jti)
    )).scalar_one_or_none()
    if inserted is None:
        raise ScanRejected("REPLAY", "Mã QR này đã được sử dụng (chống phát lại)")


async def _scan_ticket(db: AsyncSession, payload: dict, action: str) -> tuple[str, dict, int]:
    t = (await db.execute(
        select(Ticket).where(Ticket.id == payload["rid"]).with_for_update(of=Ticket)
    )).scalar_one_or_none()
    if t is None or t.user_id != payload["uid"]:
        raise ScanRejected("INVALID_STATE", "Vé không tồn tại hoặc không khớp chủ sở hữu")
    now = utcnow()
    if action == "CHECK_IN":
        if t.status != "ISSUED":
            raise ScanRejected("INVALID_STATE", f"Vé không thể check-in (trạng thái {t.status})")
        if t.visit_date != park_today():
            raise ScanRejected("WRONG_DATE", "Vé không dành cho ngày hôm nay")
        if not await park_open_now(db):
            raise ScanRejected("PARK_CLOSED", "Công viên hiện đang đóng cửa")
        t.status, t.checked_in_at = "CHECKED_IN", now
    else:
        if t.status != "CHECKED_IN":
            raise ScanRejected("INVALID_STATE", f"Vé không thể check-out (trạng thái {t.status})")
        t.status, t.checked_out_at = "CHECKED_OUT", now
    return ("Check-in thành công" if action == "CHECK_IN" else "Check-out thành công",
            {"ticket_id": t.id, "ticket_type": t.ticket_type.name,
             "visit_date": t.visit_date.isoformat(), "status": t.status}, t.user_id)


async def _scan_ride(db: AsyncSession, payload: dict, ride_id: int) -> tuple[str, dict, int]:
    now = utcnow()
    if payload["typ"] == "BOOKING":
        b = (await db.execute(
            select(Booking).where(Booking.id == payload["rid"]).with_for_update(of=Booking)
        )).unique().scalar_one_or_none()
        if b is None or b.user_id != payload["uid"]:
            raise ScanRejected("INVALID_STATE", "Lượt đặt không tồn tại hoặc không khớp chủ sở hữu")
        if b.slot.ride_id != ride_id:
            raise ScanRejected("WRONG_RIDE", f"QR dành cho trò chơi {b.slot.ride.name}")
        if b.status != "BOOKED":
            raise ScanRejected("INVALID_STATE", f"Lượt đặt không hợp lệ (trạng thái {b.status})")
        if not (b.slot.start_at - BOOKING_EARLY <= now <= b.slot.end_at):
            raise ScanRejected("OUTSIDE_SLOT", "Chưa tới hoặc đã qua khung giờ đã đặt")
        b.status, b.used_at = "USED", now
        return "Hợp lệ — mời vào trò chơi", {"booking_id": b.id, "ride": b.slot.ride.name}, b.user_id

    e = (await db.execute(
        select(QueueEntry).where(QueueEntry.id == payload["rid"]).with_for_update(of=QueueEntry)
    )).scalar_one_or_none()
    if e is None or e.user_id != payload["uid"]:
        raise ScanRejected("INVALID_STATE", "Lượt xếp hàng không tồn tại hoặc không khớp")
    if e.ride_id != ride_id:
        raise ScanRejected("WRONG_RIDE", f"QR dành cho trò chơi {e.ride.name}")
    if e.status != "CALLED" or (e.called_at and e.called_at < now - CALLED_TIMEOUT):
        raise ScanRejected("INVALID_STATE", "Chưa tới lượt hoặc lượt gọi đã hết hạn")
    e.status, e.finished_at = "RIDDEN", now
    return "Hợp lệ — mời vào trò chơi", {"queue_entry_id": e.id, "ride": e.ride.name}, e.user_id


async def scan(db: AsyncSession, staff: User, token: str, action: str, ride_id: int | None,
               ip: str | None) -> ScanOut:
    staff_id = staff.id  # đọc trước: rollback sẽ expire mọi object ORM trong session
    try:
        try:
            payload = get_qr_signer().verify(token)
        except QrError as exc:
            raise ScanRejected(exc.code, exc.message) from exc
        if payload["typ"] not in _EXPECTED_TYPES[action]:
            raise ScanRejected("WRONG_TYPE", "Loại QR không phù hợp với điểm quét")
        await _consume_nonce(db, payload, staff_id)
        if action == "RIDE":
            message, detail, owner_id = await _scan_ride(db, payload, ride_id)  # type: ignore[arg-type]
        else:
            message, detail, owner_id = await _scan_ticket(db, payload, action)
        owner = await db.get(User, owner_id)
        holder = _mask_name(owner.full_name) if owner else None
        audit(db, "QR_SCAN_OK", user_id=staff_id, ip=ip, action=action, typ=payload["typ"],
              resource_id=payload["rid"], jti=payload["jti"])
        await db.commit()
        return ScanOut(accepted=True, code="OK", message=message, action=action,
                       holder_name=holder, detail=detail)
    except ScanRejected as rej:
        await db.rollback()
        await audit_now("QR_SCAN_REJECTED", user_id=staff_id, ip=ip, action=action, reason=rej.code)
        return ScanOut(accepted=False, code=rej.code, message=rej.message, action=action)
