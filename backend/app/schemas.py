"""Schema vào/ra của API. Input được kiểm tra chặt (ASVS 2.2): độ dài, khoảng giá trị, định dạng."""

import re
from datetime import date, datetime, time
from typing import Annotated, Literal

from pydantic import (
    AfterValidator,
    BaseModel,
    ConfigDict,
    Field,
    StringConstraints,
    model_validator,
)

from app.core.security import PASSWORD_MAX_LENGTH, password_policy_error

_EMAIL_RE = re.compile(r"^[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9.-]+\.[A-Za-z]{2,63}$")


def _normalize_email(v: str) -> str:
    v = v.strip().lower()
    if len(v) > 254 or not _EMAIL_RE.match(v):
        raise ValueError("Email không hợp lệ")
    return v


Email = Annotated[str, StringConstraints(max_length=254), AfterValidator(_normalize_email)]
Password = Annotated[str, StringConstraints(min_length=1, max_length=PASSWORD_MAX_LENGTH)]
FullName = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=100)]
Phone = Annotated[str, StringConstraints(strip_whitespace=True, pattern=r"^\+?[0-9]{9,15}$")]
ShortText = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=120)]
LongText = Annotated[str, StringConstraints(strip_whitespace=True, max_length=2000)]


class ORM(BaseModel):
    model_config = ConfigDict(from_attributes=True)


# ------------------------------------------------------------------ Auth
class RegisterIn(BaseModel):
    email: Email
    password: Password
    full_name: FullName
    phone: Phone | None = None

    @model_validator(mode="after")
    def _check_password(self):
        err = password_policy_error(self.password, self.email)
        if err:
            raise ValueError(err)
        return self


class LoginIn(BaseModel):
    email: Email
    password: Password


class RefreshIn(BaseModel):
    refresh_token: Annotated[str, StringConstraints(min_length=20, max_length=256)]


class ForgotPasswordIn(BaseModel):
    email: Email


class VerifyOtpIn(BaseModel):
    email: Email
    otp: Annotated[str, StringConstraints(pattern=r"^[0-9]{6}$")]


class ResetPasswordIn(BaseModel):
    email: Email
    otp: Annotated[str, StringConstraints(pattern=r"^[0-9]{6}$")]
    new_password: Password

    @model_validator(mode="after")
    def _check_password(self):
        err = password_policy_error(self.new_password, self.email)
        if err:
            raise ValueError(err)
        return self


class ChangePasswordIn(BaseModel):
    current_password: Password
    new_password: Password


class UserOut(ORM):
    assigned_station_type: Literal["GATE", "RIDE", "COUNTER"] | None = None
    assigned_ride_id: int | None = Field(None, gt=0)
    id: int
    email: str
    full_name: str
    phone: str | None
    role: str
    created_at: datetime


class MeOut(UserOut):
    permissions: list[str]


class TokenOut(BaseModel):
    access_token: str
    refresh_token: str
    token_type: str = "bearer"
    expires_in: int
    user: UserOut


class UpdateProfileIn(BaseModel):
    full_name: FullName | None = None
    phone: Phone | None = None


class MessageOut(BaseModel):
    message: str


# ------------------------------------------------------------------ Ví
class WalletOut(BaseModel):
    balance: int


class TopupIn(BaseModel):
    amount: int = Field(ge=10_000, le=10_000_000)


class TransactionOut(ORM):
    id: int
    type: str
    amount: int
    balance_after: int
    description: str
    reference_type: str | None
    reference_id: str | None
    created_at: datetime


class AdminTransactionOut(TransactionOut):
    user_id: int


# ------------------------------------------------------------------ Vé
class TicketTypeOut(ORM):
    fast_pass_quota: int = Field(0, ge=0, le=100)
    min_height_cm: int | None = Field(None, ge=0, le=250)
    max_height_cm: int | None = Field(None, ge=0, le=250)
    id: int
    code: str
    name: str
    description: str
    price: int
    is_active: bool


class PurchaseItemIn(BaseModel):
    ticket_type_id: int = Field(gt=0)
    quantity: int = Field(ge=1, le=10)


class PurchaseTicketIn(BaseModel):
    visit_date: date
    ticket_type_id: int | None = Field(None, gt=0)
    quantity: int | None = Field(None, ge=1, le=10)
    items: list[PurchaseItemIn] | None = Field(None, min_length=1, max_length=10)

    @model_validator(mode="after")
    def cart(self):
        if self.items is None:
            if not self.ticket_type_id or not self.quantity:
                raise ValueError("Thiếu giỏ vé")
        elif self.quantity or self.ticket_type_id or sum(i.quantity for i in self.items) > 10:
            raise ValueError("Chỉ dùng một định dạng giỏ vé, tối đa 10 vé")
        return self


class BatchQrIn(BaseModel):
    ticket_ids: list[Annotated[int, Field(gt=0, strict=True)]] = Field(min_length=1, max_length=10)


class OrderOut(ORM):
    id: int
    user_id: int
    visit_date: date
    total_amount: int
    payment_method: str
    created_at: datetime
    created_by_staff_id: int | None
    payment_intent_id: int | None


class PosOrderIn(PurchaseTicketIn):
    user_id: int = Field(gt=0)


class PosTopupIn(TopupIn):
    user_id: int = Field(gt=0)


class TicketOut(BaseModel):
    order_id: int | None = None
    fast_pass_remaining: int = 0
    auto_checked_out: bool = False
    id: int
    ticket_type_id: int
    ticket_type_name: str
    visit_date: date
    status: str
    price_paid: int
    checked_in_at: datetime | None
    checked_out_at: datetime | None
    created_at: datetime


class AdminTicketOut(TicketOut):
    user_id: int


class QrOut(BaseModel):
    qr_token: str
    expires_at: int
    ttl_seconds: int


class QrPublicKeyOut(BaseModel):
    algorithm: str = "Ed25519"
    format: str = "PK1.<base64url(payload)>.<base64url(signature)>"
    public_key_pem: str


# ------------------------------------------------------------------ Trò chơi
class RideOut(ORM):
    walk_up_available: bool = False
    requires_booking: bool = False
    crowd_level: Literal["LOW", "MEDIUM", "HIGH"] = "LOW"
    booking_quota_percent: int = Field(50, ge=0, le=100)
    boarding_minutes: int = Field(2, ge=0, le=60)
    id: int
    name: str
    description: str
    image_url: str | None
    zone: str
    min_height_cm: int | None
    duration_minutes: int
    capacity_per_run: int
    price: int
    status: str
    waiting_count: int = 0
    estimated_wait_minutes: int = 0


class SlotOut(BaseModel):
    id: int
    ride_id: int
    start_at: datetime
    end_at: datetime
    capacity: int
    booked_count: int
    available: int


class WalkUpIn(BaseModel):
    party_size: int = Field(1, ge=1, le=1000)
    use_vip_pass: bool = False


class BookingIn(WalkUpIn):
    slot_id: int = Field(gt=0)


class BookingOut(BaseModel):
    party_size: int = 1
    vip_pass_used: int = 0
    is_priority: bool = False
    id: int
    slot_id: int
    ride_id: int
    ride_name: str
    start_at: datetime
    end_at: datetime
    status: str
    price_paid: int
    created_at: datetime


class QueueJoinIn(WalkUpIn):
    ride_id: int = Field(gt=0)


class QueueEntryOut(BaseModel):
    sample_code: str | None = None
    price_paid: int = 0
    entry_mode: str = "QUEUE"
    party_size: int = 1
    vip_pass_used: int = 0
    is_priority: bool = False
    id: int
    ride_id: int
    ride_name: str
    status: str
    joined_at: datetime
    called_at: datetime | None
    position: int | None
    estimated_wait_minutes: int | None


# ------------------------------------------------------------------ Nhân viên
class ScanIn(BaseModel):
    qr_token: Annotated[str, StringConstraints(min_length=1, max_length=1024)]
    action: Literal["CHECK_IN", "RIDE"]
    ride_id: int | None = Field(default=None, gt=0)

    @model_validator(mode="after")
    def _ride_required(self):
        if self.action == "RIDE" and self.ride_id is None:
            raise ValueError("Cần ride_id khi quét tại trò chơi")
        return self


class ScanOut(BaseModel):
    accepted: bool
    code: str
    message: str
    action: str
    holder_name: str | None = None
    detail: dict | None = None


class QueueCallOut(BaseModel):
    ride_id: int
    called: list[QueueEntryOut]
    waiting_count: int


class RideQueueOut(BaseModel):
    ride_id: int
    waiting_count: int
    called_count: int
    estimated_wait_minutes: int


# ------------------------------------------------------------------ Quản trị
class AdminUserOut(UserOut):
    is_active: bool
    failed_login_count: int
    locked_until: datetime | None


class AdminUserPatch(BaseModel):
    assigned_station_type: Literal["GATE", "RIDE", "COUNTER"] | None = None
    assigned_ride_id: int | None = Field(None, gt=0)
    role: Literal["VISITOR", "STAFF", "ADMIN"] | None = None
    is_active: bool | None = None
    unlock: bool | None = None


class TicketTypeIn(BaseModel):
    fast_pass_quota: int = Field(0, ge=0, le=100)
    min_height_cm: int | None = Field(None, ge=0, le=250)
    max_height_cm: int | None = Field(None, ge=0, le=250)
    code: Annotated[str, StringConstraints(pattern=r"^[A-Z0-9_]{2,32}$")]
    name: ShortText
    description: LongText = ""
    price: int = Field(gt=0, le=100_000_000)
    is_active: bool = True


class TicketTypePatch(BaseModel):
    fast_pass_quota: int = Field(0, ge=0, le=100)
    min_height_cm: int | None = Field(None, ge=0, le=250)
    max_height_cm: int | None = Field(None, ge=0, le=250)
    name: ShortText | None = None
    description: LongText | None = None
    price: int | None = Field(default=None, gt=0, le=100_000_000)
    is_active: bool | None = None


class CrowdLevelIn(BaseModel):
    crowd_level: Literal["LOW", "MEDIUM", "HIGH"]


class RideIn(BaseModel):
    booking_quota_percent: int = Field(50, ge=0, le=100)
    boarding_minutes: int = Field(2, ge=0, le=60)
    requires_booking: bool = False
    crowd_level: Literal["LOW", "MEDIUM", "HIGH"] = "LOW"
    name: ShortText
    description: LongText = ""
    image_url: Annotated[str, StringConstraints(pattern=r"^(https://[^\s]{1,500}|/app/park/img_ride_[a-z]+\.jpg)$")] | None = None
    zone: Annotated[str, StringConstraints(strip_whitespace=True, max_length=60)] = ""
    min_height_cm: int | None = Field(default=None, ge=50, le=220)
    duration_minutes: int = Field(ge=1, le=240)
    capacity_per_run: int = Field(ge=1, le=1000)
    price: int = Field(default=0, ge=0, le=10_000_000)
    status: Literal["OPEN", "CLOSED", "MAINTENANCE"] = "OPEN"


class RidePatch(BaseModel):
    cancel_and_refund: bool = False
    impact_token: str | None = None
    booking_quota_percent: int = Field(50, ge=0, le=100)
    boarding_minutes: int = Field(2, ge=0, le=60)
    requires_booking: bool | None = None
    crowd_level: Literal["LOW", "MEDIUM", "HIGH"] | None = None
    name: ShortText | None = None
    description: LongText | None = None
    image_url: Annotated[str, StringConstraints(pattern=r"^(https://[^\s]{1,500}|/app/park/img_ride_[a-z]+\.jpg)$")] | None = None
    zone: Annotated[str, StringConstraints(strip_whitespace=True, max_length=60)] | None = None
    min_height_cm: int | None = Field(default=None, ge=50, le=220)
    duration_minutes: int | None = Field(default=None, ge=1, le=240)
    capacity_per_run: int | None = Field(default=None, ge=1, le=1000)
    price: int | None = Field(default=None, ge=0, le=10_000_000)
    status: Literal["OPEN", "CLOSED", "MAINTENANCE"] | None = None


class SlotGenerateIn(BaseModel):
    day: date | None = None
    from_day: date | None = None
    to_day: date | None = None
    start_time: time
    end_time: time
    interval_minutes: int = Field(30, ge=10, le=240)
    capacity: int | None = Field(None, ge=1, le=1000)

    @model_validator(mode="after")
    def _order(self):
        if self.end_time <= self.start_time:
            raise ValueError("Giờ kết thúc phải sau giờ bắt đầu")
        return self


class ScheduleIn(BaseModel):
    cancel_and_refund: bool = False
    impact_token: str | None = None
    daily_capacity: int = Field(2000, gt=0)
    open_time: time
    close_time: time
    is_closed: bool = False
    note: Annotated[str, StringConstraints(strip_whitespace=True, max_length=200)] = ""

    @model_validator(mode="after")
    def _order(self):
        if self.close_time <= self.open_time:
            raise ValueError("Giờ đóng cửa phải sau giờ mở cửa")
        return self


class ScheduleOut(BaseModel):
    available: int = 0
    daily_capacity: int = Field(2000, gt=0)
    day: date
    open_time: time
    close_time: time
    is_closed: bool
    note: str
    is_default: bool = False


class AuditLogOut(ORM):
    id: int
    user_id: int | None
    action: str
    ip: str | None
    detail: dict
    created_at: datetime


class StatsOut(BaseModel):
    visitors_in_park_now: int
    refunds_today: int
    net_revenue_today: int
    users: int
    visitors_today: int
    tickets_sold_today: int
    revenue_today: int
    rides_open: int
    waiting_in_queues: int


class CreateEmployee(RegisterIn):
    role: Literal["STAFF", "ADMIN"]
    assigned_station_type: Literal["GATE", "RIDE", "COUNTER"] | None = None
    assigned_ride_id: int | None = Field(None, gt=0)


class ImpactPreviewOut(BaseModel):
    issued: int
    booked: int
    waiting: int
    called: int
    holds: int
    refund_amount: int
    vip_passes: int
    impact_token: str


class RideOperationalOut(BaseModel):
    summary: RideQueueOut
    entries: list[QueueEntryOut]
    bookings: list[BookingOut]
