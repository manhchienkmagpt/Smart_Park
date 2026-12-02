"""Nhật ký sự kiện bảo mật (ASVS 16.2, 16.3). Không ghi mật khẩu, token, OTP."""

import logging

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.database import SessionLocal
from app.models import AuditLog

log = logging.getLogger("park.audit")


def audit(db: AsyncSession, event: str, *, user_id: int | None = None, ip: str | None = None,
          **detail) -> None:
    """Ghi audit trong cùng transaction với nghiệp vụ."""
    db.add(AuditLog(action=event, user_id=user_id, ip=ip, detail=detail))


async def audit_now(event: str, *, user_id: int | None = None, ip: str | None = None,
                    **detail) -> None:
    """Ghi audit bằng transaction riêng — dùng khi transaction chính bị rollback (vd. QR bị từ chối)."""
    try:
        async with SessionLocal() as s:
            s.add(AuditLog(action=event, user_id=user_id, ip=ip, detail=detail))
            await s.commit()
    except Exception:  # audit lỗi không được làm hỏng request chính
        log.exception("Không ghi được audit log %s", event)
