from datetime import date, timedelta
from unittest.mock import patch

from sqlalchemy import text

from tests.conftest import auth_header, register_consumer


def test_database_connectivity_and_health(client, reset_database):
    row = reset_database.execute(text("SELECT 1")).scalar()
    assert row == 1

    resp = client.get("/health")
    assert resp.status_code == 200
    data = resp.json()
    assert data["status"] == "ok"
    assert data["database"] == "connected"


def test_consumer_product_crud_categories_and_expiry(client):
    consumer = register_consumer(client, email="crud_consumer@expiryx.test")
    headers = auth_header(consumer["access_token"])
    today = date.today()

    # Categories seeded automatically
    cats = client.get("/api/v1/products/categories")
    assert cats.status_code == 200
    assert len(cats.json()) >= 5
    food_id = next(c["id"] for c in cats.json() if c["slug"] == "food")

    # Create
    created = client.post(
        "/api/v1/consumer/products",
        headers=headers,
        json={
            "name": "Fresh Spinach",
            "category_id": food_id,
            "expiry_date": (today + timedelta(days=2)).isoformat(),
            "quantity": 1,
            "unit": "bag",
            "estimated_value": "3.50",
        },
    )
    assert created.status_code == 201
    pid = created.json()["id"]
    assert created.json()["expiry_status"] == "expiring_soon"

    # List
    listed = client.get("/api/v1/consumer/products", headers=headers)
    assert listed.status_code == 200
    assert listed.json()["total"] == 1

    # Update
    updated = client.put(
        f"/api/v1/consumer/products/{pid}",
        headers=headers,
        json={"notes": "Use for pasta tonight", "quantity": 2},
    )
    assert updated.status_code == 200
    assert updated.json()["notes"] == "Use for pasta tonight"

    # Delete
    deleted = client.delete(f"/api/v1/consumer/products/{pid}", headers=headers)
    assert deleted.status_code == 200
    assert client.get(f"/api/v1/consumer/products/{pid}", headers=headers).status_code == 404


def test_firebase_auth_multi_profile_and_ws_channels(client):
    fake_claims = {
        "uid": "fb_setup_uid_001",
        "email": "setup_google@expiryx.test",
        "name": "Sam Setup",
        "picture": None,
        "email_verified": True,
    }
    with patch("app.services.auth_service.verify_firebase_id_token", return_value=fake_claims):
        auth_resp = client.post("/api/v1/auth/google", json={"id_token": "valid-test-token"})
        assert auth_resp.status_code == 200
        tok = auth_resp.json()["access_token"]

        prof = client.post(
            "/api/v1/profiles",
            headers=auth_header(tok),
            json={"role": "consumer", "profile_name": "Sam Pantry"},
        )
        assert prof.status_code == 201
        consumer_token = prof.json()["access_token"]

        state = client.get("/api/v1/auth/state", headers=auth_header(consumer_token))
        assert state.status_code == 200
        assert state.json()["auth_state"] == "ready"
        assert len(state.json()["profiles"]) == 1

        # Authenticated consumer WebSocket accepts valid consumer token and responds to ping
        with client.websocket_connect(f"/api/v1/ws/consumer?token={consumer_token}") as ws:
            welcome = ws.receive_json()
            assert welcome["channel"] == "consumer"
            ws.send_text("ping")
            assert ws.receive_json()["event"] == "pong"
