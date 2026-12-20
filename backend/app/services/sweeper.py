import asyncio
import logging

from sqlalchemy import select

from app.core.database import SessionLocal
from app.core.timeutil import park_day_bounds, park_today, utcnow
from app.models import GateLog, PaymentIntent, QueueEntry, Ticket
from app.services.events import emit
from app.services.operations import coordinate
from app.services.ride_service import CALLED_TIMEOUT, refund_ride


async def sweep(db):
    await coordinate(db, exclusive=True)
    now = utcnow()
    today = park_today()
    for e in (
        await db.scalars(
            select(QueueEntry).where(
                QueueEntry.status.in_(("WAITING", "CALLED")),
                (QueueEntry.joined_at < park_day_bounds(today)[0])
                | (
                    (QueueEntry.entry_mode != "WALK_UP")
                    & (QueueEntry.called_at <= now - CALLED_TIMEOUT)
                ),
            )
        )
    ).all():
        if e.status == "WAITING":
            await refund_ride(db, e)
        else:
            e.status = "EXPIRED"
            e.finished_at = now
            emit(db, "QUEUE_EXPIRED", e.user_id, e.ride_id)
    for t in (
        await db.scalars(
            select(Ticket).where(Ticket.visit_date < today, Ticket.status.in_(("CHECKED_IN", "TEMP_OUT")))
        )
    ).all():
        t.status = "CHECKED_OUT"
        t.auto_checked_out = True
        t.checked_out_at = now
        db.add(GateLog(ticket_id=t.id, action="AUTO_CHECKOUT"))
        emit(db, "TICKETS_UPDATED", t.user_id)
    for i in (
        await db.scalars(
            select(PaymentIntent).where(
                PaymentIntent.status.in_(("PENDING", "AWAITING_CONFIRM")), PaymentIntent.expires_at <= now
            )
        )
    ).all():
        i.status = "EXPIRED"
        emit(db, "PAYMENT_EXPIRED", i.user_id, intent_id=i.id)
    await db.commit()


async def run():
    while True:
        try:
            async with SessionLocal() as db:
                await sweep(db)
        except Exception:
            logging.exception("Không thể xử lý dữ liệu quá hạn")
        await asyncio.sleep(30)
