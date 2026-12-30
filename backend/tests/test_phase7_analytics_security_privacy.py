from datetime import datetime, timedelta, timezone

from tests.conftest import auth_header, register_consumer, register_seller


def test_consumer_and_seller_analytics_match_real_orders_and_products(client):
    seller = register_seller(client, email="p7_seller@expiryx.test")
    consumer = register_consumer(client, email="p7_consumer@expiryx.test")
    s_headers = auth_header(seller["access_token"])
    c_headers = auth_header(consumer["access_token"])
    today = datetime.now(timezone.utc).date()

    # Consumer tracks two products: 1 consumed, 1 expired
    p1 = client.post(
        "/api/v1/consumer/products",
        headers=c_headers,
        json={
            "name": "Oat Milk",
            "category_name": "Beverages",
            "expiry_date": (today + timedelta(days=5)).isoformat(),
            "quantity": 1,
            "unit": "L",
            "estimated_value": "4.00",
        },
    ).json()
    client.put(
        f"/api/v1/consumer/products/{p1['id']}",
        headers=c_headers,
        json={"outcome": "consumed"},
    )
    client.post(
        "/api/v1/consumer/products",
        headers=c_headers,
        json={
            "name": "Old Cheese",
            "category_name": "Food",
            "expiry_date": (today - timedelta(days=1)).isoformat(),
            "quantity": 1,
            "unit": "pack",
            "estimated_value": "6.00",
        },
    )

    # Seller publishes a 50% off deal on a $10 item ($4 purchase cost), consumer buys 2
    inv = client.post(
        "/api/v1/seller/inventory",
        headers=s_headers,
        json={"name": "Artisan Bread", "category_name": "Food", "unit": "loaf"},
    ).json()
    batch = client.post(
        "/api/v1/seller/batches",
        headers=s_headers,
        json={
            "inventory_id": inv["id"],
            "batch_number": "P7-B1",
            "expiry_date": (today + timedelta(days=3)).isoformat(),
            "quantity": 5,
            "purchase_price": "4.00",
            "selling_price": "10.00",
        },
    ).json()
    deal = client.post(
        "/api/v1/seller/deals",
        headers=s_headers,
        json={
            "batch_id": batch["id"],
            "discount_percentage": 50,
            "available_quantity": 4,
            "valid_until": (datetime.now(timezone.utc) + timedelta(days=2)).isoformat(),
        },
    ).json()
    order = client.post(
        "/api/v1/orders",
        headers=c_headers,
        json={"deal_id": deal["id"], "quantity": 2, "fulfillment_type": "pickup"},
    )
    assert order.status_code == 201

    c_analytics = client.get("/api/v1/consumer/analytics", headers=c_headers).json()
    assert c_analytics["total_tracked"] == 2
    assert c_analytics["consumed_before_expiry"] == 1
    assert c_analytics["expired_count"] == 1
    assert c_analytics["money_saved_on_deals"] == "10.00"
    assert c_analytics["waste_reduction_rate_pct"] == "50.00"

    s_analytics = client.get("/api/v1/seller/analytics", headers=s_headers).json()
    assert s_analytics["discount_units_sold"] == "2.00"
    assert s_analytics["discount_revenue"] == "10.00"
    assert s_analytics["estimated_losses_prevented"] == "8.00"
    assert s_analytics["approaching_expiry_batches"] == 1


def test_role_isolation_data_export_sessions_and_account_deletion(client):
    consumer = register_consumer(client, email="privacy_user@expiryx.test")
    seller = register_seller(client, email="iso_seller@expiryx.test")
    c_headers = auth_header(consumer["access_token"])
    s_headers = auth_header(seller["access_token"])

    # Role isolation: consumer cannot read seller analytics; seller cannot read consumer analytics
    assert client.get("/api/v1/seller/analytics", headers=c_headers).status_code == 403
    assert client.get("/api/v1/consumer/analytics", headers=s_headers).status_code == 403

    # Health check verifies database connectivity
    health = client.get("/health")
    assert health.status_code == 200
    assert health.json()["database"] == "connected"

    # Data export contains account + zero secrets
    exported = client.get("/api/v1/account/export", headers=c_headers)
    assert exported.status_code == 200
    assert "password_hash" not in exported.text
    assert exported.json()["account"]["email"] == "privacy_user@expiryx.test"

    # Active sessions list & revoke
    sessions = client.get("/api/v1/account/sessions", headers=c_headers).json()
    assert len(sessions) >= 1
    assert client.post("/api/v1/account/sessions/revoke-all", headers=c_headers).status_code == 200
    assert client.get("/api/v1/account/sessions", headers=c_headers).json() == []

    # Account deletion requires explicit DELETE confirmation
    assert (
        client.request("DELETE", "/api/v1/account", headers=c_headers, json={"confirmation": "no"}).status_code
        == 400
    )
    assert (
        client.request("DELETE", "/api/v1/account", headers=c_headers, json={"confirmation": "DELETE"}).status_code
        == 200
    )
    assert client.get("/api/v1/auth/me", headers=c_headers).status_code == 401
