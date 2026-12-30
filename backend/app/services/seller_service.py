"""Seller dashboard, batch-based inventory, expiry buckets, deals, and analytics service."""
from collections import defaultdict
import csv
from datetime import date, datetime, timedelta
from decimal import Decimal, InvalidOperation
import io
import math

from sqlalchemy import func, or_, select
from sqlalchemy.orm import Session

from app.core.exceptions import AppException, ConflictException, ForbiddenException, NotFoundException
from app.core.realtime import (
    EVENT_BATCH_CREATED,
    EVENT_BATCH_UPDATED,
    EVENT_DEAL_CREATED,
    EVENT_DEAL_DELETED,
    EVENT_DEAL_UPDATED,
    EVENT_INVENTORY_CREATED,
    EVENT_INVENTORY_DELETED,
    EVENT_INVENTORY_UPDATED,
    EVENT_PRODUCT_EXPIRY_UPDATED,
    enqueue_sync_event,
)
from app.models.catalog import Product, ProductCategory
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
from app.models.system import AppConfig, Notification
from app.models.user import SellerProfile, User
from app.schemas.common import CategoryResponse, PaginatedResponse
from app.schemas.seller import (
    BatchActionRequest,
    BulkInventoryRequest,
    BulkInventoryResponse,
    BulkInventoryRowError,
    DealCleanupResponse,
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
    SellerBarcodeLookupResponse,
    SellerCategoryValuePoint,
    SellerDashboardResponse,
    SellerDealPerformanceItem,
    SellerExpiryBucketsResponse,
    SellerMonthlyComparison,
    SellerMonthlySalePoint,
    SellerSummaryResponse,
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
            enqueue_sync_event(
                db,
                event_type=EVENT_DEAL_UPDATED,
                entity_type="deal",
                entity_id=deal.id,
                scope="marketplace",
                payload={
                    "deal_id": deal.id,
                    "status": deal.status.value,
                    "reason": deal.deactivation_reason,
                    "action": "deactivated",
                },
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
                enqueue_sync_event(
                    db,
                    event_type=EVENT_DEAL_UPDATED,
                    entity_type="deal",
                    entity_id=deal.id,
                    scope="marketplace",
                    payload={
                        "deal_id": deal.id,
                        "status": deal.status.value,
                        "action": "deactivated",
                    },
                )
            else:
                enqueue_sync_event(
                    db,
                    event_type=EVENT_DEAL_UPDATED,
                    entity_type="deal",
                    entity_id=deal.id,
                    scope="marketplace",
                    payload={
                        "deal_id": deal.id,
                        "available_quantity": str(deal.available_quantity),
                        "expiry_date": deal.expiry_date.isoformat(),
                        "status": deal.status.value,
                        "action": "stock_changed",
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
        if not (pref.saved_offer_alerts_enabled and pref.deal_updates_enabled):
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
        if not (n_pref.nearby_deals_enabled and n_pref.deal_updates_enabled):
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

    low_stock_products = 0
    for inv in inventories:
        active_inv_batches = [
            b for b in inv.batches
            if b.stock_status != StockStatus.REMOVED and b.expiry_date >= today and b.quantity > 0
        ]
        inv_qty = sum((b.quantity for b in active_inv_batches), Decimal("0"))
        if active_inv_batches and inv_qty <= inv.low_stock_threshold:
            low_stock_products += 1

    unread_notifs = (
        db.scalar(
            select(func.count(Notification.id)).where(
                Notification.user_id == user.id,
                Notification.is_read.is_(False),
            )
        )
        or 0
    )

    recent_inventories = sorted(inventories, key=lambda i: i.created_at, reverse=True)[:5]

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
        low_stock_products=low_stock_products,
        active_listings=len(active_deals),
        near_expiry_deals=len(active_deals),
        estimated_inventory_value=inventory_value.quantize(Decimal("0.01")),
        unread_notifications=unread_notifs,
        recently_added=[_inventory_to_response(i, user.timezone, include_batches=False) for i in recent_inventories],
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


def lookup_barcode(db: Session, user: User, barcode_raw: str) -> SellerBarcodeLookupResponse:
    barcode = barcode_raw.strip()
    if not barcode:
        return SellerBarcodeLookupResponse(found=False, barcode=barcode)

    own_inv = db.scalar(
        select(Inventory).where(
            Inventory.seller_user_id == user.id,
            Inventory.barcode == barcode,
        )
    )
    if own_inv:
        return SellerBarcodeLookupResponse(
            found=True,
            barcode=barcode,
            source="seller_inventory",
            existing_inventory_id=own_inv.id,
            existing_inventory_name=own_inv.name,
            existing_batch_count=len(own_inv.batches),
            existing_batches=[b.batch_number for b in own_inv.batches],
            name=own_inv.name,
            brand=own_inv.brand,
            category_id=own_inv.category_id,
            category_name=own_inv.category.name if own_inv.category else None,
            default_unit=own_inv.unit,
            image_url=own_inv.image_url,
        )

    catalog = db.scalar(select(Product).where(Product.barcode == barcode))
    if catalog:
        return SellerBarcodeLookupResponse(
            found=True,
            barcode=barcode,
            source="internal_catalog",
            name=catalog.name,
            brand=catalog.brand,
            category_id=catalog.category_id,
            category_name=catalog.category.name if catalog.category else None,
            default_unit=catalog.default_unit,
            image_url=catalog.image_url,
        )

    return SellerBarcodeLookupResponse(found=False, barcode=barcode, source="none")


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

    barcode = payload.barcode.strip() if payload.barcode else None
    if barcode and not payload.allow_duplicate_barcode:
        existing_barcode = db.scalar(
            select(Inventory).where(
                Inventory.seller_user_id == user.id,
                Inventory.barcode == barcode,
            )
        )
        if existing_barcode:
            raise ConflictException(
                f"Inventory item '{existing_barcode.name}' already uses barcode '{barcode}'. Add a new batch to it instead.",
                code="DUPLICATE_INVENTORY_BARCODE",
            )

    cat_id = _resolve_category_id(db, payload.category_id, payload.category_name)

    linked_product_id = None
    if barcode:
        existing_prod = db.scalar(select(Product).where(Product.barcode == barcode))
        if existing_prod:
            linked_product_id = existing_prod.id
        else:
            catalog_prod = Product(
                name=payload.name.strip(),
                brand=payload.brand.strip() if payload.brand else None,
                barcode=barcode,
                category_id=cat_id,
                default_unit=payload.unit.strip(),
                image_url=payload.image_url,
                created_by_user_id=user.id,
            )
            db.add(catalog_prod)
            db.flush()
            linked_product_id = catalog_prod.id

    inv = Inventory(
        seller_user_id=user.id,
        product_id=linked_product_id,
        category_id=cat_id,
        name=payload.name.strip(),
        brand=payload.brand.strip() if payload.brand else None,
        sku=sku,
        barcode=barcode,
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
        enqueue_sync_event(
            db,
            event_type=EVENT_BATCH_CREATED,
            entity_type="batch",
            entity_id=batch.id,
            scope="user",
            target_user_id=user.id,
            target_role="seller",
            payload={
                "batch_id": batch.id,
                "inventory_id": inv.id,
                "batch_number": batch.batch_number,
                "expiry_date": batch.expiry_date.isoformat(),
                "quantity": str(batch.quantity),
            },
        )

    enqueue_sync_event(
        db,
        event_type=EVENT_INVENTORY_CREATED,
        entity_type="inventory",
        entity_id=inv.id,
        scope="user",
        target_user_id=user.id,
        target_role="seller",
        payload={"inventory_id": inv.id, "name": inv.name},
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

    enqueue_sync_event(
        db,
        event_type=EVENT_INVENTORY_UPDATED,
        entity_type="inventory",
        entity_id=inv.id,
        scope="user",
        target_user_id=user.id,
        target_role="seller",
        payload={"inventory_id": inv.id, "name": inv.name},
    )
    db.commit()
    db.refresh(inv)
    return _inventory_to_response(inv, user.timezone)


def delete_inventory_item(db: Session, user: User, inventory_id: str) -> None:
    inv = db.scalar(
        select(Inventory).where(Inventory.id == inventory_id, Inventory.seller_user_id == user.id)
    )
    if inv is None:
        raise NotFoundException("Inventory item not found")
    deleted_id = inv.id
    enqueue_sync_event(
        db,
        event_type=EVENT_INVENTORY_DELETED,
        entity_type="inventory",
        entity_id=deleted_id,
        scope="user",
        target_user_id=user.id,
        target_role="seller",
        payload={"inventory_id": deleted_id},
    )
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
    enqueue_sync_event(
        db,
        event_type=EVENT_BATCH_CREATED,
        entity_type="batch",
        entity_id=batch.id,
        scope="user",
        target_user_id=user.id,
        target_role="seller",
        payload={
            "batch_id": batch.id,
            "inventory_id": inv.id,
            "batch_number": batch.batch_number,
            "expiry_date": batch.expiry_date.isoformat(),
            "quantity": str(batch.quantity),
        },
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
        expiry_changed = payload.expiry_date != batch.expiry_date
        batch.expiry_date = payload.expiry_date
    else:
        expiry_changed = False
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
    enqueue_sync_event(
        db,
        event_type=EVENT_BATCH_UPDATED,
        entity_type="batch",
        entity_id=batch.id,
        scope="user",
        target_user_id=user.id,
        target_role="seller",
        payload={
            "batch_id": batch.id,
            "inventory_id": batch.inventory_id,
            "quantity": str(batch.quantity),
            "expiry_date": batch.expiry_date.isoformat(),
            "stock_status": batch.stock_status.value,
        },
    )
    if expiry_changed:
        enqueue_sync_event(
            db,
            event_type=EVENT_PRODUCT_EXPIRY_UPDATED,
            entity_type="batch",
            entity_id=batch.id,
            scope="user",
            target_user_id=user.id,
            target_role="seller",
            payload={
                "batch_id": batch.id,
                "inventory_id": batch.inventory_id,
                "expiry_date": batch.expiry_date.isoformat(),
                "action": "updated",
            },
        )
    db.commit()
    db.refresh(batch)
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
    enqueue_sync_event(
        db,
        event_type=EVENT_BATCH_UPDATED,
        entity_type="batch",
        entity_id=batch.id,
        scope="user",
        target_user_id=user.id,
        target_role="seller",
        payload={
            "batch_id": batch.id,
            "inventory_id": batch.inventory_id,
            "action": payload.action,
            "quantity": str(batch.quantity),
            "stock_status": batch.stock_status.value,
        },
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


def _allocated_active_deal_qty(
    db: Session, batch_id: str, *, exclude_deal_id: str | None = None
) -> Decimal:
    """Total quantity already committed across active deals for a batch."""
    stmt = select(func.coalesce(func.sum(Deal.available_quantity), 0)).where(
        Deal.batch_id == batch_id,
        Deal.status == DealStatus.ACTIVE,
    )
    if exclude_deal_id:
        stmt = stmt.where(Deal.id != exclude_deal_id)
    total = db.scalar(stmt)
    return Decimal(str(total or 0))


def create_deal(db: Session, user: User, payload: DealCreateRequest) -> DealResponse:
    batch = db.scalar(
        select(InventoryBatch)
        .where(
            InventoryBatch.id == payload.batch_id,
            InventoryBatch.seller_user_id == user.id,
        )
        .with_for_update()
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
    already_allocated = _allocated_active_deal_qty(db, batch.id)
    remaining_allocatable = max(Decimal("0"), batch.quantity - already_allocated)
    if payload.available_quantity > remaining_allocatable:
        raise AppException(
            f"Deal quantity ({payload.available_quantity}) exceeds unallocated batch stock "
            f"({remaining_allocatable} of {batch.quantity} remaining)",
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
    enqueue_sync_event(
        db,
        event_type=EVENT_DEAL_CREATED,
        entity_type="deal",
        entity_id=deal.id,
        scope="marketplace",
        payload={
            "deal_id": deal.id,
            "title": deal.title,
            "seller_user_id": deal.seller_user_id,
            "discounted_price": str(deal.discounted_price),
            "discount_percentage": str(deal.discount_percentage),
            "available_quantity": str(deal.available_quantity),
            "expiry_date": deal.expiry_date.isoformat(),
            "status": deal.status.value,
        },
    )
    db.commit()
    db.refresh(deal)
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
        if deal.batch:
            effective_status = payload.status or deal.status
            if effective_status == DealStatus.ACTIVE:
                other_allocated = _allocated_active_deal_qty(
                    db, deal.batch_id, exclude_deal_id=deal.id
                )
                remaining_allocatable = max(Decimal("0"), deal.batch.quantity - other_allocated)
                if payload.available_quantity > remaining_allocatable:
                    raise AppException(
                        f"Available deal quantity ({payload.available_quantity}) exceeds "
                        f"unallocated batch stock ({remaining_allocatable})",
                        status_code=400,
                    )
            elif payload.available_quantity > deal.batch.quantity:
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
                other_allocated = _allocated_active_deal_qty(
                    db, deal.batch_id, exclude_deal_id=deal.id
                )
                remaining_allocatable = max(Decimal("0"), deal.batch.quantity - other_allocated)
                target_qty = (
                    payload.available_quantity
                    if payload.available_quantity is not None
                    else deal.available_quantity
                )
                if target_qty > remaining_allocatable:
                    raise AppException(
                        f"Cannot reactivate deal: {target_qty} units exceeds unallocated "
                        f"batch stock ({remaining_allocatable})",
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

    enqueue_sync_event(
        db,
        event_type=EVENT_DEAL_UPDATED,
        entity_type="deal",
        entity_id=deal.id,
        scope="marketplace",
        payload={
            "deal_id": deal.id,
            "status": deal.status.value,
            "discounted_price": str(deal.discounted_price),
            "available_quantity": str(deal.available_quantity),
            "action": "deactivated" if deal.status != DealStatus.ACTIVE else "updated",
        },
    )
    db.commit()
    db.refresh(deal)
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
    unsold_expired_batches = 0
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
            unsold_expired_batches += 1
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
    orders_by_deal: dict[str, dict[str, Decimal | int]] = defaultdict(
        lambda: {"count": 0, "revenue": Decimal("0")}
    )
    orders_by_month: dict[str, int] = defaultdict(int)
    for o in orders:
        orders_by_month[o.created_at.strftime("%Y-%m")] += 1
        if o.deal_id:
            orders_by_deal[o.deal_id]["count"] = int(orders_by_deal[o.deal_id]["count"]) + 1
            orders_by_deal[o.deal_id]["revenue"] = Decimal(orders_by_deal[o.deal_id]["revenue"]) + Decimal(o.total_price)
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

    # Inventory health score (0-100):
    # Penalize expired stock value at 100% and 7-day near-expiry value at 50% relative to active inventory value.
    if inv_val > 0:
        at_risk_weighted = expired_stock_value + (approaching_value * Decimal("0.5"))
        penalty_ratio = min(Decimal("1"), at_risk_weighted / inv_val)
        inventory_health_score = int(round(max(0.0, min(100.0, float((Decimal("1") - penalty_ratio) * Decimal("100"))))))
    else:
        inventory_health_score = 100

    deal_perf_items = []
    for d in deals:
        o_stats = orders_by_deal.get(d.id, {"count": 0, "revenue": Decimal("0")})
        o_cnt = int(o_stats["count"])
        o_rev = Decimal(o_stats["revenue"]).quantize(Decimal("0.01"))
        views = d.views_count or 0
        conv = (
            (Decimal(o_cnt) / Decimal(views) * Decimal("100")).quantize(Decimal("0.01"))
            if views > 0
            else Decimal("0.00")
        )
        deal_perf_items.append(
            SellerDealPerformanceItem(
                deal_id=d.id,
                title=d.title,
                status=d.status.value,
                views_count=views,
                saves_count=d.saves_count or 0,
                orders_count=o_cnt,
                revenue=o_rev,
                conversion_rate_pct=conv,
            )
        )
    deal_perf_items.sort(key=lambda item: (item.revenue, item.orders_count, item.views_count), reverse=True)

    current_month = today.strftime("%Y-%m")
    prev_month = (today.replace(day=1) - timedelta(days=1)).strftime("%Y-%m")
    sales_cur = monthly.get(current_month, {}).get("sales", Decimal("0"))
    sales_prev = monthly.get(prev_month, {}).get("sales", Decimal("0"))
    if sales_prev > 0:
        sales_change_pct = ((sales_cur - sales_prev) / sales_prev * Decimal("100")).quantize(Decimal("0.01"))
    elif sales_cur > 0:
        sales_change_pct = Decimal("100.00")
    else:
        sales_change_pct = Decimal("0.00")

    monthly_comparison = SellerMonthlyComparison(
        current_month=current_month,
        previous_month=prev_month,
        sales_current_month=sales_cur.quantize(Decimal("0.01")),
        sales_previous_month=sales_prev.quantize(Decimal("0.01")),
        sales_change_pct=sales_change_pct,
        orders_current_month=orders_by_month.get(current_month, 0),
        orders_previous_month=orders_by_month.get(prev_month, 0),
        wastage_current_month=monthly.get(current_month, {}).get("wastage", Decimal("0")).quantize(Decimal("0.01")),
        wastage_previous_month=monthly.get(prev_month, {}).get("wastage", Decimal("0")).quantize(Decimal("0.01")),
    )

    return SellerAnalyticsResponse(
        inventory_valuation=inv_val.quantize(Decimal("0.01")),
        monthly_sales_total=monthly_sales_total.quantize(Decimal("0.01")),
        total_sales_revenue=monthly_sales_total.quantize(Decimal("0.01")),
        total_orders_count=len(orders),
        products_sold=products_sold,
        expired_inventory_units=expired_units,
        expired_stock_value=expired_stock_value.quantize(Decimal("0.01")),
        unsold_expired_batches_count=unsold_expired_batches,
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
        inventory_health_score=inventory_health_score,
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
        deal_performance=deal_perf_items[:10],
        monthly_comparison=monthly_comparison,
    )



def list_activity(
    db: Session,
    user: User,
    *,
    page: int = 1,
    page_size: int = 40,
) -> PaginatedResponse[InventoryActivityResponse]:
    total = (
        db.scalar(
            select(func.count(InventoryActivityLog.id)).where(
                InventoryActivityLog.seller_user_id == user.id
            )
        )
        or 0
    )
    rows = db.scalars(
        select(InventoryActivityLog)
        .where(InventoryActivityLog.seller_user_id == user.id)
        .order_by(InventoryActivityLog.created_at.desc())
        .offset((page - 1) * page_size)
        .limit(page_size)
    ).all()

    inv_ids = {r.inventory_id for r in rows}
    batch_ids = {r.batch_id for r in rows if r.batch_id}
    inv_names = (
        {
            i.id: i.name
            for i in db.scalars(select(Inventory).where(Inventory.id.in_(inv_ids))).all()
        }
        if inv_ids
        else {}
    )
    batch_nums = (
        {
            b.id: b.batch_number
            for b in db.scalars(select(InventoryBatch).where(InventoryBatch.id.in_(batch_ids))).all()
        }
        if batch_ids
        else {}
    )

    items = [
        InventoryActivityResponse(
            id=r.id,
            inventory_id=r.inventory_id,
            inventory_name=inv_names.get(r.inventory_id),
            batch_id=r.batch_id,
            batch_number=batch_nums.get(r.batch_id) if r.batch_id else None,
            event_type=r.event_type,
            quantity_delta=r.quantity_delta,
            revenue_impact=r.revenue_impact,
            note=r.note,
            created_at=r.created_at,
        )
        for r in rows
    ]
    total_pages = max(1, math.ceil(total / page_size)) if page_size > 0 else 1
    return PaginatedResponse(
        items=items,
        total=total,
        page=page,
        page_size=page_size,
        total_pages=total_pages,
    )


def _parse_flexible_date(raw: str | None) -> date | None:
    if not raw:
        return None
    s = raw.strip()
    if not s:
        return None
    # ISO YYYY-MM-DD
    try:
        return date.fromisoformat(s[:10])
    except ValueError:
        pass
    # Indian DD/MM/YYYY or DD-MM-YYYY
    for fmt in ("%d/%m/%Y", "%d-%m-%Y", "%d.%m.%Y", "%d/%m/%y", "%d-%m-%y"):
        try:
            return datetime.strptime(s, fmt).date()
        except ValueError:
            continue
    return None


def _parse_decimal(raw: str | None, default: Decimal | None = None) -> Decimal | None:
    if raw is None or not str(raw).strip():
        return default
    try:
        return Decimal(str(raw).strip().replace(",", ""))
    except (InvalidOperation, ValueError):
        return default


def bulk_create_inventory(
    db: Session,
    user: User,
    payload: BulkInventoryRequest,
) -> BulkInventoryResponse:
    created: list[InventoryResponse] = []
    errors: list[BulkInventoryRowError] = []

    for idx, item in enumerate(payload.items, start=1):
        try:
            resp = create_inventory_item(db, user, item)
            created.append(resp)
        except AppException as exc:
            db.rollback()
            errors.append(
                BulkInventoryRowError(row=idx, name=item.name, reason=exc.message)
            )
        except Exception as exc:
            db.rollback()
            errors.append(
                BulkInventoryRowError(row=idx, name=item.name, reason=str(exc))
            )

    return BulkInventoryResponse(
        created_count=len(created),
        skipped_count=len(errors),
        errors=errors,
        created_items=created,
    )


def import_inventory_csv(
    db: Session,
    user: User,
    csv_bytes: bytes,
) -> BulkInventoryResponse:
    if not csv_bytes:
        raise AppException("CSV file is empty", status_code=400)
    try:
        text = csv_bytes.decode("utf-8-sig")
    except UnicodeDecodeError:
        try:
            text = csv_bytes.decode("latin-1")
        except Exception as exc:
            raise AppException(f"Unable to decode CSV file: {exc}", status_code=400)

    reader = csv.DictReader(io.StringIO(text))
    if not reader.fieldnames:
        raise AppException("CSV file is missing a header row", status_code=400)

    created: list[InventoryResponse] = []
    errors: list[BulkInventoryRowError] = []

    for row_num, raw_row in enumerate(reader, start=2):
        row = {(k or "").strip().lower(): (v or "").strip() for k, v in raw_row.items()}
        name = row.get("name") or row.get("product_name") or ""
        if not name:
            errors.append(BulkInventoryRowError(row=row_num, name=None, reason="Missing product name"))
            continue

        raw_exp = row.get("expiry_date") or row.get("expiry") or row.get("exp") or ""
        exp_date = _parse_flexible_date(raw_exp)
        if raw_exp and exp_date is None:
            errors.append(
                BulkInventoryRowError(row=row_num, name=name, reason=f"Invalid expiry date '{raw_exp}'")
            )
            continue

        raw_mfg = row.get("manufacturing_date") or row.get("mfg_date") or row.get("mfg") or ""
        mfg_date = _parse_flexible_date(raw_mfg)
        if raw_mfg and mfg_date is None:
            errors.append(
                BulkInventoryRowError(row=row_num, name=name, reason=f"Invalid manufacturing date '{raw_mfg}'")
            )
            continue

        if mfg_date and exp_date and exp_date < mfg_date:
            errors.append(
                BulkInventoryRowError(
                    row=row_num,
                    name=name,
                    reason=f"Expiry ({exp_date}) precedes manufacturing date ({mfg_date})",
                )
            )
            continue

        qty = _parse_decimal(row.get("quantity") or row.get("qty"), Decimal("1"))
        if qty is None or qty <= 0:
            errors.append(BulkInventoryRowError(row=row_num, name=name, reason="Quantity must be > 0"))
            continue

        purchase_price = _parse_decimal(row.get("purchase_price") or row.get("cost_price"), Decimal("0"))
        selling_price = _parse_decimal(
            row.get("selling_price") or row.get("mrp") or row.get("price"),
            Decimal("0.01"),
        )
        if purchase_price is None or purchase_price < 0:
            errors.append(BulkInventoryRowError(row=row_num, name=name, reason="Invalid purchase_price"))
            continue
        if selling_price is None or selling_price <= 0:
            errors.append(BulkInventoryRowError(row=row_num, name=name, reason="Invalid selling_price/mrp"))
            continue

        batch_no = row.get("batch_number") or row.get("batch") or (
            f"CSV-{exp_date.strftime('%y%m%d')}-{row_num}" if exp_date else None
        )
        req = InventoryCreateRequest(
            name=name[:160],
            brand=row.get("brand") or None,
            category_name=row.get("category") or row.get("category_name") or "Food",
            sku=row.get("sku") or None,
            barcode=row.get("barcode") or None,
            unit=(row.get("unit") or "unit")[:32],
            description=row.get("description") or None,
            initial_batch_number=batch_no if exp_date else None,
            initial_expiry_date=exp_date,
            initial_manufacturing_date=mfg_date,
            initial_quantity=qty if exp_date else None,
            initial_purchase_price=purchase_price if exp_date else None,
            initial_selling_price=selling_price if exp_date else None,
            allow_duplicate_barcode=False,
        )
        try:
            resp = create_inventory_item(db, user, req)
            created.append(resp)
        except AppException as exc:
            db.rollback()
            errors.append(BulkInventoryRowError(row=row_num, name=name, reason=exc.message))
        except Exception as exc:
            db.rollback()
            errors.append(BulkInventoryRowError(row=row_num, name=name, reason=str(exc)))

    return BulkInventoryResponse(
        created_count=len(created),
        skipped_count=len(errors),
        errors=errors,
        created_items=created,
    )


def delete_deal(db: Session, user: User, deal_id: str) -> None:
    deal = db.scalar(select(Deal).where(Deal.id == deal_id, Deal.seller_user_id == user.id))
    if deal is None:
        raise NotFoundException("Deal not found")
    deleted_id = deal.id
    enqueue_sync_event(
        db,
        event_type=EVENT_DEAL_DELETED,
        entity_type="deal",
        entity_id=deleted_id,
        scope="marketplace",
        payload={"deal_id": deleted_id},
    )
    db.delete(deal)
    db.commit()


def cleanup_expired_deals(db: Session, user: User) -> DealCleanupResponse:
    today = local_today(user.timezone)
    deals = db.scalars(select(Deal).where(Deal.seller_user_id == user.id)).all()
    removed = 0
    for d in deals:
        if d.status in (DealStatus.EXPIRED, DealStatus.SOLD_OUT) or d.expiry_date < today:
            enqueue_sync_event(
                db,
                event_type=EVENT_DEAL_DELETED,
                entity_type="deal",
                entity_id=d.id,
                scope="marketplace",
                payload={"deal_id": d.id},
            )
            db.delete(d)
            removed += 1
    db.commit()
    return DealCleanupResponse(
        removed_count=removed,
        message=f"Removed {removed} expired or sold-out offer(s)",
    )


def list_participating_shops(
    db: Session,
    *,
    search: str | None = None,
    category: str | None = None,
    lat: float | None = None,
    lon: float | None = None,
) -> list[SellerSummaryResponse]:
    today = local_today("UTC")
    query = select(SellerProfile).join(User, SellerProfile.user_id == User.id)
    if category:
        query = query.where(func.lower(SellerProfile.business_category) == category.strip().lower())
    if search:
        pattern = f"%{search.strip()}%"
        query = query.where(
            or_(
                SellerProfile.business_name.ilike(pattern),
                SellerProfile.business_address.ilike(pattern),
                SellerProfile.business_category.ilike(pattern),
            )
        )
    profiles = db.scalars(query).all()
    if not profiles:
        return []

    seller_ids = [p.user_id for p in profiles]
    active_counts_rows = db.execute(
        select(Deal.seller_user_id, func.count(Deal.id))
        .where(
            Deal.seller_user_id.in_(seller_ids),
            Deal.status == DealStatus.ACTIVE,
            Deal.expiry_date >= today,
        )
        .group_by(Deal.seller_user_id)
    ).all()
    active_counts = {sid: int(cnt) for sid, cnt in active_counts_rows}

    summaries: list[SellerSummaryResponse] = []
    for sp in profiles:
        dist = None
        if lat is not None and lon is not None and sp.latitude is not None and sp.longitude is not None:
            dist = round(haversine_km(lat, lon, sp.latitude, sp.longitude), 2)
        summaries.append(
            SellerSummaryResponse(
                user_id=sp.user_id,
                business_name=sp.business_name,
                business_category=sp.business_category,
                business_address=sp.business_address,
                logo_url=sp.logo_url,
                verification_status=sp.verification_status,
                latitude=sp.latitude,
                longitude=sp.longitude,
                phone=sp.user.phone if sp.user else None,
                active_deals_count=active_counts.get(sp.user_id, 0),
                distance_km=dist,
            )
        )

    if lat is not None and lon is not None:
        summaries.sort(key=lambda s: (s.distance_km is None, s.distance_km or 999999.0))
    else:
        summaries.sort(key=lambda s: (-s.active_deals_count, s.business_name.lower()))
    return summaries
