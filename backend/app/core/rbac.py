"""Phân quyền theo vai trò (RBAC) — một nơi duy nhất định nghĩa quyền (ASVS 8.1, 8.2)."""

from enum import StrEnum


class Role(StrEnum):
    VISITOR = "VISITOR"
    STAFF = "STAFF"
    ADMIN = "ADMIN"


class Perm(StrEnum):
    POS_SELL = "pos:sell"
    POS_TOPUP = "pos:topup"
    TICKET_LOOKUP = "tickets:lookup"
    TICKET_REFUND_MANUAL = "tickets:refund_manual"
    PAYMENT_CONFIG = "payments:config"
    PAYMENT_RECONCILE = "payments:reconcile"
    PROFILE = "profile:manage"
    TICKET_PURCHASE = "tickets:purchase"
    TICKET_OWN = "tickets:own"
    RIDE_READ = "rides:read"
    BOOKING_OWN = "bookings:own"
    QUEUE_OWN = "queue:own"
    WALLET_OWN = "wallet:own"
    SCAN_GATE = "scan:gate"
    SCAN_RIDE = "scan:ride"
    QUEUE_MANAGE = "queue:manage"
    USER_MANAGE = "users:manage"
    CATALOG_MANAGE = "catalog:manage"
    TICKET_READ_ALL = "tickets:read_all"
    TRANSACTION_READ_ALL = "transactions:read_all"
    AUDIT_READ = "audit:read"


_VISITOR = {
    Perm.PROFILE,
    Perm.TICKET_PURCHASE,
    Perm.TICKET_OWN,
    Perm.RIDE_READ,
    Perm.BOOKING_OWN,
    Perm.QUEUE_OWN,
    Perm.WALLET_OWN,
}
_STATIONS = {
    "GATE": {Perm.SCAN_GATE, Perm.TICKET_LOOKUP},
    "RIDE": {Perm.SCAN_RIDE, Perm.QUEUE_MANAGE},
    "COUNTER": {Perm.POS_SELL, Perm.POS_TOPUP, Perm.TICKET_LOOKUP, Perm.PAYMENT_RECONCILE},
}
_STAFF = {Perm.PROFILE, Perm.RIDE_READ}


def effective(user):
    if user.role == "STAFF":
        return _STAFF | _STATIONS.get(user.assigned_station_type, set())
    return ROLE_PERMISSIONS.get(user.role, frozenset())


ROLE_PERMISSIONS: dict[Role, frozenset[Perm]] = {
    Role.VISITOR: frozenset(_VISITOR),
    Role.STAFF: frozenset(_STAFF),
    Role.ADMIN: frozenset(Perm),  # ADMIN có toàn quyền
}


def has_permission(role: str, perm: Perm) -> bool:
    try:
        return perm in ROLE_PERMISSIONS[Role(role)]
    except ValueError:
        return False  # vai trò lạ → từ chối (deny by default)


def permissions_of(role: str) -> list[str]:
    try:
        return sorted(p.value for p in ROLE_PERMISSIONS[Role(role)])
    except ValueError:
        return []
