"""Phase 5 tests: Seller profile, dashboard, inventory CRUD, deals, orders, analytics, notifications, and RBAC."""
from datetime import date, datetime, timedelta, timezone
from decimal import Decimal
from unittest.mock import patch

from sqlalchemy import select

from app.models.enums import VerificationStatus
from app.models.user import SellerProfile
from tests.conftest import TestingSessionLocal, auth_header


def _fb_login_with_role(client, uid: str, email: str, role: str, name: str = "Test User"):
    claims = {
        "uid": uid,
        "email": email,
        "email_verified": True,
        "name": name,
        "picture": "https://example.com/avatar.png",
        "firebase": {"sign_in_provider": "google.com"},
    }
    with patch("app.services.auth_service.verify_firebase_id_token", return_value=claims):
        login = client.post("/api/v1/auth/firebase", json={"id_token": "x" * 30}).json()
    res = client.post(
        "/api/v1/auth/role",
        headers=auth_header(login["access_token"]),
        json={"role": role},
    ).json()
    return res["access_token"], res["user"]["id"]


def _approve_seller(seller_user_id: str):
    with TestingSessionLocal() as db:
        sp = db.scalar(select(SellerProfile).where(SellerProfile.user_id == seller_user_id))
        sp.verification_status = VerificationStatus.APPROVED
        db.commit()


def test_seller_profile_get_update_and_prevent_self_verification(client):
    s_token, s_id = _fb_login_with_role(client, "p5_s1", "p5_s1@example.com", "seller", "Fresh Mart")
    c_token, _ = _fb_login_with_role(client, "p5_c1", "p5_c1@example.com", "consumer", "Alice")

    # Initial profile
    p = client.get("/api/v1/seller/profile", headers=auth_header(s_token))
    assert p.status_code == 200
    assert p.json()["user_id"] == s_id
    assert p.json()["verification_status"] == "pending"

    # Update profile (spoofed verification_status and user_id MUST be ignored)
    upd = client.put(
        "/api/v1/seller/profile",
        headers=auth_header(s_token),
        json={
            "user_id": "spoofed-id",
            "verification_status": "approved",
            "business_name": "Fresh Mart Flagship",
            "owner_name": "Rohan Verma",
            "business_category": "Organic Grocery",
            "business_address": "42 MG Road, Bengaluru",
            "description": "Local organic grocer fighting food waste",
            "phone": "+919876543210",
            "latitude": 12.9716,
            "longitude": 77.5946,
            "default_currency": "INR",
        },
    )
    assert upd.status_code == 200
    body = upd.json()
    assert body["user_id"] == s_id
    assert body["business_name"] == "Fresh Mart Flagship"
    assert body["owner_name"] == "Rohan Verma"
    assert body["description"] == "Local organic grocer fighting food waste"
    assert body["phone"] == "+919876543210"
    assert body["latitude"] == 12.9716
    assert body["verification_status"] == "pending"  # Cannot self-approve!

    # Consumer forbidden
    assert client.get("/api/v1/seller/profile", headers=auth_header(c_token)).status_code == 403


def test_seller_inventory_crud_deal_lifecycle_and_ownership_isolation(client):
    s_a_token, s_a_id = _fb_login_with_role(client, "p5_sa", "p5_sa@example.com", "seller", "Store A")
    s_b_token, _ = _fb_login_with_role(client, "p5_sb", "p5_sb@example.com", "seller", "Store B")
    c_token, _ = _fb_login_with_role(client, "p5_cb", "p5_cb@example.com", "consumer", "Buyer")
    _approve_seller(s_a_id)

    exp = (date.today() + timedelta(days=5)).isoformat()
    # Create inventory with initial batch
    create = client.post(
        "/api/v1/seller/inventory",
        headers=auth_header(s_a_token),
        json={
            "name": "Greek Yogurt 500g",
            "brand": "DairyPure",
            "sku": "DP-GY-500",
            "unit": "tub",
            "low_stock_threshold": "10",
            "initial_batch_number": "GY-B01",
            "initial_expiry_date": exp,
            "initial_quantity": "8",
            "initial_purchase_price": "2.00",
            "initial_selling_price": "5.00",
        },
    )
    assert create.status_code == 201, create.text
    inv = create.json()
    inv_id = inv["id"]
    batch_id = inv["batches"][0]["id"]

    # List & search inventory
    lst = client.get(
        "/api/v1/seller/inventory",
        params={"search": "Yogurt", "page": 1, "page_size": 10},
        headers=auth_header(s_a_token),
    )
    assert lst.status_code == 200
    assert lst.json()["total"] == 1

    # Update inventory
    upd = client.put(
        f"/api/v1/seller/inventory/{inv_id}",
        headers=auth_header(s_a_token),
        json={"name": "Greek Yogurt Classic 500g"},
    )
    assert upd.status_code == 200
    assert upd.json()["name"] == "Greek Yogurt Classic 500g"

    # Seller B CANNOT read, update, or delete Seller A's inventory
    assert client.get(f"/api/v1/seller/inventory/{inv_id}", headers=auth_header(s_b_token)).status_code == 404
    assert (
        client.put(
            f"/api/v1/seller/inventory/{inv_id}",
            headers=auth_header(s_b_token),
            json={"name": "Hijacked"},
        ).status_code
        == 404
    )
    assert client.delete(f"/api/v1/seller/inventory/{inv_id}", headers=auth_header(s_b_token)).status_code == 404

    # Consumer CANNOT access seller inventory
    assert client.get("/api/v1/seller/inventory", headers=auth_header(c_token)).status_code == 403

    # Create deal from batch
    valid_until = (datetime.now(timezone.utc) + timedelta(days=4)).isoformat()
    deal_resp = client.post(
        "/api/v1/seller/deals",
        headers=auth_header(s_a_token),
        json={
            "batch_id": batch_id,
            "title": "Yogurt 30% Off",
            "discount_percentage": "30",
            "available_quantity": "5",
            "valid_until": valid_until,
        },
    )
    assert deal_resp.status_code == 201, deal_resp.text
    deal_id = deal_resp.json()["id"]
    assert Decimal(str(deal_resp.json()["discounted_price"])) == Decimal("3.50")

    # Invalid discount rejected (422)
    bad_deal = client.post(
        "/api/v1/seller/deals",
        headers=auth_header(s_a_token),
        json={
            "batch_id": batch_id,
            "discount_percentage": "120",
            "available_quantity": "2",
            "valid_until": valid_until,
        },
    )
    assert bad_deal.status_code == 422

    # Pause (inactive) and reactivate deal
    paused = client.put(
        f"/api/v1/seller/deals/{deal_id}",
        headers=auth_header(s_a_token),
        json={"status": "inactive"},
    )
    assert paused.status_code == 200
    assert paused.json()["status"] == "inactive"

    reactivated = client.put(
        f"/api/v1/seller/deals/{deal_id}",
        headers=auth_header(s_a_token),
        json={"status": "active"},
    )
    assert reactivated.status_code == 200
    assert reactivated.json()["status"] == "active"

    # Seller B CANNOT modify Seller A's deal
    assert (
        client.put(
            f"/api/v1/seller/deals/{deal_id}",
            headers=auth_header(s_b_token),
            json={"status": "inactive"},
        ).status_code
        == 404
    )

    # Dashboard reflects real counts (low stock: qty 8 <= threshold 10)
    dash = client.get("/api/v1/seller/dashboard", headers=auth_header(s_a_token))
    assert dash.status_code == 200
    d = dash.json()
    assert d["total_products"] == 1
    assert Decimal(str(d["total_inventory_quantity"])) == Decimal("8")
    assert d["active_listings"] == 1
    assert d["low_stock_products"] == 1

    # Consumer places order -> seller receives notification & views order detail
    order = client.post(
        "/api/v1/orders",
        headers=auth_header(c_token),
        json={"deal_id": deal_id, "quantity": "2", "fulfillment_type": "pickup"},
    )
    assert order.status_code == 201, order.text
    order_id = order.json()["id"]

    # Seller A lists orders and fetches individual order detail
    s_orders = client.get("/api/v1/orders/seller", headers=auth_header(s_a_token))
    assert s_orders.status_code == 200
    assert len(s_orders.json()) == 1

    detail = client.get(f"/api/v1/orders/{order_id}", headers=auth_header(s_a_token))
    assert detail.status_code == 200
    assert detail.json()["id"] == order_id

    # Seller B CANNOT view or modify Seller A's order
    assert client.get(f"/api/v1/orders/{order_id}", headers=auth_header(s_b_token)).status_code == 403
    assert (
        client.put(
            f"/api/v1/orders/{order_id}/status",
            headers=auth_header(s_b_token),
            json={"status": "confirmed"},
        ).status_code
        == 403
    )

    # Valid order transition PENDING -> CONFIRMED -> COMPLETED
    conf = client.put(
        f"/api/v1/orders/{order_id}/status",
        headers=auth_header(s_a_token),
        json={"status": "confirmed"},
    )
    assert conf.status_code == 200
    assert conf.json()["status"] == "confirmed"

    comp = client.put(
        f"/api/v1/orders/{order_id}/status",
        headers=auth_header(s_a_token),
        json={"status": "completed"},
    )
    assert comp.status_code == 200
    assert comp.json()["status"] == "completed"

    # Seller notification received for new order
    notifs = client.get("/api/v1/notifications", headers=auth_header(s_a_token))
    assert notifs.status_code == 200
    assert notifs.json()["total"] >= 1

    # Seller analytics returns real calculated values
    analytics = client.get("/api/v1/seller/analytics", headers=auth_header(s_a_token))
    assert analytics.status_code == 200
    a = analytics.json()
    assert a["active_deals_count"] == 1
    assert Decimal(str(a["inventory_valuation"])) > 0
