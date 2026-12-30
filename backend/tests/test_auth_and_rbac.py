from tests.conftest import auth_header, register_consumer, register_seller


def test_consumer_register_login_and_refresh_rotation(client):
    reg = register_consumer(client)
    assert reg["user"]["role"] == "consumer"
    assert reg["access_token"]
    assert reg["refresh_token"]

    # Verify login works with hashed password
    login = client.post(
        "/api/v1/auth/login",
        json={"email": "consumer@expiryx.test", "password": "Password123!"},
    )
    assert login.status_code == 200
    old_refresh = login.json()["refresh_token"]

    # Rotate refresh token
    ref = client.post("/api/v1/auth/refresh", json={"refresh_token": old_refresh})
    assert ref.status_code == 200
    assert ref.json()["refresh_token"] != old_refresh

    # Reusing revoked refresh token must fail
    reuse = client.post("/api/v1/auth/refresh", json={"refresh_token": old_refresh})
    assert reuse.status_code == 401


def test_public_admin_registration_blocked(client):
    resp = client.post(
        "/api/v1/auth/register",
        json={
            "role": "admin",
            "full_name": "Sneaky Admin",
            "email": "hack@expiryx.test",
            "password": "Password123!",
            "confirm_password": "Password123!",
        },
    )
    assert resp.status_code == 403


def test_consumer_cannot_access_seller_or_admin_endpoints(client):
    consumer = register_consumer(client)
    headers = auth_header(consumer["access_token"])

    assert client.get("/api/v1/seller/dashboard", headers=headers).status_code == 403
    assert client.get("/api/v1/seller/inventory", headers=headers).status_code == 403
    assert client.get("/api/v1/admin/stats", headers=headers).status_code == 403


def test_seller_cannot_access_consumer_or_other_seller_inventory(client):
    seller_a = register_seller(client, email="a@store.test", business_name="Store A")
    seller_b = register_seller(client, email="b@store.test", business_name="Store B")
    headers_a = auth_header(seller_a["access_token"])
    headers_b = auth_header(seller_b["access_token"])

    assert client.get("/api/v1/consumer/products", headers=headers_a).status_code == 403

    created = client.post(
        "/api/v1/seller/inventory",
        headers=headers_a,
        json={"name": "Organic Milk", "unit": "L"},
    )
    assert created.status_code == 201
    inv_id = created.json()["id"]

    # Seller B must not see Seller A's inventory
    assert client.get(f"/api/v1/seller/inventory/{inv_id}", headers=headers_b).status_code == 404
    assert client.delete(f"/api/v1/seller/inventory/{inv_id}", headers=headers_b).status_code == 404


def test_expired_or_invalid_token_rejected(client):
    resp = client.get("/api/v1/auth/me", headers=auth_header("invalid.jwt.token"))
    assert resp.status_code == 401
