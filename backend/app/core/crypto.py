import json
import os

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

from app.core.config import settings
from app.core.errors import AppError


def cipher():
    try:
        key = bytes.fromhex(settings.PAYMENT_ENCRYPTION_KEY)
        if len(key) != 32:
            raise ValueError
        return AESGCM(key)
    except ValueError as exc:
        raise AppError(503, "KEY_REQUIRED", "Cần cấu hình khóa thanh toán 256 bit") from exc


def encrypt(channel, values):
    nonce = os.urandom(12)
    return (
        nonce
        + cipher().encrypt(
            nonce, json.dumps(values).encode(), f"{channel.id}:{channel.provider}".encode()
        )
    ).hex()


def decrypt(channel):
    if not channel.config_encrypted:
        return {}
    try:
        raw = bytes.fromhex(channel.config_encrypted)
        return json.loads(
            cipher().decrypt(raw[:12], raw[12:], f"{channel.id}:{channel.provider}".encode())
        )
    except (InvalidTag, ValueError) as exc:
        raise AppError(503, "CHANNEL_KEY", "Kiểm tra khóa kênh thanh toán") from exc
