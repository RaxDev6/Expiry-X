"""Phase 3 tests: Firebase Authentication, user sync, role selection, and RBAC."""
from unittest.mock import patch

from fastapi.security import HTTPAuthorizationCredentials
import pytest

from app.core.exceptions import UnauthorizedException
from app.core.permissions import get_firebase_user, verify_firebase_token
from tests.conftest import auth_header


def _claims(
    uid: str = "fb_phase3_uid_001",
    email: str = "phase3_user@expiryx.test",
    name: str = "Phase Three User",
    picture: str = "https://example.com/p3.png",
):
    return {
        "uid": uid,
        "email": email,
        "email_verified": True,
        "name": name,
        "picture": picture,
        "firebase": {"sign_in_provider": "google.com"},
    }


def test_firebase_valid_token_creates_new_user_with_role_selection(client):
    # Extra client-submitted role/firebase_uid MUST be ignored
    with patch(
        "app.services.auth_service.verify_firebase_id_token",
        return_value=_claims(),
    ):
        resp = client.post(
            "/api/v1/auth/firebase",
            json={
                "id_token": "x" * 30,
                "timezone": "Asia/Kolkata",
                "role": "seller",
                "firebase_uid": "spoofed-uid",
            },
        )
    assert resp.status_code == 200
    body = resp.json()
    assert body["needs_role_selection"] is True
    assert body["auth_state"] == "role_not_selected"
    assert body["user"]["firebase_uid"] == "fb_phase3_uid_001"
    assert body["user"]["email"] == "phase3_user@expiryx.test"
    assert body["user"]["display_name"] == "Phase Three User"
    assert body["user"]["avatar_url"] == "https://example.com/p3.png"
    assert body["user"]["role"] == "consumer"
    assert body["user"]["role_selected"] is False


def test_firebase_existing_user_retrieved_without_duplication(client):
    claims = _claims(uid="fb_returning_uid", email="returning@expiryx.test")
    with patch("app.services.auth_service.verify_firebase_id_token", return_value=claims):
        r1 = client.post("/api/v1/auth/firebase", json={"id_token": "t" * 30})
        assert r1.status_code == 200
        user_id = r1.json()["user"]["id"]

        # Select consumer role
        sel = client.post(
            "/api/v1/auth/role",
            headers=auth_header(r1.json()["access_token"]),
            json={"role": "consumer"},
        )
        assert sel.status_code == 200
        assert sel.json()["needs_role_selection"] is False

        # Re-authenticate with updated avatar
        updated_claims = _claims(
            uid="fb_returning_uid",
            email="returning@expiryx.test",
            picture="https://example.com/new-avatar.png",
        )
        with patch("app.services.auth_service.verify_firebase_id_token", return_value=updated_claims):
            r2 = client.post("/api/v1/auth/firebase", json={"id_token": "u" * 30})
        assert r2.status_code == 200
        assert r2.json()["user"]["id"] == user_id
        assert r2.json()["user"]["role"] == "consumer"
        assert r2.json()["user"]["avatar_url"] == "https://example.com/new-avatar.png"
        assert r2.json()["needs_role_selection"] is False


def test_firebase_invalid_expired_and_revoked_tokens(client):
    for exc, expected_code in (
        (
            UnauthorizedException("Invalid Firebase ID token", code="INVALID_FIREBASE_TOKEN"),
            "INVALID_FIREBASE_TOKEN",
        ),
        (
            UnauthorizedException("Firebase ID token has expired", code="FIREBASE_TOKEN_EXPIRED"),
            "FIREBASE_TOKEN_EXPIRED",
        ),
        (
            UnauthorizedException("Firebase session has been revoked", code="FIREBASE_TOKEN_REVOKED"),
            "FIREBASE_TOKEN_REVOKED",
        ),
    ):
        with patch("app.services.auth_service.verify_firebase_id_token", side_effect=exc):
            resp = client.post("/api/v1/auth/firebase", json={"id_token": "bad-token-" + "z" * 20})
        assert resp.status_code == 401
        assert resp.json()["error"]["code"] == expected_code


def test_role_authorization_and_prevent_unauthorized_role_changes(client):
    # Consumer sign-in & onboarding
    with patch(
        "app.services.auth_service.verify_firebase_id_token",
        return_value=_claims(uid="fb_consumer_uid", email="fb_consumer@expiryx.test"),
    ):
        c_login = client.post("/api/v1/auth/firebase", json={"id_token": "c" * 30}).json()

    c_role = client.post(
        "/api/v1/auth/role",
        headers=auth_header(c_login["access_token"]),
        json={"role": "consumer"},
    )
    assert c_role.status_code == 200
    c_token = c_role.json()["access_token"]

    # Consumer CAN access consumer endpoint, CANNOT access seller endpoint
    assert client.get("/api/v1/consumer/dashboard", headers=auth_header(c_token)).status_code == 200
    assert client.get("/api/v1/seller/dashboard", headers=auth_header(c_token)).status_code == 403

    # Consumer CANNOT escalate to Seller via /auth/role
    assert (
        client.post(
            "/api/v1/auth/role",
            headers=auth_header(c_token),
            json={"role": "seller"},
        ).status_code
        == 409
    )

    # Consumer CANNOT self-assign Admin via /auth/role or /profiles
    assert (
        client.post(
            "/api/v1/auth/role",
            headers=auth_header(c_token),
            json={"role": "admin"},
        ).status_code
        == 422
    )
    assert (
        client.post(
            "/api/v1/profiles",
            headers=auth_header(c_token),
            json={"role": "admin", "profile_name": "Evil Admin"},
        ).status_code
        in (403, 422)
    )

    # Seller sign-in & onboarding
    with patch(
        "app.services.auth_service.verify_firebase_id_token",
        return_value=_claims(uid="fb_seller_uid", email="fb_seller@expiryx.test"),
    ):
        s_login = client.post("/api/v1/auth/firebase", json={"id_token": "s" * 30}).json()

    s_role = client.post(
        "/api/v1/auth/role",
        headers=auth_header(s_login["access_token"]),
        json={"role": "seller"},
    )
    assert s_role.status_code == 200
    s_token = s_role.json()["access_token"]
    # Seller starts unverified (pending)
    assert s_role.json()["user"]["seller_profile"]["verification_status"] == "pending"

    # Seller CAN access seller endpoint, CANNOT access consumer endpoint
    assert client.get("/api/v1/seller/dashboard", headers=auth_header(s_token)).status_code == 200
    assert client.get("/api/v1/consumer/dashboard", headers=auth_header(s_token)).status_code == 403


def test_reusable_firebase_dependencies_reject_missing_token():
    with pytest.raises(UnauthorizedException) as exc_info:
        verify_firebase_token(credentials=None)
    assert exc_info.value.code == "MISSING_FIREBASE_TOKEN"


def test_reusable_firebase_user_dependency_resolves_synced_user(client):
    from tests.conftest import TestingSessionLocal

    claims = _claims(uid="fb_dep_uid", email="dep_user@expiryx.test")
    with patch("app.services.auth_service.verify_firebase_id_token", return_value=claims):
        client.post("/api/v1/auth/firebase", json={"id_token": "d" * 30})

    with TestingSessionLocal() as db:
        user = get_firebase_user(claims=claims, db=db)
        assert user.firebase_uid == "fb_dep_uid"
        assert user.email == "dep_user@expiryx.test"

        with pytest.raises(UnauthorizedException) as exc_info:
            get_firebase_user(claims=_claims(uid="unknown_uid"), db=db)
        assert exc_info.value.code == "USER_NOT_SYNCED"
