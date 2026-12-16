from typing import Annotated

from fastapi import APIRouter, BackgroundTasks, Depends, Request, status

from app.api.deps import DB, CurrentUser
from app.core.ratelimit import auth_rate_limit, client_ip
from app.schemas import (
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

router = APIRouter(prefix="/auth", tags=["auth"], dependencies=[Depends(auth_rate_limit)])


@router.post("/register", response_model=UserOut, status_code=status.HTTP_201_CREATED)
async def register(data: RegisterIn, db: DB, request: Request):
    return await auth_service.register(db, data.email, data.password, data.full_name, data.phone,
                                       client_ip(request))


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


@router.post("/forgot-password", response_model=MessageOut, status_code=status.HTTP_202_ACCEPTED)
async def forgot_password(data: ForgotPasswordIn, db: DB, request: Request, bg: BackgroundTasks):
    result = await auth_service.forgot_password(db, data.email, client_ip(request))
    if result:
        email, otp = result
        # Gửi nền để thời gian phản hồi không lộ email có tồn tại hay không (ASVS 6.3.8)
        bg.add_task(send_email, email, "Mã đặt lại mật khẩu - Smart Park",
                    f"Mã OTP của bạn là: {otp}\nMã có hiệu lực 10 phút và chỉ dùng được 1 lần.\n"
                    "Nếu bạn không yêu cầu, hãy bỏ qua email này.")
    return MessageOut(message=_FORGOT_MSG)


@router.post("/verify-reset-code", response_model=MessageOut)
async def verify_reset_code(data: VerifyOtpIn, db: DB, request: Request):
    await auth_service.verify_reset_otp(db, data.email, data.otp, client_ip(request))
    return MessageOut(message="Mã xác nhận hợp lệ, hãy tạo mật khẩu mới")


@router.post("/reset-password", response_model=MessageOut)
async def reset_password(data: ResetPasswordIn, db: DB, request: Request):
    await auth_service.reset_password(db, data.email, data.otp, data.new_password, client_ip(request))
    return MessageOut(message="Đặt lại mật khẩu thành công, vui lòng đăng nhập lại")
