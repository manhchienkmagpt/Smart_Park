import hmac
from urllib.parse import urlencode

import httpx

from app.core.config import settings
from app.core.crypto import decrypt
from app.core.errors import AppError
from app.core.timeutil import PARK_TZ, park_now
from app.core.vietqr import vietqr


def demo():
    return settings.ENV in ("development", "test") and settings.PAYMENT_SIMULATION


def signature(key, body, alg="sha256"):
    return hmac.digest(key.encode(), body.encode(), alg).hex()


def momo_raw(data, access, fields):
    return "accessKey=" + access + "&" + "&".join(f"{k}={data[k]}" for k in fields.split())


def signed_url(data, key):
    raw = urlencode(sorted(data.items()))
    return raw + "&vnp_SecureHash=" + signature(key, raw, "sha512")


async def checkout(channel, i, ip):
    if channel.provider == "BANK_VIETQR":
        i.qr_payload = vietqr(channel.bank_bin, channel.account_number, i.amount, i.reference_code)
        return
    secrets = decrypt(channel)
    url = settings.PAYMENT_PUBLIC_URL.rstrip("/")
    momo = channel.provider == "MOMO"
    if not (
        channel.merchant_code
        and (
            secrets.get("access_key") and secrets.get("secret_key")
            if momo
            else secrets.get("hash_secret")
        )
    ):
        if not demo():
            raise AppError(409, "MISSING_CONFIG", "Thiếu cấu hình Sandbox")
        i.simulated = True
        i.qr_payload = "SMARTPARK-DEMO-" + i.reference_code
        return
    if not url.startswith("https://"):
        raise AppError(409, "MISSING_CALLBACK", "Cần URL HTTPS nhận IPN")
    redirect = url + "/payment-result"
    if not momo:
        params = dict(
            vnp_Version="2.1.0",
            vnp_Command="pay",
            vnp_TmnCode=channel.merchant_code,
            vnp_Amount=i.amount * 100,
            vnp_CurrCode="VND",
            vnp_TxnRef=i.reference_code,
            vnp_OrderInfo=i.reference_code,
            vnp_OrderType="other",
            vnp_Locale="vn",
            vnp_ReturnUrl=redirect,
            vnp_IpAddr=ip,
            vnp_CreateDate=park_now().strftime("%Y%m%d%H%M%S"),
            vnp_ExpireDate=i.expires_at.astimezone(PARK_TZ).strftime("%Y%m%d%H%M%S"),
        )
        i.checkout_url = "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?" + signed_url(
            params, secrets["hash_secret"]
        )
        i.qr_payload = i.checkout_url
        return
    body = dict(
        partnerCode=channel.merchant_code,
        requestId=i.reference_code,
        amount=i.amount,
        orderId=i.reference_code,
        orderInfo=i.reference_code,
        redirectUrl=redirect,
        ipnUrl=url + "/api/v1/payments/webhooks/momo",
        requestType="captureWallet",
        extraData="",
        lang="vi",
    )
    body["signature"] = signature(
        secrets["secret_key"],
        momo_raw(
            body,
            secrets["access_key"],
            "amount extraData ipnUrl orderId orderInfo partnerCode redirectUrl requestId requestType",
        ),
    )
    try:
        async with httpx.AsyncClient(timeout=8) as client:
            resp = await client.post("https://test-payment.momo.vn/v2/gateway/api/create", json=body)
            result = resp.raise_for_status().json()
            if result["resultCode"] != 0:
                raise ValueError
            i.checkout_url = result["payUrl"]
            i.qr_payload = result.get("qrCodeUrl") or i.checkout_url
    except (ValueError, KeyError, httpx.HTTPError) as exc:
        raise AppError(502, "MOMO", "Không tạo được lệnh MoMo") from exc
