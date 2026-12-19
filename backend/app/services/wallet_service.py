"""Ví nội bộ — khoá dòng FOR UPDATE, sổ cái bất biến (skill wallet-transaction, ASVS 15.4)."""

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import AppError
from app.models import Wallet, WalletTransaction

MAX_BALANCE = 100_000_000


async def lock_wallet(db: AsyncSession, user_id: int) -> Wallet:
    wallet = (
        await db.execute(select(Wallet).where(Wallet.user_id == user_id).with_for_update())
    ).scalar_one_or_none()
    if wallet is None:
        raise AppError(404, "WALLET_NOT_FOUND", "Không tìm thấy ví")
    return wallet


async def _apply(
    db: AsyncSession,
    user_id: int,
    tx_type: str,
    amount: int,
    description: str,
    ref_type: str | None,
    ref_id: str | None,
) -> WalletTransaction:
    wallet = await lock_wallet(db, user_id)
    new_balance = wallet.balance + amount
    if new_balance < 0:
        raise AppError(409, "INSUFFICIENT_FUNDS", "Số dư ví không đủ, vui lòng nạp thêm")
    if tx_type == "TOPUP" and new_balance > MAX_BALANCE:
        raise AppError(409, "BALANCE_LIMIT", "Vượt hạn mức số dư tối đa 100.000.000đ")
    wallet.balance = new_balance
    tx = WalletTransaction(
        user_id=user_id,
        type=tx_type,
        amount=amount,
        balance_after=new_balance,
        description=description,
        reference_type=ref_type,
        reference_id=ref_id,
    )
    db.add(tx)
    await db.flush()
    return tx


async def debit(
    db: AsyncSession,
    user_id: int,
    amount: int,
    description: str,
    ref_type: str | None = None,
    ref_id: str | None = None,
) -> WalletTransaction:
    if amount <= 0:
        raise ValueError("debit amount must be positive")
    return await _apply(db, user_id, "PAYMENT", -amount, description, ref_type, ref_id)


async def credit(
    db: AsyncSession,
    user_id: int,
    amount: int,
    tx_type: str,
    description: str,
    ref_type: str | None = None,
    ref_id: str | None = None,
) -> WalletTransaction:
    if amount <= 0 or tx_type not in ("TOPUP", "REFUND"):
        raise ValueError("invalid credit")
    return await _apply(db, user_id, tx_type, amount, description, ref_type, ref_id)


async def get_balance(db: AsyncSession, user_id: int) -> int:
    wallet = await db.get(Wallet, user_id)
    return wallet.balance if wallet else 0


async def list_transactions(db: AsyncSession, user_id: int, limit: int, offset: int):
    stmt = (
        select(WalletTransaction)
        .where(WalletTransaction.user_id == user_id)
        .order_by(WalletTransaction.created_at.desc(), WalletTransaction.id.desc())
        .limit(limit)
        .offset(offset)
    )
    return (await db.execute(stmt)).scalars().all()
