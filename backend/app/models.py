"""Mô hình dữ liệu PostgreSQL.

Theo skill postgresql-table-design: khoá BIGINT IDENTITY, TIMESTAMPTZ, TEXT + CHECK, index cho
mọi cột FK, ràng buộc CHECK/UNIQUE ở DB làm hàng rào cuối. Tiền VND lưu BIGINT (đơn vị đồng,
VND không có phần lẻ) để tránh sai số và khớp kiểu Long phía Android.
"""

import uuid
from datetime import date, datetime, time

from sqlalchemy import (
    BigInteger,
    Boolean,
    CheckConstraint,
    Date,
    DateTime,
    ForeignKey,
    Identity,
    Index,
    Integer,
    Text,
    Time,
    UniqueConstraint,
    func,
    text,
)
from sqlalchemy.dialects.postgresql import JSONB, UUID
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.core.database import Base


def _pk() -> Mapped[int]:
    return mapped_column(BigInteger, Identity(always=True), primary_key=True)


def _created() -> Mapped[datetime]:
    return mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )


def _in(col: str, values: tuple[str, ...]) -> str:
    return f"{col} IN ({', '.join(repr(v) for v in values)})"


ROLES = ("VISITOR", "STAFF", "ADMIN")
TICKET_STATUSES = ("ISSUED", "CHECKED_IN", "TEMP_OUT", "CHECKED_OUT", "CANCELLED")
RIDE_STATUSES = ("OPEN", "CLOSED", "MAINTENANCE")
CROWD_LEVELS = ("LOW", "MEDIUM", "HIGH")
BOOKING_STATUSES = ("BOOKED", "USED", "CANCELLED")
QUEUE_STATUSES = ("WAITING", "CALLED", "RIDDEN", "CANCELLED", "EXPIRED")
TX_TYPES = ("TOPUP", "PAYMENT", "REFUND")


# ---------------------------------------------------------------- Tài khoản
class User(Base):
    __tablename__ = "users"
    sample_code: Mapped[str | None] = mapped_column(Text, unique=True)
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    deleted_by: Mapped[int | None] = mapped_column(BigInteger)
    assigned_station_type: Mapped[str | None] = mapped_column(Text)
    assigned_ride_id: Mapped[int | None] = mapped_column(ForeignKey("rides.id"))
    __table_args__ = (
        CheckConstraint(_in("role", ROLES), name="role_valid"),
        CheckConstraint("email = lower(email)", name="email_lowercase"),
        CheckConstraint("length(email) <= 254", name="email_length"),
        CheckConstraint("failed_login_count >= 0", name="failed_login_nonneg"),
    )

    id: Mapped[int] = _pk()
    email: Mapped[str] = mapped_column(Text, unique=True, nullable=False)
    password_hash: Mapped[str] = mapped_column(Text, nullable=False)
    full_name: Mapped[str] = mapped_column(Text, nullable=False)
    phone: Mapped[str | None] = mapped_column(Text)
    role: Mapped[str] = mapped_column(Text, nullable=False, server_default="VISITOR")
    is_active: Mapped[bool] = mapped_column(
        Boolean, nullable=False, server_default=text("true")
    )
    token_version: Mapped[int] = mapped_column(
        Integer, nullable=False, server_default="0"
    )
    failed_login_count: Mapped[int] = mapped_column(
        Integer, nullable=False, server_default="0"
    )
    locked_until: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    created_at: Mapped[datetime] = _created()
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=func.now(),
        onupdate=func.now(),
    )

    wallet: Mapped["Wallet"] = relationship(back_populates="user", uselist=False)


class RefreshToken(Base):
    __tablename__ = "refresh_tokens"

    id: Mapped[int] = _pk()
    user_id: Mapped[int] = mapped_column(
        ForeignKey("users.id", ondelete="CASCADE"), nullable=False, index=True
    )
    family_id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True), nullable=False, index=True
    )
    token_hash: Mapped[str] = mapped_column(
        Text, nullable=False, unique=True
    )  # SHA-256
    expires_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False
    )
    revoked_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    created_at: Mapped[datetime] = _created()


class PasswordResetOtp(Base):
    __tablename__ = "password_reset_otps"
    __table_args__ = (CheckConstraint("attempts >= 0", name="attempts_nonneg"),)

    id: Mapped[int] = _pk()
    user_id: Mapped[int] = mapped_column(
        ForeignKey("users.id", ondelete="CASCADE"), nullable=False, index=True
    )
    code_hash: Mapped[str] = mapped_column(Text, nullable=False)  # HMAC-SHA256(pepper)
    expires_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False
    )
    attempts: Mapped[int] = mapped_column(Integer, nullable=False, server_default="0")
    used_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    created_at: Mapped[datetime] = _created()


class AuditLog(Base):
    __tablename__ = "audit_logs"

    id: Mapped[int] = _pk()
    user_id: Mapped[int | None] = mapped_column(
        ForeignKey("users.id", ondelete="SET NULL"), index=True
    )
    action: Mapped[str] = mapped_column(Text, nullable=False, index=True)
    ip: Mapped[str | None] = mapped_column(Text)
    detail: Mapped[dict] = mapped_column(
        JSONB, nullable=False, server_default=text("'{}'::jsonb")
    )
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now(), index=True
    )


# ---------------------------------------------------------------- Vé tham quan
class TicketType(Base):
    __tablename__ = "ticket_types"
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    deleted_by: Mapped[int | None] = mapped_column(BigInteger)
    fast_pass_quota: Mapped[int] = mapped_column(Integer, server_default="0")
    min_height_cm: Mapped[int | None] = mapped_column(Integer)
    max_height_cm: Mapped[int | None] = mapped_column(Integer)
    __table_args__ = (CheckConstraint("price > 0", name="price_positive"),)

    id: Mapped[int] = _pk()
    code: Mapped[str] = mapped_column(Text, unique=True, nullable=False)
    name: Mapped[str] = mapped_column(Text, nullable=False)
    description: Mapped[str] = mapped_column(Text, nullable=False, server_default="")
    price: Mapped[int] = mapped_column(BigInteger, nullable=False)
    is_active: Mapped[bool] = mapped_column(
        Boolean, nullable=False, server_default=text("true")
    )
    created_at: Mapped[datetime] = _created()


class Ticket(Base):
    __tablename__ = "tickets"
    order_id: Mapped[int | None] = mapped_column(ForeignKey("ticket_orders.id"))
    fast_pass_remaining: Mapped[int] = mapped_column(Integer, server_default="0")
    auto_checked_out: Mapped[bool] = mapped_column(Boolean, server_default="false")
    __table_args__ = (
        CheckConstraint(_in("status", TICKET_STATUSES), name="status_valid"),
        CheckConstraint("price_paid > 0", name="price_paid_positive"),
        Index("ix_tickets_user_visit", "user_id", "visit_date"),
    )

    id: Mapped[int] = _pk()
    user_id: Mapped[int] = mapped_column(
        ForeignKey("users.id", ondelete="RESTRICT"), nullable=False, index=True
    )
    ticket_type_id: Mapped[int] = mapped_column(
        ForeignKey("ticket_types.id", ondelete="RESTRICT"), nullable=False, index=True
    )
    visit_date: Mapped[date] = mapped_column(Date, nullable=False)
    status: Mapped[str] = mapped_column(Text, nullable=False, server_default="ISSUED")
    price_paid: Mapped[int] = mapped_column(BigInteger, nullable=False)
    checked_in_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    checked_out_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    created_at: Mapped[datetime] = _created()

    ticket_type: Mapped[TicketType] = relationship(lazy="joined", innerjoin=True)


class QrNonce(Base):
    """jti của QR đã quét thành công — khoá chính đảm bảo mỗi QR chỉ dùng 1 lần."""

    __tablename__ = "qr_nonces"
    resource_ids: Mapped[list | None] = mapped_column(JSONB)

    jti: Mapped[str] = mapped_column(Text, primary_key=True)
    typ: Mapped[str] = mapped_column(Text, nullable=False)
    resource_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    scanned_by: Mapped[int | None] = mapped_column(
        ForeignKey("users.id", ondelete="SET NULL"), index=True
    )
    used_at: Mapped[datetime] = _created()


# ---------------------------------------------------------------- Trò chơi
class Ride(Base):
    __tablename__ = "rides"
    seed_name: Mapped[str | None] = mapped_column(Text, unique=True)
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    deleted_by: Mapped[int | None] = mapped_column(BigInteger)
    booking_quota_percent: Mapped[int] = mapped_column(Integer, server_default="50")
    boarding_minutes: Mapped[int] = mapped_column(Integer, server_default="2")
    requires_booking: Mapped[bool] = mapped_column(
        Boolean, nullable=False, server_default=text("false")
    )
    crowd_level: Mapped[str] = mapped_column(
        Text, nullable=False, server_default="LOW"
    )
    __table_args__ = (
        CheckConstraint(_in("status", RIDE_STATUSES), name="status_valid"),
        CheckConstraint(_in("crowd_level", CROWD_LEVELS), name="crowd_level_valid"),
        CheckConstraint("duration_minutes > 0", name="duration_positive"),
        CheckConstraint("capacity_per_run > 0", name="capacity_positive"),
        CheckConstraint("price >= 0", name="price_nonneg"),
    )

    id: Mapped[int] = _pk()
    name: Mapped[str] = mapped_column(Text, unique=True, nullable=False)
    description: Mapped[str] = mapped_column(Text, nullable=False, server_default="")
    image_url: Mapped[str | None] = mapped_column(Text)
    zone: Mapped[str] = mapped_column(Text, nullable=False, server_default="")
    min_height_cm: Mapped[int | None] = mapped_column(Integer)
    duration_minutes: Mapped[int] = mapped_column(Integer, nullable=False)
    capacity_per_run: Mapped[int] = mapped_column(Integer, nullable=False)
    price: Mapped[int] = mapped_column(BigInteger, nullable=False, server_default="0")
    status: Mapped[str] = mapped_column(Text, nullable=False, server_default="OPEN")
    created_at: Mapped[datetime] = _created()


class MapPoint(Base):
    __tablename__ = "map_points"
    node: Mapped[str] = mapped_column(Text, primary_key=True)
    ride_id: Mapped[int | None] = mapped_column(ForeignKey("rides.id", ondelete="CASCADE"), unique=True)
    kind: Mapped[str] = mapped_column(Text)
    name: Mapped[str | None] = mapped_column(Text)
    image_url: Mapped[str | None] = mapped_column(Text)


class RideSlot(Base):
    __tablename__ = "ride_slots"
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    deleted_by: Mapped[int | None] = mapped_column(BigInteger)
    __table_args__ = (
        CheckConstraint("end_at > start_at", name="time_order"),
        CheckConstraint("capacity > 0", name="capacity_positive"),
        CheckConstraint(
            "booked_count >= 0 AND booked_count <= capacity", name="not_overbooked"
        ),
        UniqueConstraint("ride_id", "start_at", name="uq_ride_slots_ride_start"),
    )

    id: Mapped[int] = _pk()
    ride_id: Mapped[int] = mapped_column(
        ForeignKey("rides.id", ondelete="CASCADE"), nullable=False, index=True
    )
    start_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, index=True
    )
    end_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    capacity: Mapped[int] = mapped_column(Integer, nullable=False)
    booked_count: Mapped[int] = mapped_column(
        Integer, nullable=False, server_default="0"
    )

    ride: Mapped[Ride] = relationship(lazy="joined", innerjoin=True)


class Booking(Base):
    __tablename__ = "bookings"
    party_size: Mapped[int] = mapped_column(Integer, server_default="1")
    vip_pass_used: Mapped[int] = mapped_column(Integer, server_default="0")
    vip_ticket_ids: Mapped[list] = mapped_column(JSONB, server_default="[]")
    __table_args__ = (
        CheckConstraint(_in("status", BOOKING_STATUSES), name="status_valid"),
        CheckConstraint("price_paid >= 0", name="price_nonneg"),
        Index(
            "uq_bookings_active_user_slot",
            "user_id",
            "slot_id",
            unique=True,
            postgresql_where=text("status <> 'CANCELLED'"),
        ),
    )

    id: Mapped[int] = _pk()
    user_id: Mapped[int] = mapped_column(
        ForeignKey("users.id", ondelete="RESTRICT"), nullable=False, index=True
    )
    slot_id: Mapped[int] = mapped_column(
        ForeignKey("ride_slots.id", ondelete="RESTRICT"), nullable=False, index=True
    )
    status: Mapped[str] = mapped_column(Text, nullable=False, server_default="BOOKED")
    price_paid: Mapped[int] = mapped_column(
        BigInteger, nullable=False, server_default="0"
    )
    used_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    created_at: Mapped[datetime] = _created()

    slot: Mapped[RideSlot] = relationship(lazy="joined", innerjoin=True)


class QueueEntry(Base):
    __tablename__ = "queue_entries"
    party_size: Mapped[int] = mapped_column(Integer, server_default="1")
    vip_pass_used: Mapped[int] = mapped_column(Integer, server_default="0")
    vip_ticket_ids: Mapped[list] = mapped_column(JSONB, server_default="[]")
    is_priority: Mapped[bool] = mapped_column(Boolean, server_default="false")
    price_paid: Mapped[int] = mapped_column(BigInteger, server_default="0")
    entry_mode: Mapped[str] = mapped_column(Text, server_default="QUEUE")
    __table_args__ = (
        CheckConstraint(_in("status", QUEUE_STATUSES), name="status_valid"),
        Index(
            "uq_queue_active_ride_user",
            "ride_id",
            "user_id",
            unique=True,
            postgresql_where=text("status IN ('WAITING', 'CALLED')"),
        ),
        Index("ix_queue_ride_status_joined", "ride_id", "status", "joined_at"),
    )

    id: Mapped[int] = _pk()
    ride_id: Mapped[int] = mapped_column(
        ForeignKey("rides.id", ondelete="CASCADE"), nullable=False, index=True
    )
    user_id: Mapped[int] = mapped_column(
        ForeignKey("users.id", ondelete="RESTRICT"), nullable=False, index=True
    )
    status: Mapped[str] = mapped_column(Text, nullable=False, server_default="WAITING")
    joined_at: Mapped[datetime] = _created()
    called_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    finished_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))

    ride: Mapped[Ride] = relationship(lazy="joined", innerjoin=True)


class OperatingSchedule(Base):
    __tablename__ = "operating_schedules"
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    deleted_by: Mapped[int | None] = mapped_column(BigInteger)
    daily_capacity: Mapped[int] = mapped_column(Integer, server_default="2000")
    __table_args__ = (CheckConstraint("close_time > open_time", name="time_order"),)

    day: Mapped[date] = mapped_column(Date, primary_key=True)
    open_time: Mapped[time] = mapped_column(Time, nullable=False)
    close_time: Mapped[time] = mapped_column(Time, nullable=False)
    is_closed: Mapped[bool] = mapped_column(
        Boolean, nullable=False, server_default=text("false")
    )
    note: Mapped[str] = mapped_column(Text, nullable=False, server_default="")


# ---------------------------------------------------------------- Ví
class Wallet(Base):
    __tablename__ = "wallets"
    __table_args__ = (CheckConstraint("balance >= 0", name="balance_nonneg"),)

    user_id: Mapped[int] = mapped_column(
        ForeignKey("users.id", ondelete="CASCADE"), primary_key=True
    )
    balance: Mapped[int] = mapped_column(BigInteger, nullable=False, server_default="0")
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=func.now(),
        onupdate=func.now(),
    )

    user: Mapped[User] = relationship(back_populates="wallet")


class WalletTransaction(Base):
    """Sổ cái bất biến: chỉ INSERT."""

    __tablename__ = "wallet_transactions"
    __table_args__ = (
        CheckConstraint(_in("type", TX_TYPES), name="type_valid"),
        CheckConstraint("amount <> 0", name="amount_nonzero"),
        CheckConstraint("balance_after >= 0", name="balance_after_nonneg"),
        Index("ix_wallet_tx_user_created", "user_id", "created_at"),
    )

    id: Mapped[int] = _pk()
    user_id: Mapped[int] = mapped_column(
        ForeignKey("wallets.user_id", ondelete="RESTRICT"), nullable=False
    )
    type: Mapped[str] = mapped_column(Text, nullable=False)
    amount: Mapped[int] = mapped_column(BigInteger, nullable=False)
    balance_after: Mapped[int] = mapped_column(BigInteger, nullable=False)
    description: Mapped[str] = mapped_column(Text, nullable=False)
    reference_type: Mapped[str | None] = mapped_column(Text)
    reference_id: Mapped[str | None] = mapped_column(Text)
    created_at: Mapped[datetime] = _created()


class IdempotencyRecord(Base):
    __tablename__ = "idempotency_records"
    __table_args__ = (
        UniqueConstraint("user_id", "key", name="uq_idempotency_user_key"),
    )

    id: Mapped[int] = _pk()
    user_id: Mapped[int] = mapped_column(
        ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    key: Mapped[str] = mapped_column(Text, nullable=False)
    request_hash: Mapped[str] = mapped_column(Text, nullable=False)
    response_status: Mapped[int | None] = mapped_column(Integer)
    response_body: Mapped[dict | list | None] = mapped_column(JSONB)
    created_at: Mapped[datetime] = _created()


class PaymentChannel(Base):
    __tablename__ = "payment_channels"
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    deleted_by: Mapped[int | None] = mapped_column(BigInteger)
    id: Mapped[int] = _pk()
    provider: Mapped[str] = mapped_column(Text)
    display_name: Mapped[str] = mapped_column(Text)
    bank_bin: Mapped[str | None] = mapped_column(Text)
    bank_name: Mapped[str | None] = mapped_column(Text)
    account_number: Mapped[str | None] = mapped_column(Text)
    account_name: Mapped[str | None] = mapped_column(Text)
    branch: Mapped[str | None] = mapped_column(Text)
    transfer_prefix: Mapped[str] = mapped_column(Text, server_default="SPK")
    merchant_code: Mapped[str | None] = mapped_column(Text)
    config_encrypted: Mapped[str | None] = mapped_column(Text)
    is_active: Mapped[bool] = mapped_column(Boolean, server_default="false")
    is_default: Mapped[bool] = mapped_column(Boolean, server_default="false")
    updated_by: Mapped[int | None] = mapped_column(ForeignKey("users.id"))
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now()
    )


class LinkedPaymentMethod(Base):
    __tablename__ = "linked_payment_methods"
    id: Mapped[int] = _pk()
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"))
    provider: Mapped[str] = mapped_column(Text)
    bank_bin: Mapped[str | None] = mapped_column(Text)
    provider_name: Mapped[str] = mapped_column(Text)
    masked_account: Mapped[str] = mapped_column(Text)
    account_holder: Mapped[str | None] = mapped_column(Text)
    token_hash: Mapped[str] = mapped_column(Text)
    is_default: Mapped[bool] = mapped_column(Boolean, server_default="false")
    status: Mapped[str] = mapped_column(Text, server_default="PENDING_VERIFY")
    verified_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now()
    )
    otp_hash: Mapped[str | None] = mapped_column(Text)
    otp_attempts: Mapped[int] = mapped_column(Integer, server_default="0")
    otp_expires_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


class PaymentSwitch(Base):
    __tablename__ = "payment_switches"
    provider: Mapped[str] = mapped_column(Text, primary_key=True)
    enabled: Mapped[bool] = mapped_column(Boolean)


class SettlementAccount(Base):
    __tablename__ = "settlement_accounts"
    __table_args__ = (
        Index(
            "uq_current_destination",
            "current",
            unique=True,
            postgresql_where=text("current"),
        ),
    )
    id: Mapped[int] = _pk()
    channel_id: Mapped[int] = mapped_column(
        ForeignKey("payment_channels.id"), unique=True
    )
    current: Mapped[bool] = mapped_column(Boolean, server_default="true")
    bank_bin: Mapped[str] = mapped_column(Text)
    account_number: Mapped[str] = mapped_column(Text)
    account_name: Mapped[str] = mapped_column(Text)


class SeedExclusion(Base):
    __tablename__ = "seed_exclusions"
    key: Mapped[str] = mapped_column(Text, primary_key=True)


class PaymentIntent(Base):
    settlement_id: Mapped[int | None] = mapped_column(
        ForeignKey("settlement_accounts.id")
    )
    __tablename__ = "payment_intents"
    id: Mapped[int] = _pk()
    reference_code: Mapped[str] = mapped_column(Text, unique=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"))
    purpose: Mapped[str] = mapped_column(Text)
    method: Mapped[str] = mapped_column(Text)
    channel_id: Mapped[int] = mapped_column(ForeignKey("payment_channels.id"))
    linked_method_id: Mapped[int | None] = mapped_column(
        ForeignKey("linked_payment_methods.id")
    )
    amount: Mapped[int] = mapped_column(BigInteger)
    status: Mapped[str] = mapped_column(Text, server_default="PENDING")
    qr_payload: Mapped[str | None] = mapped_column(Text)
    checkout_url: Mapped[str | None] = mapped_column(Text)
    order_payload: Mapped[dict | None] = mapped_column(JSONB)
    visit_date: Mapped[date | None] = mapped_column(Date)
    held_qty: Mapped[int] = mapped_column(Integer, server_default="0")
    external_tx_id: Mapped[str | None] = mapped_column(Text)
    confirmed_by: Mapped[int | None] = mapped_column(ForeignKey("users.id"))
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    completed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now()
    )
    simulated: Mapped[bool] = mapped_column(Boolean, server_default="false")
    otp_hash: Mapped[str | None] = mapped_column(Text)
    otp_attempts: Mapped[int] = mapped_column(Integer, server_default="0")
    otp_expires_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


class TicketOrder(Base):
    __tablename__ = "ticket_orders"
    id: Mapped[int] = _pk()
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"))
    visit_date: Mapped[date] = mapped_column(Date)
    total_amount: Mapped[int] = mapped_column(BigInteger)
    payment_method: Mapped[str] = mapped_column(Text)
    payment_intent_id: Mapped[int | None] = mapped_column(
        ForeignKey("payment_intents.id"), unique=True
    )
    created_by_staff_id: Mapped[int | None] = mapped_column(ForeignKey("users.id"))
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now()
    )


class GateLog(Base):
    __tablename__ = "gate_logs"
    id: Mapped[int] = _pk()
    ticket_id: Mapped[int] = mapped_column(ForeignKey("tickets.id"))
    action: Mapped[str] = mapped_column(Text)
    staff_id: Mapped[int | None] = mapped_column(ForeignKey("users.id"))
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now()
    )
