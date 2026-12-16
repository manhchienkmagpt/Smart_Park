from app.services import mailer
from tests.helpers import PASSWORD, account, create_user, login

API = "/api/v1"


async def test_register_login_me(client):
    r = await client.post(f"{API}/auth/register", json={
        "email": "New.User@Example.com", "password": PASSWORD, "full_name": "Trần Thị B"})
    assert r.status_code == 201, r.text
    assert r.json()["email"] == "new.user@example.com"
    assert r.json()["role"] == "VISITOR"  # đăng ký luôn là VISITOR
    assert "password_hash" not in r.json()

    headers, _ = await login(client, "new.user@example.com")
    me = (await client.get(f"{API}/users/me", headers=headers)).json()
    assert me["full_name"] == "Trần Thị B"
    assert "tickets:purchase" in me["permissions"]
    assert (await client.get(f"{API}/wallet", headers=headers)).json() == {"balance": 0}


async def test_register_rejects_role_escalation_and_duplicates(client):
    body = {"email": "x@example.com", "password": PASSWORD, "full_name": "X", "role": "ADMIN"}
    r = await client.post(f"{API}/auth/register", json=body)
    assert r.status_code == 201 and r.json()["role"] == "VISITOR"
    r = await client.post(f"{API}/auth/register", json=body)
    assert r.status_code == 409


async def test_register_rejects_weak_password(client):
    r = await client.post(f"{API}/auth/register", json={
        "email": "weak@example.com", "password": "12345678", "full_name": "W"})
    assert r.status_code == 422


async def test_refresh_rotation(client):
    acc = await account(client)
    r = await client.post(f"{API}/auth/refresh", json={"refresh_token": acc.refresh_token})
    assert r.status_code == 200
    new_refresh = r.json()["refresh_token"]
    assert new_refresh != acc.refresh_token
    r = await client.post(f"{API}/auth/refresh", json={"refresh_token": new_refresh})
    assert r.status_code == 200


async def test_logout_revokes_tokens(client):
    acc = await account(client)
    r = await client.post(f"{API}/auth/logout", json={"refresh_token": acc.refresh_token},
                          headers=acc.headers)
    assert r.status_code == 204
    assert (await client.get(f"{API}/users/me", headers=acc.headers)).status_code == 401
    r = await client.post(f"{API}/auth/refresh", json={"refresh_token": acc.refresh_token})
    assert r.status_code == 401


async def test_update_profile_and_change_password(client):
    acc = await account(client)
    r = await client.patch(f"{API}/users/me", json={"full_name": "Tên Mới", "phone": "0901234567"},
                           headers=acc.headers)
    assert r.status_code == 200 and r.json()["phone"] == "0901234567"

    r = await client.post(f"{API}/users/me/change-password", headers=acc.headers,
                          json={"current_password": "wrong-password-1", "new_password": "Another-Strong-77"})
    assert r.status_code == 400
    r = await client.post(f"{API}/users/me/change-password", headers=acc.headers,
                          json={"current_password": PASSWORD, "new_password": "Another-Strong-77"})
    assert r.status_code == 200
    new_headers = {"Authorization": f"Bearer {r.json()['access_token']}"}
    # token cũ bị thu hồi, token mới dùng được
    assert (await client.get(f"{API}/users/me", headers=acc.headers)).status_code == 401
    assert (await client.get(f"{API}/users/me", headers=new_headers)).status_code == 200
    await login(client, acc.email, "Another-Strong-77")


async def test_forgot_and_reset_password(client):
    _, email = await create_user()
    r = await client.post(f"{API}/auth/forgot-password", json={"email": email})
    assert r.status_code == 202
    assert len(mailer.OUTBOX) == 1 and mailer.OUTBOX[0]["to"] == email
    otp = mailer.OUTBOX[0]["body"].split("Mã OTP của bạn là: ")[1][:6]
    bad = "000000" if otp != "000000" else "111111"
    assert (await client.post(f"{API}/auth/verify-reset-code", json={"email": email, "otp": bad})).status_code == 400
    assert (await client.post(f"{API}/auth/verify-reset-code", json={"email": email, "otp": otp})).status_code == 200
    r = await client.post(f"{API}/auth/reset-password",
                          json={"email": email, "otp": otp, "new_password": "Brand-New-Secret-9"})
    assert r.status_code == 200, r.text
    await login(client, email, "Brand-New-Secret-9")
