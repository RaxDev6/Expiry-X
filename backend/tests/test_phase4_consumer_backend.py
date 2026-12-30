"""Phase 4 tests: Consumer profile, product discovery, nearby deals, favorites, RBAC, and notifications."""
from datetime import date, datetime, timedelta, timezone
from decimal import Decimal
from unittest.mock import patch

from sqlalchemy import select

from app.models.catalog import ProductCategory
from app.models.consumer import ConsumerPreference
from app.models.enums import DealStatus, StockStatus, VerificationStatus
from app.models.seller import Deal, Inventory, InventoryBatch
from app.models.system import Notification
from app.models.enums import NotificationType
from tests.conftest import TestingSessionLocal, auth_header


def _create_fb_consumer(client, uid="p4_consumer_uid", email="p4_consumer@example.com"):
    claims = {
        "uid": uid,
        "email": email,
        "email_verified": True,
        "name": "Consumer P4",
        "picture": "https://example.com/c.png",
        "firebase": {"sign_in_provider": "google.com"},
    }
    with patch("app.services.auth_service.verify_firebase_id_token", return_value=claims):
        login = client.post("/api/v1/auth/firebase", json={"id_token": "t" * 30}).json()
    role = client.post(
        "/api/v1/auth/role",
        headers=auth_header(login["access_token"]),
        json={"role": "consumer"},
    ).json()
    return role["access_token"], role["user"]["id"]


def _create_fb_seller_with_deal(client, uid="p4_seller_uid", email="p4_seller@example.com"):
    claims = {
        "uid": uid,
        "email": email,
        "email_verified": True,
        "name": "Seller P4",
        "picture": "https://example.com/s.png",
        "firebase": {"sign_in_provider": "google.com"},
    }
    with patch("app.services.auth_service.verify_firebase_id_token", return_value=claims):
        login = client.post("/api/v1/auth/firebase", json={"id_token": "s" * 30}).json()
    role = client.post(
        "/api/v1/auth/role",
        headers=auth_header(login["access_token"]),
        json={"role": "seller"},
    ).json()
    seller_token = role["access_token"]
    seller_user_id = role["user"]["id"]

    with TestingSessionLocal() as db:
        from app.models.user import SellerProfile

        sp = db.scalar(select(SellerProfile).where(SellerProfile.user_id == seller_user_id))
        sp.business_name = "Fresh Corner P4"
        sp.business_address = "10 Market Road"
        sp.latitude = 12.9716
        sp.longitude = 77.5946
        sp.verification_status = VerificationStatus.APPROVED
        cat = db.scalar(select(ProductCategory).limit(1))
        inv = Inventory(
            seller_user_id=seller_user_id,
            category_id=cat.id if cat else None,
            name="Organic Milk 1L",
            brand="FarmFresh",
            sku="FF-MILK-01",
            unit="bottle",
        )
        db.add(inv)
        db.flush()
        exp = date.today() + timedelta(days=3)
        batch = InventoryBatch(
            inventory_id=inv.id,
            seller_user_id=seller_user_id,
            batch_number="B-101",
            expiry_date=exp,
            initial_quantity=Decimal("20"),
            quantity=Decimal("20"),
            purchase_price=Decimal("2.00"),
            selling_price=Decimal("4.00"),
            stock_status=StockStatus.IN_STOCK,
        )
        db.add(batch)
        db.flush()
        now = datetime.now(timezone.utc)
        deal = Deal(
            seller_user_id=seller_user_id,
            inventory_id=inv.id,
            batch_id=batch.id,
            category_id=cat.id if cat else None,
            title="Organic Milk 40% Off",
            description="Fresh farm milk expiring in 3 days",
            original_price=Decimal("4.00"),
            discount_percentage=Decimal("40.00"),
            discounted_price=Decimal("2.40"),
            available_quantity=Decimal("10"),
            expiry_date=exp,
            valid_from=now - timedelta(hours=1),
            valid_until=now + timedelta(days=3),
            status=DealStatus.ACTIVE,
        )
        db.add(deal)
        db.commit()
        return seller_token, deal.id, cat.id if cat else None


def test_consumer_profile_get_update_and_role_guard(client):
    c_token, c_user_id = _create_fb_consumer(client)
    s_token, _, _ = _create_fb_seller_with_deal(client)

    # Get own profile
    resp = client.get("/api/v1/consumer/profile", headers=auth_header(c_token))
    assert resp.status_code == 200
    assert resp.json()["user_id"] == c_user_id

    # Update profile + preferences (client user_id ignored)
    upd = client.put(
        "/api/v1/consumer/profile",
        headers=auth_header(c_token),
        json={
            "user_id": "spoofed-id",
            "full_name": "Updated Consumer",
            "phone": "+919999900000",
            "default_currency": "INR",
            "search_radius_km": 15.0,
            "manual_location_name": "Indiranagar",
        },
    )
    assert upd.status_code == 200
    body = upd.json()
    assert body["user_id"] == c_user_id
    assert body["full_name"] == "Updated Consumer"
    assert body["phone"] == "+919999900000"
    assert body["default_currency"] == "INR"
    assert body["search_radius_km"] == 15.0
    assert body["manual_location_name"] == "Indiranagar"

    # Seller cannot access consumer profile endpoint
    assert client.get("/api/v1/consumer/profile", headers=auth_header(s_token)).status_code == 403


def test_discovery_nearby_deals_no_location_persistence_and_details(client):
    c_token, c_user_id = _create_fb_consumer(client)
    _, deal_id, cat_id = _create_fb_seller_with_deal(client)

    # Categories endpoint
    cats = client.get("/api/v1/products/categories")
    assert cats.status_code == 200
    assert len(cats.json()) >= 1

    # Discovery without GPS (graceful fallback)
    no_gps = client.get(
        "/api/v1/deals",
        params={"search": "Milk", "page": 1, "page_size": 10},
        headers=auth_header(c_token),
    )
    assert no_gps.status_code == 200
    assert no_gps.json()["total"] == 1
    item = no_gps.json()["items"][0]
    assert item["title"] == "Organic Milk 40% Off"
    assert item["seller_name"] == "Fresh Corner P4"
    assert item["distance_km"] is None

    # Discovery with nearby GPS
    near = client.get(
        "/api/v1/deals",
        params={"lat": 12.9720, "lon": 77.5950, "max_distance_km": 5, "category_id": cat_id},
        headers=auth_header(c_token),
    )
    assert near.status_code == 200
    assert near.json()["total"] == 1
    assert near.json()["items"][0]["distance_km"] < 1.0

    # Discovery far outside radius
    far = client.get(
        "/api/v1/deals",
        params={"lat": 19.0760, "lon": 72.8777, "max_distance_km": 5},
        headers=auth_header(c_token),
    )
    assert far.status_code == 200
    assert far.json()["total"] == 0

    # Ensure precise client GPS coords were NOT saved to consumer_preferences
    with TestingSessionLocal() as db:
        pref = db.scalar(select(ConsumerPreference).where(ConsumerPreference.user_id == c_user_id))
        assert pref is None or (pref.manual_latitude is None and pref.manual_longitude is None)

    # Deal detail endpoint
    detail = client.get(f"/api/v1/deals/{deal_id}", headers=auth_header(c_token))
    assert detail.status_code == 200
    d = detail.json()
    assert d["seller_name"] == "Fresh Corner P4"
    assert Decimal(str(d["available_quantity"])) == Decimal("10")
    assert Decimal(str(d["discount_percentage"])) == Decimal("40")


def test_favorites_lifecycle_and_consumer_cannot_modify_seller_inventory(client):
    c_token, _ = _create_fb_consumer(client)
    _, deal_id, _ = _create_fb_seller_with_deal(client)

    # Add favorite
    add = client.post(f"/api/v1/consumer/favorites/{deal_id}", headers=auth_header(c_token))
    assert add.status_code == 200
    assert add.json()["is_favorite"] is True

    # Retrieve favorites
    favs = client.get("/api/v1/consumer/favorites", headers=auth_header(c_token))
    assert favs.status_code == 200
    assert len(favs.json()) == 1
    assert favs.json()[0]["id"] == deal_id

    # Explicit DELETE removes favorite idempotently
    rem1 = client.delete(f"/api/v1/consumer/favorites/{deal_id}", headers=auth_header(c_token))
    assert rem1.status_code == 200
    assert rem1.json()["removed"] is True
    rem2 = client.delete(f"/api/v1/consumer/favorites/{deal_id}", headers=auth_header(c_token))
    assert rem2.status_code == 200
    assert rem2.json()["removed"] is False

    # Consumer CANNOT modify seller inventory or deals
    assert client.post("/api/v1/seller/inventory", headers=auth_header(c_token), json={}).status_code == 403
    assert client.delete(f"/api/v1/seller/deals/{deal_id}", headers=auth_header(c_token)).status_code == 403


def test_consumer_notifications_and_preferences(client):
    c_token, c_user_id = _create_fb_consumer(client)

    # Insert real notification row
    with TestingSessionLocal() as db:
        notif = Notification(
            user_id=c_user_id,
            type=NotificationType.EXPIRY_REMINDER,
            title="Milk expiring soon",
            body="Your Organic Milk expires in 2 days.",
            dedupe_key="p4_test_notif_1",
        )
        db.add(notif)
        db.commit()
        notif_id = notif.id

    # Unread count
    uc = client.get("/api/v1/notifications/unread-count", headers=auth_header(c_token))
    assert uc.status_code == 200
    assert uc.json()["unread_count"] == 1

    # List notifications
    lst = client.get("/api/v1/notifications", headers=auth_header(c_token))
    assert lst.status_code == 200
    assert lst.json()["total"] == 1

    # Mark single notification read
    mr = client.put(f"/api/v1/notifications/{notif_id}/read", headers=auth_header(c_token))
    assert mr.status_code == 200
    assert mr.json()["is_read"] is True

    # Preferences get & update
    prefs = client.put(
        "/api/v1/notifications/preferences",
        headers=auth_header(c_token),
        json={"nearby_deals_enabled": True, "deal_radius_km": 12.5, "reminder_days": [5, 2, 0]},
    )
    assert prefs.status_code == 200
    assert prefs.json()["deal_radius_km"] == 12.5
    assert prefs.json()["nearby_deals_enabled"] is True
