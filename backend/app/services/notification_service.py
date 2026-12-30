"""Notification generation, duplicate prevention, and preferences service."""
import logging
from datetime import timedelta

from sqlalchemy import func, select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session, selectinload

from app.core.realtime import (
    EVENT_DEAL_UPDATED,
    EVENT_NOTIFICATION_CREATED,
    enqueue_sync_event,
)
from app.models.consumer import ConsumerProduct, Favorite, NotificationPreference
from app.models.enums import (
    ConsumerProductOutcome,
    DealStatus,
    NotificationType,
    StockStatus,
)
from app.models.seller import Deal, InventoryBatch
from app.models.system import Notification
from app.models.user import User
from app.schemas.admin import NotificationPreferenceResponse, NotificationPreferenceUpdateRequest
from app.utils.expiry import days_until_expiry
from app.utils.time import local_today, utc_now
from app.workers.fcm import send_push_notification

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
            nearby_deals_enabled=True,
            saved_offer_alerts_enabled=True,
            inventory_warnings_enabled=True,
            deal_radius_km=10.0,
        )
        db.add(pref)
        db.flush()
    return pref


def get_preferences_response(db: Session, user_id: str) -> NotificationPreferenceResponse:
    pref = get_or_create_preferences(db, user_id)
    db.commit()
    return NotificationPreferenceResponse(
        push_enabled=pref.push_enabled,
        reminder_days=parse_reminder_days(pref.reminder_days_csv),
        daily_digest_enabled=pref.daily_digest_enabled,
        deal_updates_enabled=pref.deal_updates_enabled,
        nearby_deals_enabled=pref.nearby_deals_enabled,
        saved_offer_alerts_enabled=pref.saved_offer_alerts_enabled,
        inventory_warnings_enabled=pref.inventory_warnings_enabled,
        deal_radius_km=pref.deal_radius_km,
    )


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
    if payload.nearby_deals_enabled is not None:
        pref.nearby_deals_enabled = payload.nearby_deals_enabled
    if payload.saved_offer_alerts_enabled is not None:
        pref.saved_offer_alerts_enabled = payload.saved_offer_alerts_enabled
    if payload.inventory_warnings_enabled is not None:
        pref.inventory_warnings_enabled = payload.inventory_warnings_enabled
    if payload.deal_radius_km is not None:
        pref.deal_radius_km = payload.deal_radius_km
    db.commit()
    db.refresh(pref)
    return NotificationPreferenceResponse(
        push_enabled=pref.push_enabled,
        reminder_days=parse_reminder_days(pref.reminder_days_csv),
        daily_digest_enabled=pref.daily_digest_enabled,
        deal_updates_enabled=pref.deal_updates_enabled,
        nearby_deals_enabled=pref.nearby_deals_enabled,
        saved_offer_alerts_enabled=pref.saved_offer_alerts_enabled,
        inventory_warnings_enabled=pref.inventory_warnings_enabled,
        deal_radius_km=pref.deal_radius_km,
    )


def _should_send_push(pref: NotificationPreference, notification_type: NotificationType) -> bool:
    if not pref.push_enabled:
        return False
    if notification_type == NotificationType.NEW_NEARBY_DEAL:
        return pref.nearby_deals_enabled and pref.deal_updates_enabled
    if notification_type in (NotificationType.SAVED_OFFER_UPDATE, NotificationType.OFFER_EXPIRING):
        return pref.saved_offer_alerts_enabled and pref.deal_updates_enabled
    if notification_type == NotificationType.DEAL_DEACTIVATED:
        return pref.deal_updates_enabled
    if notification_type in (NotificationType.INVENTORY_WARNING, NotificationType.SELLER_EXPIRY_ALERT):
        return pref.inventory_warnings_enabled
    return True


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
        if user and user.fcm_token and _should_send_push(pref, notification_type):
            delivered = send_push_notification(
                user.fcm_token,
                title=title,
                body=body,
                data={
                    "notification_id": notif.id,
                    "type": notification_type.value,
                    "reference_type": reference_type or "",
                    "reference_id": reference_id or "",
                },
            )
            if delivered:
                notif.sent_push_at = utc_now()
    enqueue_sync_event(
        db,
        event_type=EVENT_NOTIFICATION_CREATED,
        entity_type="notification",
        entity_id=notif.id,
        scope="user",
        target_user_id=user_id,
        payload={
            "notification_id": notif.id,
            "type": notification_type.value,
            "title": notif.title,
            "reference_type": reference_type,
            "reference_id": reference_id,
        },
    )
    return notif


def run_expiry_notification_scan(db: Session) -> dict[str, int]:
    """Scan active consumer products and seller batches, generating deduped, timezone-aware reminders."""
    created_consumer = 0
    created_seller = 0
    deactivated_deals = 0
    digest_notifications = 0
    now = utc_now()

    # 1. Consumer active products
    consumer_items = db.scalars(
        select(ConsumerProduct).where(ConsumerProduct.outcome == ConsumerProductOutcome.ACTIVE)
    ).all()
    user_cache: dict[str, tuple[User | None, NotificationPreference, list[int]]] = {}
    consumer_upcoming_7d: dict[str, list[ConsumerProduct]] = {}

    for item in consumer_items:
        uid = item.consumer_user_id
        if uid not in user_cache:
            u = db.get(User, uid)
            pref = get_or_create_preferences(db, uid)
            user_cache[uid] = (u, pref, parse_reminder_days(pref.reminder_days_csv))
        user, pref, reminder_days = user_cache[uid]
        today = local_today(user.timezone if user else "UTC")
        remaining = days_until_expiry(item.expiry_date, today)

        if 0 <= remaining <= 7:
            consumer_upcoming_7d.setdefault(uid, []).append(item)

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
        select(InventoryBatch)
        .options(selectinload(InventoryBatch.inventory))
        .where(
            InventoryBatch.quantity > 0,
            InventoryBatch.stock_status != StockStatus.REMOVED,
        )
    ).all()
    seller_upcoming_7d: dict[str, int] = {}
    seller_low_stock: dict[str, int] = {}

    for batch in batches:
        uid = batch.seller_user_id
        if uid not in user_cache:
            u = db.get(User, uid)
            pref = get_or_create_preferences(db, uid)
            user_cache[uid] = (u, pref, parse_reminder_days(pref.reminder_days_csv))
        user, pref, reminder_days = user_cache[uid]
        today = local_today(user.timezone if user else "UTC")
        remaining = days_until_expiry(batch.expiry_date, today)
        inv_name = batch.inventory.name if batch.inventory else "Inventory Item"

        if 0 <= remaining <= 7:
            seller_upcoming_7d[uid] = seller_upcoming_7d.get(uid, 0) + 1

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
        elif remaining in reminder_days:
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

        # Low-stock alert for active non-expired batches (respects seller preference)
        threshold = batch.inventory.low_stock_threshold if batch.inventory else 0
        if remaining >= 0 and batch.quantity > 0 and batch.quantity <= threshold:
            seller_low_stock[uid] = seller_low_stock.get(uid, 0) + 1
            if pref.inventory_warnings_enabled:
                dedupe_key = f"seller_batch:{batch.id}:low_stock:{today.isoformat()}"
                notif = create_notification(
                    db,
                    user_id=uid,
                    notification_type=NotificationType.INVENTORY_WARNING,
                    title=f"Low stock: {inv_name}",
                    body=f"Batch '{batch.batch_number}' has only {batch.quantity} units remaining (threshold: {threshold}).",
                    reference_type="inventory_batch",
                    reference_id=batch.id,
                    dedupe_key=dedupe_key,
                )
                if notif:
                    created_seller += 1

    # 3. Auto-deactivate invalid/expired/sold-out deals (timezone-aware per seller)
    active_deals = db.scalars(
        select(Deal).options(selectinload(Deal.batch)).where(Deal.status == DealStatus.ACTIVE)
    ).all()
    for deal in active_deals:
        seller_uid = deal.seller_user_id
        if seller_uid not in user_cache:
            u = db.get(User, seller_uid)
            pref = get_or_create_preferences(db, seller_uid)
            user_cache[seller_uid] = (u, pref, parse_reminder_days(pref.reminder_days_csv))
        seller_user, seller_pref, _ = user_cache[seller_uid]
        seller_today = local_today(seller_user.timezone if seller_user else "UTC")

        reason = None
        new_status = None
        if deal.expiry_date < seller_today:
            new_status = DealStatus.EXPIRED
            reason = "Batch has expired"
        elif deal.valid_until and (
            deal.valid_until.replace(tzinfo=now.tzinfo) <= now
            if deal.valid_until.tzinfo is None
            else deal.valid_until <= now
        ):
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
            if seller_pref.deal_updates_enabled:
                create_notification(
                    db,
                    user_id=seller_uid,
                    notification_type=NotificationType.DEAL_DEACTIVATED,
                    title=f"Deal deactivated: {deal.title}",
                    body=f"Your deal '{deal.title}' was automatically deactivated ({reason}).",
                    reference_type="deal",
                    reference_id=deal.id,
                    dedupe_key=f"deal:{deal.id}:deactivated:{new_status.value}",
                )
            enqueue_sync_event(
                db,
                event_type=EVENT_DEAL_UPDATED,
                entity_type="deal",
                entity_id=deal.id,
                scope="marketplace",
                payload={
                    "deal_id": deal.id,
                    "status": new_status.value,
                    "reason": reason,
                    "action": "deactivated",
                },
            )
        else:
            # Saved offer expiration reminder when valid_until is within 24 hours
            vu = (
                deal.valid_until.replace(tzinfo=now.tzinfo)
                if (deal.valid_until and deal.valid_until.tzinfo is None)
                else deal.valid_until
            )
            if vu and timedelta(0) < (vu - now) <= timedelta(hours=24):
                fav_user_ids = db.scalars(
                    select(Favorite.consumer_user_id).where(Favorite.deal_id == deal.id)
                ).all()
                for fav_uid in set(fav_user_ids):
                    pref = get_or_create_preferences(db, fav_uid)
                    if not (pref.saved_offer_alerts_enabled and pref.deal_updates_enabled):
                        continue
                    create_notification(
                        db,
                        user_id=fav_uid,
                        notification_type=NotificationType.OFFER_EXPIRING,
                        title=f"Saved offer ending soon: {deal.title}",
                        body=f"Your saved {int(deal.discount_percentage)}% off deal expires within 24 hours.",
                        reference_type="deal",
                        reference_id=deal.id,
                        dedupe_key=f"offer_expiring:{deal.id}:user:{fav_uid}",
                    )

    # 4. Seller critical expiry warnings for batches lacking an active deal
    active_batch_ids = {d.batch_id for d in active_deals if d.status == DealStatus.ACTIVE}
    for batch in batches:
        uid = batch.seller_user_id
        user, pref, _ = user_cache[uid]
        if not pref.inventory_warnings_enabled:
            continue
        today = local_today(user.timezone if user else "UTC")
        rem = days_until_expiry(batch.expiry_date, today)
        inv_name = batch.inventory.name if batch.inventory else "Inventory Item"
        if 0 <= rem <= 3 and batch.id not in active_batch_ids:
            create_notification(
                db,
                user_id=uid,
                notification_type=NotificationType.SELLER_EXPIRY_ALERT,
                title=f"Urgent: {inv_name} expires in {rem} day(s)",
                body=f"Batch '{batch.batch_number}' has {batch.quantity} units with no active discount offer.",
                reference_type="inventory_batch",
                reference_id=batch.id,
                dedupe_key=f"seller_urgent_no_deal:{batch.id}:{today.isoformat()}",
            )

    # 5. Optional timezone-aware daily digest (deduped once per local day)
    for uid, (user, pref, _) in user_cache.items():
        if not pref.daily_digest_enabled:
            continue
        today = local_today(user.timezone if user else "UTC")
        expiring_items = consumer_upcoming_7d.get(uid, [])
        exp_batches = seller_upcoming_7d.get(uid, 0)
        low_stock = seller_low_stock.get(uid, 0)
        if expiring_items:
            names = ", ".join(i.name for i in expiring_items[:3])
            extra = f" and {len(expiring_items) - 3} more" if len(expiring_items) > 3 else ""
            notif = create_notification(
                db,
                user_id=uid,
                notification_type=NotificationType.EXPIRY_REMINDER,
                title=f"Daily pantry digest: {len(expiring_items)} expiring soon",
                body=f"Within 7 days: {names}{extra}.",
                reference_type="consumer_digest",
                reference_id=today.isoformat(),
                dedupe_key=f"digest:consumer:{uid}:{today.isoformat()}",
            )
            if notif:
                digest_notifications += 1
        elif exp_batches > 0 or low_stock > 0:
            notif = create_notification(
                db,
                user_id=uid,
                notification_type=NotificationType.INVENTORY_WARNING,
                title=f"Daily store digest: {exp_batches} expiring, {low_stock} low stock",
                body=f"{exp_batches} batch(es) expire within 7 days and {low_stock} batch(es) are at or below stock threshold.",
                reference_type="seller_digest",
                reference_id=today.isoformat(),
                dedupe_key=f"digest:seller:{uid}:{today.isoformat()}",
            )
            if notif:
                digest_notifications += 1

    db.commit()
    return {
        "consumer_notifications": created_consumer,
        "seller_notifications": created_seller,
        "deactivated_deals": deactivated_deals,
        "digest_notifications": digest_notifications,
    }


def list_notifications(
    db: Session, user_id: str, page: int = 1, page_size: int = 20, unread_only: bool = False
) -> tuple[list[Notification], int]:
    query = select(Notification).where(Notification.user_id == user_id)
    count_query = select(func.count(Notification.id)).where(Notification.user_id == user_id)
    if unread_only:
        query = query.where(Notification.is_read.is_(False))
        count_query = count_query.where(Notification.is_read.is_(False))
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
