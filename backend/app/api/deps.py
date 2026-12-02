from typing import Annotated

from fastapi import Depends, Query
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.database import get_db
from app.core.errors import AppError
from app.core.rbac import Perm, has_permission
from app.core.tokens import decode_access_token
from app.models import User

_bearer = HTTPBearer(auto_error=False)

DB = Annotated[AsyncSession, Depends(get_db)]


def _unauthorized(code: str, message: str) -> AppError:
    return AppError(401, code, message, headers={"WWW-Authenticate": "Bearer"})


async def get_current_user(
    db: DB, creds: Annotated[HTTPAuthorizationCredentials | None, Depends(_bearer)]
) -> User:
    if creds is None or creds.scheme.lower() != "bearer":
        raise _unauthorized("NOT_AUTHENTICATED", "Bạn cần đăng nhập")
    claims = decode_access_token(creds.credentials)  # ASVS 9.1.1: kiểm chữ ký trước khi dùng claim
    try:
        user_id = int(claims["sub"])
    except (TypeError, ValueError) as exc:
        raise _unauthorized("INVALID_TOKEN", "Phiên đăng nhập không hợp lệ") from exc
    user = await db.get(User, user_id)
    # ASVS 7.2.1 + 7.4.1: xác minh ở backend; token_version cho phép thu hồi tức thì
    if user is None or not user.is_active or user.token_version != claims["tv"]:
        raise _unauthorized("TOKEN_REVOKED", "Phiên đăng nhập đã bị thu hồi, vui lòng đăng nhập lại")
    return user


def require(perm: Perm):
    """Dependency kiểm tra quyền theo vai trò (ASVS 8.3.1: kiểm tra ở tầng server)."""

    async def _dep(user: Annotated[User, Depends(get_current_user)]) -> User:
        if not has_permission(user.role, perm):
            raise AppError(403, "FORBIDDEN", "Bạn không có quyền thực hiện thao tác này")
        return user

    return _dep


CurrentUser = Annotated[User, Depends(get_current_user)]
Limit = Annotated[int, Query(ge=1, le=100)]
Offset = Annotated[int, Query(ge=0, le=100_000)]
