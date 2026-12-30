from datetime import datetime, timedelta, timezone

from app.services.notification_service import run_expiry_notification_scan
from tests.conftest import auth_header, register_consumer


def test_expiry_notifications_are_not_duplicated(client, reset_database):
    consumer = register_consumer(client)
    headers = auth_header(consumer["access_token"])
    today = datetime.now(timezone.utc).date()

    client.post(
        "/api/v1/consumer/products",
        headers=headers,
        json={
            "name": "Milk Carton",
            "expiry_date": (today + timedelta(days=3)).isoformat(),
            "quantity": 1,
            "unit": "L",
        },
    )

    first_run = run_expiry_notification_scan(reset_database)
    second_run = run_expiry_notification_scan(reset_database)

    assert first_run["consumer_notifications"] == 1
    assert second_run["consumer_notifications"] == 0

    notifs = client.get("/api/v1/notifications", headers=headers).json()
    assert notifs["total"] == 1
