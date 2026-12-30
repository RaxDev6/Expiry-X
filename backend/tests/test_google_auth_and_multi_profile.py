from unittest.mock import patch

from tests.conftest import auth_header, register_consumer


def _fake_fb_claims(uid: str = "fb_uid_123", email: str = "google_user@expiryx.test"):
    return {
        "uid": uid,
        "email": email,
        "name": "Alex Google",
        "picture": "https://example.com/avatar.png",
        "email_verified": True,
    }


def test_google_firebase_auth_and_returning_user_no_duplicates(client):
    with patch("app.services.auth_service.verify_firebase_id_token", return_value=_fake_fb_claims()):
        first = client.post("/api/v1/auth/google", json={"id_token": "fake-firebase-id-token-1"})
        assert first.status_code == 200
        body1 = first.json()
        assert body1["auth_state"] == "role_not_selected"
        user_id = body1["user"]["id"]

        # Create Consumer profile under same Google identity
        c_prof = client.post(
            "/api/v1/profiles",
            headers=auth_header(body1["access_token"]),
            json={"role": "consumer", "profile_name": "Alex Home"},
        )
        assert c_prof.status_code == 201
        c_token = c_prof.json()["access_token"]

        # Add Seller profile under the SAME Google identity (no re-auth)
        s_prof = client.post(
            "/api/v1/profiles",
            headers=auth_header(c_token),
            json={
                "role": "seller",
                "profile_name": "Alex Market",
                "business_name": "Alex Fresh Market",
                "owner_name": "Alex Google",
                "business_category": "Grocery",
                "business_address": "42 Oak Street",
            },
        )
        assert s_prof.status_code == 201
        assert len(s_prof.json()["profiles"]) == 2

        # Simulate reinstall / returning user Google Sign-In
        second = client.post("/api/v1/auth/google", json={"id_token": "fake-firebase-id-token-2"})
        assert second.status_code == 200
        body2 = second.json()
        assert body2["user"]["id"] == user_id
        assert body2["auth_state"] == "multiple_profiles"
        assert len(body2["profiles"]) == 2

        # Switching profiles preserves both and updates role
        consumer_profile_id = next(p["id"] for p in body2["profiles"] if p["role"] == "consumer")
        switched = client.post(
            f"/api/v1/profiles/{consumer_profile_id}/switch",
            headers=auth_header(body2["access_token"]),
        )
        assert switched.status_code == 200
        assert switched.json()["user"]["role"] == "consumer"
        assert len(switched.json()["profiles"]) == 2


def test_profile_ownership_isolation(client):
    other = register_consumer(client, email="other_user@expiryx.test")
    other_headers = auth_header(other["access_token"])

    with patch(
        "app.services.auth_service.verify_firebase_id_token",
        return_value=_fake_fb_claims(uid="fb_uid_owner", email="owner@expiryx.test"),
    ):
        owner_login = client.post("/api/v1/auth/google", json={"id_token": "token-owner"}).json()
        created = client.post(
            "/api/v1/profiles",
            headers=auth_header(owner_login["access_token"]),
            json={"role": "consumer", "profile_name": "Private Profile"},
        ).json()
        target_profile_id = created["active_profile_id"]

    # Another user MUST NOT switch, edit, or delete owner's profile
    assert (
        client.post(f"/api/v1/profiles/{target_profile_id}/switch", headers=other_headers).status_code
        == 404
    )
    assert (
        client.put(
            f"/api/v1/profiles/{target_profile_id}",
            headers=other_headers,
            json={"profile_name": "Hacked"},
        ).status_code
        == 404
    )
    assert (
        client.delete(f"/api/v1/profiles/{target_profile_id}", headers=other_headers).status_code
        == 404
    )
