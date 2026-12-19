from hashlib import sha256

from sqlalchemy import select

from app.core.errors import AppError
from app.core.timeutil import park_day_bounds, park_today, utcnow
from app.models import Booking, PaymentIntent, QueueEntry, RideSlot, Ticket
from app.services import ride_service, ticket_service
from app.services.audit import audit
from app.services.events import emit


async def impact(db, *, ride=None, day=None, decision=None, actor=None):
    bookings = (
        select(Booking).join(RideSlot).where(Booking.status == "BOOKED", RideSlot.end_at > utcnow())
    )
    queue = select(QueueEntry).where(QueueEntry.status.in_(("WAITING", "CALLED")))
    tickets = []
    holds = []
    if day:
        start, end = park_day_bounds(day)
        bookings = bookings.where(RideSlot.start_at >= start, RideSlot.start_at < end)
        queue = queue.where(QueueEntry.joined_at >= start, QueueEntry.joined_at < end)
        if day >= park_today():
            tickets = (
                await db.scalars(
                    select(Ticket).where(Ticket.visit_date == day, Ticket.status == "ISSUED")
                )
            ).all()
            holds = (
                await db.scalars(
                    select(PaymentIntent).where(
                        PaymentIntent.visit_date == day,
                        PaymentIntent.status.in_(("PENDING", "AWAITING_CONFIRM")),
                    )
                )
            ).all()
    else:
        bookings = bookings.where(RideSlot.ride_id == ride)
        queue = queue.where(QueueEntry.ride_id == ride)
    bookings = (await db.scalars(bookings)).all()
    queue = (await db.scalars(queue)).all()
    affected = [*tickets, *bookings, *queue]
    fingerprint = sorted((type(x).__name__, x.id, x.status) for x in [*affected, *holds])
    token = sha256(repr((ride, day, fingerprint)).encode()).hexdigest()
    preview = dict(
        issued=len(tickets),
        booked=len(bookings),
        waiting=sum(e.status == "WAITING" for e in queue),
        called=sum(e.status == "CALLED" for e in queue),
        holds=len(holds),
        refund_amount=sum(x.price_paid for x in affected),
        vip_passes=sum(e.vip_pass_used for e in [*queue, *bookings]),
        impact_token=token,
    )
    if decision is None:
        return preview
    if fingerprint and (not decision.cancel_and_refund or decision.impact_token != token):
        raise AppError(409, "IMPACT_CHANGED", "Vui lòng xem lại ảnh hưởng và xác nhận hoàn tiền")
    for e in [*bookings, *queue]:
        await ride_service.refund_ride(db, e)
    for t in tickets:
        await ticket_service.refund_ticket(db, t, actor)
    for hold in holds:
        hold.status = "CANCELLED"
        emit(db, "PAYMENT_CANCELLED", hold.user_id, intent_id=hold.id)
    audit(db, "INCIDENT_CONFIRMED", user_id=actor, ride_id=ride, day=str(day), **preview)
    return preview
