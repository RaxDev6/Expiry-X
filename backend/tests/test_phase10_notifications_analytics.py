"""Phase 10 automated tests for smart notifications, reminder schedules, and advanced analytics."""
from datetime import date, datetime, timedelta, timezone
from decimal import Decimal
from unittest.mock import patch

from fastapi.testclient import TestClient

from app.models.enums import ConsumerProductOutcome, NotificationType
from app.models.system import Notification
from app.models.user import User
from app.services.notification_service import run_expiry_notification_scan
from app.utils.time import local_today
from tests.conftest import auth_header, register_consumer, register_seller


def _login_admin(client: TestClient) -> str:
    resp = client.post(
        "/api/v1/auth/login",
        json={"email": "admin@expiryx.test", "password": "AdminPass123!"},
    )
    assert resp.status_code == 200, resp.text
    return resp.json()["access_token"]


def test_configurable_reminder_schedule_idempotency_and_digest(
    client: TestClient, reset_database
) -> None:
    consumer = register_consumer(client, "c_p10_rem@expiryx.test")
    headers = auth_header(consumer["access_token"])

    # Configure reminder schedule to 7, 3, 1, 0 days + enable daily digest
    pref_resp = client.put(
        "/api/v1/notifications/preferences",
        headers=headers,
        json={
            "push_enabled": True,
            "reminder_days": [7, 3, 1, 0],
            "daily_digest_enabled": True,
            "deal_updates_enabled": True,
        },
    )
    assert pref_resp.status_code == 200, pref_resp.text
    assert pref_resp.json()["reminder_days"] == [7, 3, 1, 0]
    assert pref_resp.json()["daily_digest_enabled"] is True

    today = local_today("UTC")
    # Create products matching 7d, 3d, 1d, 0d, and expired
    for name, offset in [
        ("Cheese 7d", 7),
        ("Milk 3d", 3),
        ("Bread 1d", 1),
        ("Yogurt Today", 0),
        ("Old Juice", -2),
    ]:
        r = client.post(
            "/api/v1/consumer/products",
            headers=headers,
            json={
                "name": name,
                "expiry_date": (today + timedelta(days=offset)).isoformat(),
                "quantity": 1,
                "unit": "unit",
                "estimated_value": "5.00",
            },
        )
        assert r.status_code == 201, r.text

    # First scan generates 5 alerts + 1 daily digest
    first = run_expiry_notification_scan(reset_database)
    assert first["consumer_notifications"] == 5
    assert first["digest_notifications"] == 1

    # Second scan is completely idempotent (zero duplicates)
    second = run_expiry_notification_scan(reset_database)
    assert second["consumer_notifications"] == 0
    assert second["digest_notifications"] == 0

    notifs = client.get("/api/v1/notifications?page_size=20", headers=headers).json()
    assert notifs["total"] == 6

    # Verify unread count, mark single read, mark all read
    unread = client.get("/api/v1/notifications/unread-count", headers=headers).json()
    assert unread["unread_count"] == 6

    first_id = notifs["items"][0]["id"]
    mr = client.put(f"/api/v1/notifications/{first_id}/read", headers=headers)
    assert mr.status_code == 200 and mr.json()["is_read"] is True

    ma = client.post("/api/v1/notifications/read-all", headers=headers)
    assert ma.status_code == 200
    assert client.get("/api/v1/notifications/unread-count", headers=headers).json()["unread_count"] == 0


def test_seller_low_stock_inventory_warning_and_preference_gating(
    client: TestClient, reset_database
) -> None:
    seller = register_seller(client, "s_p10_low@expiryx.test", "Low Stock Market")
    headers = auth_header(seller["access_token"])
    today = local_today("UTC")

    # Add item with qty <= low_stock_threshold expiring in 5 days
    inv = client.post(
        "/api/v1/seller/inventory",
        headers=headers,
        json={
            "name": "Greek Yogurt",
            "category_name": "Dairy",
            "unit": "pack",
            "low_stock_threshold": "5",
            "initial_batch_number": "LOW-01",
            "initial_expiry_date": (today + timedelta(days=5)).isoformat(),
            "initial_quantity": "3",
            "initial_purchase_price": "2.00",
            "initial_selling_price": "4.50",
        },
    )
    assert inv.status_code == 201, inv.text

    run_expiry_notification_scan(reset_database)
    notifs = client.get("/api/v1/notifications", headers=headers).json()["items"]
    assert any(n["type"] == NotificationType.INVENTORY_WARNING.value for n in notifs)

    # Admin manual trigger endpoint works and is idempotent
    admin_tok = _login_admin(client)
    trig = client.post("/api/v1/notifications/trigger-scan", headers=auth_header(admin_tok))
    assert trig.status_code == 200
    assert trig.json()["seller_notifications"] == 0


def test_category_aware_push_suppression(client: TestClient, reset_database) -> None:
    consumer = register_consumer(client, "c_p10_push@expiryx.test")
    headers = auth_header(consumer["access_token"])

    user = reset_database.get(User, consumer["user"]["id"])
    user.fcm_token = "fake-fcm-token"
    reset_database.commit()

    # Disable deal updates while keeping push_enabled=True
    client.put(
        "/api/v1/notifications/preferences",
        headers=headers,
        json={"push_enabled": True, "deal_updates_enabled": False},
    )

    from app.services.notification_service import create_notification

    with patch("app.services.notification_service.send_push_notification", return_value=True) as mock_push:
        create_notification(
            reset_database,
            user_id=consumer["user"]["id"],
            notification_type=NotificationType.DEAL_DEACTIVATED,
            title="Deal paused",
            body="Paused",
        )
        reset_database.commit()
        mock_push.assert_not_called()

        create_notification(
            reset_database,
            user_id=consumer["user"]["id"],
            notification_type=NotificationType.EXPIRY_REMINDER,
            title="Expires tomorrow",
            body="Use soon",
        )
        reset_database.commit()
        mock_push.assert_called_once()


def test_timezone_aware_reminder_respects_user_timezone(
    client: TestClient, reset_database
) -> None:
    consumer = register_consumer(client, "c_p10_tz@expiryx.test")
    user = reset_database.get(User, consumer["user"]["id"])
    user.timezone = "Asia/Kolkata"
    reset_database.commit()

    ist_today = local_today("Asia/Kolkata")
    r = client.post(
        "/api/v1/consumer/products",
        headers=auth_header(consumer["access_token"]),
        json={
            "name": "IST Milk",
            "expiry_date": ist_today.isoformat(),
            "quantity": 1,
            "unit": "litre",
        },
    )
    assert r.status_code == 201

    res = run_expiry_notification_scan(reset_database)
    assert res["consumer_notifications"] == 1
    notifs = reset_database.query(Notification).filter_by(user_id=user.id).all()
    assert len(notifs) == 1
    assert "today" in notifs[0].title.lower()


def test_advanced_consumer_and_seller_analytics_formulas(
    client: TestClient, reset_database
) -> None:
    consumer = register_consumer(client, "c_p10_an@expiryx.test")
    seller = register_seller(client, "s_p10_an@expiryx.test", "Analytics Mart")
    c_headers = auth_header(consumer["access_token"])
    s_headers = auth_header(seller["access_token"])
    today = local_today("UTC")

    # Consumer: 1 consumed, 1 expired, 1 fresh
    p1 = client.post(
        "/api/v1/consumer/products",
        headers=c_headers,
        json={
            "name": "Apples",
            "expiry_date": (today + timedelta(days=2)).isoformat(),
            "quantity": 2,
            "unit": "kg",
            "estimated_value": "8.00",
        },
    ).json()
    client.put(
        f"/api/v1/consumer/products/{p1['id']}",
        headers=c_headers,
        json={"outcome": ConsumerProductOutcome.CONSUMED.value},
    )
    client.post(
        "/api/v1/consumer/products",
        headers=c_headers,
        json={
            "name": "Expired Greens",
            "expiry_date": (today - timedelta(days=1)).isoformat(),
            "quantity": 1,
            "unit": "bag",
            "estimated_value": "4.00",
        },
    )
    client.post(
        "/api/v1/consumer/products",
        headers=c_headers,
        json={
            "name": "Fresh Pasta",
            "expiry_date": (today + timedelta(days=30)).isoformat(),
            "quantity": 1,
            "unit": "box",
            "estimated_value": "3.00",
        },
    )

    # Seller: 1 active batch expiring in 5d, 1 deal, 1 consumer order
    inv = client.post(
        "/api/v1/seller/inventory",
        headers=s_headers,
        json={
            "name": "Artisan Bread",
            "category_name": "Bakery",
            "unit": "loaf",
            "low_stock_threshold": "1",
            "initial_batch_number": "AN-01",
            "initial_expiry_date": (today + timedelta(days=5)).isoformat(),
            "initial_quantity": "10",
            "initial_purchase_price": "2.00",
            "initial_selling_price": "5.00",
        },
    ).json()
    batch_id = inv["batches"][0]["id"]
    deal = client.post(
        "/api/v1/seller/deals",
        headers=s_headers,
        json={
            "batch_id": batch_id,
            "discount_percentage": 40,
            "available_quantity": 5,
            "valid_until": (datetime.now(timezone.utc) + timedelta(days=2)).isoformat(),
        },
    ).json()
    order = client.post(
        "/api/v1/orders",
        headers=c_headers,
        json={"deal_id": deal["id"], "quantity": "2", "fulfillment_type": "pickup"},
    )
    assert order.status_code == 201

    c_analytics = client.get("/api/v1/consumer/analytics", headers=c_headers).json()
    assert c_analytics["products_saved_from_expiry"] == 1
    assert Decimal(c_analytics["money_saved_on_deals"]) == Decimal("4.00")
    assert 0 <= c_analytics["pantry_health_score"] <= 100
    assert len(c_analytics["expiry_distribution"]) == 5
    assert c_analytics["monthly_comparison"]["current_month"] == today.strftime("%Y-%m")

    s_analytics = client.get("/api/v1/seller/analytics", headers=s_headers).json()
    assert s_analytics["total_orders_count"] == 1
    assert Decimal(s_analytics["total_sales_revenue"]) == Decimal("6.00")
    assert 0 <= s_analytics["inventory_health_score"] <= 100
    assert len(s_analytics["deal_performance"]) == 1
    assert s_analytics["deal_performance"][0]["orders_count"] == 1
    assert s_analytics["monthly_comparison"]["orders_current_month"] == 1

    # Role isolation: consumer cannot access seller analytics
    forbidden = client.get("/api/v1/seller/analytics", headers=c_headers)
    assert forbidden.status_code == 403
