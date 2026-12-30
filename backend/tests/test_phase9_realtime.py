"""Phase 9 automated tests for authenticated real-time cross-platform WebSocket sync."""
from datetime import date, datetime, timedelta, timezone
from unittest.mock import patch

from fastapi.testclient import TestClient
import pytest
from starlette.websockets import WebSocketDisconnect

from app.core.realtime import (
    EVENT_BATCH_CREATED,
    EVENT_BATCH_UPDATED,
    EVENT_DEAL_CREATED,
    EVENT_DEAL_DELETED,
    EVENT_DEAL_UPDATED,
    EVENT_INVENTORY_CREATED,
    EVENT_INVENTORY_DELETED,
    EVENT_INVENTORY_UPDATED,
    EVENT_NOTIFICATION_CREATED,
    EVENT_ORDER_CREATED,
    EVENT_ORDER_UPDATED,
    EVENT_PRODUCT_EXPIRY_UPDATED,
    EVENT_PROFILE_UPDATED,
    EVENT_SCHEMA_VERSION,
    build_event_envelope,
    enqueue_sync_event,
    hub,
    sanitize_event_payload,
)
from app.core.security import create_access_token
from app.models.enums import AccountStatus
from app.models.sync import SyncOutboxEvent
from app.models.user import User
from tests.conftest import auth_header, register_consumer, register_seller


def _drain_event(ws, expected_type: str, max_messages: int = 10) -> dict:
    """Receive messages until expected event_type arrives (skips ping/other control frames)."""
    seen = []
    for _ in range(max_messages):
        msg = ws.receive_json()
        etype = msg.get("event_type") or msg.get("event")
        seen.append(etype)
        if etype == expected_type:
            return msg
    raise AssertionError(f"Expected {expected_type!r}, saw {seen!r}")


def _collect_events(ws, expected_types: set[str], max_messages: int = 10) -> dict[str, dict]:
    """Receive messages until all expected event_types arrive regardless of order."""
    found: dict[str, dict] = {}
    seen = []
    for _ in range(max_messages):
        msg = ws.receive_json()
        etype = msg.get("event_type") or msg.get("event")
        seen.append(etype)
        if etype in expected_types and etype not in found:
            found[etype] = msg
            if len(found) == len(expected_types):
                return found
    missing = expected_types - set(found)
    raise AssertionError(f"Missing events {sorted(missing)!r}, saw {seen!r}")


def _assert_versioned_envelope(msg: dict, expected_type: str) -> None:
    assert msg["version"] == EVENT_SCHEMA_VERSION
    assert msg["event_type"] == expected_type
    assert msg["event"] == expected_type
    assert msg["event_id"]
    assert msg["entity_type"]
    assert msg["scope"] in ("user", "role", "marketplace", "broadcast")
    assert isinstance(msg["sequence"], int) and msg["sequence"] >= 1
    assert msg["timestamp"]
    assert isinstance(msg["payload"], dict)


def _create_seller_inventory_with_batch(client: TestClient, token: str) -> tuple[str, str]:
    expiry = (date.today() + timedelta(days=5)).isoformat()
    inv_resp = client.post(
        "/api/v1/seller/inventory",
        headers=auth_header(token),
        json={
            "name": "Organic Milk",
            "category_name": "Dairy",
            "unit": "litre",
            "low_stock_threshold": "2",
            "initial_batch_number": "BATCH-P9-01",
            "initial_expiry_date": expiry,
            "initial_quantity": "10",
            "initial_purchase_price": "1.50",
            "initial_selling_price": "4.00",
        },
    )
    assert inv_resp.status_code == 201, inv_resp.text
    data = inv_resp.json()
    return data["id"], data["batches"][0]["id"]


def test_authenticated_connections_and_heartbeat(client: TestClient) -> None:
    consumer = register_consumer(client, "c_auth_ws@expiryx.test")
    seller = register_seller(client, "s_auth_ws@expiryx.test", "Auth Market")

    # Unified endpoint via Authorization header
    with client.websocket_connect(
        "/api/v1/ws",
        headers={"Authorization": f"Bearer {consumer['access_token']}"},
    ) as ws:
        welcome = ws.receive_json()
        assert welcome["version"] == EVENT_SCHEMA_VERSION
        assert welcome["event_type"] == "connection.ready"
        assert welcome["channel"] == "unified"
        assert welcome["role"] == "consumer"
        assert welcome["user_id"] == consumer["user"]["id"]
        ws.send_json({"event_type": "ping"})
        pong = ws.receive_json()
        assert pong["event_type"] == "pong"
        assert pong["event"] == "pong"

    # Unified endpoint via Sec-WebSocket-Protocol (used by Vite browser app)
    with client.websocket_connect(
        "/api/v1/ws",
        subprotocols=["bearer", seller["access_token"]],
    ) as ws:
        welcome = ws.receive_json()
        assert welcome["role"] == "seller"
        assert welcome["user_id"] == seller["user"]["id"]
        ws.send_text("ping")
        assert ws.receive_json()["event"] == "pong"

    # Role-specific legacy-compatible routes
    with client.websocket_connect(f"/api/v1/ws/consumer?token={consumer['access_token']}") as ws:
        assert ws.receive_json()["channel"] == "consumer"

    with client.websocket_connect(f"/api/v1/ws/seller?token={seller['access_token']}") as ws:
        assert ws.receive_json()["channel"] == "seller"

    # Public marketplace read-only channel
    with client.websocket_connect("/api/v1/ws/marketplace") as ws:
        welcome = ws.receive_json()
        assert welcome["channel"] == "marketplace"
        assert welcome["user_id"] is None


def test_unauthorized_and_forbidden_connections(client: TestClient, reset_database) -> None:
    consumer = register_consumer(client, "c_unauth@expiryx.test")
    seller = register_seller(client, "s_unauth@expiryx.test")

    # Missing token
    with pytest.raises(WebSocketDisconnect) as exc_missing:
        with client.websocket_connect("/api/v1/ws"):
            pass
    assert exc_missing.value.code == 4401

    # Invalid token
    with pytest.raises(WebSocketDisconnect) as exc_invalid:
        with client.websocket_connect("/api/v1/ws?token=not-a-valid-jwt"):
            pass
    assert exc_invalid.value.code == 4401

    # Expired token
    expired = create_access_token(
        subject=consumer["user"]["id"],
        role="consumer",
        expires_minutes=-5,
    )
    with pytest.raises(WebSocketDisconnect) as exc_expired:
        with client.websocket_connect(f"/api/v1/ws?token={expired}"):
            pass
    assert exc_expired.value.code == 4401

    # Role mismatch on consumer/seller routes
    with pytest.raises(WebSocketDisconnect) as exc_role_c:
        with client.websocket_connect(f"/api/v1/ws/consumer?token={seller['access_token']}"):
            pass
    assert exc_role_c.value.code == 4403

    with pytest.raises(WebSocketDisconnect) as exc_role_s:
        with client.websocket_connect(f"/api/v1/ws/seller?token={consumer['access_token']}"):
            pass
    assert exc_role_s.value.code == 4403

    # Consumer attempting to subscribe to seller-only channel is denied
    with client.websocket_connect(f"/api/v1/ws?token={consumer['access_token']}") as ws:
        ws.receive_json()
        ws.send_json({"event_type": "subscribe", "channels": ["inventory", "batches"]})
        err = ws.receive_json()
        assert err["event_type"] == "error"
        assert err["code"] == "FORBIDDEN_CHANNEL"

    # Suspended account rejected
    user = reset_database.get(User, consumer["user"]["id"])
    user.status = AccountStatus.SUSPENDED
    reset_database.commit()
    with pytest.raises(WebSocketDisconnect) as exc_susp:
        with client.websocket_connect(f"/api/v1/ws?token={consumer['access_token']}"):
            pass
    assert exc_susp.value.code == 4403


def test_firebase_token_auth_fallback(client: TestClient, reset_database) -> None:
    consumer = register_consumer(client, "fb_ws@expiryx.test")
    user = reset_database.get(User, consumer["user"]["id"])
    user.firebase_uid = "firebase-uid-phase9"
    reset_database.commit()

    with patch(
        "app.api.v1.ws.verify_firebase_id_token",
        return_value={
            "uid": "firebase-uid-phase9",
            "email": "fb_ws@expiryx.test",
            "email_verified": True,
        },
    ):
        with client.websocket_connect(
            "/api/v1/ws",
            headers={"Authorization": "Bearer mock-firebase-id-token"},
        ) as ws:
            welcome = ws.receive_json()
            assert welcome["user_id"] == consumer["user"]["id"]
            assert welcome["role"] == "consumer"


def test_inventory_batch_and_consumer_seller_isolation(client: TestClient) -> None:
    seller_a = register_seller(client, "seller_a@expiryx.test", "Shop A")
    seller_b = register_seller(client, "seller_b@expiryx.test", "Shop B")
    consumer = register_consumer(client, "cons_iso@expiryx.test")

    with (
        client.websocket_connect(f"/api/v1/ws?token={seller_a['access_token']}") as ws_a,
        client.websocket_connect(f"/api/v1/ws?token={seller_b['access_token']}") as ws_b,
        client.websocket_connect(f"/api/v1/ws?token={consumer['access_token']}") as ws_c,
        client.websocket_connect("/api/v1/ws/marketplace") as ws_mkt,
    ):
        ws_a.receive_json()
        ws_b.receive_json()
        ws_c.receive_json()
        ws_mkt.receive_json()

        inv_id, batch_id = _create_seller_inventory_with_batch(client, seller_a["access_token"])

        ev_batch_created = _drain_event(ws_a, EVENT_BATCH_CREATED)
        _assert_versioned_envelope(ev_batch_created, EVENT_BATCH_CREATED)
        assert ev_batch_created["entity_id"] == batch_id

        ev_inv_created = _drain_event(ws_a, EVENT_INVENTORY_CREATED)
        _assert_versioned_envelope(ev_inv_created, EVENT_INVENTORY_CREATED)
        assert ev_inv_created["entity_id"] == inv_id

        # Update inventory item
        upd_resp = client.put(
            f"/api/v1/seller/inventory/{inv_id}",
            headers=auth_header(seller_a["access_token"]),
            json={"name": "Organic Whole Milk"},
        )
        assert upd_resp.status_code == 200
        ev_inv_updated = _drain_event(ws_a, EVENT_INVENTORY_UPDATED)
        _assert_versioned_envelope(ev_inv_updated, EVENT_INVENTORY_UPDATED)
        assert ev_inv_updated["entity_id"] == inv_id

        # Update batch expiry & quantity
        new_expiry = (date.today() + timedelta(days=3)).isoformat()
        b_upd = client.put(
            f"/api/v1/seller/batches/{batch_id}",
            headers=auth_header(seller_a["access_token"]),
            json={"quantity": "8", "expiry_date": new_expiry},
        )
        assert b_upd.status_code == 200
        ev_batch_upd = _drain_event(ws_a, EVENT_BATCH_UPDATED)
        _assert_versioned_envelope(ev_batch_upd, EVENT_BATCH_UPDATED)
        ev_exp_upd = _drain_event(ws_a, EVENT_PRODUCT_EXPIRY_UPDATED)
        _assert_versioned_envelope(ev_exp_upd, EVENT_PRODUCT_EXPIRY_UPDATED)

        # Delete inventory item
        del_resp = client.delete(
            f"/api/v1/seller/inventory/{inv_id}",
            headers=auth_header(seller_a["access_token"]),
        )
        assert del_resp.status_code == 200
        ev_inv_del = _drain_event(ws_a, EVENT_INVENTORY_DELETED)
        _assert_versioned_envelope(ev_inv_del, EVENT_INVENTORY_DELETED)

        # Verify zero leakage to seller_b, consumer, and public marketplace via ping round-trip
        for isolated_ws in (ws_b, ws_c, ws_mkt):
            isolated_ws.send_json({"event_type": "ping"})
            reply = isolated_ws.receive_json()
            assert reply["event_type"] == "pong", f"Unexpected leaked event: {reply}"


def test_deal_order_notification_and_profile_events(client: TestClient) -> None:
    seller = register_seller(client, "s_orders@expiryx.test", "Fresh Orders")
    consumer = register_consumer(client, "c_orders@expiryx.test")
    _inv_id, batch_id = _create_seller_inventory_with_batch(client, seller["access_token"])

    with (
        client.websocket_connect(f"/api/v1/ws?token={seller['access_token']}") as ws_s,
        client.websocket_connect(f"/api/v1/ws?token={consumer['access_token']}") as ws_c,
        client.websocket_connect("/api/v1/ws/marketplace") as ws_mkt,
    ):
        ws_s.receive_json()
        ws_c.receive_json()
        ws_mkt.receive_json()

        valid_until = (datetime.now(timezone.utc) + timedelta(days=2)).isoformat()
        deal_resp = client.post(
            "/api/v1/seller/deals",
            headers=auth_header(seller["access_token"]),
            json={
                "batch_id": batch_id,
                "discount_percentage": 30,
                "available_quantity": 5,
                "valid_until": valid_until,
            },
        )
        assert deal_resp.status_code == 201, deal_resp.text
        deal_id = deal_resp.json()["id"]

        ev_deal_mkt = _drain_event(ws_mkt, EVENT_DEAL_CREATED)
        _assert_versioned_envelope(ev_deal_mkt, EVENT_DEAL_CREATED)
        assert ev_deal_mkt["payload"]["deal_id"] == deal_id
        # Sensitive fields must never appear on marketplace broadcast
        assert "purchase_price" not in ev_deal_mkt["payload"]
        assert "password_hash" not in ev_deal_mkt["payload"]

        ev_deal_c = _drain_event(ws_c, EVENT_DEAL_CREATED)
        assert ev_deal_c["payload"]["deal_id"] == deal_id

        # Consumer places an order
        ord_resp = client.post(
            "/api/v1/orders",
            headers=auth_header(consumer["access_token"]),
            json={"deal_id": deal_id, "quantity": "2", "fulfillment_type": "pickup"},
        )
        assert ord_resp.status_code == 201, ord_resp.text
        order_id = ord_resp.json()["id"]

        seller_events = _collect_events(ws_s, {EVENT_ORDER_CREATED, EVENT_NOTIFICATION_CREATED})
        ev_ord_s = seller_events[EVENT_ORDER_CREATED]
        _assert_versioned_envelope(ev_ord_s, EVENT_ORDER_CREATED)
        assert ev_ord_s["payload"]["order_id"] == order_id

        ev_notif_s = seller_events[EVENT_NOTIFICATION_CREATED]
        _assert_versioned_envelope(ev_notif_s, EVENT_NOTIFICATION_CREATED)

        ev_ord_c = _drain_event(ws_c, EVENT_ORDER_CREATED)
        _assert_versioned_envelope(ev_ord_c, EVENT_ORDER_CREATED)
        assert ev_ord_c["payload"]["order_id"] == order_id

        # Seller updates order status
        upd_ord = client.put(
            f"/api/v1/orders/{order_id}/status",
            headers=auth_header(seller["access_token"]),
            json={"status": "confirmed"},
        )
        assert upd_ord.status_code == 200
        ev_ord_upd_s = _drain_event(ws_s, EVENT_ORDER_UPDATED)
        _assert_versioned_envelope(ev_ord_upd_s, EVENT_ORDER_UPDATED)
        consumer_upd_events = _collect_events(ws_c, {EVENT_ORDER_UPDATED, EVENT_NOTIFICATION_CREATED})
        ev_ord_upd_c = consumer_upd_events[EVENT_ORDER_UPDATED]
        _assert_versioned_envelope(ev_ord_upd_c, EVENT_ORDER_UPDATED)
        ev_notif_c = consumer_upd_events[EVENT_NOTIFICATION_CREATED]
        _assert_versioned_envelope(ev_notif_c, EVENT_NOTIFICATION_CREATED)

        # Profile update event scoped to owning user
        prof_upd = client.put(
            "/api/v1/consumer/profile",
            headers=auth_header(consumer["access_token"]),
            json={"full_name": "Jane Updated"},
        )
        assert prof_upd.status_code == 200
        ev_prof = _drain_event(ws_c, EVENT_PROFILE_UPDATED)
        _assert_versioned_envelope(ev_prof, EVENT_PROFILE_UPDATED)

        # Delete deal
        del_deal = client.delete(
            f"/api/v1/seller/deals/{deal_id}",
            headers=auth_header(seller["access_token"]),
        )
        assert del_deal.status_code == 200
        ev_deal_del = _drain_event(ws_mkt, EVENT_DEAL_DELETED)
        _assert_versioned_envelope(ev_deal_del, EVENT_DEAL_DELETED)
        assert ev_deal_del["payload"]["deal_id"] == deal_id


def test_multiple_connected_devices_receive_same_event(client: TestClient) -> None:
    consumer = register_consumer(client, "multi_device@expiryx.test")

    with (
        client.websocket_connect(
            f"/api/v1/ws?token={consumer['access_token']}&device_id=android-1"
        ) as ws_android,
        client.websocket_connect(
            f"/api/v1/ws?token={consumer['access_token']}&device_id=web-tab-1"
        ) as ws_web,
    ):
        ws_android.receive_json()
        ws_web.receive_json()

        expiry = (date.today() + timedelta(days=4)).isoformat()
        resp = client.post(
            "/api/v1/consumer/products",
            headers=auth_header(consumer["access_token"]),
            json={"name": "Yogurt", "expiry_date": expiry, "quantity": 1, "unit": "cup"},
        )
        assert resp.status_code == 201

        ev_android = _drain_event(ws_android, EVENT_PRODUCT_EXPIRY_UPDATED)
        ev_web = _drain_event(ws_web, EVENT_PRODUCT_EXPIRY_UPDATED)
        assert ev_android["event_id"] == ev_web["event_id"]
        assert ev_android["entity_id"] == ev_web["entity_id"]


def test_rollback_suppresses_broadcast_and_duplicate_ids_deduped(
    client: TestClient, reset_database
) -> None:
    consumer = register_consumer(client, "tx_guard@expiryx.test")

    with client.websocket_connect(f"/api/v1/ws?token={consumer['access_token']}") as ws:
        ws.receive_json()

        # Enqueue inside a transaction that rolls back: nothing may be broadcast or persisted
        enqueue_sync_event(
            reset_database,
            event_type=EVENT_PRODUCT_EXPIRY_UPDATED,
            entity_type="consumer_product",
            entity_id="rolled-back-id",
            scope="user",
            target_user_id=consumer["user"]["id"],
            payload={"product_id": "rolled-back-id", "action": "created"},
        )
        reset_database.rollback()

        persisted = reset_database.query(SyncOutboxEvent).filter_by(entity_id="rolled-back-id").all()
        assert persisted == []

        ws.send_json({"event_type": "ping"})
        assert ws.receive_json()["event_type"] == "pong"

        # Now commit an event and verify duplicate event_id dispatch is suppressed
        ev = enqueue_sync_event(
            reset_database,
            event_type=EVENT_PRODUCT_EXPIRY_UPDATED,
            entity_type="consumer_product",
            entity_id="committed-id",
            scope="user",
            target_user_id=consumer["user"]["id"],
            payload={"product_id": "committed-id", "action": "created"},
        )
        committed_event_id = ev.id
        reset_database.commit()

        received = _drain_event(ws, EVENT_PRODUCT_EXPIRY_UPDATED)
        assert received["event_id"] == committed_event_id

        # Re-scheduling the exact same event_id must be deduped by the hub
        hub.schedule_publish(
            event_id=committed_event_id,
            event_type=EVENT_PRODUCT_EXPIRY_UPDATED,
            entity_type="consumer_product",
            entity_id="committed-id",
            scope="user",
            target_user_id=consumer["user"]["id"],
            payload={"product_id": "committed-id", "action": "created"},
            deduplicate=True,
        )
        ws.send_json({"event_type": "ping"})
        assert ws.receive_json()["event_type"] == "pong"


def test_payload_sanitizer_and_envelope_strip_sensitive_fields() -> None:
    dirty = {
        "deal_id": "d-1",
        "password_hash": "secret-hash",
        "access_token": "jwt-token",
        "fcm_token": "push-tok",
        "database_url": "postgresql://user:pass@host/db",
        "nested": {"purchase_price": "1.00", "safe_field": "ok"},
    }
    cleaned = sanitize_event_payload(dirty)
    assert cleaned == {"deal_id": "d-1", "nested": {"safe_field": "ok"}}

    env = build_event_envelope(
        event_type=EVENT_DEAL_UPDATED,
        entity_type="deal",
        entity_id="d-1",
        scope="marketplace",
        payload=dirty,
        sequence=5,
    )
    assert env["version"] == EVENT_SCHEMA_VERSION
    assert env["sequence"] == 5
    assert "password_hash" not in env["payload"]
    assert "database_url" not in env["payload"]
