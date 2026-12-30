from datetime import datetime, timedelta, timezone

from tests.conftest import auth_header, register_consumer, register_seller


def test_multiple_batches_keep_independent_expiry_dates(client):
    seller = register_seller(client)
    headers = auth_header(seller["access_token"])
    today = datetime.now(timezone.utc).date()

    inv = client.post(
        "/api/v1/seller/inventory",
        headers=headers,
        json={"name": "Whole Milk 1L", "category_name": "Beverages", "unit": "carton"},
    ).json()

    b1 = client.post(
        "/api/v1/seller/batches",
        headers=headers,
        json={
            "inventory_id": inv["id"],
            "batch_number": "BATCH-A",
            "expiry_date": (today + timedelta(days=2)).isoformat(),
            "quantity": 10,
            "purchase_price": "2.00",
            "selling_price": "4.00",
        },
    )
    b2 = client.post(
        "/api/v1/seller/batches",
        headers=headers,
        json={
            "inventory_id": inv["id"],
            "batch_number": "BATCH-B",
            "expiry_date": (today + timedelta(days=14)).isoformat(),
            "quantity": 25,
            "purchase_price": "2.00",
            "selling_price": "4.00",
        },
    )
    assert b1.status_code == 201 and b2.status_code == 201

    detail = client.get(f"/api/v1/seller/inventory/{inv['id']}", headers=headers).json()
    assert detail["batch_count"] == 2
    assert float(detail["total_quantity"]) == 35.0
    expiries = {b["batch_number"]: b["expiry_date"] for b in detail["batches"]}
    assert expiries["BATCH-A"] != expiries["BATCH-B"]


def test_expired_batch_cannot_create_deal_and_discount_calculated_server_side(client):
    seller = register_seller(client)
    consumer = register_consumer(client)
    s_headers = auth_header(seller["access_token"])
    c_headers = auth_header(consumer["access_token"])
    today = datetime.now(timezone.utc).date()

    inv = client.post(
        "/api/v1/seller/inventory",
        headers=s_headers,
        json={"name": "Sourdough Bread", "category_name": "Food", "unit": "loaf"},
    ).json()

    expired_batch = client.post(
        "/api/v1/seller/batches",
        headers=s_headers,
        json={
            "inventory_id": inv["id"],
            "batch_number": "OLD-1",
            "expiry_date": (today - timedelta(days=1)).isoformat(),
            "quantity": 5,
            "purchase_price": "2.00",
            "selling_price": "5.00",
        },
    ).json()

    valid_until = (datetime.now(timezone.utc) + timedelta(days=2)).isoformat()
    blocked = client.post(
        "/api/v1/seller/deals",
        headers=s_headers,
        json={
            "batch_id": expired_batch["id"],
            "discount_percentage": 50,
            "available_quantity": 5,
            "valid_until": valid_until,
        },
    )
    assert blocked.status_code == 400

    fresh_batch = client.post(
        "/api/v1/seller/batches",
        headers=s_headers,
        json={
            "inventory_id": inv["id"],
            "batch_number": "FRESH-1",
            "expiry_date": (today + timedelta(days=2)).isoformat(),
            "quantity": 4,
            "purchase_price": "2.00",
            "selling_price": "6.00",
        },
    ).json()

    deal = client.post(
        "/api/v1/seller/deals",
        headers=s_headers,
        json={
            "batch_id": fresh_batch["id"],
            "discount_percentage": 25,
            "available_quantity": 2,
            "valid_until": valid_until,
        },
    )
    assert deal.status_code == 201
    assert deal.json()["discounted_price"] == "4.50"

    # Consumer places order for all 2 units -> deal becomes sold_out
    order = client.post(
        "/api/v1/orders",
        headers=c_headers,
        json={"deal_id": deal.json()["id"], "quantity": 2, "fulfillment_type": "pickup"},
    )
    assert order.status_code == 201
    assert order.json()["total_price"] == "9.00"

    deals_after = client.get("/api/v1/deals").json()["items"]
    assert all(d["id"] != deal.json()["id"] for d in deals_after)
