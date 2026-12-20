import hmac
import json
import re
import secrets
from datetime import datetime
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, Header, Request
from pydantic import BaseModel, Field
from sqlalchemy import select, update

from app.api.deps import DB, Limit, Offset, require
from app.core.config import settings
from app.core.crypto import decrypt, encrypt
from app.core.errors import AppError, not_found
from app.core.ratelimit import client_ip
from app.core.rbac import Perm
from app.core.timeutil import utcnow
from app.core.tokens import sha256_hex
from app.core.vietqr import BANKS, vietqr
from app.services.operations import coordinate
from app.models import (
    SettlementAccount,
    PaymentSwitch,
    LinkedPaymentMethod,
    PaymentChannel,
    PaymentIntent,
    User,
)
from app.schemas import PurchaseTicketIn, ShortText
from app.services import gateways
from app.services import payment_service as pay
from app.services.audit import audit
from app.services.events import emit
from app.services.idempotency import run_idempotent

router = APIRouter(tags=["payments"])
Owner = Annotated[User, Depends(require(Perm.WALLET_OWN))]
Admin = Annotated[User, Depends(require(Perm.PAYMENT_CONFIG))]
Cashier = Annotated[User, Depends(require(Perm.PAYMENT_RECONCILE))]
Key = Annotated[str | None, Header(alias="Idempotency-Key")]


class Channel(BaseModel):
    provider: Literal["BANK_VIETQR", "MOMO", "VNPAY"] | None = None
    display_name: ShortText | None = None
    bank_bin: str | None = None
    account_number: str | None = None
    account_name: str | None = None
    branch: str | None = None
    transfer_prefix: str = Field("SPK", pattern="^[A-Z0-9]{1,10}$")
    merchant_code: str | None = None
    is_active: bool = False
    is_default: bool = False
    access_key: str | None = None
    secret_key: str | None = None
    hash_secret: str | None = None
    webhook_secret: str | None = None


SECRET = {"access_key", "secret_key", "hash_secret", "webhook_secret"}


def channel_out(c, private=False):
    data = {
        k: getattr(c, k)
        for k in (
            "id",
            "provider",
            "display_name",
            "bank_name",
            "bank_bin",
            "account_name",
            "account_number",
            "is_default",
            "is_active",
            "branch",
            "transfer_prefix",
        )
    }
    if c.provider == "BANK_VIETQR":
        data["bank_name"] = BANKS.get(c.bank_bin)
    data["simulation_enabled"] = gateways.demo()
    if private:
        data["merchant_code"] = c.merchant_code
        data["configured"] = {
            k: "****" + v[-4:] if len(v) > 8 else "****" for k, v in decrypt(c).items()
        }
        if c.provider == "BANK_VIETQR" and c.is_active:
            data["preview"] = vietqr(c.bank_bin, c.account_number, 10000, "SPKTEST")
    return data


@router.get("/payments/methods")
@router.get("/payments/channels")
async def channels(db: DB, user: Owner):
    dest = await destination(db)
    if not gateways.demo() and (not dest or not dest.account_name):
        return []
    return [
        channel_out(c)
        for c in await db.scalars(
            select(PaymentChannel)
            .where(PaymentChannel.is_active, PaymentChannel.deleted_at.is_(None))
            .order_by(PaymentChannel.is_default.desc())
        )
    ]


@router.get("/admin/payment-channels")
async def admin_channels(db: DB, user: Admin):
    return [
        channel_out(c, True)
        for c in await db.scalars(
            select(PaymentChannel)
            .where(PaymentChannel.deleted_at.is_(None))
            .order_by(PaymentChannel.id)
        )
    ]


async def save(db, user, data, cid=None):
    await coordinate(db, exclusive=True)
    if (
        not cid
        and data.provider in ("MOMO", "VNPAY")
        and await db.scalar(
            select(PaymentChannel.id)
            .where(
                PaymentChannel.provider == data.provider,
                PaymentChannel.deleted_at.is_(None),
            )
            .limit(1)
        )
    ):
        raise AppError(409, "EXISTS", "Cổng đã có, hãy cập nhật cấu hình hiện tại")
    c = (
        await db.get(PaymentChannel, cid, with_for_update=True)
        if cid
        else PaymentChannel(transfer_prefix="SPK")
    )
    if not c or c.deleted_at:
        raise not_found("Kênh không tồn tại")
    fields = data.model_dump(exclude_unset=True)
    if cid and fields.get("provider", c.provider) != c.provider:
        raise AppError(422, "PROVIDER", "Không thể đổi loại kênh")
    if cid:
        fields = {k: v for k, v in fields.items() if k in SECRET or getattr(c, k) != v}
    if (
        cid
        and (fields.keys() - {"is_active", "is_default", "display_name"})
        and await db.scalar(
            select(PaymentIntent.id)
            .where(
                PaymentIntent.channel_id == cid,
                PaymentIntent.status.in_(("PENDING", "AWAITING_CONFIRM")),
            )
            .limit(1)
        )
    ):
        raise AppError(409, "PENDING", "Vui lòng xử lý các lệnh đang chờ trước")
    if fields.get("is_default"):
        await db.execute(
            update(PaymentChannel)
            .where(PaymentChannel.is_default)
            .values(is_default=False)
        )
    for k, v in fields.items():
        if k not in SECRET:
            setattr(c, k, v)
    if not c.provider or not c.display_name:
        raise AppError(422, "CHANNEL", "Thiếu thông tin kênh")
    if not c.is_active:
        c.is_default = False
    if c.provider == "BANK_VIETQR":
        c.bank_name = BANKS.get(c.bank_bin)
        if c.is_active:
            vietqr(c.bank_bin, c.account_number, 10000, "SPKTEST")
            if not c.account_name:
                raise AppError(422, "ACCOUNT", "Thiếu chủ tài khoản")
    if c.provider != "BANK_VIETQR" and any(
        fields.get(k) for k in ("account_number", "account_name", "bank_bin")
    ):
        raise AppError(
            422, "DESTINATION", "Chỉ thiết lập ngân hàng trong Tài khoản nhận tiền"
        )
    if c.provider != "BANK_VIETQR" and c.is_active and not gateways.demo():
        dest = await destination(db)
        if (
            not settings.PAYMENT_PUBLIC_URL.startswith("https://")
            or not dest
            or not dest.account_name
        ):
            raise AppError(
                409, "MISSING", "Thiếu tài khoản nhận tiền hoặc URL HTTPS nhận IPN"
            )
        config = {
            **decrypt(c),
            **{k: v for k, v in fields.items() if k in SECRET and v},
        }
        required = (
            ["secret_key", "access_key"] if c.provider == "MOMO" else ["hash_secret"]
        )
        if not c.merchant_code or not all(config.get(k) for k in required):
            raise AppError(422, "KEY_REQUIRED", "Thiếu mã đối tác hoặc khóa Sandbox")
    if c.provider == "BANK_VIETQR":
        existing = await destination(db)
        if existing and existing.channel_id != cid:
            raise AppError(409, "ONE_ACCOUNT", "Đã có tài khoản thụ hưởng")
        if existing and fields.keys() & {"bank_bin", "account_name", "account_number"}:
            raise AppError(409, "DESTINATION", "Hãy sửa trong Tài khoản nhận tiền")
        vietqr(c.bank_bin, c.account_number, 10000, "SPKTEST")
        if not c.account_name:
            raise AppError(422, "ACCOUNT", "Thiếu chủ tài khoản")
        if not existing:
            db.add(c)
            await db.flush()
            db.add(
                SettlementAccount(
                    channel_id=c.id,
                    bank_bin=c.bank_bin,
                    account_name=c.account_name,
                    account_number=c.account_number,
                )
            )
    c.updated_by = user.id
    c.updated_at = utcnow()
    db.add(c)
    await db.flush()
    keys = {k: v for k, v in fields.items() if k in SECRET and v}
    if keys:
        c.config_encrypted = encrypt(c, {**decrypt(c), **keys})
    audit(db, "CHANNEL_UPDATED", user_id=user.id, channel_id=c.id)
    await db.commit()
    return channel_out(c, True)


@router.post("/admin/payment-channels")
async def add(data: Channel, db: DB, user: Admin):
    return await save(db, user, data)


@router.patch("/admin/payment-channels/{cid}")
async def patch(cid: int, data: Channel, db: DB, user: Admin):
    return await save(db, user, data, cid)


@router.delete("/admin/payment-channels/{cid}")
async def disable(cid: int, db: DB, user: Admin):
    channel = await db.get(PaymentChannel, cid)
    if channel and channel.provider == "BANK_VIETQR":
        return await drop_destination(db, user, cid)
    return await save(db, user, Channel(is_active=False), cid)


class Link(BaseModel):
    provider: Literal["BANK", "MOMO"]
    bank_bin: str | None = None
    account_number: str = Field(pattern="^[0-9]{6,24}$")
    account_holder: ShortText | None = None


class OTP(BaseModel):
    otp: str = Field(pattern="^[0-9]{6}$")


def method_out(m):
    return {
        k: getattr(m, k)
        for k in (
            "id",
            "provider",
            "provider_name",
            "masked_account",
            "is_default",
            "status",
        )
    }


@router.get("/payments/linked-methods")
async def methods(db: DB, user: Owner):
    if not gateways.demo():
        return []
    return [
        method_out(m)
        for m in await db.scalars(
            select(LinkedPaymentMethod)
            .where(
                LinkedPaymentMethod.user_id == user.id,
                LinkedPaymentMethod.status != "REVOKED",
            )
            .order_by(LinkedPaymentMethod.is_default.desc())
        )
    ]


@router.post("/payments/linked-methods")
async def link(data: Link, db: DB, user: Owner):
    pay.require_demo()
    switch = await db.get(PaymentSwitch, "LINKED")
    if switch and not switch.enabled:
        raise AppError(409, "OFF", "Liên kết đã tắt")
    name = BANKS.get(data.bank_bin) if data.provider == "BANK" else "MoMo"
    if not name:
        raise AppError(422, "BANK", "Sai ngân hàng")
    m = LinkedPaymentMethod(
        user_id=user.id,
        provider=data.provider,
        provider_name=name,
        bank_bin=data.bank_bin,
        account_holder=data.account_holder,
        masked_account="****" + data.account_number[-4:],
        token_hash=sha256_hex(secrets.token_urlsafe(32)),
    )
    db.add(m)
    await pay.send_otp(db, user, m, "Liên kết " + m.masked_account)
    await db.commit()
    return method_out(m)


@router.post("/payments/linked-methods/{mid}/verify")
async def verify(mid: int, data: OTP, db: DB, user: Owner):
    m = await pay.linked(db, user.id, mid)
    await pay.verify(db, m, data.otp)
    m.status = "ACTIVE"
    m.verified_at = utcnow()
    await db.commit()
    return method_out(m)


@router.patch("/payments/linked-methods/{mid}")
async def default_method(mid: int, db: DB, user: Owner):
    m = await pay.linked(db, user.id, mid)
    if m.status != "ACTIVE":
        raise AppError(409, "PENDING", "Chưa xác minh")
    await db.execute(
        update(LinkedPaymentMethod)
        .where(LinkedPaymentMethod.user_id == user.id)
        .values(is_default=False)
    )
    m.is_default = True
    await db.commit()
    return method_out(m)


@router.delete("/payments/linked-methods/{mid}")
async def unlink(mid: int, db: DB, user: Owner):
    m = await pay.linked(db, user.id, mid)
    if await db.scalar(
        select(PaymentIntent.id)
        .where(
            PaymentIntent.linked_method_id == mid,
            PaymentIntent.status.in_(("PENDING", "AWAITING_CONFIRM", "REVIEW")),
        )
        .limit(1)
    ):
        raise AppError(409, "PENDING", "Còn lệnh chờ xử lý")
    m.status = "REVOKED"
    m.is_default = False
    if not await db.scalar(
        select(PaymentIntent.id).where(PaymentIntent.linked_method_id == mid).limit(1)
    ):
        await db.delete(m)
    audit(db, "LINK_REMOVED", user_id=user.id, method_id=mid)
    await db.commit()
    return method_out(m)


class PaymentOut(BaseModel):
    id: int
    reference_code: str
    user_id: int
    purpose: str
    amount: int
    method: str
    status: str
    qr_payload: str | None
    checkout_url: str | None
    channel_id: int
    linked_method_id: int | None
    external_tx_id: str | None
    expires_at: datetime
    created_at: datetime
    simulated: bool
    simulation_enabled: bool
    otp_expires_at: datetime | None


class Intent(BaseModel):
    channel_id: int = Field(gt=0)
    purpose: Literal["WALLET_TOPUP", "TICKET_ORDER"]
    linked_method_id: int | None = Field(None, gt=0)
    amount: int | None = None
    order: PurchaseTicketIn | None = None


@router.post("/payments/intents", status_code=201, response_model=PaymentOut)
async def create(data: Intent, db: DB, user: Owner, request: Request, key: Key = None):
    return await run_idempotent(
        db,
        request,
        user.id,
        key,
        data.model_dump(),
        lambda: pay.create(db, user, data, client_ip(request)),
        201,
    )


@router.post("/payments/intents/{iid}/confirm-linked", response_model=PaymentOut)
async def confirm(
    iid: int, data: OTP, db: DB, user: Owner, request: Request, key: Key = None
):
    async def handler():
        pay.require_demo()
        i = await pay.lock_intent(db, iid=iid, uid=user.id)
        if i.status != "AWAITING_CONFIRM" or i.expires_at <= utcnow():
            raise AppError(409, "STATE", "Lệnh không còn hiệu lực")
        m = await pay.linked(db, user.id, i.linked_method_id)
        if m.status != "ACTIVE":
            raise AppError(409, "SOURCE", "Nguồn tiền không còn hiệu lực")
        await pay.verify(db, i, data.otp)
        return await pay.complete(db, i, "DEMO-" + i.reference_code)

    return await run_idempotent(db, request, user.id, key, {"intent": iid}, handler)


@router.get("/payments/intents/{iid}", response_model=PaymentOut)
async def detail(iid: int, user: Owner, db: DB):
    i = await db.get(PaymentIntent, iid)
    if not i or i.user_id != user.id:
        raise not_found("Không tìm thấy lệnh")
    return pay.view(i)


@router.get("/payments/intents", response_model=list[PaymentOut])
async def history(user: Owner, db: DB, limit: Limit = 50, offset: Offset = 0):
    return [
        pay.view(i)
        for i in await db.scalars(
            select(PaymentIntent)
            .where(PaymentIntent.user_id == user.id)
            .order_by(PaymentIntent.id.desc())
            .limit(limit)
            .offset(offset)
        )
    ]


@router.get("/staff/payment-intents", response_model=list[PaymentOut])
async def pending(
    user: Cashier,
    db: DB,
    status: str | None = None,
    limit: Limit = 50,
    offset: Offset = 0,
):
    q = select(PaymentIntent).where(PaymentIntent.linked_method_id.is_(None))
    q = q.where(
        PaymentIntent.status == status
        if status
        else PaymentIntent.status.in_(("PENDING", "REVIEW"))
    )
    return [
        pay.view(i)
        for i in await db.scalars(
            q.order_by(PaymentIntent.id.desc()).limit(limit).offset(offset)
        )
    ]


class Approval(BaseModel):
    external_tx_id: ShortText


@router.post("/staff/payment-intents/{iid}/approve", response_model=PaymentOut)
async def approve(
    iid: int, data: Approval, user: Cashier, db: DB, request: Request, key: Key = None
):
    async def handler():
        i = await pay.lock_intent(db, iid=iid)
        if i.linked_method_id or i.status not in (
            "PENDING",
            "REVIEW",
            "EXPIRED",
            "CANCELLED",
        ):
            raise AppError(409, "STATE", "Không thể duyệt")
        return await pay.complete(db, i, data.external_tx_id, user.id)

    return await run_idempotent(db, request, user.id, key, data.model_dump(), handler)


@router.post("/staff/payment-intents/{iid}/reject", response_model=PaymentOut)
async def reject(iid: int, user: Cashier, db: DB):
    i = await pay.lock_intent(db, iid=iid)
    if i.status != "PENDING":
        raise AppError(409, "STATE", "Không thể từ chối")
    i.status = "CANCELLED"
    audit(db, "PAYMENT_REJECTED", user_id=user.id, intent_id=iid)
    emit(db, "PAYMENT_CANCELLED", i.user_id, intent_id=iid)
    await db.commit()
    return pay.view(i)


async def receive(db, provider, data, sig="", raw="", simulation_actor=None):
    denied = AppError(401, "SIGNATURE", "Thông báo thanh toán không hợp lệ")
    if provider in ("bank", "vietqr"):
        provider = "bank_vietqr"
    if not isinstance(data, dict):
        raise denied
    try:
        ref = (
            data["reference_code"]
            if simulation_actor
            else data[
                {
                    "momo": "orderId",
                    "vnpay": "vnp_TxnRef",
                    "bank_vietqr": "reference_code",
                }[provider]
            ]
        )
        if not isinstance(ref, str):
            raise denied
        i = await pay.lock_intent(db, ref=ref)
        c = await db.get(PaymentChannel, i.channel_id)
        if c.provider.lower() != provider or i.linked_method_id:
            raise denied
        keys = decrypt(c)
        if simulation_actor:
            pay.require_demo()
            expected = gateways.signature(keys["webhook_secret"], raw)
            valid = data["amount"] == i.amount and data["status"] == "SUCCEEDED"
            tx = data["external_tx_id"]
        elif provider == "vnpay":
            sig = data.pop("vnp_SecureHash")
            data.pop("vnp_SecureHashType", None)
            expected = gateways.signed_url(data, keys["hash_secret"]).split(
                "vnp_SecureHash="
            )[-1]
            valid = (
                data["vnp_TmnCode"] == c.merchant_code
                and int(data["vnp_Amount"]) == i.amount * 100
                and data["vnp_ResponseCode"] == data["vnp_TransactionStatus"] == "00"
            )
            tx = data["vnp_TransactionNo"]
        elif provider == "momo":
            raw = gateways.momo_raw(
                data,
                keys["access_key"],
                "amount extraData message orderId orderInfo orderType partnerCode payType requestId responseTime resultCode transId",
            )
            sig = data["signature"]
            expected = gateways.signature(keys["secret_key"], raw)
            valid = (
                data["resultCode"] == 0
                and data["amount"] == i.amount
                and data["partnerCode"] == c.merchant_code
                and data["requestId"] == ref
            )
            tx = data["transId"]
        else:
            expected = gateways.signature(keys["webhook_secret"], raw)
            valid = data["amount"] == i.amount and data["status"] == "SUCCEEDED"
            tx = data["external_tx_id"]
        if not valid or not tx or not hmac.compare_digest(expected, sig):
            raise denied
    except (KeyError, ValueError, TypeError) as exc:
        raise denied from exc
    result = await pay.complete(db, i, str(tx), simulation_actor)
    await db.commit()
    return result


def _normalize_account(val: object) -> str:
    return re.sub(r"[\s\-._]", "", str(val or "")).upper()


def _verify_sepay_auth(auth_header: str, expected_secret: str) -> bool:
    if not expected_secret or not auth_header:
        return False
    parts = auth_header.strip().split(None, 1)
    if len(parts) != 2:
        return False
    scheme, token = parts[0].lower(), parts[1].strip()
    if scheme not in ("apikey", "bearer") or not token:
        return False
    return hmac.compare_digest(token, expected_secret)


def _extract_sepay_ref(data: dict, prefix: str) -> str | None:
    escaped = re.escape(prefix or "SPK")
    strict = re.compile(rf"\b{escaped}[0-9A-F]{{12}}\b", re.IGNORECASE)
    loose = re.compile(rf"{escaped}[0-9A-F]{{12}}", re.IGNORECASE)
    fields = [str(data.get(k) or "") for k in ("code", "content", "description")]
    for pattern in (strict, loose):
        for text in fields:
            if m := pattern.search(text):
                return m.group(0).upper()
    return None


@router.post("/payments/webhooks/sepay")
async def sepay_webhook(request: Request, db: DB):
    """Nhận webhook biến động số dư từ SePay (xác thực `Authorization: Apikey <webhook_secret>`)."""
    try:
        raw = (await request.body()).decode("utf-8")
        data = json.loads(raw)
        if not isinstance(data, dict):
            raise ValueError("Payload phải là JSON object")
    except ValueError as exc:
        raise AppError(400, "INVALID", "Dữ liệu không hợp lệ") from exc

    dest = await destination(db)
    c = (
        await db.get(PaymentChannel, dest.channel_id)
        if dest
        else await db.scalar(
            select(PaymentChannel)
            .where(
                PaymentChannel.provider == "BANK_VIETQR",
                PaymentChannel.is_active,
                PaymentChannel.deleted_at.is_(None),
            )
            .order_by(PaymentChannel.id)
        )
    )
    if not c or c.deleted_at or not c.is_active:
        audit(db, "WEBHOOK_REJECTED", provider="sepay", reason="channel_inactive")
        await db.commit()
        raise AppError(403, "WEBHOOK_DENIED", "Kênh VietQR chưa bật")

    expected_key = decrypt(c).get("webhook_secret", "")
    if not _verify_sepay_auth(request.headers.get("Authorization", ""), expected_key):
        audit(db, "WEBHOOK_REJECTED", provider="sepay", reason="bad_key")
        await db.commit()
        raise AppError(403, "WEBHOOK_DENIED", "Sai khóa xác thực webhook")

    if str(data.get("transferType") or "").lower() != "in":
        return {"success": True, "ignored": "not_incoming"}

    expected_acc = _normalize_account(c.account_number)
    got_accs = [
        a
        for a in (
            _normalize_account(data.get("accountNumber")),
            _normalize_account(data.get("subAccount")),
        )
        if a
    ]
    if expected_acc and got_accs and expected_acc not in got_accs:
        audit(db, "WEBHOOK_IGNORED", provider="sepay", reason="account_mismatch")
        await db.commit()
        return {"success": True, "ignored": "account_mismatch"}

    ref = _extract_sepay_ref(data, c.transfer_prefix)
    if not ref:
        return {"success": True, "ignored": "no_reference"}

    try:
        i = await pay.lock_intent(db, ref=ref)
    except AppError:
        audit(db, "WEBHOOK_IGNORED", provider="sepay", reason="intent_not_found", ref=ref)
        await db.commit()
        return {"success": True, "ignored": "intent_not_found"}

    if i.channel_id != c.id or i.linked_method_id:
        audit(db, "WEBHOOK_IGNORED", provider="sepay", reason="channel_mismatch", intent_id=i.id)
        await db.commit()
        return {"success": True, "ignored": "channel_mismatch"}

    try:
        transfer_amount = int(round(float(data.get("transferAmount", 0))))
    except (ValueError, TypeError) as exc:
        raise AppError(400, "INVALID", "Số tiền giao dịch không hợp lệ") from exc

    if transfer_amount != i.amount:
        audit(
            db,
            "WEBHOOK_AMOUNT_MISMATCH",
            provider="sepay",
            intent_id=i.id,
            expected=i.amount,
            received=transfer_amount,
        )
        await db.commit()
        return {"success": True, "ignored": "amount_mismatch"}

    raw_tx = data.get("id")
    if raw_tx is None or not str(raw_tx).strip():
        raw_tx = data.get("referenceCode")
    if raw_tx is None or not str(raw_tx).strip():
        raise AppError(400, "INVALID", "Thiếu mã giao dịch SePay")
    tx_id = f"SEPAY-{str(raw_tx).strip()}"

    result = await pay.complete(db, i, tx_id)
    await db.commit()
    return {"success": True, "intent_id": i.id, "status": result["status"]}


@router.post("/payments/webhooks/{provider}")
async def callback(provider: str, request: Request, db: DB):
    try:
        raw = (await request.body()).decode()
        data = json.loads(raw)
    except ValueError as exc:
        raise AppError(400, "INVALID", "Dữ liệu không hợp lệ") from exc
    return await receive(
        db, provider.lower(), data, request.headers.get("X-Signature", ""), raw
    )


@router.get("/payments/webhooks/vnpay")
async def vnpay(request: Request, db: DB):
    await receive(db, "vnpay", dict(request.query_params))
    return {"RspCode": "00", "Message": "Success"}


@router.post("/admin/payment-intents/{iid}/simulate-webhook", response_model=PaymentOut)
async def simulate(iid: int, user: Admin, db: DB):
    pay.require_demo()
    i = await pay.lock_intent(db, iid=iid)
    if i.status != "PENDING" or i.linked_method_id:
        raise AppError(409, "STATE", "Lệnh không còn chờ")
    c = await db.get(PaymentChannel, i.channel_id)
    if c.provider != "BANK_VIETQR" and not i.simulated:
        raise AppError(409, "SANDBOX", "Hãy xác nhận trên Sandbox")
    secret = decrypt(c).get("webhook_secret")
    if not secret:
        raise AppError(409, "SECRET", "Cần cấu hình webhook secret")
    data = dict(
        reference_code=i.reference_code,
        amount=i.amount,
        external_tx_id="DEMO-" + i.reference_code,
        status="SUCCEEDED",
    )
    raw = json.dumps(data)
    return await receive(
        db, c.provider.lower(), data, gateways.signature(secret, raw), raw, user.id
    )


class Destination(BaseModel):
    bank_bin: str
    account_number: str
    account_name: ShortText


async def destination(db):
    return await db.scalar(select(SettlementAccount).where(SettlementAccount.current))


async def retirement(db, user, old):
    if await db.scalar(
        select(PaymentIntent.id)
        .where(PaymentIntent.status.in_(("PENDING", "AWAITING_CONFIRM", "REVIEW")))
        .limit(1)
    ):
        raise AppError(
            409, "PENDING", "Còn giao dịch cần xử lý trước khi đổi tài khoản"
        )
    channel = await db.get(PaymentChannel, old.channel_id)
    if await db.scalar(
        select(PaymentIntent.id)
        .where(
            (PaymentIntent.settlement_id == old.id)
            | (PaymentIntent.channel_id == channel.id)
        )
        .limit(1)
    ):
        old.current = False
        channel.is_active = channel.is_default = False
        channel.deleted_at = utcnow()
        channel.deleted_by = user.id
    else:
        await db.delete(old)
        await db.flush()
        await db.delete(channel)
    audit(db, "DESTINATION_REMOVED", user_id=user.id, channel_id=channel.id)
    await db.flush()


@router.get("/admin/settlement-account")
async def current_destination(db: DB, user: Admin):
    old = await destination(db)
    return (
        channel_out(await db.get(PaymentChannel, old.channel_id), True) if old else None
    )


@router.post("/admin/settlement-account/preview")
async def preview(data: Destination, user: Admin):
    return {"qr": vietqr(data.bank_bin, data.account_number, 10000, "SPKTEST")}


@router.put("/admin/settlement-account")
async def replace_destination(data: Destination, db: DB, user: Admin):
    await coordinate(db, exclusive=True)
    old = await destination(db)
    if old:
        if all(getattr(old, k) == v for k, v in data.model_dump().items()):
            return await save(
                db, user, Channel(is_active=True, is_default=True), old.channel_id
            )
        await retirement(db, user, old)
    return await save(
        db,
        user,
        Channel(
            provider="BANK_VIETQR",
            display_name="VietQR",
            is_active=True,
            is_default=True,
            webhook_secret=secrets.token_hex(32) if gateways.demo() else None,
            **data.model_dump(),
        ),
    )


async def drop_destination(db, user, cid=None):
    await coordinate(db, exclusive=True)
    old = await destination(db)
    if not old or (cid and old.channel_id != cid):
        raise not_found("Tài khoản đã thay đổi")
    await retirement(db, user, old)
    if not gateways.demo():
        await db.execute(
            update(PaymentChannel)
            .where(PaymentChannel.provider != "BANK_VIETQR")
            .values(is_active=False, is_default=False)
        )
    await db.commit()
    return {"removed": True}


@router.delete("/admin/settlement-account")
async def delete_destination(db: DB, user: Admin, cid: int):
    return await drop_destination(db, user, cid)


@router.get("/payments/options")
async def options(db: DB, user: Owner):
    flags = {r.provider: r.enabled for r in await db.scalars(select(PaymentSwitch))}
    return dict(
        wallet=flags.get("WALLET", True),
        linked=gateways.demo() and flags.get("LINKED", True),
        banks=BANKS,
    )


@router.get("/admin/payment-methods")
async def methods_admin(db: DB, user: Admin):
    cfg = await options(db, user)
    rows = await admin_channels(db, user)
    dest = await destination(db)
    for r in rows:
        if r["provider"] == "BANK_VIETQR":
            r["ready"] = bool(
                r["account_name"] and r["bank_name"] and r["account_number"]
            )
            continue
        required = (
            {"access_key", "secret_key"} if r["provider"] == "MOMO" else {"hash_secret"}
        )
        r["ready"] = gateways.demo() or bool(
            r["merchant_code"]
            and required.issubset(r["configured"])
            and settings.PAYMENT_PUBLIC_URL.startswith("https://")
            and dest
            and dest.account_name
        )
    return dict(**cfg, simulation=gateways.demo(), channels=rows)


class Toggle(BaseModel):
    enabled: bool


@router.patch("/admin/payment-methods/{provider}")
async def toggle(
    provider: Literal["BANK_VIETQR", "MOMO", "VNPAY", "WALLET", "LINKED"],
    data: Toggle,
    db: DB,
    user: Admin,
):
    await coordinate(db, exclusive=True)
    if provider in ("LINKED", "WALLET"):
        if provider == "LINKED":
            pay.require_demo()
        await db.merge(PaymentSwitch(provider=provider, enabled=data.enabled))
        audit(
            db,
            "METHOD_UPDATED",
            user_id=user.id,
            provider=provider,
            enabled=data.enabled,
        )
        await db.commit()
        return data
    c = await db.scalar(
        select(PaymentChannel)
        .where(PaymentChannel.provider == provider, PaymentChannel.deleted_at.is_(None))
        .order_by(PaymentChannel.id)
    )
    if not c:
        raise AppError(409, "MISSING", "Thiết lập tài khoản trước")
    if data.enabled and not gateways.demo() and not await destination(db):
        raise AppError(409, "MISSING", "Chưa có tài khoản nhận tiền")
    return await save(
        db,
        user,
        Channel(
            is_active=data.enabled,
            is_default=data.enabled and provider == "BANK_VIETQR",
        ),
        c.id,
    )


@router.get("/admin/settlement-archive")
async def old_destinations(db: DB, user: Admin):
    rows = await db.execute(
        select(SettlementAccount, PaymentChannel)
        .join(PaymentChannel)
        .where(SettlementAccount.current.is_(False))
    )
    return [
        dict(
            kind="settlement",
            key=a.id,
            name=f"{BANKS.get(a.bank_bin, 'Bank')} · …{a.account_number[-4:]}",
            deleted_at=c.deleted_at,
        )
        for a, c in rows
    ]


@router.post("/admin/settlement-archive/{sid}/restore")
async def restore_destination(sid: int, db: DB, user: Admin):
    await coordinate(db, exclusive=True)
    dest = await db.get(SettlementAccount, sid)
    if not dest:
        raise not_found("Không có tài khoản đã lưu")
    if await destination(db):
        raise AppError(409, "ONE_ACCOUNT", "Đã có tài khoản thụ hưởng")
    c = await db.get(PaymentChannel, dest.channel_id)
    c.deleted_at = c.deleted_by = None
    c.is_active = c.is_default = False
    dest.current = True
    audit(db, "DESTINATION_RESTORED", user_id=user.id, channel_id=c.id)
    await db.commit()
    return {"restored": True}
