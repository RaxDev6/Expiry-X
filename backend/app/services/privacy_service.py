"""Privacy, data export, active session management, and account deletion service."""
from datetime import datetime, timezone
from typing import Any

from sqlalchemy import select, update
from sqlalchemy.orm import Session

from app.core.exceptions import AppException, ForbiddenException, NotFoundException
from app.models.consumer import ConsumerPreference, ConsumerProduct, Favorite, NotificationPreference, RecentlyViewedDeal
from app.models.enums import AccountStatus, UserRole
from app.models.seller import Deal, Inventory, InventoryBatch, Order
from app.models.system import ActivityLog, Notification
from app.models.user import RefreshToken, User
from app.utils.time import utc_now


def list_active_sessions(db: Session, user: User) -> list[dict[str, Any]]:
    now = utc_now()
    rows = db.scalars(
        select(RefreshToken)
        .where(
            RefreshToken.user_id == user.id,
            RefreshToken.revoked_at.is_(None),
            RefreshToken.expires_at > now,
        )
        .order_by(RefreshToken.created_at.desc())
    ).all()
    return [
        {
            "id": r.id,
            "created_at": r.created_at.isoformat() if r.created_at else None,
            "expires_at": r.expires_at.isoformat() if r.expires_at else None,
        }
        for r in rows
    ]


def revoke_session(db: Session, user: User, session_id: str) -> None:
    token = db.scalar(
        select(RefreshToken).where(
            RefreshToken.id == session_id,
            RefreshToken.user_id == user.id,
        )
    )
    if token is None:
        raise NotFoundException("Session not found")
    if token.revoked_at is None:
        token.revoked_at = utc_now()
        db.commit()


def revoke_all_sessions(db: Session, user: User) -> int:
    result = db.execute(
        update(RefreshToken)
        .where(RefreshToken.user_id == user.id, RefreshToken.revoked_at.is_(None))
        .values(revoked_at=utc_now())
    )
    db.commit()
    return result.rowcount or 0


def export_user_data(db: Session, user: User) -> dict[str, Any]:
    """Export all user-owned records in a portable JSON structure (excluding secrets)."""
    notif_pref = db.scalar(select(NotificationPreference).where(NotificationPreference.user_id == user.id))
    cons_pref = db.scalar(select(ConsumerPreference).where(ConsumerPreference.user_id == user.id))
    notifications = db.scalars(
        select(Notification).where(Notification.user_id == user.id).order_by(Notification.created_at.desc())
    ).all()

    payload: dict[str, Any] = {
        "exported_at": datetime.now(timezone.utc).isoformat(),
        "account": {
            "id": user.id,
            "email": user.email,
            "phone": user.phone,
            "role": user.role.value,
            "status": user.status.value,
            "email_verified": user.email_verified,
            "auth_provider": user.auth_provider,
            "timezone": user.timezone,
            "created_at": user.created_at.isoformat() if user.created_at else None,
            "last_login_at": user.last_login_at.isoformat() if user.last_login_at else None,
        },
        "notification_preferences": (
            {
                "push_enabled": notif_pref.push_enabled,
                "reminder_days_csv": notif_pref.reminder_days_csv,
                "daily_digest_enabled": notif_pref.daily_digest_enabled,
                "deal_updates_enabled": notif_pref.deal_updates_enabled,
                "nearby_deals_enabled": notif_pref.nearby_deals_enabled,
                "saved_offer_alerts_enabled": notif_pref.saved_offer_alerts_enabled,
                "inventory_warnings_enabled": notif_pref.inventory_warnings_enabled,
                "deal_radius_km": notif_pref.deal_radius_km,
            }
            if notif_pref
            else None
        ),
        "notifications_count": len(notifications),
    }

    if user.role == UserRole.CONSUMER:
        cp = user.consumer_profile
        products = db.scalars(
            select(ConsumerProduct).where(ConsumerProduct.consumer_user_id == user.id)
        ).all()
        favorites = db.scalars(select(Favorite).where(Favorite.consumer_user_id == user.id)).all()
        viewed = db.scalars(
            select(RecentlyViewedDeal).where(RecentlyViewedDeal.consumer_user_id == user.id)
        ).all()
        orders = db.scalars(select(Order).where(Order.consumer_user_id == user.id)).all()
        payload["profile"] = (
            {"full_name": cp.full_name, "default_currency": cp.default_currency} if cp else None
        )
        payload["consumer_preferences"] = (
            {
                "preferred_category_ids_csv": cons_pref.preferred_category_ids_csv,
                "max_budget": str(cons_pref.max_budget) if cons_pref.max_budget is not None else None,
                "manual_location_name": cons_pref.manual_location_name,
                "search_radius_km": cons_pref.search_radius_km,
            }
            if cons_pref
            else None
        )
        payload["tracked_products"] = [
            {
                "id": p.id,
                "name": p.name,
                "brand": p.brand,
                "expiry_date": p.expiry_date.isoformat(),
                "quantity": str(p.quantity),
                "unit": p.unit,
                "outcome": p.outcome.value,
                "estimated_value": str(p.estimated_value) if p.estimated_value is not None else None,
            }
            for p in products
        ]
        payload["saved_deal_ids"] = [f.deal_id for f in favorites]
        payload["recently_viewed_deal_ids"] = [v.deal_id for v in viewed]
        payload["orders"] = [
            {
                "id": o.id,
                "item_name": o.item_name,
                "quantity": str(o.quantity),
                "total_price": str(o.total_price),
                "status": o.status.value,
                "created_at": o.created_at.isoformat() if o.created_at else None,
            }
            for o in orders
        ]
    elif user.role == UserRole.SELLER:
        sp = user.seller_profile
        invs = db.scalars(select(Inventory).where(Inventory.seller_user_id == user.id)).all()
        batches = db.scalars(select(InventoryBatch).where(InventoryBatch.seller_user_id == user.id)).all()
        deals = db.scalars(select(Deal).where(Deal.seller_user_id == user.id)).all()
        orders = db.scalars(select(Order).where(Order.seller_user_id == user.id)).all()
        payload["profile"] = (
            {
                "business_name": sp.business_name,
                "owner_name": sp.owner_name,
                "business_category": sp.business_category,
                "business_address": sp.business_address,
                "verification_status": sp.verification_status.value,
            }
            if sp
            else None
        )
        payload["inventory_items"] = [
            {"id": i.id, "name": i.name, "sku": i.sku, "unit": i.unit} for i in invs
        ]
        payload["inventory_batches"] = [
            {
                "id": b.id,
                "batch_number": b.batch_number,
                "expiry_date": b.expiry_date.isoformat(),
                "quantity": str(b.quantity),
                "selling_price": str(b.selling_price),
                "stock_status": b.stock_status.value,
            }
            for b in batches
        ]
        payload["deals"] = [
            {
                "id": d.id,
                "title": d.title,
                "discounted_price": str(d.discounted_price),
                "discount_percentage": str(d.discount_percentage),
                "status": d.status.value,
            }
            for d in deals
        ]
        payload["orders"] = [
            {
                "id": o.id,
                "item_name": o.item_name,
                "quantity": str(o.quantity),
                "total_price": str(o.total_price),
                "status": o.status.value,
            }
            for o in orders
        ]

    return payload


def delete_user_account(db: Session, user: User, confirmation: str) -> None:
    if confirmation.strip().upper() != "DELETE":
        raise AppException("Type DELETE to confirm permanent account deletion", status_code=400)
    if user.role == UserRole.ADMIN:
        raise ForbiddenException("Administrator accounts cannot be self-deleted via this endpoint")

    user_id = user.id
    # Audit log without PII
    db.add(
        ActivityLog(
            actor_user_id=None,
            action="account_deleted",
            entity_type="user",
            entity_id=user_id,
        )
    )
    # Revoke all tokens first, then delete user (FK cascades clean owned records)
    db.execute(
        update(RefreshToken)
        .where(RefreshToken.user_id == user_id, RefreshToken.revoked_at.is_(None))
        .values(revoked_at=utc_now())
    )
    db.delete(user)
    db.commit()
