"""Idempotency-Key cho các thao tác tiền (skill wallet-transaction).

Luồng: INSERT bản ghi khoá (ON CONFLICT DO NOTHING) trong cùng transaction với nghiệp vụ.
Request trùng đến đồng thời sẽ bị PostgreSQL chặn ở unique index cho tới khi request đầu commit,
sau đó nhận lại đúng response đã lưu → không bao giờ trừ tiền hai lần.
"""

import hashlib
import json
import re
from collections.abc import Awaitable, Callable

from fastapi import Request
from fastapi.encoders import jsonable_encoder
from fastapi.responses import JSONResponse
from sqlalchemy import select, update
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import AppError
from app.models import IdempotencyRecord

_KEY_RE = re.compile(r"^[A-Za-z0-9_-]{8,64}$")


def _request_hash(request: Request, body: dict) -> str:
    canonical = json.dumps(jsonable_encoder(body), separators=(",", ":"), sort_keys=True)
    return hashlib.sha256(f"{request.method}|{request.url.path}|{canonical}".encode()).hexdigest()


async def run_idempotent(
    db: AsyncSession,
    request: Request,
    user_id: int,
    key: str | None,
    body: dict,
    handler: Callable[[], Awaitable[object]],
    status_code: int = 200,
) -> JSONResponse:
    if key is None or not _KEY_RE.match(key):
        raise AppError(
            400,
            "IDEMPOTENCY_KEY_REQUIRED",
            "Thiếu hoặc sai header Idempotency-Key (8-64 ký tự A-Z a-z 0-9 _ -)",
        )
    req_hash = _request_hash(request, body)

    stmt = (
        insert(IdempotencyRecord)
        .values(user_id=user_id, key=key, request_hash=req_hash)
        .on_conflict_do_nothing(constraint="uq_idempotency_user_key")
        .returning(IdempotencyRecord.id)
    )
    record_id = (await db.execute(stmt)).scalar_one_or_none()

    if record_id is None:
        existing = (
            await db.execute(
                select(IdempotencyRecord).where(
                    IdempotencyRecord.user_id == user_id, IdempotencyRecord.key == key
                )
            )
        ).scalar_one()
        # Đọc giá trị trước rollback (rollback expire object ORM)
        stored_hash, stored_body, stored_status = (
            existing.request_hash,
            existing.response_body,
            existing.response_status,
        )
        await db.rollback()
        if stored_hash != req_hash:
            raise AppError(
                422, "IDEMPOTENCY_KEY_REUSED", "Idempotency-Key đã được dùng cho một yêu cầu khác"
            )
        return JSONResponse(stored_body, stored_status or 200, headers={"Idempotent-Replayed": "true"})

    # Lỗi nghiệp vụ → exception lan ra, transaction rollback cả bản ghi khoá → client có thể thử lại
    db.info["open_idempotency_id"] = record_id
    try:
        result = await handler()
    finally:
        db.info.pop("open_idempotency_id", None)
    payload = jsonable_encoder(result)
    await db.execute(
        update(IdempotencyRecord)
        .where(IdempotencyRecord.id == record_id)
        .values(response_status=status_code, response_body=payload)
    )
    await db.commit()
    return JSONResponse(payload, status_code)
