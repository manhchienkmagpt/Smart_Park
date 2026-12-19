"""Stream only committed changes. Clients refetch REST data on reconnect."""

import asyncio
import json
import time

from fastapi import APIRouter, Request
from fastapi.responses import StreamingResponse
from sqlalchemy import event, select
from sqlalchemy.orm import Session

from app.api.deps import DB, CurrentUser
from app.core.database import SessionLocal
from app.core.tokens import decode_access_token
from app.models import User

router = APIRouter(tags=["events"])
subscriptions = {}


def emit(db, kind, uid=None, ride=None, **payload):
    db.info.setdefault("pending_events", []).append((kind, uid, ride, payload))


@event.listens_for(Session, "after_rollback")
def clear(session):
    session.info.pop("pending_events", None)


@event.listens_for(Session, "after_commit")
def dispatch(session):
    for kind, uid, ride, payload in session.info.pop("pending_events", []):
        for q, (user, role, station, assigned) in tuple(subscriptions.items()):
            if user == uid or role == "ADMIN":
                data = {"type": kind, "ride_id": ride, **payload}
            elif station == "COUNTER" and kind.startswith("PAYMENT_"):
                data = {"type": kind}
            elif ride and assigned == ride and station == "RIDE":
                data = {"type": "QUEUE_UPDATED", "ride_id": ride}
            elif kind == "RIDE_STATUS_CHANGED":
                data = {"type": kind, "ride_id": ride}
            elif kind == "MAP_UPDATED" or (ride and kind.startswith("QUEUE_")):
                data = {"type": "MAP_UPDATED", "ride_id": ride}
            else:
                continue
            if q.full():
                while not q.empty():
                    q.get_nowait()
                data = {"type": "RESYNC"}
            q.put_nowait(data)
            if role == "ADMIN" and kind != "STATS_UPDATED" and not q.full():
                q.put_nowait({"type": "STATS_UPDATED"})


@router.get("/events/stream")
async def stream(request: Request, user: CurrentUser, db: DB):
    exp = decode_access_token(request.headers["authorization"].split()[1])["exp"]
    identity = user.id, user.role, user.assigned_station_type, user.assigned_ride_id
    version = user.token_version
    await db.close()

    async def body():
        q = asyncio.Queue(64)
        subscriptions[q] = identity
        try:
            yield 'data: {"type":"RESYNC"}\n\n'
            while time.time() < exp:
                try:
                    data = await asyncio.wait_for(q.get(), min(15, max(0.01, exp - time.time())))
                except asyncio.TimeoutError:
                    data = None
                async with SessionLocal() as check:
                    valid = await check.scalar(
                        select(User.id).where(
                            User.id == identity[0], User.is_active, User.token_version == version
                        )
                    )
                if not valid or time.time() >= exp:
                    break
                yield "data: " + json.dumps(data) + "\n\n" if data else ": heartbeat\n\n"
        finally:
            subscriptions.pop(q, None)

    return StreamingResponse(
        body(),
        media_type="text/event-stream",
        headers={"X-Accel-Buffering": "no", "Cache-Control": "no-store"},
    )
