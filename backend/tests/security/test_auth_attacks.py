"""Brute force, refresh token reuse, OTP, dò tài khoản, rate limit."""

from app.core.config import settings
from app.core.database import SessionLocal
from app.models import AuditLog, RefreshToken
from app.services import mailer
from sqlalchemy import func, select
from tests.helpers import PASSWORD, account, create_user

API = "/api/v1"


async def test_account_lockout_after_5_failures(client):
    _, email = await create_user()
    for _ in range(settings.LOGIN_MAX_FAILURES):
        r = await client.post(f"{API}/auth/login", json={"email": email, "password": "wrong-pass-123"})
        assert r.status_code == 401
        assert r.json()["error"]["code"] == "INVALID_CREDENTIALS"
    # Lần tiếp theo bị khoá kể cả mật khẩu đúng
    r = await client.post(f"{API}/auth/login", json={"email": email, "password": PASSWORD})
    assert r.status_code == 423
    async with SessionLocal() as db:
        n = await db.scalar(select(func.count()).select_from(AuditLog)
                            .where(AuditLog.action == "ACCOUNT_LOCKED"))
    assert n == 1


async def test_unknown_email_same_error_as_wrong_password(client):
    _, email = await create_user()
    a = await client.post(f"{API}/auth/login", json={"email": email, "password": "wrong-pass-123"})
    b = await client.post(f"{API}/auth/login",
                          json={"email": "nobody@example.com", "password": "wrong-pass-123"})
    assert a.status_code == b.status_code == 401
    assert a.json() == b.json()


async def test_refresh_token_reuse_revokes_family(client):
    acc = await account(client)
    r1 = await client.post(f"{API}/auth/refresh", json={"refresh_token": acc.refresh_token})
    assert r1.status_code == 200
    legit_new = r1.json()["refresh_token"]
    # Kẻ tấn công dùng lại token cũ đã bị xoay vòng
    r2 = await client.post(f"{API}/auth/refresh", json={"refresh_token": acc.refresh_token})
    assert r2.status_code == 401
    # Toàn bộ family bị thu hồi → token mới của người dùng thật cũng hết hiệu lực
    r3 = await client.post(f"{API}/auth/refresh", json={"refresh_token": legit_new})
    assert r3.status_code == 401
    async with SessionLocal() as db:
        active = await db.scalar(select(func.count()).select_from(RefreshToken)
                                 .where(RefreshToken.revoked_at.is_(None)))
        reuse = await db.scalar(select(func.count()).select_from(AuditLog)
                                .where(AuditLog.action == "REFRESH_TOKEN_REUSE"))
    # 2 lần: token cũ bị dùng lại, rồi token mới (đã bị thu hồi theo family) cũng bị dùng lại
    assert active == 0 and reuse == 2


async def test_refresh_tokens_stored_hashed(client):
    acc = await account(client)
    async with SessionLocal() as db:
        hashes = (await db.execute(select(RefreshToken.token_hash))).scalars().all()
    assert acc.refresh_token not in hashes and all(len(h) == 64 for h in hashes)


async def test_forgot_password_no_enumeration(client):
    _, email = await create_user()
    a = await client.post(f"{API}/auth/forgot-password", json={"email": email})
    b = await client.post(f"{API}/auth/forgot-password", json={"email": "ghost@example.com"})
    assert a.status_code == b.status_code == 202
    assert a.json() == b.json()
    assert len(mailer.OUTBOX) == 1  # chỉ email thật nhận thư


def _otp() -> str:
    return mailer.OUTBOX[-1]["body"].split("Mã OTP của bạn là: ")[1][:6]


async def test_otp_single_use_and_attempt_limit(client):
    _, email = await create_user()
    await client.post(f"{API}/auth/forgot-password", json={"email": email})
    otp = _otp()
    wrong = "000000" if otp != "000000" else "111111"
    for _ in range(settings.OTP_MAX_ATTEMPTS):
        r = await client.post(f"{API}/auth/reset-password",
                              json={"email": email, "otp": wrong, "new_password": "Fresh-Secret-55"})
        assert r.status_code == 400
    # Hết lượt thử → OTP đúng cũng bị từ chối
    r = await client.post(f"{API}/auth/reset-password",
                          json={"email": email, "otp": otp, "new_password": "Fresh-Secret-55"})
    assert r.status_code == 400

    await client.post(f"{API}/auth/forgot-password", json={"email": email})
    otp = _otp()
    wrong = "000000" if otp != "000000" else "111111"
    # Đoán sai qua bước kiểm tra mã cũng tính vào giới hạn số lần thử
    for _ in range(settings.OTP_MAX_ATTEMPTS):
        v = await client.post(f"{API}/auth/verify-reset-code", json={"email": email, "otp": wrong})
        assert v.status_code == 400
    assert (await client.post(f"{API}/auth/verify-reset-code", json={"email": email, "otp": otp})).status_code == 400

    await client.post(f"{API}/auth/forgot-password", json={"email": email})
    otp = _otp()
    ok = await client.post(f"{API}/auth/reset-password",
                           json={"email": email, "otp": otp, "new_password": "Fresh-Secret-55"})
    assert ok.status_code == 200
    again = await client.post(f"{API}/auth/reset-password",
                              json={"email": email, "otp": otp, "new_password": "Other-Secret-66"})
    assert again.status_code == 400  # OTP chỉ dùng 1 lần


async def test_new_otp_invalidates_previous(client):
    _, email = await create_user()
    await client.post(f"{API}/auth/forgot-password", json={"email": email})
    first = _otp()
    await client.post(f"{API}/auth/forgot-password", json={"email": email})
    second = _otp()
    if first != second:
        r = await client.post(f"{API}/auth/reset-password",
                              json={"email": email, "otp": first, "new_password": "Fresh-Secret-55"})
        assert r.status_code == 400


async def test_password_reset_revokes_sessions(client):
    acc = await account(client)
    await client.post(f"{API}/auth/forgot-password", json={"email": acc.email})
    r = await client.post(f"{API}/auth/reset-password",
                          json={"email": acc.email, "otp": _otp(), "new_password": "Fresh-Secret-55"})
    assert r.status_code == 200
    assert (await client.get(f"{API}/users/me", headers=acc.headers)).status_code == 401
    r = await client.post(f"{API}/auth/refresh", json={"refresh_token": acc.refresh_token})
    assert r.status_code == 401


async def test_auth_rate_limit(client, monkeypatch):
    monkeypatch.setattr(settings, "AUTH_RATE_LIMIT_PER_MINUTE", 5)
    codes = []
    for _ in range(7):
        r = await client.post(f"{API}/auth/login",
                              json={"email": "nobody@example.com", "password": "whatever-123"})
        codes.append(r.status_code)
    assert codes[:5] == [401] * 5 and codes[5:] == [429, 429]


async def test_input_validation(client):
    bad = [
        {"email": "not-an-email", "password": PASSWORD, "full_name": "A"},
        {"email": "a@example.com", "password": "x" * 129, "full_name": "A"},
        {"email": "a@example.com", "password": PASSWORD, "full_name": ""},
        {"email": "a@example.com", "password": PASSWORD, "full_name": "A", "phone": "abc"},
    ]
    for body in bad:
        r = await client.post(f"{API}/auth/register", json=body)
        assert r.status_code == 422, body
        assert r.json()["error"]["code"] == "VALIDATION_ERROR"
