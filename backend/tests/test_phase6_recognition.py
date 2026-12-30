"""Comprehensive automated tests for Phase 6: AI Product Scanning & Recognition."""
from datetime import date, timedelta
import io
from unittest.mock import patch

from app.core.config import settings
from app.schemas.recognition import OcrLineInput
from app.services import recognition_service
from tests.conftest import auth_header, register_consumer, register_seller

MINIMAL_PNG = (
    b"\x89PNG\r\n\x1a\n"
    b"\x00\x00\x00\rIHDR\x00\x00\x00\x01\x00\x00\x00\x01\x08\x02\x00\x00\x00\x90wS\xde"
    b"\x00\x00\x00\x0cIDATx\x9cc\xf8\xcf\xc0\x00\x00\x03\x01\x01\x00\xc9\xfe\x92\xef"
    b"\x00\x00\x00\x00IEND\xaeB`\x82"
)
MINIMAL_JPEG = b"\xff\xd8\xff\xe0\x00\x10JFIF\x00\x01\x01\x00\x00\x01\x00\x01\x00\x00\xff\xd9"


def test_recognition_endpoints_require_authentication(client):
    assert client.post("/api/v1/recognition/parse-text", json={"raw_text": "EXP 12/2027"}).status_code == 401
    assert client.post(
        "/api/v1/recognition/barcode-lookup",
        json={"barcode": "8901030895555", "mode": "consumer"},
    ).status_code == 401
    assert client.post(
        "/api/v1/recognition/ocr",
        files={"file": ("label.png", io.BytesIO(MINIMAL_PNG), "image/png")},
    ).status_code == 401


def test_parse_text_extracts_dates_product_brand_mrp_qty_batch_and_category(client):
    consumer = register_consumer(client, email="p6_extract@example.com")
    headers = auth_header(consumer["access_token"])

    resp = client.post(
        "/api/v1/recognition/parse-text",
        headers=headers,
        json={
            "reference_date": "2026-06-15",
            "lines": [
                {"text": "AMUL", "left": 20, "top": 10, "right": 140, "bottom": 56},
                {"text": "Taaza Toned Milk", "left": 20, "top": 62, "right": 340, "bottom": 112},
                {"text": "Net Qty: 1 L"},
                {"text": "M.R.P. Rs. 54.00 (incl. of all taxes)"},
                {"text": "B.NO: TZ2026A"},
                {"text": "PKD: 18/06/26  EXP: 18/12/26"},
            ],
        },
    )
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["brand"] == "Amul"
    assert body["product_name"] == "Taaza Toned Milk"
    assert body["category_name"] == "Beverages"
    assert body["category_id"] is not None
    assert body["net_quantity"]["raw_text"] == "1 L"
    assert body["net_quantity"]["unit"] == "L"
    assert body["mrp"] == "54.00"
    assert body["batch_number"] == "TZ2026A"
    assert body["manufacturing_date"] == "2026-06-18"
    assert body["expiry_date"] == "2026-12-18"
    assert body["expiry_confidence"] == "high"
    assert body["requires_manual_confirmation"] is False
    assert body["overall_confidence_score"] > 0.7
    assert body["image_stored"] is False


def test_parse_text_handles_common_date_formats_and_ocr_glitches(client):
    consumer = register_consumer(client, email="p6_formats@example.com")
    headers = auth_header(consumer["access_token"])

    cases = [
        ("EXP: 2027-08-15", "2027-08-15"),
        ("USE BY 15/08/2027", "2027-08-15"),
        ("EXP 03-MAR-27", "2027-03-03"),
        ("BEST BEFORE 12/2026", "2026-12-31"),
        ("EXP MAY 2027", "2027-05-31"),
        ("EXP 2O/1O/2O27", "2027-10-20"),
    ]
    for text, expected in cases:
        resp = client.post(
            "/api/v1/recognition/parse-text",
            headers=headers,
            json={"raw_text": text, "reference_date": "2026-06-01"},
        )
        assert resp.status_code == 200
        assert resp.json()["expiry_date"] == expected, f"Failed for {text}: {resp.json()}"


def test_parse_text_never_promotes_mfg_only_or_unlabeled_dates_to_expiry(client):
    consumer = register_consumer(client, email="p6_mfgonly@example.com")
    headers = auth_header(consumer["access_token"])

    mfg_only = client.post(
        "/api/v1/recognition/parse-text",
        headers=headers,
        json={"raw_text": "PKD: 05/2026", "reference_date": "2026-06-01"},
    ).json()
    assert mfg_only["manufacturing_date"] == "2026-05-01"
    assert mfg_only["expiry_date"] is None
    assert mfg_only["requires_manual_confirmation"] is True
    assert any("NOT used as the expiry date" in w for w in mfg_only["warnings"])

    unlabeled = client.post(
        "/api/v1/recognition/parse-text",
        headers=headers,
        json={"raw_text": "15/08/2027", "reference_date": "2026-06-01"},
    ).json()
    assert unlabeled["expiry_date"] is None
    assert unlabeled["has_ambiguous_dates"] is True
    assert unlabeled["requires_manual_confirmation"] is True
    assert len(unlabeled["unlabeled_date_candidates"]) == 1


def test_parse_text_flags_ambiguous_dmy_and_inverted_and_invalid_dates(client):
    consumer = register_consumer(client, email="p6_ambig@example.com")
    headers = auth_header(consumer["access_token"])

    # Ambiguous DD/MM where both <= 12 and unequal
    amb = client.post(
        "/api/v1/recognition/parse-text",
        headers=headers,
        json={"raw_text": "EXP: 04/08/2027", "reference_date": "2026-06-01"},
    ).json()
    assert amb["expiry_date"] == "2027-08-04"
    assert amb["has_ambiguous_dates"] is True
    assert amb["expiry_confidence"] == "medium"
    assert amb["requires_manual_confirmation"] is True

    # Inverted MFG > EXP must NOT be silently swapped
    inv = client.post(
        "/api/v1/recognition/parse-text",
        headers=headers,
        json={"raw_text": "MFG: 06/2027\nEXP: 01/2026", "reference_date": "2026-02-01"},
    ).json()
    assert inv["manufacturing_date"] == "2027-06-01"
    assert inv["expiry_date"] == "2026-01-31"
    assert inv["date_conflict_warning"] is not None
    assert inv["expiry_confidence"] == "low"
    assert inv["requires_manual_confirmation"] is True

    # Invalid calendar dates and decimal prices must be ignored
    invalid = client.post(
        "/api/v1/recognition/parse-text",
        headers=headers,
        json={"raw_text": "EXP 31/02/2026\nEXP 13/13/2026\nMRP Rs. 10.26", "reference_date": "2026-01-01"},
    ).json()
    assert invalid["expiry_date"] is None
    assert invalid["all_date_candidates"] == []


def test_parse_text_computes_shelf_life_from_pkd_with_confirmation(client):
    consumer = register_consumer(client, email="p6_shelflife@example.com")
    headers = auth_header(consumer["access_token"])

    resp = client.post(
        "/api/v1/recognition/parse-text",
        headers=headers,
        json={
            "raw_text": "PKD: 10/01/2026\nBEST BEFORE 6 MONTHS FROM PACKAGING",
            "reference_date": "2026-02-01",
        },
    ).json()
    assert resp["manufacturing_date"] == "2026-01-10"
    assert resp["expiry_date"] == "2026-07-10"
    assert resp["is_expiry_computed_from_shelf_life"] is True
    assert resp["expiry_confidence"] == "medium"
    assert resp["requires_manual_confirmation"] is True


def test_ocr_upload_validation_and_graceful_fallback(client):
    consumer = register_consumer(client, email="p6_ocr@example.com")
    headers = auth_header(consumer["access_token"])

    # Unsupported MIME type
    bad_type = client.post(
        "/api/v1/recognition/ocr",
        headers=headers,
        files={"file": ("doc.txt", io.BytesIO(b"hello"), "text/plain")},
    )
    assert bad_type.status_code == 400
    assert bad_type.json()["error"]["code"] == "INVALID_FILE_TYPE"

    # Spoofed magic bytes (declares PNG but isn't PNG)
    spoof = client.post(
        "/api/v1/recognition/ocr",
        headers=headers,
        files={"file": ("fake.png", io.BytesIO(b"not a real png"), "image/png")},
    )
    assert spoof.status_code == 400
    assert spoof.json()["error"]["code"] == "INVALID_FILE_CONTENT"

    # Empty image
    empty = client.post(
        "/api/v1/recognition/ocr",
        headers=headers,
        files={"file": ("empty.png", io.BytesIO(b""), "image/png")},
    )
    assert empty.status_code == 400
    assert empty.json()["error"]["code"] == "EMPTY_FILE"

    # Oversized image (> max_upload_size_mb)
    oversized = b"\xff\xd8\xff" + b"0" * (settings.max_upload_size_bytes + 10)
    too_big = client.post(
        "/api/v1/recognition/ocr",
        headers=headers,
        files={"file": ("big.jpg", io.BytesIO(oversized), "image/jpeg")},
    )
    assert too_big.status_code == 413
    assert too_big.json()["error"]["code"] == "FILE_TOO_LARGE"

    # Mocked OCR success path
    mocked_lines = [
        OcrLineInput(text="Parle-G Gold Biscuits"),
        OcrLineInput(text="Net Wt 250 g"),
        OcrLineInput(text="EXP: 25/11/2027"),
    ]
    with patch.object(recognition_service, "_run_open_source_ocr", return_value=(mocked_lines, True, [])):
        ok = client.post(
            "/api/v1/recognition/ocr",
            headers=headers,
            files={"file": ("label.jpg", io.BytesIO(MINIMAL_JPEG), "image/jpeg")},
            params={"reference_date": "2026-06-01"},
        )
    assert ok.status_code == 200
    data = ok.json()
    assert data["engine"] == "tesseract_ocr"
    assert data["ocr_available"] is True
    assert data["expiry_date"] == "2027-11-25"
    assert data["net_quantity"]["raw_text"] == "250 g"
    assert data["category_name"] == "Food"
    assert data["image_stored"] is False

    # Graceful failure when OCR engine is unavailable
    with patch.object(
        recognition_service,
        "_run_open_source_ocr",
        return_value=([], False, ["OCR engine unavailable"]),
    ):
        degraded = client.post(
            "/api/v1/recognition/ocr",
            headers=headers,
            files={"file": ("label.png", io.BytesIO(MINIMAL_PNG), "image/png")},
        )
    assert degraded.status_code == 200
    d_body = degraded.json()
    assert d_body["ocr_available"] is False
    assert d_body["requires_manual_confirmation"] is True
    assert d_body["image_stored"] is False


def test_barcode_lookup_authorization_external_fallback_and_unknown(client):
    consumer = register_consumer(client, email="rec_consumer@example.com")
    seller = register_seller(client, email="rec_seller@example.com")
    c_headers = auth_header(consumer["access_token"])
    s_headers = auth_header(seller["access_token"])

    # Role boundary enforcement
    assert client.post(
        "/api/v1/recognition/barcode-lookup",
        headers=c_headers,
        json={"barcode": "8901030895555", "mode": "seller"},
    ).status_code == 403
    assert client.post(
        "/api/v1/recognition/barcode-lookup",
        headers=s_headers,
        json={"barcode": "8901030895555", "mode": "consumer"},
    ).status_code == 403

    # Unknown barcode with external lookup disabled -> requires manual entry
    unknown = client.post(
        "/api/v1/recognition/barcode-lookup",
        headers=c_headers,
        json={"barcode": "8901030895555", "mode": "consumer", "allow_external_lookup": False},
    )
    assert unknown.status_code == 200
    u_body = unknown.json()
    assert u_body["found"] is False
    assert u_body["is_checksum_valid"] is True
    assert u_body["requires_manual_entry"] is True

    # Mocked Open Food Facts hit for unknown local barcode
    off_product = {
        "name": "Tropicana Orange Juice",
        "brand": "Tropicana",
        "net_quantity": "1 L",
        "image_url": None,
        "categories_tags": ["en:beverages", "en:fruit-juices"],
    }
    with patch.object(recognition_service, "lookup_open_food_facts", return_value=off_product):
        ext = client.post(
            "/api/v1/recognition/barcode-lookup",
            headers=c_headers,
            json={"barcode": "8901030895555", "mode": "consumer", "allow_external_lookup": True},
        )
    assert ext.status_code == 200
    e_body = ext.json()
    assert e_body["found"] is True
    assert e_body["source"] == "open_food_facts"
    assert e_body["name"] == "Tropicana Orange Juice"
    assert e_body["category_name"] == "Beverages"
    assert e_body["net_quantity"] == "1 L"


def test_consumer_and_seller_end_to_end_scan_integration(client):
    consumer = register_consumer(client, email="scan_c@example.com")
    seller = register_seller(client, email="scan_s@example.com")
    c_headers = auth_header(consumer["access_token"])
    s_headers = auth_header(seller["access_token"])
    future_exp = (date.today() + timedelta(days=45)).isoformat()

    # Consumer: parse OCR -> save pantry item -> barcode lookup finds it + flags duplicate
    parsed = client.post(
        "/api/v1/recognition/parse-text",
        headers=c_headers,
        json={"raw_text": f"Dolo 650 Tablets\nNet Qty: 15 tabs\nEXP: {future_exp}"},
    ).json()
    assert parsed["category_name"] == "Medicines"

    created_c = client.post(
        "/api/v1/consumer/products",
        headers=c_headers,
        json={
            "name": parsed["product_name"],
            "category_id": parsed["category_id"],
            "expiry_date": parsed["expiry_date"],
            "quantity": 1,
            "unit": parsed["net_quantity"]["unit"],
            "barcode": "8901030895555",
        },
    )
    assert created_c.status_code == 201

    c_lookup = client.post(
        "/api/v1/recognition/barcode-lookup",
        headers=c_headers,
        json={
            "barcode": "8901030895555",
            "mode": "consumer",
            "expiry_date": future_exp,
            "allow_external_lookup": False,
        },
    ).json()
    assert c_lookup["found"] is True
    assert c_lookup["duplicate_found"] is True

    # Seller: create inventory -> recognition barcode lookup matches existing inventory & batches
    inv = client.post(
        "/api/v1/seller/inventory",
        headers=s_headers,
        json={
            "name": "Dolo 650 Tablets",
            "category_name": "Medicines",
            "barcode": "8901030895555",
            "unit": "strip",
            "initial_batch_number": "DL-01",
            "initial_expiry_date": future_exp,
            "initial_quantity": 30,
            "initial_purchase_price": "22.00",
            "initial_selling_price": "32.00",
        },
    )
    assert inv.status_code == 201

    s_lookup = client.post(
        "/api/v1/recognition/barcode-lookup",
        headers=s_headers,
        json={"barcode": "8901030895555", "mode": "seller", "allow_external_lookup": False},
    ).json()
    assert s_lookup["found"] is True
    assert s_lookup["source"] == "seller_inventory"
    assert s_lookup["duplicate_found"] is True
    assert "DL-01" in s_lookup["existing_batches"]
