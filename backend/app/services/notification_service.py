"""Notification generation, duplicate prevention, and preferences service."""
import json
import logging
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo

from sqlalchemy import func, select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.models.consumer import ConsumerProduct, Favorite, NotificationPreference
from app.models.enums import (
    ConsumerProductOutcome,
    DealStatus,
    NotificationType,
    StockStatus,
)
from app.models.seller import Deal, InventoryBatch
from app.models.system import BackgroundJobRun, DeviceToken, Notification, NotificationDelivery
from app.models.user import User
from app.schemas.admin import (
    DeviceTokenRegisterRequest,
    DeviceTokenResponse,
    NotificationPreferenceResponse,
    NotificationPreferenceUpdateRequest,
)
from app.utils.expiry import days_until_expiry
from app.utils.time import local_today, utc_now
from app.workers.fcm import send_push_with_status

logger = logging.getLogger(__name__)

DEFAULT_REMINDER_DAYS = [7, 3, 1, 0]


def parse_reminder_days(csv_value: str | None) -> list[int]:
    if not csv_value:
        return DEFAULT_REMINDER_DAYS.copy()
    parsed: set[int] = set()
    for part in csv_value.split(","):
        part = part.strip()
        if part.isdigit():
            val = int(part)
            if 0 <= val <= 90:
                parsed.add(val)
    return sorted(parsed, reverse=True) if parsed else DEFAULT_REMINDER_DAYS.copy()


def get_or_create_preferences(db: Session, user_id: str) -> NotificationPreference:
    pref = db.scalar(select(NotificationPreference).where(NotificationPreference.user_id == user_id))
    if pref is None:
        pref = NotificationPreference(
            user_id=user_id,
            push_enabled=True,
            reminder_days_csv="7,3,1,0",
            daily_digest_enabled=False,
            deal_updates_enabled=True,
        )
        db.add(pref)
        db.flush()
    return pref


def _pref_to_response(pref: NotificationPreference) -> NotificationPreferenceResponse:
    return NotificationPreferenceResponse(
        push_enabled=pref.push_enabled,
        reminder_days=parse_reminder_days(pref.reminder_days_csv),
        daily_digest_enabled=pref.daily_digest_enabled,
        deal_updates_enabled=pref.deal_updates_enabled,
        expiry_alerts_enabled=pref.expiry_alerts_enabled,
        low_stock_alerts_enabled=pref.low_stock_alerts_enabled,
        deal_alerts_enabled=pref.deal_alerts_enabled,
        promotional_enabled=pref.promotional_enabled,
        email_enabled=pref.email_enabled,
        quiet_hours_enabled=pref.quiet_hours_enabled,
        quiet_hours_start=pref.quiet_hours_start,
        quiet_hours_end=pref.quiet_hours_end,
    )


def get_preferences_response(db: Session, user_id: str) -> NotificationPreferenceResponse:
    pref = get_or_create_preferences(db, user_id)
    db.commit()
    return _pref_to_response(pref)


def update_preferences(
    db: Session, user_id: str, payload: NotificationPreferenceUpdateRequest
) -> NotificationPreferenceResponse:
    pref = get_or_create_preferences(db, user_id)
    if payload.push_enabled is not None:
        pref.push_enabled = payload.push_enabled
    if payload.reminder_days is not None:
        clean = sorted({d for d in payload.reminder_days if 0 <= d <= 90}, reverse=True)
        pref.reminder_days_csv = ",".join(str(d) for d in (clean or DEFAULT_REMINDER_DAYS))
    if payload.daily_digest_enabled is not None:
        pref.daily_digest_enabled = payload.daily_digest_enabled
    if payload.deal_updates_enabled is not None:
        pref.deal_updates_enabled = payload.deal_updates_enabled
    if payload.expiry_alerts_enabled is not None:
        pref.expiry_alerts_enabled = payload.expiry_alerts_enabled
    if payload.low_stock_alerts_enabled is not None:
        pref.low_stock_alerts_enabled = payload.low_stock_alerts_enabled
    if payload.deal_alerts_enabled is not None:
        pref.deal_alerts_enabled = payload.deal_alerts_enabled
    if payload.promotional_enabled is not None:
        pref.promotional_enabled = payload.promotional_enabled
    if payload.email_enabled is not None:
        pref.email_enabled = payload.email_enabled
    if payload.quiet_hours_enabled is not None:
        pref.quiet_hours_enabled = payload.quiet_hours_enabled
    if payload.quiet_hours_start is not None:
        pref.quiet_hours_start = payload.quiet_hours_start
    if payload.quiet_hours_end is not None:
        pref.quiet_hours_end = payload.quiet_hours_end
    db.commit()
    db.refresh(pref)
    return _pref_to_response(pref)


def is_in_quiet_hours(tz_name: str, pref: NotificationPreference, now_utc: datetime | None = None) -> bool:
    if not pref.quiet_hours_enabled:
        return False
    try:
        tz = ZoneInfo(tz_name or "UTC")
    except Exception:
        tz = ZoneInfo("UTC")
    local_now = (now_utc or utc_now()).astimezone(tz)
    cur_hm = local_now.strftime("%H:%M")
    start = pref.quiet_hours_start or "22:00"
    end = pref.quiet_hours_end or "07:00"
    if start == end:
        return False
    if start < end:
        return start <= cur_hm < end
    # Overnight window e.g. 22:00 -> 07:00
    return cur_hm >= start or cur_hm < end


def _mask_token(token: str) -> str:
    if len(token) <= 10:
        return "***"
    return f"{token[:6]}...{token[-4:]}"


def register_device_token(
    db: Session, user_id: str, payload: DeviceTokenRegisterRequest
) -> DeviceTokenResponse:
    now = utc_now()
    existing = db.scalar(select(DeviceToken).where(DeviceToken.token == payload.token))
    if existing is not None:
        existing.user_id = user_id
        existing.platform = payload.platform
        existing.device_label = payload.device_label
        existing.is_active = True
        existing.last_seen_at = now
        token_row = existing
    else:
        token_row = DeviceToken(
            user_id=user_id,
            token=payload.token,
            platform=payload.platform,
            device_label=payload.device_label,
            is_active=True,
            last_seen_at=now,
        )
        db.add(token_row)

    # Keep legacy single-token column in sync for backwards compatibility
    if payload.platform == "android":
        user = db.get(User, user_id)
        if user is not None:
            user.fcm_token = payload.token

    db.commit()
    db.refresh(token_row)
    return DeviceTokenResponse(
        id=token_row.id,
        platform=token_row.platform,
        device_label=token_row.device_label,
        masked_token=_mask_token(token_row.token),
        is_active=token_row.is_active,
        last_seen_at=token_row.last_seen_at,
    )


def unregister_device_token(db: Session, user_id: str, token: str) -> bool:
    row = db.scalar(
        select(DeviceToken).where(DeviceToken.user_id == user_id, DeviceToken.token == token)
    )
    if row is None:
        return False
    row.is_active = False
    user = db.get(User, user_id)
    if user is not None and user.fcm_token == token:
        user.fcm_token = None
    db.commit()
    return True


def list_user_devices(db: Session, user_id: str) -> list[DeviceTokenResponse]:
    rows = db.scalars(
        select(DeviceToken)
        .where(DeviceToken.user_id == user_id)
        .order_by(DeviceToken.last_seen_at.desc())
    ).all()
    return [
        DeviceTokenResponse(
            id=r.id,
            platform=r.platform,
            device_label=r.device_label,
            masked_token=_mask_token(r.token),
            is_active=r.is_active,
            last_seen_at=r.last_seen_at,
        )
        for r in rows
    ]


def create_notification(
    db: Session,
    *,
    user_id: str,
    notification_type: NotificationType,
    title: str,
    body: str,
    reference_type: str | None = None,
    reference_id: str | None = None,
    dedupe_key: str | None = None,
    send_push: bool = True,
) -> Notification | None:
    if dedupe_key:
        existing = db.scalar(select(Notification).where(Notification.dedupe_key == dedupe_key))
        if existing is not None:
            return None

    notif = Notification(
        user_id=user_id,
        type=notification_type,
        title=title[:160],
        body=body,
        reference_type=reference_type,
        reference_id=reference_id,
        dedupe_key=dedupe_key,
    )
    try:
        with db.begin_nested():
            db.add(notif)
            db.flush()
    except IntegrityError:
        return None

    if send_push:
        user = db.get(User, user_id)
        pref = get_or_create_preferences(db, user_id)
        if user and pref.push_enabled:
            active_devices = list(
                db.scalars(
                    select(DeviceToken).where(
                        DeviceToken.user_id == user_id,
                        DeviceToken.is_active.is_(True),
                    )
                ).all()
            )
            quiet = is_in_quiet_hours(user.timezone, pref)
            payload_data = {
                "notification_id": notif.id,
                "type": notification_type.value,
                "reference_type": reference_type or "",
                "reference_id": reference_id or "",
            }
            if active_devices:
                any_sent = False
                for dev in active_devices:
                    if quiet:
                        db.add(
                            NotificationDelivery(
                                notification_id=notif.id,
                                device_token_id=dev.id,
                                channel="push",
                                status="skipped_quiet_hours",
                                attempts=0,
                                next_retry_at=utc_now() + timedelta(minutes=30),
                            )
                        )
                        continue
                    delivered, err_code, err_msg = send_push_with_status(
                        dev.token, title=title, body=body, data=payload_data
                    )
                    if delivered:
                        any_sent = True
                        db.add(
                            NotificationDelivery(
                                notification_id=notif.id,
                                device_token_id=dev.id,
                                channel="push",
                                status="sent",
                                attempts=1,
                                sent_at=utc_now(),
                            )
                        )
                    elif err_code == "INVALID_TOKEN":
                        dev.is_active = False
                        db.add(
                            NotificationDelivery(
                                notification_id=notif.id,
                                device_token_id=dev.id,
                                channel="push",
                                status="invalid_token",
                                attempts=1,
                                last_error=err_msg,
                            )
                        )
                    elif err_code == "FCM_DISABLED":
                        db.add(
                            NotificationDelivery(
                                notification_id=notif.id,
                                device_token_id=dev.id,
                                channel="push",
                                status="pending_config",
                                attempts=0,
                                last_error=err_msg,
                            )
                        )
                    else:
                        db.add(
                            NotificationDelivery(
                                notification_id=notif.id,
                                device_token_id=dev.id,
                                channel="push",
                                status="failed",
                                attempts=1,
                                next_retry_at=utc_now() + timedelta(minutes=5),
                                last_error=err_msg,
                            )
                        )
                if any_sent:
                    notif.sent_push_at = utc_now()
            elif user.fcm_token and not quiet:
                delivered, _, _ = send_push_with_status(
                    user.fcm_token, title=title, body=body, data=payload_data
                )
                if delivered:
                    notif.sent_push_at = utc_now()
    return notif


def run_expiry_notification_scan(db: Session) -> dict[str, int]:
    """Scan active consumer products and seller batches, generating deduped reminders."""
    created_consumer = 0
    created_seller = 0
    deactivated_deals = 0
    now = utc_now()

    # 1. Consumer active products
    consumer_items = db.scalars(
        select(ConsumerProduct).where(ConsumerProduct.outcome == ConsumerProductOutcome.ACTIVE)
    ).all()
    user_cache: dict[str, tuple[User | None, list[int]]] = {}

    for item in consumer_items:
        uid = item.consumer_user_id
        if uid not in user_cache:
            u = db.get(User, uid)
            pref = get_or_create_preferences(db, uid)
            user_cache[uid] = (u, parse_reminder_days(pref.reminder_days_csv))
        user, reminder_days = user_cache[uid]
        today = local_today(user.timezone if user else "UTC")
        remaining = days_until_expiry(item.expiry_date, today)

        if remaining < 0:
            dedupe_key = f"consumer:{item.id}:expired:{item.expiry_date.isoformat()}"
            notif = create_notification(
                db,
                user_id=uid,
                notification_type=NotificationType.EXPIRED_ALERT,
                title=f"{item.name} has expired",
                body=f"Your product '{item.name}' expired on {item.expiry_date.isoformat()}. Please check and dispose safely.",
                reference_type="consumer_product",
                reference_id=item.id,
                dedupe_key=dedupe_key,
            )
            if notif:
                created_consumer += 1
        elif remaining in reminder_days:
            label = "today" if remaining == 0 else f"in {remaining} day{'s' if remaining != 1 else ''}"
            dedupe_key = f"consumer:{item.id}:rem:{remaining}:{item.expiry_date.isoformat()}"
            notif = create_notification(
                db,
                user_id=uid,
                notification_type=NotificationType.EXPIRY_REMINDER,
                title=f"{item.name} expires {label}",
                body=f"Use '{item.name}' before {item.expiry_date.isoformat()} to avoid wastage.",
                reference_type="consumer_product",
                reference_id=item.id,
                dedupe_key=dedupe_key,
            )
            if notif:
                created_consumer += 1

    # 2. Seller batches with remaining quantity
    batches = db.scalars(
        select(InventoryBatch).where(
            InventoryBatch.quantity > 0,
            InventoryBatch.stock_status != StockStatus.REMOVED,
        )
    ).all()

    for batch in batches:
        uid = batch.seller_user_id
        if uid not in user_cache:
            u = db.get(User, uid)
            pref = get_or_create_preferences(db, uid)
            user_cache[uid] = (u, parse_reminder_days(pref.reminder_days_csv))
        user, reminder_days = user_cache[uid]
        today = local_today(user.timezone if user else "UTC")
        remaining = days_until_expiry(batch.expiry_date, today)
        inv_name = batch.inventory.name if batch.inventory else "Inventory Item"

        if remaining < 0:
            batch.stock_status = StockStatus.EXPIRED
            dedupe_key = f"seller_batch:{batch.id}:expired:{batch.expiry_date.isoformat()}"
            notif = create_notification(
                db,
                user_id=uid,
                notification_type=NotificationType.EXPIRED_ALERT,
                title=f"Batch {batch.batch_number} expired",
                body=f"Batch '{batch.batch_number}' of {inv_name} ({batch.quantity} left) expired on {batch.expiry_date.isoformat()}.",
                reference_type="inventory_batch",
                reference_id=batch.id,
                dedupe_key=dedupe_key,
            )
            if notif:
                created_seller += 1
        elif remaining in reminder_days or remaining == 30:
            label = "today" if remaining == 0 else f"in {remaining} day{'s' if remaining != 1 else ''}"
            dedupe_key = f"seller_batch:{batch.id}:rem:{remaining}:{batch.expiry_date.isoformat()}"
            notif = create_notification(
                db,
                user_id=uid,
                notification_type=NotificationType.EXPIRY_REMINDER,
                title=f"{inv_name} batch expires {label}",
                body=f"Batch '{batch.batch_number}' has {batch.quantity} units expiring on {batch.expiry_date.isoformat()}. Consider a near-expiry discount.",
                reference_type="inventory_batch",
                reference_id=batch.id,
                dedupe_key=dedupe_key,
            )
            if notif:
                created_seller += 1

        # Low-stock alert for active non-expired batches
        threshold = batch.inventory.low_stock_threshold if batch.inventory else 0
        if remaining >= 0 and batch.quantity > 0 and batch.quantity <= threshold:
            dedupe_key = f"seller_batch:{batch.id}:low_stock:{today.isoformat()}"
            notif = create_notification(
                db,
                user_id=uid,
                notification_type=NotificationType.SYSTEM,
                title=f"Low stock: {inv_name}",
                body=f"Batch '{batch.batch_number}' has only {batch.quantity} units remaining (threshold: {threshold}).",
                reference_type="inventory_batch",
                reference_id=batch.id,
                dedupe_key=dedupe_key,
            )
            if notif:
                created_seller += 1

    # 3. Auto-deactivate invalid/expired/sold-out deals
    active_deals = db.scalars(select(Deal).where(Deal.status == DealStatus.ACTIVE)).all()
    today_utc = local_today("UTC")
    for deal in active_deals:
        reason = None
        new_status = None
        if deal.expiry_date < today_utc:
            new_status = DealStatus.EXPIRED
            reason = "Batch has expired"
        elif deal.valid_until and deal.valid_until.replace(tzinfo=now.tzinfo) <= now if deal.valid_until.tzinfo is None else deal.valid_until <= now:
            new_status = DealStatus.EXPIRED
            reason = "Listing validity window ended"
        elif deal.available_quantity <= 0 or (deal.batch and deal.batch.quantity <= 0):
            new_status = DealStatus.SOLD_OUT
            reason = "Available quantity reached zero"
        elif deal.batch and deal.batch.stock_status in (StockStatus.EXPIRED, StockStatus.REMOVED):
            new_status = DealStatus.EXPIRED
            reason = "Underlying batch is expired or removed"

        if new_status is not None:
            deal.status = new_status
            deal.deactivation_reason = reason
            deactivated_deals += 1
            create_notification(
                db,
                user_id=deal.seller_user_id,
                notification_type=NotificationType.DEAL_DEACTIVATED,
                title=f"Deal deactivated: {deal.title}",
                body=f"Your deal '{deal.title}' was automatically deactivated ({reason}).",
                reference_type="deal",
                reference_id=deal.id,
                dedupe_key=f"deal:{deal.id}:deactivated:{new_status.value}",
            )
        else:
            # Offer expiring within 24 hours reminder
            valid_until_aware = (
                deal.valid_until.replace(tzinfo=now.tzinfo)
                if deal.valid_until and deal.valid_until.tzinfo is None
                else deal.valid_until
            )
            if valid_until_aware and valid_until_aware <= now + timedelta(hours=24):
                notif = create_notification(
                    db,
                    user_id=deal.seller_user_id,
                    notification_type=NotificationType.EXPIRY_REMINDER,
                    title=f"Offer expiring soon: {deal.title}",
                    body=f"Your discounted offer '{deal.title}' ends within 24 hours. Extend validity or adjust quantity if needed.",
                    reference_type="deal",
                    reference_id=deal.id,
                    dedupe_key=f"deal:{deal.id}:expiring_24h:{valid_until_aware.date().isoformat()}",
                )
                if notif:
                    created_seller += 1

    # 4. Saved (favorited) deals approaching expiration within 24 hours for consumers
    favorites = db.scalars(select(Favorite)).all()
    for fav in favorites:
        deal = fav.deal
        if deal is None or deal.status != DealStatus.ACTIVE:
            continue
        pref = get_or_create_preferences(db, fav.consumer_user_id)
        if not pref.deal_alerts_enabled:
            continue
        valid_until_aware = (
            deal.valid_until.replace(tzinfo=now.tzinfo)
            if deal.valid_until and deal.valid_until.tzinfo is None
            else deal.valid_until
        )
        if valid_until_aware and now < valid_until_aware <= now + timedelta(hours=24):
            notif = create_notification(
                db,
                user_id=fav.consumer_user_id,
                notification_type=NotificationType.EXPIRY_REMINDER,
                title=f"Saved deal ending soon: {deal.title}",
                body=f"Your saved deal '{deal.title}' ends within 24 hours.",
                reference_type="deal",
                reference_id=deal.id,
                dedupe_key=f"fav_deal:{fav.consumer_user_id}:{deal.id}:ending_24h:{valid_until_aware.date().isoformat()}",
            )
            if notif:
                created_consumer += 1

    db.commit()
    return {
        "consumer_notifications": created_consumer,
        "seller_notifications": created_seller,
        "deactivated_deals": deactivated_deals,
    }


def retry_failed_deliveries(db: Session, batch_size: int = 100) -> dict[str, int]:
    """Retry due failed or quiet-hours-deferred push deliveries with exponential backoff."""
    now = utc_now()
    due = list(
        db.scalars(
            select(NotificationDelivery)
            .where(
                NotificationDelivery.status.in_(("failed", "skipped_quiet_hours")),
                NotificationDelivery.attempts < NotificationDelivery.max_attempts,
                NotificationDelivery.next_retry_at.is_not(None),
                NotificationDelivery.next_retry_at <= now,
            )
            .order_by(NotificationDelivery.next_retry_at.asc())
            .limit(batch_size)
        ).all()
    )
    sent = 0
    retried_failed = 0
    deferred = 0
    invalidated = 0

    for delivery in due:
        notif = db.get(Notification, delivery.notification_id)
        dev = db.get(DeviceToken, delivery.device_token_id) if delivery.device_token_id else None
        if notif is None or dev is None or not dev.is_active:
            delivery.status = "invalid_token"
            delivery.next_retry_at = None
            invalidated += 1
            continue

        user = db.get(User, notif.user_id)
        pref = get_or_create_preferences(db, notif.user_id)
        if not pref.push_enabled:
            delivery.status = "cancelled"
            delivery.next_retry_at = None
            continue
        if user and is_in_quiet_hours(user.timezone, pref, now):
            delivery.next_retry_at = now + timedelta(minutes=30)
            deferred += 1
            continue

        payload_data = {
            "notification_id": notif.id,
            "type": notif.type.value,
            "reference_type": notif.reference_type or "",
            "reference_id": notif.reference_id or "",
        }
        delivered, err_code, err_msg = send_push_with_status(
            dev.token, title=notif.title, body=notif.body, data=payload_data
        )
        delivery.attempts += 1
        if delivered:
            delivery.status = "sent"
            delivery.sent_at = utc_now()
            delivery.next_retry_at = None
            delivery.last_error = None
            if notif.sent_push_at is None:
                notif.sent_push_at = delivery.sent_at
            sent += 1
        elif err_code == "INVALID_TOKEN":
            dev.is_active = False
            delivery.status = "invalid_token"
            delivery.next_retry_at = None
            delivery.last_error = err_msg
            invalidated += 1
        else:
            backoff_minutes = min(60, 5 * (2 ** (delivery.attempts - 1)))
            delivery.status = "failed"
            delivery.last_error = err_msg
            delivery.next_retry_at = (
                now + timedelta(minutes=backoff_minutes)
                if delivery.attempts < delivery.max_attempts
                else None
            )
            retried_failed += 1

    db.commit()
    return {
        "processed": len(due),
        "sent": sent,
        "failed": retried_failed,
        "deferred_quiet_hours": deferred,
        "invalidated": invalidated,
    }


def list_job_runs(db: Session, limit: int = 50) -> list[BackgroundJobRun]:
    return list(
        db.scalars(
            select(BackgroundJobRun)
            .order_by(BackgroundJobRun.started_at.desc())
            .limit(limit)
        ).all()
    )


def record_job_run(
    db: Session,
    job_name: str,
    status: str,
    started_at: datetime,
    summary: dict | None = None,
    error_message: str | None = None,
) -> BackgroundJobRun:
    run = BackgroundJobRun(
        job_name=job_name,
        status=status,
        started_at=started_at,
        finished_at=utc_now(),
        summary_json=json.dumps(summary) if summary is not None else None,
        error_message=error_message[:1000] if error_message else None,
    )
    db.add(run)
    db.commit()
    return run


def list_notifications(
    db: Session,
    user_id: str,
    page: int = 1,
    page_size: int = 20,
    unread_only: bool = False,
    notification_type: NotificationType | None = None,
) -> tuple[list[Notification], int]:
    query = select(Notification).where(Notification.user_id == user_id)
    count_query = select(func.count(Notification.id)).where(Notification.user_id == user_id)
    if unread_only:
        query = query.where(Notification.is_read.is_(False))
        count_query = count_query.where(Notification.is_read.is_(False))
    if notification_type is not None:
        query = query.where(Notification.type == notification_type)
        count_query = count_query.where(Notification.type == notification_type)
    total = db.scalar(count_query) or 0
    items = db.scalars(
        query.order_by(Notification.created_at.desc())
        .offset((page - 1) * page_size)
        .limit(page_size)
    ).all()
    return list(items), total


def unread_count(db: Session, user_id: str) -> int:
    return (
        db.scalar(
            select(func.count(Notification.id)).where(
                Notification.user_id == user_id, Notification.is_read.is_(False)
            )
        )
        or 0
    )


def mark_read(db: Session, user_id: str, notification_id: str) -> Notification | None:
    notif = db.scalar(
        select(Notification).where(
            Notification.id == notification_id, Notification.user_id == user_id
        )
    )
    if notif is None:
        return None
    if not notif.is_read:
        notif.is_read = True
        notif.read_at = utc_now()
        db.commit()
        db.refresh(notif)
    return notif


def mark_all_read(db: Session, user_id: str) -> int:
    result = db.execute(
        update(Notification)
        .where(Notification.user_id == user_id, Notification.is_read.is_(False))
        .values(is_read=True, read_at=utc_now())
    )
    db.commit()
    return result.rowcount or 0
