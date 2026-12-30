from datetime import datetime, timedelta, timezone

from tests.conftest import auth_header, register_consumer


def test_consumer_product_crud_and_expiry_status(client):
    consumer = register_consumer(client)
    headers = auth_header(consumer["access_token"])
    today = datetime.now(timezone.utc).date()

    # Expiring today
    p_today = client.post(
        "/api/v1/consumer/products",
        headers=headers,
        json={
            "name": "Greek Yogurt",
            "category_name": "Food",
            "expiry_date": today.isoformat(),
            "quantity": 2,
            "unit": "cups",
            "barcode": "8901234567890",
            "estimated_value": "4.50",
        },
    )
    assert p_today.status_code == 201
    assert p_today.json()["expiry_status"] == "expiring_today"
    assert p_today.json()["days_until_expiry"] == 0

    # Already expired
    p_exp = client.post(
        "/api/v1/consumer/products",
        headers=headers,
        json={
            "name": "Old Juice",
            "category_name": "Beverages",
            "expiry_date": (today - timedelta(days=2)).isoformat(),
            "quantity": 1,
            "unit": "bottle",
        },
    )
    assert p_exp.status_code == 201
    assert p_exp.json()["expiry_status"] == "expired"

    # Fresh
    p_fresh = client.post(
        "/api/v1/consumer/products",
        headers=headers,
        json={
            "name": "Vitamins",
            "category_name": "Medicines",
            "expiry_date": (today + timedelta(days=45)).isoformat(),
            "quantity": 30,
            "unit": "tablets",
        },
    )
    assert p_fresh.status_code == 201
    assert p_fresh.json()["expiry_status"] == "fresh"

    # Barcode lookup finds saved product
    lookup = client.get("/api/v1/consumer/barcode/8901234567890", headers=headers)
    assert lookup.status_code == 200
    assert lookup.json()["found"] is True
    assert lookup.json()["name"] == "Greek Yogurt"

    # Dashboard reflects live DB records
    dash = client.get("/api/v1/consumer/dashboard", headers=headers)
    assert dash.status_code == 200
    body = dash.json()
    assert body["total_tracked"] == 3
    assert body["expiring_today"] == 1
    assert body["expired"] == 1

    # Invalid expiry date before purchase date rejected
    bad = client.post(
        "/api/v1/consumer/products",
        headers=headers,
        json={
            "name": "Bad Dates",
            "purchase_date": today.isoformat(),
            "expiry_date": (today - timedelta(days=5)).isoformat(),
            "quantity": 1,
            "unit": "unit",
        },
    )
    assert bad.status_code == 422
