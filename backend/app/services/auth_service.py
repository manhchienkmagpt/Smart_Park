"""Nghiệp vụ xác thực (skill secure-authentication; ASVS V6, V7)."""

import secrets
import uuid
from datetime import timedelta

from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import settings
from app.core.errors import AppError
from app.core.security import hash_password, needs_rehash, password_policy_error, verify_password
from app.core.timeutil import utcnow
from app.core.tokens import (
    create_access_token,
    generate_refresh_token,
    hmac_sha256_hex,
    sha256_hex,
)
from app.models import PasswordResetOtp, RefreshToken, User, Wallet
from app.schemas import TokenOut, UserOut
from app.services.audit import audit, audit_now

def _invalid_credentials() -> AppError:
    return AppError(401, "INVALID_CREDENTIALS", "Email hoặc mật khẩu không đúng")


def _invalid_refresh() -> AppError:
    return AppError(401, "INVALID_REFRESH_TOKEN", "Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại")


async def get_user_by_email(db: AsyncSession, email: str, for_update: bool = False) -> User | None:
    stmt = select(User).where(User.email == email)
    if for_update:
        stmt = stmt.with_for_update()
    return (await db.execute(stmt)).scalar_one_or_none()


async def register(db: AsyncSession, email: str, password: str, full_name: str,
                   phone: str | None, ip: str | None) -> User:
    if await get_user_by_email(db, email):
        raise AppError(409, "EMAIL_EXISTS", "Email đã được sử dụng")
    user = User(email=email, password_hash=await hash_password(password), full_name=full_name,
                phone=phone, role="VISITOR")
    db.add(user)
    await db.flush()
    db.add(Wallet(user_id=user.id, balance=0))
    audit(db, "REGISTER", user_id=user.id, ip=ip)
    await db.commit()
    return user


async def issue_tokens(db: AsyncSession, user: User, family_id: uuid.UUID | None = None) -> TokenOut:
    """Cấp cặp token mới. Caller chịu trách nhiệm commit."""
    access, ttl = create_access_token(user.id, user.role, user.token_version)
    raw_refresh = generate_refresh_token()
    db.add(RefreshToken(
        user_id=user.id,
        family_id=family_id or uuid.uuid4(),
        token_hash=sha256_hex(raw_refresh),  # chỉ lưu hash
        expires_at=utcnow() + timedelta(days=settings.REFRESH_TOKEN_TTL_DAYS),
    ))
    return TokenOut(access_token=access, refresh_token=raw_refresh, expires_in=ttl,
                    user=UserOut.model_validate(user))


async def login(db: AsyncSession, email: str, password: str, ip: str | None) -> TokenOut:
    user = await get_user_by_email(db, email, for_update=True)
    if user is None:
        await verify_password(None, password)  # cân bằng thời gian phản hồi
        await db.rollback()
        await audit_now("LOGIN_FAILED", ip=ip, reason="unknown_email")
        raise _invalid_credentials()

    now = utcnow()
    if user.locked_until and user.locked_until > now:
        await db.rollback()
        raise AppError(423, "ACCOUNT_LOCKED",
                       "Tài khoản tạm khoá do đăng nhập sai nhiều lần, vui lòng thử lại sau "
                       "hoặc đặt lại mật khẩu")

    if not await verify_password(user.password_hash, password):
        user.failed_login_count += 1
        if user.failed_login_count >= settings.LOGIN_MAX_FAILURES:
            user.locked_until = now + timedelta(minutes=settings.LOCKOUT_MINUTES)
            user.failed_login_count = 0
            audit(db, "ACCOUNT_LOCKED", user_id=user.id, ip=ip)
        audit(db, "LOGIN_FAILED", user_id=user.id, ip=ip, reason="bad_password")
        await db.commit()
        raise _invalid_credentials()

    if not user.is_active:
        await db.rollback()
        raise AppError(403, "ACCOUNT_DISABLED", "Tài khoản đã bị vô hiệu hoá")

    user.failed_login_count = 0
    user.locked_until = None
    if needs_rehash(user.password_hash):
        user.password_hash = await hash_password(password)
    tokens = await issue_tokens(db, user)
    audit(db, "LOGIN_SUCCESS", user_id=user.id, ip=ip)
    await db.commit()
    return tokens


async def _revoke_family(db: AsyncSession, family_id: uuid.UUID) -> None:
    await db.execute(
        update(RefreshToken)
        .where(RefreshToken.family_id == family_id, RefreshToken.revoked_at.is_(None))
        .values(revoked_at=utcnow())
    )


async def _revoke_all_for_user(db: AsyncSession, user_id: int) -> None:
    await db.execute(
        update(RefreshToken)
        .where(RefreshToken.user_id == user_id, RefreshToken.revoked_at.is_(None))
        .values(revoked_at=utcnow())
    )


async def refresh(db: AsyncSession, raw_token: str, ip: str | None) -> TokenOut:
    rt = (
        await db.execute(
            select(RefreshToken)
            .where(RefreshToken.token_hash == sha256_hex(raw_token))
            .with_for_update()
        )
    ).scalar_one_or_none()
    if rt is None:
        raise _invalid_refresh()
    if rt.revoked_at is not None:
        # Token đã xoay vòng bị dùng lại → nghi bị đánh cắp → thu hồi cả chuỗi
        await _revoke_family(db, rt.family_id)
        audit(db, "REFRESH_TOKEN_REUSE", user_id=rt.user_id, ip=ip)
        await db.commit()
        raise _invalid_refresh()
    if rt.expires_at <= utcnow():
        raise _invalid_refresh()
    user = await db.get(User, rt.user_id)
    if user is None or not user.is_active:
        raise _invalid_refresh()
    rt.revoked_at = utcnow()
    tokens = await issue_tokens(db, user, family_id=rt.family_id)
    await db.commit()
    return tokens


async def logout(db: AsyncSession, user: User, raw_token: str | None) -> None:
    if raw_token:
        rt = (
            await db.execute(
                select(RefreshToken).where(
                    RefreshToken.token_hash == sha256_hex(raw_token),
                    RefreshToken.user_id == user.id,
                )
            )
        ).scalar_one_or_none()
        if rt:
            await _revoke_family(db, rt.family_id)
    # Vô hiệu luôn access token hiện tại (ASVS 7.4.1)
    user.token_version += 1
    audit(db, "LOGOUT", user_id=user.id)
    await db.commit()


async def change_password(db: AsyncSession, user: User, current: str, new: str,
                          ip: str | None) -> TokenOut:
    if not await verify_password(user.password_hash, current):
        raise AppError(400, "WRONG_PASSWORD", "Mật khẩu hiện tại không đúng")
    err = password_policy_error(new, user.email)
    if err:
        raise AppError(422, "WEAK_PASSWORD", err)
    if current == new:
        raise AppError(422, "SAME_PASSWORD", "Mật khẩu mới phải khác mật khẩu hiện tại")
    user.password_hash = await hash_password(new)
    user.token_version += 1  # mọi access token cũ hết hiệu lực
    await _revoke_all_for_user(db, user.id)
    audit(db, "PASSWORD_CHANGED", user_id=user.id, ip=ip)
    tokens = await issue_tokens(db, user)
    await db.commit()
    return tokens


def _otp_hash(user_id: int, otp: str) -> str:
    return hmac_sha256_hex(settings.OTP_PEPPER, f"{user_id}:{otp}")


async def forgot_password(db: AsyncSession, email: str, ip: str | None) -> tuple[str, str] | None:
    """Trả về (email, otp) để gửi thư nếu tài khoản tồn tại; API luôn phản hồi giống nhau."""
    user = await get_user_by_email(db, email)
    if user is None or not user.is_active:
        return None
    now = utcnow()
    await db.execute(
        update(PasswordResetOtp)
        .where(PasswordResetOtp.user_id == user.id, PasswordResetOtp.used_at.is_(None))
        .values(used_at=now)
    )
    otp = f"{secrets.randbelow(1_000_000):06d}"
    db.add(PasswordResetOtp(user_id=user.id, code_hash=_otp_hash(user.id, otp),
                            expires_at=now + timedelta(seconds=settings.OTP_TTL_SECONDS)))
    audit(db, "PASSWORD_RESET_REQUESTED", user_id=user.id, ip=ip)
    await db.commit()
    return user.email, otp


async def _check_otp_record(db: AsyncSession, email: str, otp: str,
                            ip: str | None) -> tuple[User, PasswordResetOtp]:
    invalid = AppError(400, "INVALID_OTP", "Mã xác nhận không đúng hoặc đã hết hạn")
    user = await get_user_by_email(db, email, for_update=True)
    if user is None:
        raise invalid
    now = utcnow()
    rec = (
        await db.execute(
            select(PasswordResetOtp)
            .where(PasswordResetOtp.user_id == user.id, PasswordResetOtp.used_at.is_(None),
                   PasswordResetOtp.expires_at > now)
            .order_by(PasswordResetOtp.created_at.desc())
            .limit(1)
            .with_for_update()
        )
    ).scalar_one_or_none()
    if rec is None:
        raise invalid
    if not secrets.compare_digest(rec.code_hash, _otp_hash(user.id, otp)):
        rec.attempts += 1
        if rec.attempts >= settings.OTP_MAX_ATTEMPTS:
            rec.used_at = now  # khoá mã sau quá số lần thử
        audit(db, "PASSWORD_RESET_FAILED", user_id=user.id, ip=ip)
        await db.commit()
        raise invalid
    return user, rec


async def verify_reset_otp(db: AsyncSession, email: str, otp: str, ip: str | None) -> None:
    """Xác minh mã 6 số hợp lệ trước khi mở bước nhập mật khẩu mới (vẫn đếm số lần thử sai)."""
    await _check_otp_record(db, email, otp, ip)
    await db.rollback()


async def reset_password(db: AsyncSession, email: str, otp: str, new_password: str,
                         ip: str | None) -> None:
    user, rec = await _check_otp_record(db, email, otp, ip)
    rec.used_at = utcnow()
    user.password_hash = await hash_password(new_password)
    user.token_version += 1
    user.failed_login_count = 0
    user.locked_until = None
    await _revoke_all_for_user(db, user.id)
    audit(db, "PASSWORD_RESET", user_id=user.id, ip=ip)
    await db.commit()
