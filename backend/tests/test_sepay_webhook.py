"""Unit & integration tests cho webhook tự động cộng tiền từ SePay."""

from datetime import timedelta

from app.api.payments import _extract_sepay_ref, _normalize_account, _verify_sepay_auth
from app.core.database import SessionLocal
from app.core.timeutil import utcnow
from app.models import PaymentIntent

from tests.helpers import account, idem

A = "/api/v1"


def test_sepay_auth_header_verification():
    secret = "sepay-super-secret-key-2026"
    assert _verify_sepay_auth(f"Apikey {secret}", secret)
    assert _verify_sepay_auth(f"apikey  {secret}  ", secret)
    assert _verify_sepay_auth(f"Bearer {secret}", secret)
    assert not _verify_sepay_auth("", secret)
    assert not _verify_sepay_auth(secret, secret)
    assert not _verify_sepay_auth(f"Basic {secret}", secret)
    assert not _verify_sepay_auth("Apikey wrong-key", secret)
    assert not _verify_sepay_auth(f"Apikey {secret}", "")


def test_sepay_reference_extraction_and_account_normalization():
    ref = "SPK1A2B3C4D5E6F"
    assert _extract_sepay_ref({"code": ref, "content": ""}, "SPK") == ref
    assert _extract_sepay_ref({"content": "MBVCB.123456 chuyen tien spk1a2b3c4d5e6f GD"}, "SPK") == ref
    assert _extract_sepay_ref({"content": "FT261220SPK1A2B3C4D5E6F"}, "SPK") == ref
    assert _extract_sepay_ref({"content": "chuyen tien an trua"}, "SPK") is None
    assert _normalize_account("0123-456 789") == "0123456789"


async def test_sepay_webhook_credits_wallet_and_enforces_security(client):
    admin = await account(client, "ADMIN")
    visitor = await account(client, balance=0)

    # 1. Thiết lập tài khoản thụ hưởng VietQR & khóa webhook SePay
    r = await client.put(
        A + "/admin/settlement-account",
        headers=admin.headers,
        json=dict(bank_bin="970422", account_number="0123456789", account_name="CONG VIEN SMART PARK"),
    )
    assert r.status_code == 200, r.text
    channel_id = r.json()["id"]

    sepay_key = "sepay-key-" + "a1b2c3d4"
    r = await client.patch(
        A + f"/admin/payment-channels/{channel_id}",
        headers=admin.headers,
        json=dict(webhook_secret=sepay_key),
    )
    assert r.status_code == 200, r.text

    # 2. Khách tạo lệnh nạp ví 250.000đ qua VietQR
    r = await client.post(
        A + "/payments/intents",
        headers={**visitor.headers, **idem()},
        json=dict(purpose="WALLET_TOPUP", amount=250000, channel_id=channel_id),
    )
    assert r.status_code == 201, r.text
    intent = r.json()
    ref = intent["reference_code"]

    payload = {
        "id": 998877,
        "gateway": "MBBank",
        "transactionDate": "2026-12-20 16:30:00",
        "accountNumber": "0123456789",
        "code": None,
        "content": f"CT DEN: {ref.lower()} NAP VI",
        "transferType": "in",
        "transferAmount": 250000,
        "referenceCode": "FT26354998877",
    }

    # 3. Sai API Key -> từ chối 403
    bad = await client.post(
        A + "/payments/webhooks/sepay",
        headers={"Authorization": "Apikey sai-khoa"},
        json=payload,
    )
    assert bad.status_code == 403

    # 4. Giao dịch tiền ra hoặc sai số tiền -> bỏ qua, không cộng ví
    out_tx = await client.post(
        A + "/payments/webhooks/sepay",
        headers={"Authorization": f"Apikey {sepay_key}"},
        json={**payload, "transferType": "out"},
    )
    assert out_tx.status_code == 200 and out_tx.json()["ignored"] == "not_incoming"

    wrong_amt = await client.post(
        A + "/payments/webhooks/sepay",
        headers={"Authorization": f"Apikey {sepay_key}"},
        json={**payload, "id": 998876, "transferAmount": 100000},
    )
    assert wrong_amt.status_code == 200 and wrong_amt.json()["ignored"] == "amount_mismatch"

    # 5. Webhook hợp lệ -> tự động cộng ví ngay lập tức
    ok = await client.post(
        A + "/payments/webhooks/sepay",
        headers={"Authorization": f"Apikey {sepay_key}"},
        json=payload,
    )
    assert ok.status_code == 200, ok.text
    assert ok.json()["success"] is True
    assert ok.json()["status"] == "SUCCEEDED"

    w = await client.get(A + "/wallet", headers=visitor.headers)
    assert w.status_code == 200 and w.json()["balance"] == 250000

    # 6. SePay retry cùng giao dịch -> idempotent, không cộng tiền 2 lần
    dup = await client.post(
        A + "/payments/webhooks/sepay",
        headers={"Authorization": f"Apikey {sepay_key}"},
        json=payload,
    )
    assert dup.status_code == 200 and dup.json()["status"] == "SUCCEEDED"
    w2 = await client.get(A + "/wallet", headers=visitor.headers)
    assert w2.json()["balance"] == 250000

    # 7. Lệnh hết hạn nhận tiền muộn -> tự đưa vào REVIEW (không tự cộng tiền)
    r_late = await client.post(
        A + "/payments/intents",
        headers={**visitor.headers, **idem()},
        json=dict(purpose="WALLET_TOPUP", amount=100000, channel_id=channel_id),
    )
    assert r_late.status_code == 201
    late_intent = r_late.json()
    async with SessionLocal() as db:
        row = await db.get(PaymentIntent, late_intent["id"])
        row.expires_at = utcnow() - timedelta(minutes=1)
        await db.commit()

    late_res = await client.post(
        A + "/payments/webhooks/sepay",
        headers={"Authorization": f"Apikey {sepay_key}"},
        json={
            **payload,
            "id": 998899,
            "content": f"CHUYEN MUON {late_intent['reference_code']}",
            "transferAmount": 100000,
        },
    )
    assert late_res.status_code == 200 and late_res.json()["status"] == "REVIEW"
    w3 = await client.get(A + "/wallet", headers=visitor.headers)
    assert w3.json()["balance"] == 250000
