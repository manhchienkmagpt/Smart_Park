"""QR giả mạo, hết hạn, replay, sai loại, sai chủ."""

import asyncio
import base64
import json

from app.core.qr import QrSigner, get_qr_signer
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey

from tests.helpers import account, buy_ticket, create_ticket_type, scan

API = "/api/v1"


async def _setup(client):
    visitor = await account(client, balance=1_000_000)
    staff = await account(client, role="STAFF", station="GATE")
    type_id = await create_ticket_type()
    ticket = (await buy_ticket(client, visitor, type_id))[0]
    qr = (await client.get(f"{API}/tickets/{ticket['id']}/qr", headers=visitor.headers)).json()
    return visitor, staff, ticket, qr["qr_token"]


async def test_replay_same_qr_rejected(client):
    visitor, staff, ticket, token = await _setup(client)
    assert (await scan(client, staff, token, "CHECK_IN"))["accepted"] is True
    # Quét lại chính QR cũ (đã chụp lại) → bị chặn do jti đã dùng
    res = await scan(client, staff, token, "CHECK_IN")
    assert res["accepted"] is False and res["code"] == "REPLAY"
    # Ngay cả QR mới ký lại cho vé đã vào cổng cũng bị từ chối ALREADY_USED
    fresh, _ = get_qr_signer().issue("TICKET", ticket["id"], visitor.id)
    res2 = await scan(client, staff, fresh, "CHECK_IN")
    assert res2["accepted"] is False and res2["code"] == "ALREADY_USED"


async def test_concurrent_replay_only_one_succeeds(client):
    _, staff, _, token = await _setup(client)
    results = await asyncio.gather(*[scan(client, staff, token, "CHECK_IN") for _ in range(5)])
    assert sum(r["accepted"] for r in results) == 1
    assert {r["code"] for r in results if not r["accepted"]} <= {"REPLAY", "ALREADY_USED", "INVALID_STATE"}


async def test_tampered_payload_rejected(client):
    visitor, staff, ticket, token = await _setup(client)
    prefix, body, sig = token.split(".")
    payload = json.loads(base64.urlsafe_b64decode(body + "=" * (-len(body) % 4)))
    payload["rid"] = ticket["id"] + 1000  # đổi sang vé khác
    payload["exp"] += 3600  # kéo dài hạn
    forged = base64.urlsafe_b64encode(json.dumps(payload).encode()).rstrip(b"=").decode()
    res = await scan(client, staff, f"{prefix}.{forged}.{sig}", "CHECK_IN")
    assert res["accepted"] is False and res["code"] == "INVALID_SIGNATURE"


async def test_qr_signed_by_attacker_key_rejected(client):
    visitor, staff, ticket, _ = await _setup(client)
    attacker = QrSigner(Ed25519PrivateKey.generate())
    token, _ = attacker.issue("TICKET", ticket["id"], visitor.id)
    res = await scan(client, staff, token, "CHECK_IN")
    assert res["accepted"] is False and res["code"] == "INVALID_SIGNATURE"


async def test_expired_qr_rejected(client):
    visitor, staff, ticket, _ = await _setup(client)
    token, _ = get_qr_signer().issue("TICKET", ticket["id"], visitor.id, ttl=-60)
    res = await scan(client, staff, token, "CHECK_IN")
    assert res["accepted"] is False and res["code"] == "EXPIRED"


async def test_garbage_and_wrong_type(client):
    visitor, staff, ticket, token = await _setup(client)
    for junk in ("hello", "PK1.%%%.###", "PK2." + token[4:], "PK1.a.b.c"):
        res = await scan(client, staff, junk, "CHECK_IN")
        assert res["accepted"] is False and res["code"] in ("INVALID_FORMAT", "INVALID_SIGNATURE")
    res = await scan(client, await account(client, role="ADMIN"), token, "RIDE", ride_id=1)
    assert res["accepted"] is False and res["code"] == "WRONG_TYPE"


async def test_qr_uid_mismatch_rejected(client):
    visitor, staff, ticket, _ = await _setup(client)
    # QR hợp lệ chữ ký nhưng uid không phải chủ vé (vd. lộ khoá nội bộ cấp sai)
    token, _ = get_qr_signer().issue("TICKET", ticket["id"], visitor.id + 999)
    res = await scan(client, staff, token, "CHECK_IN")
    assert res["accepted"] is False and res["code"] == "INVALID_STATE"


async def test_rejected_scan_does_not_consume_nonce_and_is_audited(client):
    visitor, staff, ticket, token = await _setup(client)
    admin = await account(client, role="ADMIN")
    # Quét nhầm QR vé cổng ở chốt trò chơi → bị từ chối WRONG_TYPE, nhưng nonce không bị tiêu thụ
    res = await scan(client, admin, token, "RIDE", ride_id=1)
    assert res["accepted"] is False and res["code"] == "WRONG_TYPE"
    assert (await scan(client, staff, token, "CHECK_IN"))["accepted"] is True
    logs = (
        await client.get(f"{API}/admin/audit-logs?action=QR_SCAN_REJECTED", headers=admin.headers)
    ).json()
    assert logs and logs[0]["detail"]["reason"] == "WRONG_TYPE"
