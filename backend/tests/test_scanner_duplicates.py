from datetime import date, timedelta

from tests.conftest import auth_header, register_consumer, register_seller


def test_consumer_duplicate_prevention_and_check_endpoint(client):
    consumer = register_consumer(client)
    headers = auth_header(consumer["access_token"])
    exp = (date.today() + timedelta(days=30)).isoformat()

    created = client.post(
        "/api/v1/consumer/products",
        headers=headers,
        json={
            "name": "Amul Butter 100g",
            "brand": "Amul",
            "category_name": "Food",
            "expiry_date": exp,
            "quantity": 1,
            "unit": "pack",
            "barcode": "8901262010016",
        },
    )
    assert created.status_code == 201

    check = client.get(
        "/api/v1/consumer/products/check-duplicate",
        headers=headers,
        params={"barcode": "8901262010016", "expiry_date": exp},
    )
    assert check.status_code == 200
    assert check.json()["duplicate_found"] is True
    assert check.json()["match_reason"] == "barcode_and_expiry"

    dup = client.post(
        "/api/v1/consumer/products",
        headers=headers,
        json={
            "name": "Amul Butter 100g",
            "brand": "Amul",
            "category_name": "Food",
            "expiry_date": exp,
            "quantity": 1,
            "unit": "pack",
            "barcode": "8901262010016",
        },
    )
    assert dup.status_code == 409

    # Explicit override allowed
    override = client.post(
        "/api/v1/consumer/products",
        headers=headers,
        json={
            "name": "Amul Butter 100g",
            "brand": "Amul",
            "category_name": "Food",
            "expiry_date": exp,
            "quantity": 1,
            "unit": "pack",
            "barcode": "8901262010016",
            "allow_duplicate": True,
        },
    )
    assert override.status_code == 201


def test_seller_barcode_lookup_and_duplicate_inventory_protection(client):
    seller = register_seller(client)
    headers = auth_header(seller["access_token"])
    exp = (date.today() + timedelta(days=20)).isoformat()

    inv = client.post(
        "/api/v1/seller/inventory",
        headers=headers,
        json={
            "name": "Parle-G 100g",
            "brand": "Parle",
            "category_name": "Food",
            "barcode": "8901719101014",
            "unit": "pack",
            "initial_batch_number": "PG-01",
            "initial_expiry_date": exp,
            "initial_quantity": 20,
            "initial_purchase_price": "8.00",
            "initial_selling_price": "10.00",
        },
    )
    assert inv.status_code == 201

    lookup = client.get("/api/v1/seller/barcode/8901719101014", headers=headers)
    assert lookup.status_code == 200
    body = lookup.json()
    assert body["found"] is True
    assert body["source"] == "seller_inventory"
    assert body["existing_inventory_id"] == inv.json()["id"]
    assert "PG-01" in body["existing_batches"]

    dup_inv = client.post(
        "/api/v1/seller/inventory",
        headers=headers,
        json={
            "name": "Parle-G 100g",
            "barcode": "8901719101014",
            "unit": "pack",
        },
    )
    assert dup_inv.status_code == 409
