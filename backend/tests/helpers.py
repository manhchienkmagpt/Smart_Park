import itertools
import uuid
from dataclasses import dataclass
from datetime import timedelta

from app.core.database import SessionLocal
from app.core.security import hash_password
from app.core.timeutil import park_date_of, park_day_bounds, park_today, utcnow
from app.models import Ride, RideSlot, TicketType, User, Wallet
from httpx import AsyncClient

PASSWORD = "Correct-Horse-Battery-42"
_counter = itertools.count(1)
_hash_cache: dict[str, str] = {}


@dataclass
class Account:
    id: int
    email: str
    password: str
    headers: dict
    refresh_token: str


async def create_user(
    role: str = "VISITOR", balance: int = 0, password: str = PASSWORD, station=None, ride=None
) -> tuple[int, str]:
    email = f"user{next(_counter)}-{uuid.uuid4().hex[:6]}@example.com"
    if password not in _hash_cache:
        _hash_cache[password] = await hash_password(password)
    async with SessionLocal() as db:
        u = User(
            email=email,
            password_hash=_hash_cache[password],
            full_name="Nguyen Van Test",
            role=role,
            assigned_station_type=station,
            assigned_ride_id=ride,
        )
        db.add(u)
        await db.flush()
        db.add(Wallet(user_id=u.id, balance=balance))
        await db.commit()
        return u.id, email


async def login(client: AsyncClient, email: str, password: str = PASSWORD) -> tuple[dict, str]:
    r = await client.post("/api/v1/auth/login", json={"email": email, "password": password})
    assert r.status_code == 200, r.text
    body = r.json()
    return {"Authorization": f"Bearer {body['access_token']}"}, body["refresh_token"]


async def account(
    client: AsyncClient, role: str = "VISITOR", balance: int = 0, station=None, ride=None
) -> Account:
    uid, email = await create_user(role, balance, station=station, ride=ride)
    headers, refresh = await login(client, email)
    return Account(uid, email, PASSWORD, headers, refresh)


async def create_ticket_type(price: int = 200_000) -> int:
    async with SessionLocal() as db:
        tt = TicketType(code=f"T{next(_counter)}", name="Vé người lớn", price=price)
        db.add(tt)
        await db.commit()
        return tt.id


async def create_ride(
    price: int = 0,
    capacity_per_run: int = 4,
    slot_capacity: int = 5,
    slot_in_minutes: int = 120,
    requires_booking: bool = True,
) -> tuple[int, int]:
    """Tạo trò chơi + một khung giờ hôm nay (hoặc sớm nhất có thể) → (ride_id, slot_id)."""
    async with SessionLocal() as db:
        ride = Ride(
            name=f"Ride {next(_counter)}",
            duration_minutes=5,
            capacity_per_run=capacity_per_run,
            price=price,
            requires_booking=requires_booking,
        )
        db.add(ride)
        await db.flush()
        # Các test mua vé hôm nay. Gần nửa đêm, giữ giờ chơi trong cùng ngày với vé.
        now = utcnow()
        _, midnight = park_day_bounds(park_date_of(now))
        start = now + min(timedelta(minutes=slot_in_minutes), (midnight - now) / 2)
        slot = RideSlot(
            ride_id=ride.id,
            start_at=start,
            end_at=min(start + timedelta(minutes=5), midnight - timedelta(seconds=1)),
            capacity=slot_capacity,
        )
        db.add(slot)
        await db.commit()
        return ride.id, slot.id


def idem() -> dict:
    return {"Idempotency-Key": uuid.uuid4().hex}


async def buy_ticket(client: AsyncClient, acc: Account, type_id: int, quantity: int = 1) -> list[dict]:
    r = await client.post(
        "/api/v1/tickets/purchase",
        json={"ticket_type_id": type_id, "visit_date": park_today().isoformat(), "quantity": quantity},
        headers={**acc.headers, **idem()},
    )
    assert r.status_code == 201, r.text
    return r.json()


async def scan(
    client: AsyncClient, staff: Account, token: str, action: str, ride_id: int | None = None
) -> dict:
    body = {"qr_token": token, "action": action}
    if ride_id is not None:
        body["ride_id"] = ride_id
    r = await client.post("/api/v1/staff/scan", json=body, headers=staff.headers)
    assert r.status_code == 200, r.text
    return r.json()
