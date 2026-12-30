"""Consumer dashboard, product CRUD, barcode lookup, and analytics service."""
from collections import defaultdict
from datetime import date, timedelta
from decimal import Decimal
import math

from sqlalchemy import func, or_, select
from sqlalchemy.orm import Session

from app.core.exceptions import AppException, ConflictException, NotFoundException
from app.core.realtime import (
    EVENT_PRODUCT_EXPIRY_UPDATED,
    enqueue_sync_event,
)
from app.models.catalog import Product, ProductCategory
from app.models.consumer import ConsumerProduct
from app.models.enums import ConsumerProductOutcome, ExpiryStatus, OrderStatus
from app.models.seller import Deal, Order
from app.models.user import User
from app.schemas.common import CategoryResponse, PaginatedResponse
from app.schemas.consumer import (
    BarcodeLookupResponse,
    CategoryCountPoint,
    ConsumerAnalyticsResponse,
    ConsumerDashboardResponse,
    ConsumerDuplicateCheckResponse,
    ConsumerMonthlyComparison,
    ConsumerProductCreateRequest,
    ConsumerProductResponse,
    ConsumerProductUpdateRequest,
    ExpiryDistributionBucket,
    MonthlyTrendPoint,
    UpcomingReminderItem,
)
from app.utils.expiry import compute_expiry_status, days_until_expiry
from app.utils.time import local_today, utc_now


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


def _to_response(item: ConsumerProduct, tz_name: str) -> ConsumerProductResponse:
    today = local_today(tz_name)
    remaining = days_until_expiry(item.expiry_date, today)
    status = compute_expiry_status(item.expiry_date, today)
    return ConsumerProductResponse(
        id=item.id,
        name=item.name,
        brand=item.brand,
        category_id=item.category_id,
        category=CategoryResponse.model_validate(item.category) if item.category else None,
        purchase_date=item.purchase_date,
        expiry_date=item.expiry_date,
        quantity=item.quantity,
        unit=item.unit,
        storage_location=item.storage_location,
        estimated_value=item.estimated_value,
        image_url=item.image_url,
        barcode=item.barcode,
        notes=item.notes,
        outcome=item.outcome,
        outcome_at=item.outcome_at,
        days_until_expiry=remaining,
        expiry_status=status,
        created_at=item.created_at,
        updated_at=item.updated_at,
    )


def get_dashboard(db: Session, user: User) -> ConsumerDashboardResponse:
    today = local_today(user.timezone)
    items = db.scalars(
        select(ConsumerProduct)
        .where(ConsumerProduct.consumer_user_id == user.id)
        .order_by(ConsumerProduct.created_at.desc())
    ).all()

    active_items = [i for i in items if i.outcome == ConsumerProductOutcome.ACTIVE]
    consumed_count = sum(1 for i in items if i.outcome == ConsumerProductOutcome.CONSUMED)
    expiring_soon = 0
    expiring_today = 0
    expired = 0
    upcoming: list[UpcomingReminderItem] = []

    for item in active_items:
        st = compute_expiry_status(item.expiry_date, today)
        rem = days_until_expiry(item.expiry_date, today)
        if st == ExpiryStatus.EXPIRED:
            expired += 1
        elif st == ExpiryStatus.EXPIRING_TODAY:
            expiring_today += 1
            expiring_soon += 1
        elif st == ExpiryStatus.EXPIRING_SOON:
            expiring_soon += 1
        if 0 <= rem <= 7:
            upcoming.append(
                UpcomingReminderItem(
                    product_id=item.id,
                    product_name=item.name,
                    expiry_date=item.expiry_date,
                    days_until_expiry=rem,
                    expiry_status=st,
                    category_name=item.category.name if item.category else None,
                )
            )

    upcoming.sort(key=lambda r: r.days_until_expiry)
    greeting_name = (
        user.consumer_profile.full_name.split()[0]
        if user.consumer_profile and user.consumer_profile.full_name
        else "there"
    )

    return ConsumerDashboardResponse(
        greeting_name=greeting_name,
        total_tracked=len(active_items),
        expiring_soon=expiring_soon,
        expiring_today=expiring_today,
        expired=expired,
        consumed_count=consumed_count,
        recently_added=[_to_response(i, user.timezone) for i in active_items[:5]],
        upcoming_reminders=upcoming[:6],
    )


def list_products(
    db: Session,
    user: User,
    *,
    search: str | None = None,
    category_id: str | None = None,
    status_filter: ExpiryStatus | None = None,
    outcome_filter: ConsumerProductOutcome | None = ConsumerProductOutcome.ACTIVE,
    sort_by: str = "expiry_date",
    sort_dir: str = "asc",
    page: int = 1,
    page_size: int = 20,
) -> PaginatedResponse[ConsumerProductResponse]:
    query = select(ConsumerProduct).where(ConsumerProduct.consumer_user_id == user.id)
    if outcome_filter is not None:
        query = query.where(ConsumerProduct.outcome == outcome_filter)
    if category_id:
        query = query.where(ConsumerProduct.category_id == category_id)
    if search:
        pattern = f"%{search.strip()}%"
        query = query.where(
            or_(
                ConsumerProduct.name.ilike(pattern),
                ConsumerProduct.brand.ilike(pattern),
                ConsumerProduct.barcode.ilike(pattern),
                ConsumerProduct.storage_location.ilike(pattern),
            )
        )

    order_col = {
        "expiry_date": ConsumerProduct.expiry_date,
        "name": ConsumerProduct.name,
        "created_at": ConsumerProduct.created_at,
    }.get(sort_by, ConsumerProduct.expiry_date)
    ordered_col = order_col.desc() if sort_dir == "desc" else order_col.asc()

    # Fast SQL-level pagination when no dynamic expiry_status filter is requested
    if status_filter is None:
        total = db.scalar(select(func.count()).select_from(query.subquery())) or 0
        offset = (page - 1) * page_size
        page_models = db.scalars(query.order_by(ordered_col).offset(offset).limit(page_size)).all()
        page_items = [_to_response(item, user.timezone) for item in page_models]
        total_pages = max(1, math.ceil(total / page_size)) if page_size > 0 else 1
        return PaginatedResponse(
            items=page_items,
            total=total,
            page=page,
            page_size=page_size,
            total_pages=total_pages,
        )

    rows = [_to_response(item, user.timezone) for item in db.scalars(query.order_by(ordered_col)).all()]
    rows = [r for r in rows if r.expiry_status == status_filter]

    total = len(rows)
    start = (page - 1) * page_size
    page_items = rows[start : start + page_size]
    total_pages = max(1, math.ceil(total / page_size)) if page_size > 0 else 1

    return PaginatedResponse(
        items=page_items,
        total=total,
        page=page,
        page_size=page_size,
        total_pages=total_pages,
    )


def get_product(db: Session, user: User, product_id: str) -> ConsumerProductResponse:
    item = db.scalar(
        select(ConsumerProduct).where(
            ConsumerProduct.id == product_id,
            ConsumerProduct.consumer_user_id == user.id,
        )
    )
    if item is None:
        raise NotFoundException("Product not found")
    return _to_response(item, user.timezone)


def check_duplicate_product(
    db: Session,
    user: User,
    *,
    barcode: str | None = None,
    expiry_date=None,
    name: str | None = None,
) -> ConsumerDuplicateCheckResponse:
    clean_barcode = barcode.strip() if barcode else None
    if clean_barcode and expiry_date is not None:
        existing = db.scalar(
            select(ConsumerProduct).where(
                ConsumerProduct.consumer_user_id == user.id,
                ConsumerProduct.outcome == ConsumerProductOutcome.ACTIVE,
                ConsumerProduct.barcode == clean_barcode,
                ConsumerProduct.expiry_date == expiry_date,
            )
        )
        if existing:
            return ConsumerDuplicateCheckResponse(
                duplicate_found=True,
                existing_product_id=existing.id,
                existing_product_name=existing.name,
                existing_expiry_date=existing.expiry_date,
                existing_quantity=existing.quantity,
                barcode=existing.barcode,
                match_reason="barcode_and_expiry",
            )
    if name and expiry_date is not None:
        clean_name = name.strip().lower()
        existing = db.scalar(
            select(ConsumerProduct).where(
                ConsumerProduct.consumer_user_id == user.id,
                ConsumerProduct.outcome == ConsumerProductOutcome.ACTIVE,
                func.lower(ConsumerProduct.name) == clean_name,
                ConsumerProduct.expiry_date == expiry_date,
            )
        )
        if existing:
            return ConsumerDuplicateCheckResponse(
                duplicate_found=True,
                existing_product_id=existing.id,
                existing_product_name=existing.name,
                existing_expiry_date=existing.expiry_date,
                existing_quantity=existing.quantity,
                barcode=existing.barcode,
                match_reason="name_and_expiry",
            )
    return ConsumerDuplicateCheckResponse(duplicate_found=False, barcode=clean_barcode)


def create_product(
    db: Session, user: User, payload: ConsumerProductCreateRequest
) -> ConsumerProductResponse:
    if payload.purchase_date and payload.expiry_date < payload.purchase_date:
        raise AppException("Expiry date cannot be earlier than purchase date", status_code=422)

    barcode = payload.barcode.strip() if payload.barcode else None
    if not payload.allow_duplicate and barcode:
        dup = db.scalar(
            select(ConsumerProduct).where(
                ConsumerProduct.consumer_user_id == user.id,
                ConsumerProduct.outcome == ConsumerProductOutcome.ACTIVE,
                ConsumerProduct.barcode == barcode,
                ConsumerProduct.expiry_date == payload.expiry_date,
            )
        )
        if dup is not None:
            raise ConflictException(
                f"'{dup.name}' with barcode {barcode} and expiry {payload.expiry_date.isoformat()} is already tracked",
                code="DUPLICATE_PRODUCT",
            )

    cat_id = _resolve_category_id(db, payload.category_id, payload.category_name)

    # Maintain reusable catalog entry for barcode lookups if a barcode is supplied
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

    item = ConsumerProduct(
        consumer_user_id=user.id,
        product_id=linked_product_id,
        category_id=cat_id,
        name=payload.name.strip(),
        brand=payload.brand.strip() if payload.brand else None,
        purchase_date=payload.purchase_date,
        expiry_date=payload.expiry_date,
        quantity=payload.quantity,
        unit=payload.unit.strip(),
        storage_location=payload.storage_location.strip() if payload.storage_location else None,
        estimated_value=payload.estimated_value,
        image_url=payload.image_url,
        barcode=barcode,
        notes=payload.notes.strip() if payload.notes else None,
    )
    db.add(item)
    db.flush()
    enqueue_sync_event(
        db,
        event_type=EVENT_PRODUCT_EXPIRY_UPDATED,
        entity_type="consumer_product",
        entity_id=item.id,
        scope="user",
        target_user_id=user.id,
        target_role="consumer",
        payload={
            "product_id": item.id,
            "action": "created",
            "name": item.name,
            "expiry_date": item.expiry_date.isoformat(),
            "outcome": item.outcome.value,
        },
    )
    db.commit()
    db.refresh(item)
    return _to_response(item, user.timezone)


def update_product(
    db: Session, user: User, product_id: str, payload: ConsumerProductUpdateRequest
) -> ConsumerProductResponse:
    item = db.scalar(
        select(ConsumerProduct).where(
            ConsumerProduct.id == product_id,
            ConsumerProduct.consumer_user_id == user.id,
        )
    )
    if item is None:
        raise NotFoundException("Product not found")

    if payload.name is not None:
        item.name = payload.name.strip()
    if payload.brand is not None:
        item.brand = payload.brand.strip() or None
    if payload.category_id is not None or payload.category_name is not None:
        item.category_id = _resolve_category_id(db, payload.category_id, payload.category_name)
    if payload.purchase_date is not None:
        item.purchase_date = payload.purchase_date
    if payload.expiry_date is not None:
        item.expiry_date = payload.expiry_date
    if item.purchase_date and item.expiry_date < item.purchase_date:
        raise AppException("Expiry date cannot be earlier than purchase date", status_code=422)
    if payload.quantity is not None:
        item.quantity = payload.quantity
    if payload.unit is not None:
        item.unit = payload.unit.strip()
    if payload.storage_location is not None:
        item.storage_location = payload.storage_location.strip() or None
    if payload.estimated_value is not None:
        item.estimated_value = payload.estimated_value
    if payload.image_url is not None:
        item.image_url = payload.image_url
    if payload.barcode is not None:
        item.barcode = payload.barcode.strip() or None
    if payload.notes is not None:
        item.notes = payload.notes.strip() or None
    if payload.outcome is not None and payload.outcome != item.outcome:
        item.outcome = payload.outcome
        item.outcome_at = utc_now() if payload.outcome != ConsumerProductOutcome.ACTIVE else None

    enqueue_sync_event(
        db,
        event_type=EVENT_PRODUCT_EXPIRY_UPDATED,
        entity_type="consumer_product",
        entity_id=item.id,
        scope="user",
        target_user_id=user.id,
        target_role="consumer",
        payload={
            "product_id": item.id,
            "action": "updated",
            "name": item.name,
            "expiry_date": item.expiry_date.isoformat(),
            "outcome": item.outcome.value,
        },
    )
    db.commit()
    db.refresh(item)
    return _to_response(item, user.timezone)


def delete_product(db: Session, user: User, product_id: str) -> None:
    item = db.scalar(
        select(ConsumerProduct).where(
            ConsumerProduct.id == product_id,
            ConsumerProduct.consumer_user_id == user.id,
        )
    )
    if item is None:
        raise NotFoundException("Product not found")
    enqueue_sync_event(
        db,
        event_type=EVENT_PRODUCT_EXPIRY_UPDATED,
        entity_type="consumer_product",
        entity_id=item.id,
        scope="user",
        target_user_id=user.id,
        target_role="consumer",
        payload={
            "product_id": item.id,
            "action": "deleted",
        },
    )
    db.delete(item)
    db.commit()


def lookup_barcode(db: Session, user: User, barcode_raw: str) -> BarcodeLookupResponse:
    barcode = barcode_raw.strip()
    if not barcode:
        return BarcodeLookupResponse(found=False, barcode=barcode)

    catalog = db.scalar(select(Product).where(Product.barcode == barcode))
    if catalog:
        return BarcodeLookupResponse(
            found=True,
            barcode=barcode,
            name=catalog.name,
            brand=catalog.brand,
            category_id=catalog.category_id,
            category_name=catalog.category.name if catalog.category else None,
            default_unit=catalog.default_unit,
            image_url=catalog.image_url,
            source="internal_catalog",
        )

    own = db.scalar(
        select(ConsumerProduct).where(
            ConsumerProduct.consumer_user_id == user.id,
            ConsumerProduct.barcode == barcode,
        )
    )
    if own:
        return BarcodeLookupResponse(
            found=True,
            barcode=barcode,
            name=own.name,
            brand=own.brand,
            category_id=own.category_id,
            category_name=own.category.name if own.category else None,
            default_unit=own.unit,
            image_url=own.image_url,
            source="user_history",
        )
    return BarcodeLookupResponse(found=False, barcode=barcode)


def get_analytics(
    db: Session,
    user: User,
    start_date: date | None = None,
    end_date: date | None = None,
) -> ConsumerAnalyticsResponse:
    today = local_today(user.timezone)
    item_query = select(ConsumerProduct).where(ConsumerProduct.consumer_user_id == user.id)
    if start_date is not None:
        item_query = item_query.where(ConsumerProduct.expiry_date >= start_date)
    if end_date is not None:
        item_query = item_query.where(ConsumerProduct.expiry_date <= end_date)
    items = db.scalars(item_query).all()

    consumed = 0
    expired_count = 0
    expiring_soon = 0
    active_total = 0
    active_expired = 0
    active_today = 0
    estimated_wastage = Decimal("0")
    estimated_consumed_value = Decimal("0")
    monthly: dict[str, dict[str, int]] = defaultdict(
        lambda: {"expiring": 0, "consumed": 0, "expired": 0}
    )
    cat_map: dict[str, dict[str, Decimal | int]] = defaultdict(
        lambda: {"count": 0, "value": Decimal("0")}
    )
    dist_buckets: dict[str, dict[str, Decimal | int]] = {
        "expired": {"count": 0, "value": Decimal("0")},
        "today": {"count": 0, "value": Decimal("0")},
        "within_3_days": {"count": 0, "value": Decimal("0")},
        "within_7_days": {"count": 0, "value": Decimal("0")},
        "fresh": {"count": 0, "value": Decimal("0")},
    }

    for item in items:
        month_key = item.expiry_date.strftime("%Y-%m")
        status = compute_expiry_status(item.expiry_date, today)
        rem_days = days_until_expiry(item.expiry_date, today)
        val = Decimal(item.estimated_value) if item.estimated_value else Decimal("0")
        cat_name = item.category.name if item.category else "Uncategorized"
        cat_map[cat_name]["count"] = int(cat_map[cat_name]["count"]) + 1
        if item.estimated_value:
            cat_map[cat_name]["value"] = Decimal(cat_map[cat_name]["value"]) + val

        if item.outcome == ConsumerProductOutcome.CONSUMED:
            consumed += 1
            monthly[month_key]["consumed"] += 1
            if item.estimated_value:
                estimated_consumed_value += val
        elif item.outcome == ConsumerProductOutcome.EXPIRED_DISCARDED or status == ExpiryStatus.EXPIRED:
            expired_count += 1
            monthly[month_key]["expired"] += 1
            if item.estimated_value:
                estimated_wastage += val
            dist_buckets["expired"]["count"] = int(dist_buckets["expired"]["count"]) + 1
            dist_buckets["expired"]["value"] = Decimal(dist_buckets["expired"]["value"]) + val
            if item.outcome == ConsumerProductOutcome.ACTIVE:
                active_total += 1
                active_expired += 1
        else:
            active_total += 1
            monthly[month_key]["expiring"] += 1
            if status in (ExpiryStatus.EXPIRING_SOON, ExpiryStatus.EXPIRING_TODAY):
                expiring_soon += 1
            if rem_days == 0:
                active_today += 1
                bucket_key = "today"
            elif rem_days <= 3:
                bucket_key = "within_3_days"
            elif rem_days <= 7:
                bucket_key = "within_7_days"
            else:
                bucket_key = "fresh"
            dist_buckets[bucket_key]["count"] = int(dist_buckets[bucket_key]["count"]) + 1
            dist_buckets[bucket_key]["value"] = Decimal(dist_buckets[bucket_key]["value"]) + val

    # Real savings from non-cancelled marketplace reservations/orders
    order_query = select(Order).where(
        Order.consumer_user_id == user.id,
        Order.status != OrderStatus.CANCELLED,
    )
    orders = db.scalars(order_query).all()
    if start_date or end_date:
        orders = [
            o
            for o in orders
            if (start_date is None or o.created_at.date() >= start_date)
            and (end_date is None or o.created_at.date() <= end_date)
        ]
    deal_ids = {o.deal_id for o in orders if o.deal_id}
    deals = db.scalars(select(Deal).where(Deal.id.in_(deal_ids))).all() if deal_ids else []
    deal_map = {d.id: d for d in deals}

    current_month = today.strftime("%Y-%m")
    prev_month = (today.replace(day=1) - timedelta(days=1)).strftime("%Y-%m")
    savings_by_month: dict[str, Decimal] = defaultdict(lambda: Decimal("0"))

    money_saved = Decimal("0")
    total_discount_spend = Decimal("0")
    for o in orders:
        total_discount_spend += Decimal(o.total_price)
        deal = deal_map.get(o.deal_id) if o.deal_id else None
        if deal:
            per_unit_saved = max(Decimal("0"), Decimal(deal.original_price) - Decimal(o.unit_price))
            saved = per_unit_saved * Decimal(o.quantity)
            money_saved += saved
            savings_by_month[o.created_at.strftime("%Y-%m")] += saved

    resolved_count = consumed + expired_count
    waste_reduction_pct = (
        (Decimal(consumed) / Decimal(resolved_count) * Decimal("100")).quantize(Decimal("0.01"))
        if resolved_count > 0
        else Decimal("0.00")
    )

    # Pantry health score (0-100):
    # 60% weight on waste-free consumption ratio, 40% weight on active non-expired/non-today freshness.
    waste_free_ratio = (consumed / resolved_count) if resolved_count > 0 else 1.0
    active_fresh_ratio = (
        (active_total - active_expired - active_today) / active_total
        if active_total > 0
        else 1.0
    )
    pantry_health_score = int(round(max(0.0, min(100.0, 100.0 * (0.60 * waste_free_ratio + 0.40 * active_fresh_ratio)))))

    trends = [
        MonthlyTrendPoint(
            month=m,
            expiring_count=vals["expiring"],
            consumed_count=vals["consumed"],
            expired_count=vals["expired"],
        )
        for m, vals in sorted(monthly.items())
    ]
    distribution = [
        CategoryCountPoint(
            category=cat,
            count=int(vals["count"]),
            estimated_value=Decimal(vals["value"]).quantize(Decimal("0.01")),
        )
        for cat, vals in sorted(cat_map.items(), key=lambda kv: int(kv[1]["count"]), reverse=True)
    ]
    expiry_labels = [
        ("expired", "Expired"),
        ("today", "Expiring today"),
        ("within_3_days", "1-3 days"),
        ("within_7_days", "4-7 days"),
        ("fresh", "Fresh (8+ days)"),
    ]
    expiry_distribution = [
        ExpiryDistributionBucket(
            bucket=key,
            label=label,
            count=int(dist_buckets[key]["count"]),
            estimated_value=Decimal(dist_buckets[key]["value"]).quantize(Decimal("0.01")),
        )
        for key, label in expiry_labels
    ]
    monthly_comparison = ConsumerMonthlyComparison(
        current_month=current_month,
        previous_month=prev_month,
        consumed_current_month=monthly.get(current_month, {}).get("consumed", 0),
        consumed_previous_month=monthly.get(prev_month, {}).get("consumed", 0),
        expired_current_month=monthly.get(current_month, {}).get("expired", 0),
        expired_previous_month=monthly.get(prev_month, {}).get("expired", 0),
        savings_current_month=savings_by_month[current_month].quantize(Decimal("0.01")),
        savings_previous_month=savings_by_month[prev_month].quantize(Decimal("0.01")),
    )

    return ConsumerAnalyticsResponse(
        total_tracked=len(items),
        consumed_before_expiry=consumed,
        products_saved_from_expiry=consumed,
        expired_count=expired_count,
        active_expiring_soon=expiring_soon,
        estimated_wastage=estimated_wastage.quantize(Decimal("0.01")),
        money_saved_on_deals=money_saved.quantize(Decimal("0.01")),
        discounted_orders_count=len(orders),
        total_discount_spend=total_discount_spend.quantize(Decimal("0.01")),
        estimated_value_consumed=estimated_consumed_value.quantize(Decimal("0.01")),
        waste_reduction_rate_pct=waste_reduction_pct,
        pantry_health_score=pantry_health_score,
        date_from=start_date,
        date_to=end_date,
        monthly_trends=trends[-12:],
        category_distribution=distribution,
        expiry_distribution=expiry_distribution,
        monthly_comparison=monthly_comparison,
    )
