"""Automated verification that seller inventory and marketplace deals stay consistent and prevent overselling."""
from datetime import date, datetime, timedelta, timezone
from decimal import Decimal
from unittest.mock import patch

from sqlalchemy import select

from app.models.enums import VerificationStatus
from app.models.seller import Deal, InventoryBatch
from app.models.user import SellerProfile
from tests.conftest import TestingSessionLocal, auth_header


def _setup_seller_and_consumer(client):
    def _login(uid, email, role):
        claims = {
            "uid": uid,
            "email": email,
            "email_verified": True,
            "name": role.title(),
            "firebase": {"sign_in_provider": "google.com"},
        }
        with patch("app.services.auth_service.verify_firebase_id_token", return_value=claims):
            r = client.post("/api/v1/auth/firebase", json={"id_token": "k" * 30}).json()
        res = client.post(
            "/api/v1/auth/role",
            headers=auth_header(r["access_token"]),
            json={"role": role},
        ).json()
        return res["access_token"], res["user"]["id"]

    s_token, s_id = _login("sc_seller", "sc_seller@example.com", "seller")
    c_token, _ = _login("sc_consumer", "sc_consumer@example.com", "consumer")
    with TestingSessionLocal() as db:
        sp = db.scalar(select(SellerProfile).where(SellerProfile.user_id == s_id))
        sp.verification_status = VerificationStatus.APPROVED
        db.commit()

    exp = (date.today() + timedelta(days=5)).isoformat()
    inv = client.post(
        "/api/v1/seller/inventory",
        headers=auth_header(s_token),
        json={
            "name": "Artisan Bread",
            "sku": "AB-001",
            "unit": "loaf",
            "initial_batch_number": "B-01",
            "initial_expiry_date": exp,
            "initial_quantity": "10",
            "initial_purchase_price": "2.00",
            "initial_selling_price": "5.00",
        },
    ).json()
    return s_token, c_token, inv["batches"][0]["id"]


def test_multiple_deals_cannot_overallocation_batch_stock(client):
    s_token, _, batch_id = _setup_seller_and_consumer(client)
    valid_until = (datetime.now(timezone.utc) + timedelta(days=4)).isoformat()

    # First deal allocates 6 of 10 units -> OK
    d1 = client.post(
        "/api/v1/seller/deals",
        headers=auth_header(s_token),
        json={
            "batch_id": batch_id,
            "title": "Deal 1",
            "discount_percentage": "20",
            "available_quantity": "6",
            "valid_until": valid_until,
        },
    )
    assert d1.status_code == 201, d1.text

    # Second deal trying to allocate 5 of remaining 4 -> MUST FAIL (400)
    d2_fail = client.post(
        "/api/v1/seller/deals",
        headers=auth_header(s_token),
        json={
            "batch_id": batch_id,
            "title": "Deal 2 Over",
            "discount_percentage": "25",
            "available_quantity": "5",
            "valid_until": valid_until,
        },
    )
    assert d2_fail.status_code == 400

    # Second deal allocating exactly remaining 4 -> OK
    d2 = client.post(
        "/api/v1/seller/deals",
        headers=auth_header(s_token),
        json={
            "batch_id": batch_id,
            "title": "Deal 2 Exact",
            "discount_percentage": "25",
            "available_quantity": "4",
            "valid_until": valid_until,
        },
    )
    assert d2.status_code == 201, d2.text

    # Updating Deal 2 above 4 MUST FAIL (400)
    upd_fail = client.put(
        f"/api/v1/seller/deals/{d2.json()['id']}",
        headers=auth_header(s_token),
        json={"available_quantity": "5"},
    )
    assert upd_fail.status_code == 400


def test_order_and_cancellation_keep_deal_and_batch_stock_synced(client):
    s_token, c_token, batch_id = _setup_seller_and_consumer(client)
    valid_until = (datetime.now(timezone.utc) + timedelta(days=4)).isoformat()

    deal = client.post(
        "/api/v1/seller/deals",
        headers=auth_header(s_token),
        json={
            "batch_id": batch_id,
            "title": "Bread Deal",
            "discount_percentage": "30",
            "available_quantity": "6",
            "valid_until": valid_until,
        },
    ).json()
    deal_id = deal["id"]

    # Oversell attempt (> deal.available_quantity) MUST FAIL
    over = client.post(
        "/api/v1/orders",
        headers=auth_header(c_token),
        json={"deal_id": deal_id, "quantity": "7", "fulfillment_type": "pickup"},
    )
    assert over.status_code == 400

    # Valid order for 4 units
    o1 = client.post(
        "/api/v1/orders",
        headers=auth_header(c_token),
        json={"deal_id": deal_id, "quantity": "4", "fulfillment_type": "pickup"},
    )
    assert o1.status_code == 201
    with TestingSessionLocal() as db:
        b = db.get(InventoryBatch, batch_id)
        d = db.get(Deal, deal_id)
        assert b.quantity == Decimal("6")
        assert b.sold_quantity == Decimal("4")
        assert d.available_quantity == Decimal("2")

    # Remaining 2 units bought -> deal becomes SOLD_OUT
    o2 = client.post(
        "/api/v1/orders",
        headers=auth_header(c_token),
        json={"deal_id": deal_id, "quantity": "2", "fulfillment_type": "pickup"},
    )
    assert o2.status_code == 201
    with TestingSessionLocal() as db:
        b = db.get(InventoryBatch, batch_id)
        d = db.get(Deal, deal_id)
        assert b.quantity == Decimal("4")
        assert b.sold_quantity == Decimal("6")
        assert d.available_quantity == Decimal("0")
        assert d.status.value == "sold_out"

    # Cancel o2 -> restores both deal & batch stock and reactivates deal
    cancel = client.put(
        f"/api/v1/orders/{o2.json()['id']}/status",
        headers=auth_header(c_token),
        json={"status": "cancelled"},
    )
    assert cancel.status_code == 200
    with TestingSessionLocal() as db:
        b = db.get(InventoryBatch, batch_id)
        d = db.get(Deal, deal_id)
        assert b.quantity == Decimal("6")
        assert b.sold_quantity == Decimal("4")
        assert d.available_quantity == Decimal("2")
        assert d.status.value == "active"


def test_manual_batch_reduction_clamps_active_deal(client):
    s_token, _, batch_id = _setup_seller_and_consumer(client)
    valid_until = (datetime.now(timezone.utc) + timedelta(days=4)).isoformat()

    deal = client.post(
        "/api/v1/seller/deals",
        headers=auth_header(s_token),
        json={
            "batch_id": batch_id,
            "title": "Bread Deal Clamp",
            "discount_percentage": "20",
            "available_quantity": "8",
            "valid_until": valid_until,
        },
    ).json()

    # Mark 7 units damaged -> only 3 left in batch -> deal MUST clamp to 3
    act = client.post(
        f"/api/v1/seller/batches/{batch_id}/action",
        headers=auth_header(s_token),
        json={"action": "damaged", "quantity": "7"},
    )
    assert act.status_code == 200
    with TestingSessionLocal() as db:
        b = db.get(InventoryBatch, batch_id)
        d = db.get(Deal, deal["id"])
        assert b.quantity == Decimal("3")
        assert d.available_quantity == Decimal("3")
