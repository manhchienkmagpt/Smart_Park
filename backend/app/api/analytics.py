"""Period reports use the park's local calendar and the same revenue sources as /stats."""

from datetime import timedelta
from typing import Literal

from fastapi import APIRouter
from sqlalchemy import text

from app.api.admin import TicketAdmin
from app.api.deps import DB
from app.core.timeutil import PARK_TZ, park_day_bounds, park_today

router = APIRouter(prefix="/admin", tags=["admin"])
PAYMENTS = """
SELECT created_at, 'WALLET' AS method, type, -amount AS net, description
FROM wallet_transactions WHERE type IN ('PAYMENT','REFUND') AND created_at >= :start AND created_at < :stop
UNION ALL
SELECT created_at, payment_method, 'PAYMENT', total_amount, 'Đơn vé #' || id
FROM ticket_orders WHERE payment_method <> 'WALLET' AND created_at >= :start AND created_at < :stop
"""


@router.get("/analytics")
async def analytics(_: TicketAdmin, db: DB, days: Literal["7", "30", "90"] = "30"):
    today = park_today()
    first = today - timedelta(days=int(days) - 1)
    params = {
        "start": park_day_bounds(first)[0],
        "stop": park_day_bounds(today)[1],
        "tz": str(PARK_TZ),
    }

    async def rows(sql):
        return (await db.execute(text(sql), params)).mappings().all()

    daily = {
        first + timedelta(days=i): {
            "revenue": 0,
            "refunds": 0,
            "tickets": 0,
            "visitors": 0,
        }
        for i in range(int(days))
    }
    for r in await rows(f"""SELECT date(timezone(:tz,created_at)) AS day, sum(net) AS revenue,
        coalesce(sum(-net) FILTER (WHERE type='REFUND'),0) AS refunds FROM ({PAYMENTS}) p GROUP BY 1"""):
        daily[r.day].update(revenue=int(r.revenue), refunds=int(r.refunds))
    for field, column, predicate in [
        ("tickets", "created_at", "status <> 'CANCELLED'"),
        ("visitors", "checked_in_at", "true"),
    ]:
        for r in await rows(f"""SELECT date(timezone(:tz,{column})) AS day,count(*) AS n FROM tickets
           WHERE {predicate} AND {column} >= :start AND {column} < :stop GROUP BY 1"""):
            daily[r.day][field] = r.n
    return {
        "daily": [dict(day=d, **v) for d, v in daily.items()],
        "has_samples": bool(
            await db.scalar(
                text(
                    "SELECT EXISTS(SELECT 1 FROM ticket_orders o JOIN users u ON u.id=o.user_id "
                    "WHERE u.sample_code IS NOT NULL AND o.created_at >= :start AND o.created_at < :stop)"
                ),
                params,
            )
        ),
        "totals": {k: sum(v[k] for v in daily.values()) for k in daily[first]},
        "methods": await rows(
            f"SELECT method AS name,sum(net) AS value FROM ({PAYMENTS}) p WHERE type='PAYMENT' GROUP BY 1 ORDER BY 2 DESC"
        ),
        "types": await rows("""SELECT t.name,count(*) AS value FROM tickets v JOIN ticket_types t ON t.id=v.ticket_type_id
          WHERE v.created_at >= :start AND v.created_at < :stop AND v.status <> 'CANCELLED' GROUP BY 1 ORDER BY 2 DESC"""),
        "top": await rows("""WITH turns AS (SELECT ride_id,party_size AS n FROM queue_entries WHERE status='RIDDEN'
          AND finished_at >= :start AND finished_at < :stop UNION ALL SELECT s.ride_id,b.party_size FROM bookings b
          JOIN ride_slots s ON s.id=b.slot_id WHERE b.status='USED' AND b.used_at >= :start AND b.used_at < :stop)
          SELECT r.name,sum(n) AS value FROM turns JOIN rides r ON r.id=turns.ride_id GROUP BY r.id,r.name ORDER BY 2 DESC,r.name LIMIT 5"""),
        "recent": await rows(
            f"SELECT created_at,method,description,net AS amount FROM ({PAYMENTS}) p ORDER BY created_at DESC LIMIT 8"
        ),
    }
