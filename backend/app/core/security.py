"""Băm mật khẩu Argon2id + chính sách mật khẩu (ASVS 6.2, 11.4.2)."""

from functools import lru_cache
from pathlib import Path

from argon2 import PasswordHasher, Type
from argon2.exceptions import InvalidHashError, VerificationError, VerifyMismatchError
from starlette.concurrency import run_in_threadpool

from app.core.config import settings

_hasher = PasswordHasher(
    time_cost=settings.ARGON2_TIME_COST,
    memory_cost=settings.ARGON2_MEMORY_COST_KIB,
    parallelism=settings.ARGON2_PARALLELISM,
    hash_len=32,
    salt_len=16,
    type=Type.ID,  # Argon2id
)

PASSWORD_MIN_LENGTH = 8  # ASVS 6.2.1
PASSWORD_MAX_LENGTH = 128  # ASVS 6.2.9 (cho phép ít nhất 64 ký tự)
_CONTEXT_WORDS = ("park", "congvien", "cong vien")


@lru_cache(maxsize=1)
def _dummy_hash() -> str:
    return _hasher.hash("dummy-password-used-for-constant-time")


@lru_cache(maxsize=1)
def _common_passwords() -> frozenset[str]:
    path = Path(__file__).resolve().parent.parent / "data" / "common_passwords.txt"
    with path.open(encoding="utf-8") as f:
        return frozenset(line.strip().lower() for line in f if line.strip())


def password_policy_error(password: str, email: str | None = None) -> str | None:
    """Trả về thông báo lỗi nếu mật khẩu vi phạm chính sách, ngược lại None.

    ASVS 6.2.5: không áp quy tắc thành phần ký tự. ASVS 6.2.4/6.2.11: chặn mật khẩu phổ biến
    và mật khẩu chứa từ theo ngữ cảnh.
    """
    if len(password) < PASSWORD_MIN_LENGTH:
        return f"Mật khẩu phải có ít nhất {PASSWORD_MIN_LENGTH} ký tự"
    if len(password) > PASSWORD_MAX_LENGTH:
        return f"Mật khẩu tối đa {PASSWORD_MAX_LENGTH} ký tự"
    lowered = password.lower()
    if lowered in _common_passwords():
        return "Mật khẩu quá phổ biến, vui lòng chọn mật khẩu khác"
    words = list(_CONTEXT_WORDS)
    if email and "@" in email:
        local = email.split("@", 1)[0].lower()
        if len(local) >= 4:
            words.append(local)
    if any(w in lowered for w in words):
        return "Mật khẩu không được chứa email hoặc tên hệ thống"
    return None


def hash_password_sync(password: str) -> str:
    return _hasher.hash(password)


def verify_password_sync(password_hash: str, password: str) -> bool:
    # ASVS 6.2.8: so khớp chính xác, không cắt ngắn/đổi hoa thường
    try:
        return _hasher.verify(password_hash, password)
    except (VerifyMismatchError, VerificationError, InvalidHashError):
        return False


def needs_rehash(password_hash: str) -> bool:
    return _hasher.check_needs_rehash(password_hash)


async def hash_password(password: str) -> str:
    # Argon2id tốn CPU/RAM → chạy ngoài event loop
    return await run_in_threadpool(hash_password_sync, password)


async def verify_password(password_hash: str | None, password: str) -> bool:
    """Khi không có user vẫn verify với hash giả để thời gian phản hồi đồng đều."""
    if password_hash is None:
        await run_in_threadpool(verify_password_sync, _dummy_hash(), password)
        return False
    return await run_in_threadpool(verify_password_sync, password_hash, password)
