"""QR Code có chữ ký số Ed25519, thời hạn ngắn, mang jti để chống replay.

Định dạng: PK1.<base64url(payload)>.<base64url(signature)>
Chữ ký ký trên chuỗi ASCII "PK1.<payload_b64>" (ký trên dạng mã hoá → không bị malleability).
"""

import base64
import json
import os
import re
import time
import uuid
from functools import lru_cache
from pathlib import Path

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import (
    Ed25519PrivateKey,
    Ed25519PublicKey,
)

from app.core.config import settings

PREFIX = "PK1"
QR_TYPES = ("TICKET", "TICKET_BATCH", "BOOKING", "QUEUE")
MAX_TOKEN_LENGTH = 1024
_B64_RE = re.compile(r"^[A-Za-z0-9_-]+$")


class QrError(Exception):
    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message


def _b64e(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def _b64d(data: str) -> bytes:
    if not _B64_RE.match(data):
        raise ValueError("invalid base64url")
    return base64.urlsafe_b64decode(data + "=" * (-len(data) % 4))


class QrSigner:
    def __init__(self, private_key: Ed25519PrivateKey):
        self._private = private_key
        self._public: Ed25519PublicKey = private_key.public_key()

    @classmethod
    def load_or_create(cls, path: str) -> "QrSigner":
        p = Path(path)
        if not p.exists():
            p.parent.mkdir(parents=True, exist_ok=True)
            pem = Ed25519PrivateKey.generate().private_bytes(
                serialization.Encoding.PEM,
                serialization.PrivateFormat.PKCS8,
                serialization.NoEncryption(),
            )
            try:
                # O_EXCL: nhiều worker khởi động cùng lúc chỉ một worker tạo khoá; quyền 0600
                fd = os.open(p, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
                with os.fdopen(fd, "wb") as f:
                    f.write(pem)
            except FileExistsError:
                pass
        key = serialization.load_pem_private_key(p.read_bytes(), password=None)
        if not isinstance(key, Ed25519PrivateKey):
            raise RuntimeError("QR signing key must be Ed25519")
        return cls(key)

    def public_key_pem(self) -> str:
        return self._public.public_bytes(
            serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo
        ).decode()

    def issue_batch(self, rids, uid, ttl=None):
        if not self.valid_ids(rids):
            raise ValueError("Invalid batch")
        return self.issue("TICKET_BATCH", sorted(rids), uid, ttl)

    @staticmethod
    def valid_ids(ids):
        return (
            isinstance(ids, list)
            and 1 <= len(ids) <= 10
            and all(type(i) is int and 0 < i < 2**63 for i in ids)
            and len(set(ids)) == len(ids)
        )

    def issue(self, typ: str, rid: int | list[int], uid: int, ttl: int | None = None) -> tuple[str, int]:
        if typ not in QR_TYPES:
            raise ValueError(typ)
        now = int(time.time())
        exp = now + (ttl or settings.QR_TTL_SECONDS)
        payload = {
            "v": 1,
            "typ": typ,
            "rid": rid,
            "uid": uid,
            "iat": now,
            "exp": exp,
            "jti": uuid.uuid4().hex,
        }
        if typ == "TICKET_BATCH":
            payload["rids"] = payload.pop("rid")
        payload_b64 = _b64e(json.dumps(payload, separators=(",", ":"), sort_keys=True).encode())
        signing_input = f"{PREFIX}.{payload_b64}".encode()
        sig_b64 = _b64e(self._private.sign(signing_input))
        return f"{PREFIX}.{payload_b64}.{sig_b64}", exp

    def verify(self, token: str, now: int | None = None) -> dict:
        """Kiểm tra định dạng → chữ ký → thời hạn. Replay được kiểm ở tầng DB (qr_nonces)."""
        if not isinstance(token, str) or len(token) > MAX_TOKEN_LENGTH:
            raise QrError("INVALID_FORMAT", "Mã QR không đúng định dạng")
        parts = token.strip().split(".")
        if len(parts) != 3 or parts[0] != PREFIX:
            raise QrError("INVALID_FORMAT", "Mã QR không đúng định dạng")
        try:
            payload_raw = _b64d(parts[1])
            signature = _b64d(parts[2])
        except ValueError as exc:
            raise QrError("INVALID_FORMAT", "Mã QR không đúng định dạng") from exc
        try:
            self._public.verify(signature, f"{PREFIX}.{parts[1]}".encode())
        except InvalidSignature as exc:
            raise QrError("INVALID_SIGNATURE", "Chữ ký QR không hợp lệ (QR giả mạo)") from exc
        try:
            payload = json.loads(payload_raw)
        except ValueError as exc:
            raise QrError("INVALID_FORMAT", "Mã QR không đúng định dạng") from exc
        if (
            not isinstance(payload, dict)
            or payload.get("v") != 1
            or payload.get("typ") not in QR_TYPES
            or not all(type(payload.get(k)) is int for k in ("uid", "iat", "exp"))
            or (
                not self.valid_ids(payload.get("rids")) or "rid" in payload
                if payload.get("typ") == "TICKET_BATCH"
                else type(payload.get("rid")) is not int or "rids" in payload
            )
            or not isinstance(payload.get("jti"), str)
            or not re.fullmatch(r"[0-9a-f]{32}", payload["jti"])
        ):
            raise QrError("INVALID_FORMAT", "Mã QR không đúng định dạng")
        now = int(time.time()) if now is None else now
        skew = settings.QR_CLOCK_SKEW_SECONDS
        if payload["iat"] > now + skew:
            raise QrError("INVALID_FORMAT", "Thời điểm phát hành QR không hợp lệ")
        if payload["exp"] < now - skew:
            raise QrError("EXPIRED", "Mã QR đã hết hạn, vui lòng làm mới")
        return payload


@lru_cache(maxsize=1)
def get_qr_signer() -> QrSigner:
    return QrSigner.load_or_create(settings.QR_PRIVATE_KEY_PATH)
