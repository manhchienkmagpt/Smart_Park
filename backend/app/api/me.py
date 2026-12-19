from typing import Annotated

from fastapi import APIRouter, Depends, Header, Request

from app.api.deps import DB, Limit, Offset, require
from app.core.config import settings
from app.core.errors import not_found
from app.core.ratelimit import client_ip
from app.core.rbac import Perm, effective
from app.models import User
from app.schemas import (
    ChangePasswordIn,
    MeOut,
    TokenOut,
    TopupIn,
    TransactionOut,
    UpdateProfileIn,
    WalletOut,
)
from app.services import auth_service, wallet_service
from app.services.audit import audit
from app.services.idempotency import run_idempotent

router = APIRouter(tags=["me"])

Profile = Annotated[User, Depends(require(Perm.PROFILE))]
WalletUser = Annotated[User, Depends(require(Perm.WALLET_OWN))]


def _me(user: User) -> MeOut:
    return MeOut(
        id=user.id,
        email=user.email,
        full_name=user.full_name,
        phone=user.phone,
        role=user.role,
        created_at=user.created_at,
        permissions=sorted(effective(user)),
        assigned_station_type=user.assigned_station_type,
        assigned_ride_id=user.assigned_ride_id,
    )


@router.get("/users/me", response_model=MeOut)
async def get_me(user: Profile):
    return _me(user)


@router.patch("/users/me", response_model=MeOut)
async def update_me(data: UpdateProfileIn, user: Profile, db: DB):
    if data.full_name is not None:
        user.full_name = data.full_name
    if "phone" in data.model_fields_set:
        user.phone = data.phone
    audit(db, "PROFILE_UPDATED", user_id=user.id)
    await db.commit()
    return _me(user)


@router.post("/users/me/change-password", response_model=TokenOut)
async def change_password(data: ChangePasswordIn, user: Profile, db: DB, request: Request):
    return await auth_service.change_password(
        db, user, data.current_password, data.new_password, client_ip(request)
    )


@router.get("/wallet", response_model=WalletOut, tags=["wallet"])
async def get_wallet(user: WalletUser, db: DB):
    return WalletOut(balance=await wallet_service.get_balance(db, user.id))


@router.post("/wallet/topup", response_model=TransactionOut, tags=["wallet"])
async def topup(
    data: TopupIn,
    user: WalletUser,
    db: DB,
    request: Request,
    idempotency_key: Annotated[str | None, Header()] = None,
):
    if not settings.ALLOW_LEGACY_MOCK_TOPUP or settings.ENV == "production":
        raise not_found("Chức năng demo đã tắt")

    async def handler():
        tx = await wallet_service.credit(
            db, user.id, data.amount, "TOPUP", "Nạp tiền vào ví (giả lập)", "TOPUP", None
        )
        audit(db, "WALLET_TOPUP", user_id=user.id, amount=data.amount)
        return TransactionOut.model_validate(tx)

    return await run_idempotent(db, request, user.id, idempotency_key, data.model_dump(), handler)


@router.get("/wallet/transactions", response_model=list[TransactionOut], tags=["wallet"])
async def transactions(user: WalletUser, db: DB, limit: Limit = 20, offset: Offset = 0):
    return await wallet_service.list_transactions(db, user.id, limit, offset)
