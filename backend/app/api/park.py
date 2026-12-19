"""API cho khách tham quan: vé, trò chơi, đặt lịch, hàng đợi ảo."""

from datetime import date
from typing import Annotated

from fastapi import APIRouter, Depends, Header, Query, Request, status

from app.api.deps import DB, CurrentUser, Limit, Offset, require
from app.core.qr import get_qr_signer
from app.core.rbac import Perm
from app.core.timeutil import park_today
from app.models import User
from app.schemas import (
    BatchQrIn,
    BookingIn,
    BookingOut,
    OrderOut,
    PurchaseTicketIn,
    QrOut,
    QrPublicKeyOut,
    QueueEntryOut,
    QueueJoinIn,
    RideOut,
    ScheduleOut,
    SlotOut,
    TicketOut,
    TicketTypeOut,
    WalkUpIn,
)
from app.services import ride_service, ticket_service
from app.services.idempotency import run_idempotent

router = APIRouter()

Buyer = Annotated[User, Depends(require(Perm.TICKET_PURCHASE))]
TicketOwner = Annotated[User, Depends(require(Perm.TICKET_OWN))]
RideReader = Annotated[User, Depends(require(Perm.RIDE_READ))]
BookingUser = Annotated[User, Depends(require(Perm.BOOKING_OWN))]
QueueUser = Annotated[User, Depends(require(Perm.QUEUE_OWN))]
IdemKey = Annotated[str | None, Header()]


@router.get("/qr/public-key", response_model=QrPublicKeyOut, tags=["qr"])
async def qr_public_key(_: CurrentUser):
    return QrPublicKeyOut(public_key_pem=get_qr_signer().public_key_pem())


@router.get("/park/schedule", response_model=ScheduleOut, tags=["park"])
async def schedule(_: CurrentUser, db: DB, day: date | None = None):
    return await ticket_service.get_schedule(db, day or park_today())


# ------------------------------------------------------------------ Vé
@router.get("/ticket-types", response_model=list[TicketTypeOut], tags=["tickets"])
async def ticket_types(_: CurrentUser, db: DB):
    return await ticket_service.list_ticket_types(db)


@router.post(
    "/tickets/purchase",
    response_model=list[TicketOut],
    tags=["tickets"],
    status_code=status.HTTP_201_CREATED,
)
async def purchase(
    data: PurchaseTicketIn, user: Buyer, db: DB, request: Request, idempotency_key: IdemKey = None
):
    async def handler():
        return await ticket_service.purchase_order(db, user.id, data)

    return await run_idempotent(
        db, request, user.id, idempotency_key, data.model_dump(), handler, status_code=201
    )


@router.get("/tickets", response_model=list[TicketOut], tags=["tickets"])
async def my_tickets(user: TicketOwner, db: DB, limit: Limit = 50, offset: Offset = 0):
    return await ticket_service.my_tickets(db, user.id, limit, offset)


@router.get("/orders", response_model=list[OrderOut])
async def orders(user: TicketOwner, db: DB, limit: Limit = 50, offset: Offset = 0):
    return await ticket_service.list_orders(db, user.id, limit, offset)


@router.post("/tickets/batch-qr", response_model=QrOut)
async def batch(data: BatchQrIn, user: TicketOwner, db: DB):
    return await ticket_service.batch_ticket_qr(db, user, data.ticket_ids)


@router.get("/tickets/{ticket_id}", response_model=TicketOut, tags=["tickets"])
async def get_ticket(ticket_id: int, user: TicketOwner, db: DB):
    return ticket_service.ticket_out(await ticket_service.get_own_ticket(db, user.id, ticket_id))


@router.post("/tickets/{ticket_id}/cancel", response_model=TicketOut, tags=["tickets"])
async def cancel_ticket(ticket_id: int, user: TicketOwner, db: DB):
    return await ticket_service.cancel(db, user, ticket_id)


@router.get("/tickets/{ticket_id}/qr", response_model=QrOut, tags=["tickets"])
async def ticket_qr(ticket_id: int, user: TicketOwner, db: DB):
    return await ticket_service.ticket_qr(db, user, ticket_id)


# ------------------------------------------------------------------ Trò chơi
@router.get("/rides", response_model=list[RideOut], tags=["rides"])
async def rides(_: RideReader, db: DB):
    return await ride_service.list_rides(db)


@router.get("/rides/{ride_id}", response_model=RideOut, tags=["rides"])
async def ride(ride_id: int, _: RideReader, db: DB):
    return await ride_service.ride_detail(db, ride_id)


@router.get("/rides/{ride_id}/slots", response_model=list[SlotOut], tags=["rides"])
async def slots(ride_id: int, _: RideReader, db: DB, day: Annotated[date | None, Query()] = None):
    return await ride_service.list_slots(db, ride_id, day or park_today())


# ------------------------------------------------------------------ Đặt lịch
@router.post(
    "/bookings", response_model=BookingOut, tags=["bookings"], status_code=status.HTTP_201_CREATED
)
async def create_booking(
    data: BookingIn, user: BookingUser, db: DB, request: Request, idempotency_key: IdemKey = None
):
    async def handler():
        return await ride_service.book(db, user, data.slot_id, data.party_size, data.use_vip_pass)

    return await run_idempotent(
        db, request, user.id, idempotency_key, data.model_dump(), handler, status_code=201
    )


@router.get("/bookings", response_model=list[BookingOut], tags=["bookings"])
async def my_bookings(user: BookingUser, db: DB, limit: Limit = 50, offset: Offset = 0):
    return await ride_service.my_bookings(db, user.id, limit, offset)


@router.post("/bookings/{booking_id}/cancel", response_model=BookingOut, tags=["bookings"])
async def cancel_booking(booking_id: int, user: BookingUser, db: DB):
    return await ride_service.cancel_booking(db, user, booking_id)


@router.get("/bookings/{booking_id}/qr", response_model=QrOut, tags=["bookings"])
async def booking_qr(booking_id: int, user: BookingUser, db: DB):
    return await ride_service.booking_qr(db, user, booking_id)


# ------------------------------------------------------------------ Hàng đợi ảo
@router.post("/queue", response_model=QueueEntryOut, tags=["queue"], status_code=status.HTTP_201_CREATED)
async def join_queue(
    data: QueueJoinIn, user: QueueUser, db: DB, request: Request, idempotency_key: IdemKey = None
):
    return await run_idempotent(
        db,
        request,
        user.id,
        idempotency_key,
        data.model_dump(),
        lambda: ride_service.join_queue(db, user, data.ride_id, data),
        201,
    )


@router.post("/rides/{ride_id}/walk-up", response_model=QueueEntryOut, status_code=201)
async def walk_up(
    ride_id: int,
    data: WalkUpIn,
    user: QueueUser,
    db: DB,
    request: Request,
    idempotency_key: IdemKey = None,
):
    return await run_idempotent(
        db,
        request,
        user.id,
        idempotency_key,
        data.model_dump(),
        lambda: ride_service.join_queue(db, user, ride_id, data, True),
        201,
    )


@router.get("/queue", response_model=list[QueueEntryOut], tags=["queue"])
async def my_queue(user: QueueUser, db: DB):
    return await ride_service.my_queue(db, user.id)


@router.delete("/queue/{entry_id}", status_code=status.HTTP_204_NO_CONTENT, tags=["queue"])
async def leave_queue(entry_id: int, user: QueueUser, db: DB):
    await ride_service.leave_queue(db, user, entry_id)


@router.get("/queue/{entry_id}/qr", response_model=QrOut, tags=["queue"])
async def queue_qr(entry_id: int, user: QueueUser, db: DB):
    return await ride_service.queue_qr(db, user, entry_id)
