"""PostgreSQL transaction locks. Incidents exclude regular activity during confirmation."""

from sqlalchemy import text


async def coordinate(db, *, day=None, user=None, ride=None, exclusive=False):
    await db.execute(
        text(
            "SELECT pg_advisory_xact_lock(68190,0)"
            if exclusive
            else "SELECT pg_advisory_xact_lock_shared(68190,0)"
        )
    )
    for scope, value in (("day", day), ("ride", ride), ("user", user)):
        if value is not None:
            await db.execute(
                text("SELECT pg_advisory_xact_lock(hashtextextended(:key,0))"),
                {"key": f"{scope}:{value}"},
            )
