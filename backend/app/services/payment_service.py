import hmac
import secrets
from datetime import timedelta

from sqlalchemy import delete, select
from sqlalchemy.exc import IntegrityError

from app.core.config import settings
from app.core.errors import AppError, not_found
from app.core.ratelimit import limiter
from app.core.timeutil import utcnow
from app.core.tokens import hmac_sha256_hex
from app.models import (
    IdempotencyRecord,
    LinkedPaymentMethod,
    PaymentChannel,
    SettlementAccount,
    PaymentSwitch,
    PaymentIntent,
)
from app.services import gateways, mailer, ticket_service, wallet_service
from app.services.audit import audit
from app.services.events import emit
from app.services.operations import coordinate


def view(i):
    return dict(
        simulation_enabled=gateways.demo(),
        **{
            k: getattr(i, k)
            for k in (
                "id",
                "reference_code",
                "user_id",
                "purpose",
                "amount",
                "method",
                "status",
                "qr_payload",
                "checkout_url",
                "channel_id",
                "linked_method_id",
                "external_tx_id",
                "expires_at",
                "created_at",
                "simulated",
                "otp_expires_at",
            )
        },
    )


def require_demo():
    if not gateways.demo():
        raise AppError(403, "DEMO_ONLY", "Chỉ dùng trong bản mô phỏng")


def otp_hash(rec, otp):
    return hmac_sha256_hex(
        settings.OTP_PEPPER, f"{rec.__tablename__}:{rec.id}:{rec.user_id}:{otp}"
    )


async def send_otp(db, user, rec, desc):
    if not limiter.hit(f"payment:{user.id}", 5, 60):
        raise AppError(429, "OTP_LIMIT", "Vui lòng chờ một phút")
    await db.flush()
    otp = f"{secrets.randbelow(1000000):06d}"
    rec.otp_hash = otp_hash(rec, otp)
    rec.otp_expires_at = utcnow() + timedelta(minutes=3)
    await mailer.send_email(
        user.email, "Smart Park • Mô phỏng", f"Mã OTP {otp} có hiệu lực 3 phút. {desc}"
    )


async def verify(db, rec, otp):
    if not rec.otp_hash or rec.otp_attempts >= 5 or rec.otp_expires_at <= utcnow():
        raise AppError(409, "OTP_EXPIRED", "Mã hết hiệu lực")
    if not hmac.compare_digest(rec.otp_hash, otp_hash(rec, otp)):
        rec.otp_attempts += 1
        if rec.otp_attempts >= 5:
            rec.status = "FAILED" if isinstance(rec, PaymentIntent) else "REVOKED"
            rec.otp_hash = None
        audit(db, "PAYMENT_OTP_REJECTED", user_id=rec.user_id, attempt=rec.otp_attempts)
        # Persist the failed attempt, but let the caller retry the same payment key.
        if record_id := db.info.get("open_idempotency_id"):
            await db.execute(
                delete(IdempotencyRecord).where(IdempotencyRecord.id == record_id)
            )
        await db.commit()
        raise AppError(400, "OTP_INVALID", "Mã xác nhận sai")
    rec.otp_hash = None


async def linked(db, uid, mid):
    require_demo()
    rec = await db.scalar(
        select(LinkedPaymentMethod)
        .where(LinkedPaymentMethod.id == mid, LinkedPaymentMethod.user_id == uid)
        .with_for_update()
    )
    if not rec or rec.status == "REVOKED":
        raise not_found("Không tìm thấy nguồn tiền")
    return rec


async def create(db, user, data, ip):
    await coordinate(db)
    dest = await db.scalar(select(SettlementAccount).where(SettlementAccount.current))
    if data.linked_method_id:
        switch = await db.get(PaymentSwitch, "LINKED")
        if switch and not switch.enabled:
            raise AppError(409, "OFF", "Đã tắt thanh toán liên kết")
    c = await db.get(PaymentChannel, data.channel_id, with_for_update={"read": True})
    if (
        not c
        or c.deleted_at
        or not c.is_active
        or (c.provider == "BANK_VIETQR" and (not dest or dest.channel_id != c.id))
        or ((not dest or not dest.account_name) and not gateways.demo())
    ):
        raise not_found("Kênh đã ngừng hoạt động")
    exp = utcnow() + timedelta(minutes=15)
    amount = data.amount
    lines = None
    if data.purpose == "TICKET_ORDER":
        if not data.order:
            raise AppError(422, "CART", "Thiếu giỏ vé")
        lines, amount, cutoff = await ticket_service.quote(db, data.order)
        if cutoff:
            exp = min(exp, cutoff)
    elif not amount or not 10000 <= amount <= 10000000:
        raise AppError(422, "AMOUNT", "Số tiền từ 10.000 tới 10.000.000đ")
    method = {"BANK_VIETQR": "VIETQR", "MOMO": "MOMO_QR", "VNPAY": "VNPAY_QR"}[
        c.provider
    ]
    i = PaymentIntent(
        user_id=user.id,
        channel_id=c.id,
        settlement_id=dest.id if dest else None,
        amount=amount,
        method=method,
        purpose=data.purpose,
        reference_code=c.transfer_prefix + secrets.token_hex(6).upper(),
        expires_at=exp,
        visit_date=data.order.visit_date if lines else None,
        held_qty=sum(l["quantity"] for l in lines) if lines else 0,
        order_payload={"items": lines} if lines else None,
    )
    db.add(i)
    if data.linked_method_id:
        rec = await linked(db, user.id, data.linked_method_id)
        if rec.status != "ACTIVE":
            raise AppError(409, "UNVERIFIED", "Chưa xác minh liên kết")
        i.linked_method_id = rec.id
        i.method = "LINKED_" + rec.provider
        i.status = "AWAITING_CONFIRM"
        i.simulated = True
        await send_otp(
            db, user, i, f"{rec.masked_account} → {c.display_name} {amount} VND"
        )
    else:
        await gateways.checkout(c, i, ip)
    if utcnow() >= exp:
        raise AppError(409, "EXPIRED", "Đã qua giờ cắt bán")
    await db.flush()
    emit(db, "PAYMENT_PENDING", user.id, intent_id=i.id)
    audit(db, "PAYMENT_CREATED", user_id=user.id, intent_id=i.id, amount=amount)
    return view(i)


async def lock_intent(db, *, iid=None, ref=None, uid=None):
    await coordinate(db)
    q = select(PaymentIntent).where(
        PaymentIntent.id == iid if iid else PaymentIntent.reference_code == ref
    )
    if uid:
        q = q.where(PaymentIntent.user_id == uid)
    i = await db.scalar(q.with_for_update())
    if not i:
        raise not_found("Không tìm thấy lệnh")
    return i


async def complete(db, i, external, staff=None):
    if i.status == "SUCCEEDED":
        if i.external_tx_id != external:
            raise AppError(409, "ALREADY_PAID", "Đã nhận giao dịch khác")
        return view(i)
    if i.external_tx_id and i.external_tx_id != external:
        raise AppError(409, "TX_MISMATCH", "Sai mã giao dịch")
    if i.visit_date:
        await coordinate(db, day=i.visit_date)
    i.external_tx_id = external
    i.confirmed_by = staff
    try:
        await db.flush()
    except IntegrityError as exc:
        raise AppError(409, "TX_REUSED", "Mã giao dịch đã dùng") from exc
    late = i.expires_at <= utcnow() or i.status in (
        "EXPIRED",
        "CANCELLED",
        "FAILED",
        "REVIEW",
    )
    if late and not (i.status == "REVIEW" and staff):
        i.status = "REVIEW"
    else:
        if i.purpose == "WALLET_TOPUP" or late:
            # A late receipt can only be credited to the wallet after reconciliation.
            wallet = await wallet_service.lock_wallet(db, i.user_id)
            if wallet.balance + i.amount > wallet_service.MAX_BALANCE:
                i.status = "REVIEW"
            else:
                await wallet_service.credit(
                    db,
                    i.user_id,
                    i.amount,
                    "TOPUP",
                    "Đối soát " + i.reference_code,
                    "INTENT",
                    str(i.id),
                )
                i.status = "SUCCEEDED"
        else:
            await ticket_service.issue_order(
                db,
                i.user_id,
                i.visit_date,
                i.order_payload["items"],
                i.amount,
                i.method,
                intent=i.id,
            )
            i.status = "SUCCEEDED"
    if i.status == "SUCCEEDED":
        i.completed_at = utcnow()
    audit(db, "PAYMENT_" + i.status, user_id=staff or i.user_id, intent_id=i.id)
    emit(db, "PAYMENT_" + i.status, i.user_id, intent_id=i.id)
    return view(i)
