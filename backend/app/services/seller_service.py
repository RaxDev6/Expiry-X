"""Seller dashboard, batch-based inventory, expiry buckets, deals, and analytics service."""
from collections import defaultdict
from datetime import date
from decimal import Decimal
import math

from sqlalchemy import func, or_, select
from sqlalchemy.orm import Session

from app.core.exceptions import AppException, ConflictException, ForbiddenException, NotFoundException
from app.core.websocket import realtime_hub
from app.models.catalog import ProductCategory
from app.models.consumer import ConsumerPreference, Favorite
from app.models.enums import (
    BatchEventType,
    DealStatus,
    ExpiryStatus,
    NotificationType,
    OrderStatus,
    StockStatus,
    VerificationStatus,
)
from app.models.seller import Deal, Inventory, InventoryActivityLog, InventoryBatch, Order
from app.models.system import AppConfig
from app.models.user import SellerProfile, User
from app.schemas.common import CategoryResponse, PaginatedResponse
from app.schemas.seller import (
    BatchActionRequest,
    DealCreateRequest,
    DealResponse,
    DealUpdateRequest,
    InventoryActivityResponse,
    InventoryBatchCreateRequest,
    InventoryBatchResponse,
    InventoryBatchUpdateRequest,
    InventoryCreateRequest,
    InventoryResponse,
    InventoryUpdateRequest,
    SellerAnalyticsResponse,
    SellerCategoryValuePoint,
    SellerDashboardResponse,
    SellerExpiryBucketsResponse,
    SellerMonthlySalePoint,
)
from app.services.intelligence_service import (
    build_discount_recommendation,
    check_batch_sale_safety,
    classify_risk_level,
    get_policy_for_category,
    load_policy_map,
)
from app.services.notification_service import create_notification, get_or_create_preferences
from app.utils.expiry import (
    calculate_discounted_price,
    compute_expiry_status,
    days_until_expiry,
)
from app.utils.geo import haversine_km
from app.utils.time import ensure_utc, local_today, utc_now


def _resolve_category_id(
    db: Session, category_id: str | None, category_name: str | None
) -> str | None:
    if category_id:
        cat = db.get(ProductCategory, category_id)
        if cat is None:
            raise AppException("Selected category does not exist", status_code=400)
        return cat.id
    if category_name:
        name = category_name.strip()
        cat = db.scalar(
            select(ProductCategory).where(
                or_(
                    func.lower(ProductCategory.name) == name.lower(),
                    func.lower(ProductCategory.slug) == name.lower().replace(" ", "-"),
                )
            )
        )
        if cat:
            return cat.id
    return None


def _recompute_batch_status(batch: InventoryBatch, today, low_stock_threshold: Decimal) -> StockStatus:
    if batch.stock_status == StockStatus.REMOVED:
        return StockStatus.REMOVED
    if batch.expiry_date < today:
        return StockStatus.EXPIRED
    if batch.quantity <= 0:
        return StockStatus.OUT_OF_STOCK
    if batch.quantity <= low_stock_threshold:
        return StockStatus.LOW_STOCK
    return StockStatus.IN_STOCK


def _batch_to_response(batch: InventoryBatch, tz_name: str) -> InventoryBatchResponse:
    today = local_today(tz_name)
    threshold = batch.inventory.low_stock_threshold if batch.inventory else Decimal("5")
    effective_status = _recompute_batch_status(batch, today, threshold)
    return InventoryBatchResponse(
        id=batch.id,
        inventory_id=batch.inventory_id,
        inventory_name=batch.inventory.name if batch.inventory else None,
        batch_number=batch.batch_number,
        manufacturing_date=batch.manufacturing_date,
        expiry_date=batch.expiry_date,
        initial_quantity=batch.initial_quantity,
        quantity=batch.quantity,
        sold_quantity=batch.sold_quantity,
        damaged_quantity=batch.damaged_quantity,
        removed_quantity=batch.removed_quantity,
        purchase_price=batch.purchase_price,
        selling_price=batch.selling_price,
        minimum_selling_price=batch.minimum_selling_price,
        stock_status=effective_status,
        days_until_expiry=days_until_expiry(batch.expiry_date, today),
        expiry_status=compute_expiry_status(batch.expiry_date, today),
        created_at=batch.created_at,
        updated_at=batch.updated_at,
    )


def _inventory_to_response(inv: Inventory, tz_name: str, include_batches: bool = True) -> InventoryResponse:
    active_batches = [b for b in inv.batches if b.stock_status != StockStatus.REMOVED and b.quantity > 0]
    total_qty = sum((b.quantity for b in active_batches), Decimal("0"))
    earliest = min((b.expiry_date for b in active_batches), default=None)
    return InventoryResponse(
        id=inv.id,
        name=inv.name,
        brand=inv.brand,
        category_id=inv.category_id,
        category=CategoryResponse.model_validate(inv.category) if inv.category else None,
        sku=inv.sku,
        barcode=inv.barcode,
        unit=inv.unit,
        description=inv.description,
        image_url=inv.image_url,
        low_stock_threshold=inv.low_stock_threshold,
        total_quantity=total_qty,
        batch_count=len(inv.batches),
        earliest_expiry_date=earliest,
        batches=[_batch_to_response(b, tz_name) for b in inv.batches] if include_batches else [],
        created_at=inv.created_at,
        updated_at=inv.updated_at,
    )


def _sync_deals_for_batch(db: Session, batch: InventoryBatch, today) -> None:
    deals = db.scalars(
        select(Deal).where(Deal.batch_id == batch.id, Deal.status == DealStatus.ACTIVE)
    ).all()
    now = utc_now()
    policy_map = load_policy_map(db)
    for deal in deals:
        deal.expiry_date = batch.expiry_date
        policy = get_policy_for_category(policy_map, deal.category_id)
        safe, safety_reason = check_batch_sale_safety(batch, today, policy)
        if not safe:
            if batch.quantity <= 0:
                deal.available_quantity = Decimal("0")
                deal.status = DealStatus.SOLD_OUT
                deal.deactivation_reason = "Batch quantity reached zero"
            else:
                deal.status = DealStatus.EXPIRED
                deal.deactivation_reason = safety_reason or "Underlying batch expired or was removed"
            realtime_hub.broadcast_marketplace(
                "deal_deactivated",
                {"deal_id": deal.id, "status": deal.status.value, "reason": deal.deactivation_reason},
            )
            _notify_favoriters_of_deal_change(
                db,
                deal,
                title=f"Saved offer ended: {deal.title}",
                body=f"This saved offer is no longer available ({deal.deactivation_reason}).",
            )
        else:
            if deal.available_quantity > batch.quantity:
                deal.available_quantity = batch.quantity
            valid_until = ensure_utc(deal.valid_until)
            if valid_until and valid_until <= now:
                deal.status = DealStatus.EXPIRED
                deal.deactivation_reason = "Listing validity ended"
                realtime_hub.broadcast_marketplace(
                    "deal_deactivated",
                    {"deal_id": deal.id, "status": deal.status.value},
                )
            else:
                realtime_hub.broadcast_marketplace(
                    "deal_stock_changed",
                    {
                        "deal_id": deal.id,
                        "available_quantity": str(deal.available_quantity),
                        "expiry_date": deal.expiry_date.isoformat(),
                        "status": deal.status.value,
                    },
                )


def _notify_favoriters_of_deal_change(
    db: Session, deal: Deal, *, title: str, body: str
) -> None:
    fav_users = db.scalars(
        select(Favorite.consumer_user_id).where(Favorite.deal_id == deal.id)
    ).all()
    for consumer_id in set(fav_users):
        pref = get_or_create_preferences(db, consumer_id)
        if not pref.saved_offer_alerts_enabled:
            continue
        create_notification(
            db,
            user_id=consumer_id,
            notification_type=NotificationType.SAVED_OFFER_UPDATE,
            title=title,
            body=body,
            reference_type="deal",
            reference_id=deal.id,
        )


def _notify_nearby_consumers_of_new_deal(
    db: Session, seller: User, deal: Deal
) -> None:
    """Notify opted-in consumers near the shop without exposing consumer coordinates to seller."""
    sp = seller.seller_profile
    if not sp or sp.latitude is None or sp.longitude is None:
        return
    consumer_prefs = db.scalars(
        select(ConsumerPreference).where(
            ConsumerPreference.manual_latitude.is_not(None),
            ConsumerPreference.manual_longitude.is_not(None),
        )
    ).all()
    for c_pref in consumer_prefs:
        n_pref = get_or_create_preferences(db, c_pref.user_id)
        if not n_pref.nearby_deals_enabled:
            continue
        radius = min(n_pref.deal_radius_km or 10.0, c_pref.search_radius_km or 10.0)
        dist = haversine_km(
            c_pref.manual_latitude,
            c_pref.manual_longitude,
            sp.latitude,
            sp.longitude,
        )
        if dist <= radius:
            create_notification(
                db,
                user_id=c_pref.user_id,
                notification_type=NotificationType.NEW_NEARBY_DEAL,
                title=f"{int(deal.discount_percentage)}% off nearby: {deal.title}",
                body=f"{sp.business_name} ({dist} km away) listed a deal at ${deal.discounted_price}.",
                reference_type="deal",
                reference_id=deal.id,
                dedupe_key=f"nearby_deal:{deal.id}:user:{c_pref.user_id}",
            )


def get_dashboard(db: Session, user: User) -> SellerDashboardResponse:
    today = local_today(user.timezone)
    inventories = db.scalars(select(Inventory).where(Inventory.seller_user_id == user.id)).all()
    batches = db.scalars(select(InventoryBatch).where(InventoryBatch.seller_user_id == user.id)).all()
    deals = db.scalars(select(Deal).where(Deal.seller_user_id == user.id)).all()
    activities = db.scalars(
        select(InventoryActivityLog)
        .where(InventoryActivityLog.seller_user_id == user.id)
        .order_by(InventoryActivityLog.created_at.desc())
        .limit(10)
    ).all()

    total_qty = Decimal("0")
    expiring_batches = 0
    expired_batches = 0
    inventory_value = Decimal("0")

    for b in batches:
        if b.stock_status == StockStatus.REMOVED or b.quantity <= 0:
            continue
        total_qty += b.quantity
        inventory_value += b.quantity * b.purchase_price
        rem = days_until_expiry(b.expiry_date, today)
        if rem < 0:
            expired_batches += 1
        elif rem <= 7:
            expiring_batches += 1

    active_deals = [d for d in deals if d.status == DealStatus.ACTIVE and d.expiry_date >= today]

    inv_names = {i.id: i.name for i in inventories}
    batch_nums = {b.id: b.batch_number for b in batches}
    recent_activity = [
        InventoryActivityResponse(
            id=a.id,
            inventory_id=a.inventory_id,
            inventory_name=inv_names.get(a.inventory_id),
            batch_id=a.batch_id,
            batch_number=batch_nums.get(a.batch_id) if a.batch_id else None,
            event_type=a.event_type,
            quantity_delta=a.quantity_delta,
            revenue_impact=a.revenue_impact,
            note=a.note,
            created_at=a.created_at,
        )
        for a in activities
    ]

    sp = user.seller_profile
    return SellerDashboardResponse(
        business_name=sp.business_name if sp else "My Store",
        verification_status=sp.verification_status if sp else VerificationStatus.PENDING,
        total_products=len(inventories),
        total_inventory_quantity=total_qty,
        expiring_batches=expiring_batches,
        expired_stock_batches=expired_batches,
        active_listings=len(active_deals),
        near_expiry_deals=len(active_deals),
        estimated_inventory_value=inventory_value.quantize(Decimal("0.01")),
        recent_activity=recent_activity,
    )


def list_inventory(
    db: Session,
    user: User,
    *,
    search: str | None = None,
    category_id: str | None = None,
    page: int = 1,
    page_size: int = 20,
) -> PaginatedResponse[InventoryResponse]:
    query = select(Inventory).where(Inventory.seller_user_id == user.id)
    if category_id:
        query = query.where(Inventory.category_id == category_id)
    if search:
        pattern = f"%{search.strip()}%"
        query = query.where(
            or_(
                Inventory.name.ilike(pattern),
                Inventory.brand.ilike(pattern),
                Inventory.sku.ilike(pattern),
                Inventory.barcode.ilike(pattern),
            )
        )
    total = db.scalar(select(func.count()).select_from(query.subquery())) or 0
    offset = (page - 1) * page_size
    page_slice = db.scalars(
        query.order_by(Inventory.created_at.desc()).offset(offset).limit(page_size)
    ).all()
    total_pages = max(1, math.ceil(total / page_size)) if page_size > 0 else 1
    return PaginatedResponse(
        items=[_inventory_to_response(i, user.timezone) for i in page_slice],
        total=total,
        page=page,
        page_size=page_size,
        total_pages=total_pages,
    )


def get_inventory_item(db: Session, user: User, inventory_id: str) -> InventoryResponse:
    inv = db.scalar(
        select(Inventory).where(Inventory.id == inventory_id, Inventory.seller_user_id == user.id)
    )
    if inv is None:
        raise NotFoundException("Inventory item not found")
    return _inventory_to_response(inv, user.timezone)


def create_inventory_item(
    db: Session, user: User, payload: InventoryCreateRequest
) -> InventoryResponse:
    sku = payload.sku.strip() if payload.sku else None
    if sku:
        exists = db.scalar(
            select(Inventory).where(Inventory.seller_user_id == user.id, Inventory.sku == sku)
        )
        if exists:
            raise ConflictException(f"An inventory item with SKU '{sku}' already exists")

    cat_id = _resolve_category_id(db, payload.category_id, payload.category_name)
    inv = Inventory(
        seller_user_id=user.id,
        category_id=cat_id,
        name=payload.name.strip(),
        brand=payload.brand.strip() if payload.brand else None,
        sku=sku,
        barcode=payload.barcode.strip() if payload.barcode else None,
        unit=payload.unit.strip(),
        description=payload.description.strip() if payload.description else None,
        image_url=payload.image_url,
        low_stock_threshold=payload.low_stock_threshold,
    )
    db.add(inv)
    db.flush()

    if payload.initial_batch_number and payload.initial_expiry_date and payload.initial_quantity:
        if payload.initial_manufacturing_date and payload.initial_expiry_date < payload.initial_manufacturing_date:
            raise AppException("Expiry date cannot precede manufacturing date", status_code=422)
        today = local_today(user.timezone)
        batch = InventoryBatch(
            inventory_id=inv.id,
            seller_user_id=user.id,
            batch_number=payload.initial_batch_number.strip(),
            manufacturing_date=payload.initial_manufacturing_date,
            expiry_date=payload.initial_expiry_date,
            initial_quantity=payload.initial_quantity,
            quantity=payload.initial_quantity,
            purchase_price=payload.initial_purchase_price or Decimal("0"),
            selling_price=payload.initial_selling_price or Decimal("0.01"),
        )
        batch.stock_status = _recompute_batch_status(batch, today, inv.low_stock_threshold)
        db.add(batch)
        db.flush()
        db.add(
            InventoryActivityLog(
                seller_user_id=user.id,
                inventory_id=inv.id,
                batch_id=batch.id,
                event_type=BatchEventType.CREATED,
                quantity_delta=payload.initial_quantity,
                note=f"Initial batch {batch.batch_number} added",
            )
        )

    db.commit()
    db.refresh(inv)
    return _inventory_to_response(inv, user.timezone)


def update_inventory_item(
    db: Session, user: User, inventory_id: str, payload: InventoryUpdateRequest
) -> InventoryResponse:
    inv = db.scalar(
        select(Inventory).where(Inventory.id == inventory_id, Inventory.seller_user_id == user.id)
    )
    if inv is None:
        raise NotFoundException("Inventory item not found")

    if payload.sku is not None:
        sku = payload.sku.strip() or None
        if sku and sku != inv.sku:
            conflict = db.scalar(
                select(Inventory).where(
                    Inventory.seller_user_id == user.id,
                    Inventory.sku == sku,
                    Inventory.id != inv.id,
                )
            )
            if conflict:
                raise ConflictException(f"SKU '{sku}' is already used by another item")
        inv.sku = sku
    if payload.name is not None:
        inv.name = payload.name.strip()
    if payload.brand is not None:
        inv.brand = payload.brand.strip() or None
    if payload.category_id is not None or payload.category_name is not None:
        inv.category_id = _resolve_category_id(db, payload.category_id, payload.category_name)
    if payload.barcode is not None:
        inv.barcode = payload.barcode.strip() or None
    if payload.unit is not None:
        inv.unit = payload.unit.strip()
    if payload.description is not None:
        inv.description = payload.description.strip() or None
    if payload.image_url is not None:
        inv.image_url = payload.image_url
    if payload.low_stock_threshold is not None:
        inv.low_stock_threshold = payload.low_stock_threshold

    db.commit()
    db.refresh(inv)
    return _inventory_to_response(inv, user.timezone)


def delete_inventory_item(db: Session, user: User, inventory_id: str) -> None:
    inv = db.scalar(
        select(Inventory).where(Inventory.id == inventory_id, Inventory.seller_user_id == user.id)
    )
    if inv is None:
        raise NotFoundException("Inventory item not found")
    db.delete(inv)
    db.commit()


def list_batches(
    db: Session,
    user: User,
    *,
    inventory_id: str | None = None,
    status_filter: StockStatus | None = None,
) -> list[InventoryBatchResponse]:
    query = select(InventoryBatch).where(InventoryBatch.seller_user_id == user.id)
    if inventory_id:
        query = query.where(InventoryBatch.inventory_id == inventory_id)
    batches = db.scalars(query.order_by(InventoryBatch.expiry_date.asc())).all()
    responses = [_batch_to_response(b, user.timezone) for b in batches]
    if status_filter is not None:
        responses = [r for r in responses if r.stock_status == status_filter]
    return responses


def create_batch(
    db: Session, user: User, payload: InventoryBatchCreateRequest
) -> InventoryBatchResponse:
    inv = db.scalar(
        select(Inventory).where(
            Inventory.id == payload.inventory_id, Inventory.seller_user_id == user.id
        )
    )
    if inv is None:
        raise NotFoundException("Inventory item not found")

    if payload.manufacturing_date and payload.expiry_date < payload.manufacturing_date:
        raise AppException("Expiry date cannot precede manufacturing date", status_code=422)

    dup = db.scalar(
        select(InventoryBatch).where(
            InventoryBatch.inventory_id == inv.id,
            InventoryBatch.batch_number == payload.batch_number.strip(),
        )
    )
    if dup is not None:
        raise ConflictException(
            f"Batch number '{payload.batch_number}' already exists for this product"
        )

    today = local_today(user.timezone)
    batch = InventoryBatch(
        inventory_id=inv.id,
        seller_user_id=user.id,
        batch_number=payload.batch_number.strip(),
        manufacturing_date=payload.manufacturing_date,
        expiry_date=payload.expiry_date,
        initial_quantity=payload.quantity,
        quantity=payload.quantity,
        purchase_price=payload.purchase_price,
        selling_price=payload.selling_price,
        minimum_selling_price=payload.minimum_selling_price,
    )
    batch.stock_status = _recompute_batch_status(batch, today, inv.low_stock_threshold)
    db.add(batch)
    db.flush()

    db.add(
        InventoryActivityLog(
            seller_user_id=user.id,
            inventory_id=inv.id,
            batch_id=batch.id,
            event_type=BatchEventType.STOCK_ADDED,
            quantity_delta=payload.quantity,
            note=f"Added batch {batch.batch_number} expiring {batch.expiry_date.isoformat()}",
        )
    )
    db.commit()
    db.refresh(batch)
    return _batch_to_response(batch, user.timezone)


def update_batch(
    db: Session, user: User, batch_id: str, payload: InventoryBatchUpdateRequest
) -> InventoryBatchResponse:
    batch = db.scalar(
        select(InventoryBatch).where(
            InventoryBatch.id == batch_id, InventoryBatch.seller_user_id == user.id
        )
    )
    if batch is None:
        raise NotFoundException("Batch not found")

    if payload.batch_number is not None:
        new_num = payload.batch_number.strip()
        if new_num != batch.batch_number:
            dup = db.scalar(
                select(InventoryBatch).where(
                    InventoryBatch.inventory_id == batch.inventory_id,
                    InventoryBatch.batch_number == new_num,
                    InventoryBatch.id != batch.id,
                )
            )
            if dup:
                raise ConflictException(f"Batch number '{new_num}' already exists")
        batch.batch_number = new_num
    if payload.manufacturing_date is not None:
        batch.manufacturing_date = payload.manufacturing_date
    if payload.expiry_date is not None:
        batch.expiry_date = payload.expiry_date
    if batch.manufacturing_date and batch.expiry_date < batch.manufacturing_date:
        raise AppException("Expiry date cannot precede manufacturing date", status_code=422)
    if payload.purchase_price is not None:
        batch.purchase_price = payload.purchase_price
    if payload.selling_price is not None:
        batch.selling_price = payload.selling_price
    if payload.minimum_selling_price is not None:
        batch.minimum_selling_price = payload.minimum_selling_price
    if payload.quantity is not None:
        delta = payload.quantity - batch.quantity
        batch.quantity = payload.quantity
        db.add(
            InventoryActivityLog(
                seller_user_id=user.id,
                inventory_id=batch.inventory_id,
                batch_id=batch.id,
                event_type=BatchEventType.ADJUSTED,
                quantity_delta=delta,
                note=payload.note or "Manual stock adjustment",
            )
        )

    today = local_today(user.timezone)
    batch.stock_status = _recompute_batch_status(batch, today, batch.inventory.low_stock_threshold)
    _sync_deals_for_batch(db, batch, today)
    db.commit()
    db.refresh(batch)
    realtime_hub.broadcast_user(
        user.id,
        "intelligence_refreshed",
        {"batch_id": batch.id, "inventory_id": batch.inventory_id},
    )
    return _batch_to_response(batch, user.timezone)


def apply_batch_action(
    db: Session, user: User, batch_id: str, payload: BatchActionRequest
) -> InventoryBatchResponse:
    batch = db.scalar(
        select(InventoryBatch).where(
            InventoryBatch.id == batch_id, InventoryBatch.seller_user_id == user.id
        )
    )
    if batch is None:
        raise NotFoundException("Batch not found")

    today = local_today(user.timezone)
    qty = payload.quantity
    revenue = Decimal("0")

    if payload.action == "restock":
        batch.quantity += qty
        batch.initial_quantity += qty
        if batch.stock_status == StockStatus.REMOVED:
            batch.stock_status = StockStatus.IN_STOCK
        event = BatchEventType.STOCK_ADDED
        delta = qty
    else:
        if qty > batch.quantity:
            raise AppException(
                f"Cannot process {qty} units; only {batch.quantity} remaining in batch",
                status_code=400,
            )
        batch.quantity -= qty
        delta = -qty
        if payload.action == "sold":
            batch.sold_quantity += qty
            revenue = (qty * batch.selling_price).quantize(Decimal("0.01"))
            event = BatchEventType.SOLD
        elif payload.action == "damaged":
            batch.damaged_quantity += qty
            revenue = -(qty * batch.purchase_price).quantize(Decimal("0.01"))
            event = BatchEventType.DAMAGED
        else:  # removed_expired
            batch.removed_quantity += qty
            revenue = -(qty * batch.purchase_price).quantize(Decimal("0.01"))
            event = BatchEventType.REMOVED_EXPIRED
            if batch.quantity == 0:
                batch.stock_status = StockStatus.REMOVED

    batch.stock_status = _recompute_batch_status(batch, today, batch.inventory.low_stock_threshold)
    _sync_deals_for_batch(db, batch, today)
    db.add(
        InventoryActivityLog(
            seller_user_id=user.id,
            inventory_id=batch.inventory_id,
            batch_id=batch.id,
            event_type=event,
            quantity_delta=delta,
            revenue_impact=revenue,
            note=payload.note or f"Marked {qty} as {payload.action}",
        )
    )
    db.commit()
    db.refresh(batch)
    return _batch_to_response(batch, user.timezone)


def get_expiry_buckets(db: Session, user: User) -> SellerExpiryBucketsResponse:
    today = local_today(user.timezone)
    batches = db.scalars(
        select(InventoryBatch)
        .where(
            InventoryBatch.seller_user_id == user.id,
            InventoryBatch.quantity > 0,
            InventoryBatch.stock_status != StockStatus.REMOVED,
        )
        .order_by(InventoryBatch.expiry_date.asc())
    ).all()

    expired, today_list, within_3, within_7, within_30 = [], [], [], [], []
    for b in batches:
        rem = days_until_expiry(b.expiry_date, today)
        resp = _batch_to_response(b, user.timezone)
        if rem < 0:
            expired.append(resp)
        elif rem == 0:
            today_list.append(resp)
        elif rem <= 3:
            within_3.append(resp)
        elif rem <= 7:
            within_7.append(resp)
        elif rem <= 30:
            within_30.append(resp)

    return SellerExpiryBucketsResponse(
        expired=expired,
        expiring_today=today_list,
        within_3_days=within_3,
        within_7_days=within_7,
        within_30_days=within_30,
    )


def _deal_to_response(deal: Deal, user: User, policy_map: dict | None = None) -> DealResponse:
    today = local_today(user.timezone)
    sp = user.seller_profile
    days_left = days_until_expiry(deal.expiry_date, today)
    risk = None
    if policy_map is not None:
        policy = get_policy_for_category(policy_map, deal.category_id)
        risk = classify_risk_level(days_left, policy).value
    savings = max(
        Decimal("0.00"),
        (Decimal(deal.original_price) - Decimal(deal.discounted_price)).quantize(Decimal("0.01")),
    )
    return DealResponse(
        id=deal.id,
        seller_user_id=deal.seller_user_id,
        seller_name=sp.business_name if sp else "Seller",
        seller_address=sp.business_address if sp else "",
        seller_category=sp.business_category if sp else "",
        seller_verified=sp.verification_status == VerificationStatus.APPROVED if sp else False,
        inventory_id=deal.inventory_id,
        batch_id=deal.batch_id,
        batch_number=deal.batch.batch_number if deal.batch else "",
        category_id=deal.category_id,
        category_name=deal.category.name if deal.category else None,
        title=deal.title,
        description=deal.description,
        image_url=deal.image_url,
        original_price=deal.original_price,
        discount_percentage=deal.discount_percentage,
        discounted_price=deal.discounted_price,
        available_quantity=deal.available_quantity,
        expiry_date=deal.expiry_date,
        days_until_expiry=days_left,
        valid_from=deal.valid_from,
        valid_until=deal.valid_until,
        fulfillment_type=deal.fulfillment_type,
        status=deal.status,
        deactivation_reason=deal.deactivation_reason,
        views_count=deal.views_count,
        saves_count=deal.saves_count,
        recommended_discount_pct=deal.recommended_discount_pct,
        seller_latitude=sp.latitude if sp else None,
        seller_longitude=sp.longitude if sp else None,
        savings_amount=savings,
        risk_level=risk,
        created_at=deal.created_at,
    )


def create_deal(db: Session, user: User, payload: DealCreateRequest) -> DealResponse:
    batch = db.scalar(
        select(InventoryBatch).where(
            InventoryBatch.id == payload.batch_id, InventoryBatch.seller_user_id == user.id
        )
    )
    if batch is None:
        raise NotFoundException("Batch not found")

    today = local_today(user.timezone)
    policy_map = load_policy_map(db)
    policy = get_policy_for_category(
        policy_map, batch.inventory.category_id if batch.inventory else None
    )
    safe, safety_reason = check_batch_sale_safety(batch, today, policy)
    if not safe:
        raise AppException(safety_reason or "Cannot publish a deal for this batch", status_code=400)
    if payload.available_quantity > batch.quantity:
        raise AppException(
            f"Deal quantity ({payload.available_quantity}) exceeds batch stock ({batch.quantity})",
            status_code=400,
        )

    cfg_max = db.scalar(select(AppConfig).where(AppConfig.key == "max_deal_discount_percent"))
    max_disc = Decimal(cfg_max.value) if cfg_max else Decimal("95")
    if payload.discount_percentage > max_disc:
        raise AppException(f"Discount cannot exceed {max_disc}%", status_code=422)

    valid_from = ensure_utc(payload.valid_from) or utc_now()
    valid_until = ensure_utc(payload.valid_until)
    if valid_until is None or valid_until <= valid_from:
        raise AppException("valid_until must be after valid_from", status_code=422)

    # Always calculate discounted price server-side from authoritative batch selling_price
    original_price = batch.selling_price
    discounted_price = calculate_discounted_price(original_price, payload.discount_percentage)
    rec = build_discount_recommendation(batch, today, policy, {}, Decimal("0"), None)

    deal = Deal(
        seller_user_id=user.id,
        inventory_id=batch.inventory_id,
        batch_id=batch.id,
        category_id=batch.inventory.category_id if batch.inventory else None,
        title=(payload.title or batch.inventory.name).strip(),
        description=payload.description.strip() if payload.description else batch.inventory.description,
        image_url=batch.inventory.image_url if batch.inventory else None,
        original_price=original_price,
        discount_percentage=payload.discount_percentage,
        discounted_price=discounted_price,
        available_quantity=payload.available_quantity,
        expiry_date=batch.expiry_date,
        valid_from=valid_from,
        valid_until=valid_until,
        fulfillment_type=payload.fulfillment_type,
        status=DealStatus.ACTIVE,
        recommended_discount_pct=rec.suggested_discount_pct if rec.can_publish_deal else None,
    )
    db.add(deal)
    db.flush()
    db.add(
        InventoryActivityLog(
            seller_user_id=user.id,
            inventory_id=batch.inventory_id,
            batch_id=batch.id,
            event_type=BatchEventType.DEAL_CREATED,
            quantity_delta=Decimal("0"),
            note=f"Created {payload.discount_percentage}% off deal for batch {batch.batch_number}",
        )
    )
    _notify_nearby_consumers_of_new_deal(db, user, deal)
    db.commit()
    db.refresh(deal)

    realtime_hub.broadcast_marketplace(
        "deal_created",
        {
            "deal_id": deal.id,
            "title": deal.title,
            "seller_user_id": deal.seller_user_id,
            "discounted_price": str(deal.discounted_price),
            "discount_percentage": str(deal.discount_percentage),
            "status": deal.status.value,
        },
    )
    return _deal_to_response(deal, user, policy_map)


def list_seller_deals(db: Session, user: User) -> list[DealResponse]:
    today = local_today(user.timezone)
    deals = db.scalars(
        select(Deal).where(Deal.seller_user_id == user.id).order_by(Deal.created_at.desc())
    ).all()
    changed = False
    for d in deals:
        if d.status == DealStatus.ACTIVE and (d.expiry_date < today or d.available_quantity <= 0):
            d.status = DealStatus.EXPIRED if d.expiry_date < today else DealStatus.SOLD_OUT
            d.deactivation_reason = "Automatically deactivated"
            changed = True
    if changed:
        db.commit()
    return [_deal_to_response(d, user) for d in deals]


def update_deal(
    db: Session, user: User, deal_id: str, payload: DealUpdateRequest
) -> DealResponse:
    deal = db.scalar(select(Deal).where(Deal.id == deal_id, Deal.seller_user_id == user.id))
    if deal is None:
        raise NotFoundException("Deal not found")
    if deal.status == DealStatus.REMOVED_BY_ADMIN:
        raise ForbiddenException("This deal was removed by an administrator and cannot be modified")

    today = local_today(user.timezone)
    policy_map = load_policy_map(db)
    price_changed = False
    deactivated = False
    if payload.title is not None:
        deal.title = payload.title.strip()
    if payload.description is not None:
        deal.description = payload.description.strip() or None
    if payload.discount_percentage is not None:
        deal.discount_percentage = payload.discount_percentage
        deal.discounted_price = calculate_discounted_price(
            deal.original_price, payload.discount_percentage
        )
        price_changed = True
    if payload.available_quantity is not None:
        if deal.batch and payload.available_quantity > deal.batch.quantity:
            raise AppException("Available deal quantity exceeds batch stock", status_code=400)
        deal.available_quantity = payload.available_quantity
        if payload.available_quantity == 0:
            deal.status = DealStatus.SOLD_OUT
            deal.deactivation_reason = "Quantity reached zero"
            deactivated = True
    if payload.valid_until is not None:
        deal.valid_until = ensure_utc(payload.valid_until) or deal.valid_until
    if payload.fulfillment_type is not None:
        deal.fulfillment_type = payload.fulfillment_type
    if payload.status is not None:
        if payload.status == DealStatus.ACTIVE:
            if deal.batch:
                policy = get_policy_for_category(policy_map, deal.category_id)
                safe, safety_reason = check_batch_sale_safety(deal.batch, today, policy)
                if not safe:
                    raise AppException(
                        safety_reason or "Cannot reactivate an unsafe or expired deal",
                        status_code=400,
                    )
            if deal.expiry_date < today:
                raise AppException("Cannot reactivate an expired deal", status_code=400)
            if deal.available_quantity <= 0:
                raise AppException("Cannot reactivate a sold-out deal", status_code=400)
            deal.deactivation_reason = None
        elif payload.status == DealStatus.INACTIVE:
            deal.deactivation_reason = "Deactivated by seller"
            deactivated = True
        deal.status = payload.status

    if deactivated:
        _notify_favoriters_of_deal_change(
            db,
            deal,
            title=f"Saved offer paused: {deal.title}",
            body=f"The seller paused or sold out '{deal.title}'.",
        )
    elif price_changed:
        _notify_favoriters_of_deal_change(
            db,
            deal,
            title=f"Price updated: {deal.title}",
            body=f"Now ${deal.discounted_price} ({deal.discount_percentage}% off).",
        )

    db.commit()
    db.refresh(deal)

    realtime_hub.broadcast_marketplace(
        "deal_deactivated" if deal.status != DealStatus.ACTIVE else "deal_updated",
        {
            "deal_id": deal.id,
            "status": deal.status.value,
            "discounted_price": str(deal.discounted_price),
            "available_quantity": str(deal.available_quantity),
        },
    )
    return _deal_to_response(deal, user, policy_map)


def get_analytics(
    db: Session,
    user: User,
    start_date: date | None = None,
    end_date: date | None = None,
) -> SellerAnalyticsResponse:
    today = local_today(user.timezone)
    batches = db.scalars(select(InventoryBatch).where(InventoryBatch.seller_user_id == user.id)).all()
    logs = db.scalars(
        select(InventoryActivityLog).where(InventoryActivityLog.seller_user_id == user.id)
    ).all()
    deals = db.scalars(select(Deal).where(Deal.seller_user_id == user.id)).all()
    orders = db.scalars(
        select(Order).where(
            Order.seller_user_id == user.id,
            Order.status != OrderStatus.CANCELLED,
        )
    ).all()

    if start_date or end_date:
        logs = [
            lg
            for lg in logs
            if (start_date is None or lg.created_at.date() >= start_date)
            and (end_date is None or lg.created_at.date() <= end_date)
        ]
        orders = [
            o
            for o in orders
            if (start_date is None or o.created_at.date() >= start_date)
            and (end_date is None or o.created_at.date() <= end_date)
        ]

    inv_val = Decimal("0")
    products_sold = Decimal("0")
    expired_units = Decimal("0")
    expired_stock_value = Decimal("0")
    approaching_batches = 0
    approaching_units = Decimal("0")
    approaching_value = Decimal("0")
    wastage = Decimal("0")
    cat_map: dict[str, dict[str, Decimal]] = defaultdict(
        lambda: {"qty": Decimal("0"), "val": Decimal("0")}
    )

    for b in batches:
        cat_name = b.inventory.category.name if (b.inventory and b.inventory.category) else "Uncategorized"
        if b.stock_status != StockStatus.REMOVED and b.quantity > 0:
            val = b.quantity * b.purchase_price
            inv_val += val
            cat_map[cat_name]["qty"] += b.quantity
            cat_map[cat_name]["val"] += val
            rem = days_until_expiry(b.expiry_date, today)
            if 0 <= rem <= 7:
                approaching_batches += 1
                approaching_units += b.quantity
                approaching_value += val
        products_sold += b.sold_quantity
        if b.expiry_date < today and b.quantity > 0 and b.stock_status != StockStatus.REMOVED:
            expired_units += b.quantity
            ev = b.quantity * b.purchase_price
            expired_stock_value += ev
            wastage += ev
        wastage += (b.damaged_quantity + b.removed_quantity) * b.purchase_price

    monthly: dict[str, dict[str, Decimal]] = defaultdict(
        lambda: {"sales": Decimal("0"), "units": Decimal("0"), "wastage": Decimal("0")}
    )
    monthly_sales_total = Decimal("0")
    for log in logs:
        m = log.created_at.strftime("%Y-%m")
        if log.event_type == BatchEventType.SOLD:
            monthly[m]["sales"] += log.revenue_impact
            monthly[m]["units"] += abs(log.quantity_delta)
            monthly_sales_total += log.revenue_impact
        elif log.event_type in (BatchEventType.DAMAGED, BatchEventType.REMOVED_EXPIRED):
            monthly[m]["wastage"] += abs(log.revenue_impact)

    # Real discount performance from non-cancelled marketplace orders
    batch_by_id = {b.id: b for b in batches}
    discount_units_sold = sum((Decimal(o.quantity) for o in orders), Decimal("0"))
    discount_revenue = sum((Decimal(o.total_price) for o in orders), Decimal("0"))
    estimated_losses_prevented = Decimal("0")
    for o in orders:
        batch = batch_by_id.get(o.batch_id) if o.batch_id else None
        if batch:
            estimated_losses_prevented += Decimal(o.quantity) * Decimal(batch.purchase_price)
        else:
            estimated_losses_prevented += Decimal(o.total_price)

    total_deal_views = sum((d.views_count or 0) for d in deals)
    total_deal_saves = sum((d.saves_count or 0) for d in deals)
    discount_conv_pct = (
        (Decimal(len(orders)) / Decimal(total_deal_views) * Decimal("100")).quantize(Decimal("0.01"))
        if total_deal_views > 0
        else Decimal("0.00")
    )

    active_deals = [d for d in deals if d.status == DealStatus.ACTIVE and d.expiry_date >= today]
    total_discount_offered = sum(
        ((d.original_price - d.discounted_price) * d.available_quantity for d in active_deals),
        Decimal("0"),
    )

    return SellerAnalyticsResponse(
        inventory_valuation=inv_val.quantize(Decimal("0.01")),
        monthly_sales_total=monthly_sales_total.quantize(Decimal("0.01")),
        products_sold=products_sold,
        expired_inventory_units=expired_units,
        expired_stock_value=expired_stock_value.quantize(Decimal("0.01")),
        estimated_wastage=wastage.quantize(Decimal("0.01")),
        approaching_expiry_batches=approaching_batches,
        approaching_expiry_units=approaching_units,
        approaching_expiry_value=approaching_value.quantize(Decimal("0.01")),
        discount_units_sold=discount_units_sold,
        discount_revenue=discount_revenue.quantize(Decimal("0.01")),
        discount_orders_count=len(orders),
        estimated_losses_prevented=estimated_losses_prevented.quantize(Decimal("0.01")),
        total_deal_views=total_deal_views,
        total_deal_saves=total_deal_saves,
        discount_conversion_rate_pct=discount_conv_pct,
        active_deals_count=len(active_deals),
        total_discount_savings_offered=total_discount_offered.quantize(Decimal("0.01")),
        date_from=start_date,
        date_to=end_date,
        monthly_sales=[
            SellerMonthlySalePoint(
                month=m,
                sales_revenue=v["sales"].quantize(Decimal("0.01")),
                units_sold=v["units"],
                wastage_value=v["wastage"].quantize(Decimal("0.01")),
            )
            for m, v in sorted(monthly.items())[-12:]
        ],
        category_inventory=[
            SellerCategoryValuePoint(
                category=cat,
                quantity=v["qty"],
                value=v["val"].quantize(Decimal("0.01")),
            )
            for cat, v in sorted(cat_map.items(), key=lambda kv: kv[1]["val"], reverse=True)
        ],
    )
