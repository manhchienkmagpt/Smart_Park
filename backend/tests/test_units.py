"""Unit test cho các khối mật mã: Argon2id, JWT, QR signer."""

import time

import jwt
import pytest
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey

from app.core.config import settings
from app.core.errors import AppError
from app.core.qr import QrError, QrSigner
from app.core.security import hash_password_sync, password_policy_error, verify_password_sync
from app.core.tokens import create_access_token, decode_access_token


def test_argon2id_hash_format_and_verify():
    h = hash_password_sync("Correct-Horse-Battery-42")
    assert h.startswith("$argon2id$v=19$m=65536,t=3,p=4$")
    assert verify_password_sync(h, "Correct-Horse-Battery-42")
    assert not verify_password_sync(h, "correct-horse-battery-42")  # không đổi hoa/thường
    assert hash_password_sync("same") != hash_password_sync("same")  # salt ngẫu nhiên


@pytest.mark.parametrize("pw,ok", [
    ("short", False),
    ("password", False),          # nằm trong top 10k
    ("123456789", False),
    ("my-park-pass-77", False),   # chứa từ ngữ cảnh
    ("Correct-Horse-Battery-42", True),
    ("chỉ có chữ thường dài", True),  # ASVS 6.2.5: không ép thành phần ký tự
])
def test_password_policy(pw, ok):
    assert (password_policy_error(pw, "someone@example.com") is None) is ok


def test_password_policy_blocks_email_local_part():
    assert password_policy_error("alice2024-secret!", "alice2024@example.com") is not None


def test_jwt_roundtrip_and_tamper():
    token, _ = create_access_token(7, "VISITOR", 0)
    claims = decode_access_token(token)
    assert claims["sub"] == "7" and claims["role"] == "VISITOR" and claims["typ"] == "access"
    header, payload, sig = token.split(".")
    with pytest.raises(AppError):
        decode_access_token(f"{header}.{payload}.{sig[:-2]}AA")


def test_jwt_rejects_alg_none_and_wrong_audience():
    now = int(time.time())
    base = {"sub": "1", "role": "ADMIN", "tv": 0, "jti": "x", "iat": now, "nbf": now,
            "exp": now + 60, "iss": settings.JWT_ISSUER, "aud": settings.JWT_AUDIENCE, "typ": "access"}
    none_token = jwt.encode(base, key="", algorithm="none")
    with pytest.raises(AppError):
        decode_access_token(none_token)
    wrong_aud = jwt.encode({**base, "aud": "other"}, settings.JWT_SECRET, algorithm="HS256")
    with pytest.raises(AppError):
        decode_access_token(wrong_aud)


def test_qr_sign_verify_and_tamper():
    signer = QrSigner(Ed25519PrivateKey.generate())
    token, exp = signer.issue("TICKET", 10, 3)
    payload = signer.verify(token)
    assert payload["rid"] == 10 and payload["uid"] == 3 and payload["exp"] == exp
    prefix, body, sig = token.split(".")
    flipped = body[:-1] + ("A" if body[-1] != "A" else "B")
    with pytest.raises(QrError) as e:
        signer.verify(f"{prefix}.{flipped}.{sig}")
    assert e.value.code in ("INVALID_SIGNATURE", "INVALID_FORMAT")


def test_qr_expired_and_foreign_key():
    signer = QrSigner(Ed25519PrivateKey.generate())
    token, exp = signer.issue("TICKET", 1, 1, ttl=60)
    with pytest.raises(QrError) as e:
        signer.verify(token, now=exp + settings.QR_CLOCK_SKEW_SECONDS + 1)
    assert e.value.code == "EXPIRED"
    other = QrSigner(Ed25519PrivateKey.generate())
    with pytest.raises(QrError) as e:
        other.verify(token)
    assert e.value.code == "INVALID_SIGNATURE"
