from datetime import date, datetime, time, timedelta, timezone
from zoneinfo import ZoneInfo

from app.core.config import settings

PARK_TZ = ZoneInfo(settings.PARK_TIMEZONE)


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


def park_now() -> datetime:
    return utcnow().astimezone(PARK_TZ)


def park_today() -> date:
    return park_now().date()


def park_date_of(dt: datetime) -> date:
    return dt.astimezone(PARK_TZ).date()


def park_datetime(d: date, t: time) -> datetime:
    return datetime.combine(d, t, tzinfo=PARK_TZ)


def park_day_bounds(d: date) -> tuple[datetime, datetime]:
    start = park_datetime(d, time(0, 0))
    return start, start + timedelta(days=1)
