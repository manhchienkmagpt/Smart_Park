"""JWT access token và refresh token (ASVS 9.1, 9.2, 11.5)."""

import hashlib
import hmac
import secrets
import time
import uuid

import jwt

from app.core.config import settings
from app.core.errors import AppError

JWT_ALGORITHM = "HS256"  # ASVS 9.1.2: allowlist đúng một thuật toán


def _invalid_token() -> AppError:
    return AppError(401, "INVALID_TOKEN", "Phiên đăng nhập không hợp lệ hoặc đã hết hạn",
                    headers={"WWW-Authenticate": "Bearer"})


def create_access_token(user_id: int, role: str, token_version: int) -> tuple[str, int]:
    now = int(time.time())
    ttl = settings.ACCESS_TOKEN_TTL_SECONDS
    claims = {
        "sub": str(user_id),
        "role": role,
        "tv": token_version,
        "jti": uuid.uuid4().hex,
        "iat": now,
        "nbf": now,
        "exp": now + ttl,
        "iss": settings.JWT_ISSUER,
        "aud": settings.JWT_AUDIENCE,
        "typ": "access",
    }
    return jwt.encode(claims, settings.JWT_SECRET, algorithm=JWT_ALGORITHM), ttl


def decode_access_token(token: str) -> dict:
    if len(token) > 2048:
        raise _invalid_token()
    try:
        claims = jwt.decode(
            token,
            settings.JWT_SECRET,
            algorithms=[JWT_ALGORITHM],  # chặn alg=none / đổi thuật toán
            audience=settings.JWT_AUDIENCE,  # ASVS 9.2.3
            issuer=settings.JWT_ISSUER,
            options={"require": ["exp", "iat", "nbf", "sub", "jti", "iss", "aud"]},
        )
    except jwt.PyJWTError as exc:
        raise _invalid_token() from exc
    if claims.get("typ") != "access" or not isinstance(claims.get("tv"), int):
        raise _invalid_token()
    return claims


def generate_refresh_token() -> str:
    # 256 bit từ CSPRNG (ASVS 11.5.1)
    return secrets.token_urlsafe(32)


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode()).hexdigest()


def hmac_sha256_hex(key: str, value: str) -> str:
    return hmac.new(key.encode(), value.encode(), hashlib.sha256).hexdigest()
