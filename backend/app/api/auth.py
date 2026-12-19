from fastapi import APIRouter, BackgroundTasks, Depends, Request, Response, status
from sqlalchemy import update

from app.api.deps import DB, CurrentUser
from app.core.config import settings
from app.core.errors import AppError
from app.core.ratelimit import auth_rate_limit, client_ip
from app.core.timeutil import utcnow
from app.core.tokens import sha256_hex
from app.models import RefreshToken
from app.schemas import (
    ChangePasswordIn,
    ForgotPasswordIn,
    LoginIn,
    MessageOut,
    RefreshIn,
    RegisterIn,
    ResetPasswordIn,
    TokenOut,
    UserOut,
    VerifyOtpIn,
)
from app.services import auth_service
from app.services.mailer import send_email

router = APIRouter(
    prefix="/auth", tags=["auth"], dependencies=[Depends(auth_rate_limit)]
)


@router.post("/register", response_model=UserOut, status_code=status.HTTP_201_CREATED)
async def register(data: RegisterIn, db: DB, request: Request):
    return await auth_service.register(
        db, data.email, data.password, data.full_name, data.phone, client_ip(request)
    )


@router.post("/login", response_model=TokenOut)
async def login(data: LoginIn, db: DB, request: Request):
    return await auth_service.login(db, data.email, data.password, client_ip(request))


@router.post("/refresh", response_model=TokenOut)
async def refresh(data: RefreshIn, db: DB, request: Request):
    return await auth_service.refresh(db, data.refresh_token, client_ip(request))


@router.post("/logout", status_code=status.HTTP_204_NO_CONTENT)
async def logout(user: CurrentUser, db: DB, data: RefreshIn | None = None):
    await auth_service.logout(db, user, data.refresh_token if data else None)


_FORGOT_MSG = "Nếu email tồn tại trong hệ thống, mã OTP đã được gửi tới hộp thư"


@router.post(
    "/forgot-password", response_model=MessageOut, status_code=status.HTTP_202_ACCEPTED
)
async def forgot_password(
    data: ForgotPasswordIn, db: DB, request: Request, bg: BackgroundTasks
):
    result = await auth_service.forgot_password(db, data.email, client_ip(request))
    if result:
        email, otp = result
        # Gửi nền để thời gian phản hồi không lộ email có tồn tại hay không (ASVS 6.3.8)
        bg.add_task(
            send_email,
            email,
            "Mã đặt lại mật khẩu - Smart Park",
            f"Mã OTP của bạn là: {otp}\nMã có hiệu lực 10 phút và chỉ dùng được 1 lần.\n"
            "Nếu bạn không yêu cầu, hãy bỏ qua email này.",
        )
    return MessageOut(message=_FORGOT_MSG)


@router.post("/verify-reset-code", response_model=MessageOut)
async def verify_reset_code(data: VerifyOtpIn, db: DB, request: Request):
    await auth_service.verify_reset_otp(db, data.email, data.otp, client_ip(request))
    return MessageOut(message="Mã xác nhận hợp lệ, hãy tạo mật khẩu mới")


@router.post("/reset-password", response_model=MessageOut)
async def reset_password(data: ResetPasswordIn, db: DB, request: Request):
    await auth_service.reset_password(
        db, data.email, data.otp, data.new_password, client_ip(request)
    )
    return MessageOut(message="Đặt lại mật khẩu thành công, vui lòng đăng nhập lại")


def web_request(request):
    if request.headers.get("X-Park-Web") != "1":
        raise AppError(403, "WEB", "Thiếu xác nhận ứng dụng")


async def browser_tokens(db, tokens, response, mobile=False):
    if not mobile and tokens.user.role == "VISITOR":
        await db.execute(
            update(RefreshToken)
            .where(RefreshToken.token_hash == sha256_hex(tokens.refresh_token))
            .values(revoked_at=utcnow())
        )
        await db.commit()
        raise AppError(403, "MOBILE", "Khách vui lòng dùng ứng dụng Android")
    response.set_cookie(
        "park_mobile" if mobile else "park_session",
        tokens.refresh_token,
        max_age=settings.REFRESH_TOKEN_TTL_DAYS * 86400,
        httponly=True,
        secure=True,
        samesite="strict",
        path="/api/v1/auth/mobile" if mobile else "/api/v1/auth/web",
    )
    return tokens.model_dump(exclude={"refresh_token"})


@router.post("/web/login")
async def web_login(data: LoginIn, db: DB, request: Request, response: Response):
    web_request(request)
    tokens = await auth_service.login(db, data.email, data.password, client_ip(request))
    return await browser_tokens(db, tokens, response)


@router.post("/web/refresh")
async def web_refresh(db: DB, request: Request, response: Response):
    web_request(request)
    raw = request.cookies.get("park_session")
    if not raw:
        raise AppError(401, "SESSION", "Đăng nhập để tiếp tục")
    tokens = await auth_service.refresh(db, raw, client_ip(request))
    return await browser_tokens(db, tokens, response)


@router.post("/web/logout")
async def web_logout(user: CurrentUser, db: DB, request: Request, response: Response):
    web_request(request)
    await auth_service.logout(db, user, request.cookies.get("park_session"))
    response.delete_cookie("park_session", path="/api/v1/auth/web")
    return {"message": "Đã đăng xuất"}


@router.post("/mobile/login")
async def mobile_login(data: LoginIn, db: DB, request: Request, response: Response):
    web_request(request)
    return await browser_tokens(
        db,
        await auth_service.login(db, data.email, data.password, client_ip(request)),
        response,
        True,
    )


@router.post("/mobile/refresh")
async def mobile_refresh(db: DB, request: Request, response: Response):
    web_request(request)
    raw = request.cookies.get("park_mobile")
    if not raw:
        raise AppError(401, "SESSION", "Đăng nhập để tiếp tục")
    return await browser_tokens(
        db, await auth_service.refresh(db, raw, client_ip(request)), response, True
    )


@router.post("/mobile/logout")
async def mobile_logout(
    user: CurrentUser, db: DB, request: Request, response: Response
):
    web_request(request)
    await auth_service.logout(db, user, request.cookies.get("park_mobile"))
    response.delete_cookie("park_mobile", path="/api/v1/auth/mobile")
    return {"ok": True}


@router.post("/mobile/change-password")
async def mobile_password(
    data: ChangePasswordIn,
    user: CurrentUser,
    db: DB,
    request: Request,
    response: Response,
):
    web_request(request)
    tokens = await auth_service.change_password(
        db, user, data.current_password, data.new_password, client_ip(request)
    )
    return await browser_tokens(db, tokens, response, True)
