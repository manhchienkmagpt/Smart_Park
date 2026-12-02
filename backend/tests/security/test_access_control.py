"""RBAC, IDOR và JWT giả mạo."""

import time

import jwt
import pytest

from app.core.config import settings
from tests.helpers import account, buy_ticket, create_ticket_type, idem

API = "/api/v1"

ADMIN_ENDPOINTS = [
    ("GET", "/admin/users"), ("GET", "/admin/stats"), ("GET", "/admin/audit-logs"),
    ("GET", "/admin/transactions"), ("GET", "/admin/tickets"),
    ("POST", "/admin/rides"), ("PATCH", "/admin/users/1"),
]


@pytest.mark.parametrize("role", ["VISITOR", "STAFF"])
async def test_non_admin_cannot_call_admin_api(client, role):
    acc = await account(client, role=role)
    for method, path in ADMIN_ENDPOINTS:
        r = await client.request(method, f"{API}{path}", headers=acc.headers, json={})
        assert r.status_code == 403, (method, path, r.status_code)


async def test_visitor_cannot_scan_or_call_queue(client):
    visitor = await account(client)
    r = await client.post(f"{API}/staff/scan", headers=visitor.headers,
                          json={"qr_token": "PK1.a.b", "action": "CHECK_IN"})
    assert r.status_code == 403
    r = await client.post(f"{API}/staff/rides/1/call-next", headers=visitor.headers)
    assert r.status_code == 403


async def test_staff_cannot_buy_tickets_or_use_wallet(client):
    staff = await account(client, role="STAFF")
    r = await client.post(f"{API}/tickets/purchase", headers={**staff.headers, **idem()},
                          json={"ticket_type_id": 1, "visit_date": "2030-01-01", "quantity": 1})
    assert r.status_code == 403
    assert (await client.get(f"{API}/wallet", headers=staff.headers)).status_code == 403


async def test_unauthenticated_requests_rejected(client):
    for path in ("/users/me", "/tickets", "/wallet", "/rides", "/admin/users"):
        r = await client.get(f"{API}{path}")
        assert r.status_code == 401, path
        assert r.headers.get("www-authenticate") == "Bearer"


async def test_idor_other_users_ticket(client):
    alice = await account(client, balance=1_000_000)
    bob = await account(client, balance=1_000_000)
    type_id = await create_ticket_type()
    ticket = (await buy_ticket(client, alice, type_id))[0]
    for method, path in (("GET", f"/tickets/{ticket['id']}"), ("GET", f"/tickets/{ticket['id']}/qr"),
                         ("POST", f"/tickets/{ticket['id']}/cancel")):
        r = await client.request(method, f"{API}{path}", headers=bob.headers)
        assert r.status_code == 404, path  # không tiết lộ vé có tồn tại
    assert len((await client.get(f"{API}/tickets", headers=bob.headers)).json()) == 0


def _forge(claims_override: dict, secret: str | None = None, alg: str = "HS256") -> dict:
    now = int(time.time())
    claims = {"sub": "1", "role": "ADMIN", "tv": 0, "jti": "f" * 32, "iat": now, "nbf": now,
              "exp": now + 600, "iss": settings.JWT_ISSUER, "aud": settings.JWT_AUDIENCE,
              "typ": "access", **claims_override}
    token = jwt.encode(claims, secret if secret is not None else settings.JWT_SECRET, algorithm=alg)
    return {"Authorization": f"Bearer {token}"}


async def test_forged_and_tampered_jwt_rejected(client):
    visitor = await account(client)
    token = visitor.headers["Authorization"].split()[1]
    header, payload, sig = token.split(".")
    # 1. Sửa payload (nâng role) giữ nguyên chữ ký
    import base64
    import json
    data = json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4)))
    data["role"] = "ADMIN"
    evil_payload = base64.urlsafe_b64encode(json.dumps(data).encode()).rstrip(b"=").decode()
    cases = {
        "tampered": {"Authorization": f"Bearer {header}.{evil_payload}.{sig}"},
        "wrong_secret": _forge({"sub": str(visitor.id)}, secret="attacker-secret-" * 3),
        "alg_none": _forge({"sub": str(visitor.id)}, secret="", alg="none"),
        "expired": _forge({"sub": str(visitor.id), "exp": int(time.time()) - 10}),
        "wrong_type": _forge({"sub": str(visitor.id), "typ": "refresh"}),
        "wrong_issuer": _forge({"sub": str(visitor.id), "iss": "evil"}),
        "garbage": {"Authorization": "Bearer not.a.jwt"},
    }
    for name, headers in cases.items():
        r = await client.get(f"{API}/admin/users", headers=headers)
        assert r.status_code == 401, name


async def test_refresh_token_cannot_be_used_as_access_token(client):
    visitor = await account(client)
    r = await client.get(f"{API}/users/me",
                         headers={"Authorization": f"Bearer {visitor.refresh_token}"})
    assert r.status_code == 401


async def test_deactivated_user_loses_access_immediately(client):
    admin = await account(client, role="ADMIN")
    visitor = await account(client)
    r = await client.patch(f"{API}/admin/users/{visitor.id}", headers=admin.headers,
                           json={"is_active": False})
    assert r.status_code == 200
    assert (await client.get(f"{API}/users/me", headers=visitor.headers)).status_code == 401
    r = await client.post(f"{API}/auth/refresh", json={"refresh_token": visitor.refresh_token})
    assert r.status_code == 401
