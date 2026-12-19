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
from app.models import Booking, GateLog, QrNonce, QueueEntry, Ticket, User
from app.schemas import ScanOut
from app.services.audit import audit, audit_now
from app.services.events import emit
from app.services.operations import coordinate
from app.services.ride_service import CALLED_TIMEOUT, clear_waiting
from app.services.ticket_service import park_open_now

BOOKING_EARLY = timedelta(minutes=15)
_EXPECTED_TYPES = {
    **{k: ("TICKET", "TICKET_BATCH") for k in ("CHECK_IN", "TEMP_EXIT", "CHECK_OUT")},
    "RIDE": ("BOOKING", "QUEUE"),
}


class ScanRejected(Exception):
    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message


def _mask_name(name: str) -> str:
    parts = name.split()
    return " ".join(p[0] + "*" * (len(p) - 1) if i < len(parts) - 1 else p for i, p in enumerate(parts))


async def _consume_nonce(db: AsyncSession, payload: dict, staff_id: int) -> None:
    inserted = (
        await db.execute(
            insert(QrNonce)
            .values(
                jti=payload["jti"],
                typ=payload["typ"],
                resource_id=payload.get("rid") or payload["rids"][0],
                resource_ids=payload.get("rids"),
                scanned_by=staff_id,
            )
            .on_conflict_do_nothing(index_elements=[QrNonce.jti])
            .returning(QrNonce.jti)
        )
    ).scalar_one_or_none()
    if inserted is None:
        raise ScanRejected("REPLAY", "Mã QR này đã được sử dụng (chống phát lại)")


async def _scan_ticket(db, payload, action, staff):
    uid = payload["uid"]
    ids = payload.get("rids") or [payload["rid"]]
    tickets = (
        await db.scalars(
            select(Ticket)
            .where(Ticket.id.in_(ids), Ticket.user_id == uid)
            .order_by(Ticket.id)
            .with_for_update(of=Ticket)
        )
    ).all()
    if len(tickets) != len(ids):
        raise ScanRejected("INVALID_STATE", "Vé không hợp lệ")
    now = utcnow()
    groups = {}
    if action == "CHECK_IN" and not await park_open_now(db):
        raise ScanRejected("PARK_CLOSED", "Công viên đóng cửa")
    for t in tickets:
        if t.visit_date != park_today():
            raise ScanRejected("WRONG_DATE", "Sai ngày tham quan")
        log_action = action
        if action == "CHECK_IN" and t.status in ("ISSUED", "TEMP_OUT"):
            if t.status == "TEMP_OUT":
                log_action = "RE_ENTRY"
            else:
                t.checked_in_at = now
            t.status = "CHECKED_IN"
        elif action == "TEMP_EXIT" and t.status == "CHECKED_IN":
            t.status = "TEMP_OUT"
        elif action == "CHECK_OUT" and t.status == "CHECKED_IN":
            t.status = "CHECKED_OUT"
            t.checked_out_at = now
        else:
            raise ScanRejected("INVALID_STATE", "Trạng thái vé không phù hợp")
        db.add(GateLog(ticket_id=t.id, action=log_action, staff_id=staff))
        tt = t.ticket_type
        group = groups.setdefault(
            tt.name,
            dict(name=tt.name, count=0, min_height_cm=tt.min_height_cm, max_height_cm=tt.max_height_cm),
        )
        group["count"] += 1
    if action == "CHECK_OUT" and not await db.scalar(
        select(Ticket.id)
        .where(Ticket.user_id == uid, Ticket.visit_date == park_today(), Ticket.status == "CHECKED_IN")
        .limit(1)
    ):
        await clear_waiting(db, uid)
    emit(db, "TICKET_SCANNED", uid, ticket_ids=ids)
    message = {
        "CHECK_IN": "Vào cổng thành công",
        "TEMP_EXIT": "Đã ra tạm",
        "CHECK_OUT": "Đã ra khỏi công viên",
    }[action]
    return (
        message,
        dict(
            ticket_id=t.id,
            ticket_type=tt.name,
            visit_date=t.visit_date.isoformat(),
            status=t.status,
            party_size=len(ids),
            groups=list(groups.values()),
        ),
        uid,
    )


async def manual(db, staff, tid):
    uid = await db.scalar(select(Ticket.user_id).where(Ticket.id == tid))
    if not uid:
        raise ScanRejected("NOT_FOUND", "Không tìm thấy vé")
    await coordinate(db, user=uid)
    message, detail, _ = await _scan_ticket(db, {"uid": uid, "rid": tid}, "CHECK_IN", staff.id)
    audit(db, "MANUAL_CHECKIN", user_id=staff.id, ticket_id=tid)
    await db.commit()
    return dict(message=message, detail=detail)


async def check_party(db, uid, ride, size, priority):
    if ride.status != "OPEN" or not await park_open_now(db):
        raise ScanRejected("CLOSED", "Chưa mở cửa")
    if (
        len(
            (
                await db.scalars(
                    select(Ticket.id)
                    .where(
                        Ticket.user_id == uid,
                        Ticket.visit_date == park_today(),
                        Ticket.status == "CHECKED_IN",
                    )
                    .limit(size)
                )
            ).all()
        )
        < size
    ):
        raise ScanRejected("NOT_CHECKED_IN", "Chưa đủ khách vào cổng")
    return dict(ride=ride.name, party_size=size, is_priority=priority, min_height_cm=ride.min_height_cm)


async def _scan_ride(db: AsyncSession, payload: dict, ride_id: int) -> tuple[str, dict, int]:
    now = utcnow()
    if payload["typ"] == "BOOKING":
        b = (
            (
                await db.execute(
                    select(Booking).where(Booking.id == payload["rid"]).with_for_update(of=Booking)
                )
            )
            .unique()
            .scalar_one_or_none()
        )
        if b is None or b.user_id != payload["uid"]:
            raise ScanRejected("INVALID_STATE", "Lượt đặt không tồn tại hoặc không khớp chủ sở hữu")
        if b.slot.ride_id != ride_id:
            raise ScanRejected("WRONG_RIDE", f"QR dành cho trò chơi {b.slot.ride.name}")
        if b.status != "BOOKED":
            raise ScanRejected("INVALID_STATE", f"Lượt đặt không hợp lệ (trạng thái {b.status})")
        if not (b.slot.start_at - BOOKING_EARLY <= now <= b.slot.end_at):
            raise ScanRejected("OUTSIDE_SLOT", "Chưa tới hoặc đã qua khung giờ đã đặt")
        detail = await check_party(db, b.user_id, b.slot.ride, b.party_size, bool(b.vip_pass_used))
        emit(db, "BOOKING_SCANNED", b.user_id, ride_id)
        b.status, b.used_at = "USED", now
        return "Hợp lệ — mời vào trò chơi", {"booking_id": b.id, **detail}, b.user_id

    e = (
        await db.execute(
            select(QueueEntry).where(QueueEntry.id == payload["rid"]).with_for_update(of=QueueEntry)
        )
    ).scalar_one_or_none()
    if e is None or e.user_id != payload["uid"]:
        raise ScanRejected("INVALID_STATE", "Lượt xếp hàng không tồn tại hoặc không khớp")
    if e.ride_id != ride_id:
        raise ScanRejected("WRONG_RIDE", f"QR dành cho trò chơi {e.ride.name}")
    if e.status != "CALLED" or not e.called_at or e.called_at <= now - CALLED_TIMEOUT:
        raise ScanRejected("INVALID_STATE", "Chưa tới lượt hoặc lượt gọi đã hết hạn")
    detail = await check_party(db, e.user_id, e.ride, e.party_size, e.is_priority)
    emit(db, "QUEUE_UPDATED", e.user_id, ride_id)
    e.status, e.finished_at = "RIDDEN", now
    return "Hợp lệ — mời vào trò chơi", {"queue_entry_id": e.id, **detail}, e.user_id


async def scan(
    db: AsyncSession, staff: User, token: str, action: str, ride_id: int | None, ip: str | None
) -> ScanOut:
    staff_id = staff.id  # đọc trước: rollback sẽ expire mọi object ORM trong session
    try:
        try:
            payload = get_qr_signer().verify(token)
        except QrError as exc:
            raise ScanRejected(exc.code, exc.message) from exc
        if payload["typ"] not in _EXPECTED_TYPES[action]:
            raise ScanRejected("WRONG_TYPE", "Loại QR không phù hợp với điểm quét")
        await coordinate(db, user=payload["uid"], ride=ride_id)
        await _consume_nonce(db, payload, staff_id)
        if action == "RIDE":
            message, detail, owner_id = await _scan_ride(db, payload, ride_id)  # type: ignore[arg-type]
        else:
            message, detail, owner_id = await _scan_ticket(db, payload, action, staff_id)
        owner = await db.get(User, owner_id)
        holder = _mask_name(owner.full_name) if owner else None
        audit(
            db,
            "QR_SCAN_OK",
            user_id=staff_id,
            ip=ip,
            action=action,
            typ=payload["typ"],
            resource_id=payload.get("rid") or payload["rids"][0],
            resource_ids=payload.get("rids"),
            jti=payload["jti"],
        )
        await db.commit()
        return ScanOut(
            accepted=True, code="OK", message=message, action=action, holder_name=holder, detail=detail
        )
    except ScanRejected as rej:
        await db.rollback()
        await audit_now("QR_SCAN_REJECTED", user_id=staff_id, ip=ip, action=action, reason=rej.code)
        return ScanOut(accepted=False, code=rej.code, message=rej.message, action=action)
