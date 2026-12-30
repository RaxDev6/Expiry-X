from datetime import datetime, timedelta, timezone

from tests.conftest import auth_header, register_consumer, register_seller


def test_expiry_intelligence_blocks_expired_and_respects_floor_price(client):
    seller = register_seller(client, email="intel_seller@expiryx.test")
    s_headers = auth_header(seller["access_token"])
    today = datetime.now(timezone.utc).date()

    inv = client.post(
        "/api/v1/seller/inventory",
        headers=s_headers,
        json={"name": "Greek Yogurt", "category_name": "Food", "unit": "cup"},
    ).json()

    expired_batch = client.post(
        "/api/v1/seller/batches",
        headers=s_headers,
        json={
            "inventory_id": inv["id"],
            "batch_number": "EXP-01",
            "expiry_date": (today - timedelta(days=2)).isoformat(),
            "quantity": 6,
            "purchase_price": "2.00",
            "selling_price": "5.00",
        },
    ).json()

    urgent_batch = client.post(
        "/api/v1/seller/batches",
        headers=s_headers,
        json={
            "inventory_id": inv["id"],
            "batch_number": "URG-01",
            "expiry_date": (today + timedelta(days=2)).isoformat(),
            "quantity": 25,
            "purchase_price": "2.50",
            "selling_price": "10.00",
            "minimum_selling_price": "7.50",
        },
    ).json()

    # Expired batch must NEVER be recommended for sale
    exp_rec = client.get(
        f"/api/v1/seller/intelligence/batches/{expired_batch['id']}/recommendation",
        headers=s_headers,
    )
    assert exp_rec.status_code == 200
    assert exp_rec.json()["can_publish_deal"] is False
    assert exp_rec.json()["safety_blocked_reason"] is not None

    # Urgent batch respects seller's minimum_selling_price floor of $7.50
    urg_rec = client.get(
        f"/api/v1/seller/intelligence/batches/{urgent_batch['id']}/recommendation",
        headers=s_headers,
    )
    assert urg_rec.status_code == 200
    data = urg_rec.json()
    assert data["can_publish_deal"] is True
    assert float(data["suggested_price"]) >= 7.50

    dash = client.get("/api/v1/seller/intelligence/dashboard", headers=s_headers)
    assert dash.status_code == 200
    body = dash.json()
    assert body["expired_count"] == 1
    assert all(r["batch_id"] != expired_batch["id"] for r in body["recommendations"])
    assert any(r["batch_id"] == urgent_batch["id"] for r in body["recommendations"])


def test_medicine_safety_buffer_blocks_unsafe_near_expiry_deal(client):
    seller = register_seller(client, email="med_seller@expiryx.test")
    s_headers = auth_header(seller["access_token"])
    today = datetime.now(timezone.utc).date()

    inv = client.post(
        "/api/v1/seller/inventory",
        headers=s_headers,
        json={"name": "Vitamin C Tablets", "category_name": "Medicines", "unit": "bottle"},
    ).json()

    # Medicines policy has safety_buffer_days=3; expiring in 1 day must be blocked
    batch = client.post(
        "/api/v1/seller/batches",
        headers=s_headers,
        json={
            "inventory_id": inv["id"],
            "batch_number": "MED-01",
            "expiry_date": (today + timedelta(days=1)).isoformat(),
            "quantity": 5,
            "purchase_price": "4.00",
            "selling_price": "9.00",
        },
    ).json()

    valid_until = (datetime.now(timezone.utc) + timedelta(days=1)).isoformat()
    resp = client.post(
        "/api/v1/seller/deals",
        headers=s_headers,
        json={
            "batch_id": batch["id"],
            "discount_percentage": 30,
            "available_quantity": 2,
            "valid_until": valid_until,
        },
    )
    assert resp.status_code == 400


def test_consumer_personalization_nearby_shops_and_recently_viewed(client):
    seller = register_seller(client, email="shop_seller@expiryx.test", business_name="Green Pantry")
    consumer = register_consumer(client, email="p5_consumer@expiryx.test")
    s_headers = auth_header(seller["access_token"])
    c_headers = auth_header(consumer["access_token"])
    today = datetime.now(timezone.utc).date()

    cats = client.get("/api/v1/products/categories").json()
    food_cat_id = next(c["id"] for c in cats if c["slug"] == "food")

    inv = client.post(
        "/api/v1/seller/inventory",
        headers=s_headers,
        json={"name": "Organic Pasta", "category_id": food_cat_id, "unit": "pack"},
    ).json()
    batch = client.post(
        "/api/v1/seller/batches",
        headers=s_headers,
        json={
            "inventory_id": inv["id"],
            "batch_number": "PST-01",
            "expiry_date": (today + timedelta(days=5)).isoformat(),
            "quantity": 10,
            "purchase_price": "1.50",
            "selling_price": "4.00",
        },
    ).json()
    deal = client.post(
        "/api/v1/seller/deals",
        headers=s_headers,
        json={
            "batch_id": batch["id"],
            "discount_percentage": 40,
            "available_quantity": 5,
            "valid_until": (datetime.now(timezone.utc) + timedelta(days=3)).isoformat(),
        },
    ).json()

    # Save consumer preferences without sensitive info
    pref_resp = client.put(
        "/api/v1/consumer/preferences",
        headers=c_headers,
        json={
            "preferred_category_ids": [food_cat_id],
            "max_budget": "5.00",
            "manual_location_name": "Downtown",
            "search_radius_km": 15.0,
        },
    )
    assert pref_resp.status_code == 200

    # Viewing deal records recently viewed and increments view counter
    detail = client.get(f"/api/v1/deals/{deal['id']}", headers=c_headers)
    assert detail.status_code == 200
    assert detail.json()["views_count"] == 1

    # Shops discovery returns shop with active deal count
    shops = client.get("/api/v1/marketplace/shops").json()
    assert any(s["business_name"] == "Green Pantry" and s["active_deals_count"] == 1 for s in shops)

    # Personalized feed includes deal in recommended, budget_friendly, and recently_viewed
    recs = client.get("/api/v1/consumer/recommendations", headers=c_headers).json()
    assert any(d["id"] == deal["id"] for d in recs["recommended_for_you"])
    assert any(d["id"] == deal["id"] for d in recs["budget_friendly"])
    assert any(d["id"] == deal["id"] for d in recs["recently_viewed"])
