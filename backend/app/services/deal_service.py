"""Consumer deal discovery, personalization, nearby shops, favorites, real orders, and reporting."""
from decimal import Decimal
import math

from sqlalchemy import or_, select
from sqlalchemy.orm import Session

from app.core.exceptions import AppException, ForbiddenException, NotFoundException
from app.core.realtime import (
    EVENT_BATCH_UPDATED,
    EVENT_DEAL_UPDATED,
    EVENT_ORDER_CREATED,
    EVENT_ORDER_UPDATED,
    enqueue_sync_event,
)
from app.models.consumer import ConsumerPreference, Favorite, RecentlyViewedDeal
from app.models.enums import (
    BatchEventType,
    DealStatus,
    NotificationType,
    OrderStatus,
    StockStatus,
    VerificationStatus,
)
from app.models.seller import Deal, InventoryActivityLog, Order
from app.models.system import ProductReport
from app.models.user import SellerProfile, User
from app.schemas.common import PaginatedResponse
from app.schemas.intelligence import (
    ConsumerPreferenceResponse,
    ConsumerPreferenceUpdateRequest,
    NearbyShopResponse,
    PersonalizedDealsResponse,
)
from app.schemas.seller import (
    DealResponse,
    OrderCreateRequest,
    OrderResponse,
    ReportCreateRequest,
    SellerSummaryResponse,
)
from app.services.intelligence_service import (
    check_batch_sale_safety,
    classify_risk_level,
    get_policy_for_category,
    load_policy_map,
)
from app.services.notification_service import create_notification
from app.utils.expiry import days_until_expiry
from app.utils.geo import haversine_km
from app.utils.time import ensure_utc, local_today, utc_now


def _parse_csv_ids(raw: str | None) -> list[str]:
    if not raw:
        return []
    return [part.strip() for part in raw.split(",") if part.strip()]


def _get_or_create_consumer_pref(db: Session, user_id: str) -> ConsumerPreference:
    pref = db.scalar(select(ConsumerPreference).where(ConsumerPreference.user_id == user_id))
    if pref is None:
        pref = ConsumerPreference(user_id=user_id)
        db.add(pref)
        db.flush()
    return pref


def _deactivate_stale_deals(db: Session) -> None:
    today = local_today("UTC")
    now = utc_now()
    policy_map = load_policy_map(db)
    active_deals = db.scalars(select(Deal).where(Deal.status == DealStatus.ACTIVE)).all()
    deactivated: list[tuple[str, str]] = []

    for deal in active_deals:
        valid_until = ensure_utc(deal.valid_until)
        new_status: DealStatus | None = None
        reason: str | None = None
        if deal.expiry_date < today:
            new_status = DealStatus.EXPIRED
            reason = "Batch has expired"
        elif valid_until and valid_until <= now:
            new_status = DealStatus.EXPIRED
            reason = "Listing validity ended"
        elif deal.available_quantity <= 0 or (deal.batch and deal.batch.quantity <= 0):
            new_status = DealStatus.SOLD_OUT
            reason = "Available quantity reached zero"
        elif deal.batch:
            policy = get_policy_for_category(policy_map, deal.category_id)
            safe, safety_reason = check_batch_sale_safety(deal.batch, today, policy)
            if not safe:
                new_status = DealStatus.EXPIRED
                reason = safety_reason or "Underlying batch is unsafe or expired"

        if new_status is not None:
            deal.status = new_status
            deal.deactivation_reason = reason
            deactivated.append((deal.id, new_status.value))
            enqueue_sync_event(
                db,
                event_type=EVENT_DEAL_UPDATED,
                entity_type="deal",
                entity_id=deal.id,
                scope="marketplace",
                payload={"deal_id": deal.id, "status": new_status.value, "action": "deactivated"},
            )

    if deactivated:
        db.commit()


def _is_deal_live_and_valid(deal: Deal, today, now, policy_map) -> bool:
    if deal.status != DealStatus.ACTIVE:
        return False
    if deal.available_quantity <= 0 or deal.expiry_date < today:
        return False
    valid_from = ensure_utc(deal.valid_from)
    valid_until = ensure_utc(deal.valid_until)
    if valid_from and valid_from > now:
        return False
    if valid_until and valid_until <= now:
        return False
    if deal.batch:
        policy = get_policy_for_category(policy_map, deal.category_id)
        safe, _ = check_batch_sale_safety(deal.batch, today, policy)
        if not safe:
            return False
    return True


def _map_deal(
    deal: Deal,
    seller_profile: SellerProfile | None,
    favorite_ids: set[str],
    user_lat: float | None,
    user_lon: float | None,
    policy_map: dict | None = None,
) -> DealResponse:
    today = local_today("UTC")
    distance = None
    if (
        user_lat is not None
        and user_lon is not None
        and seller_profile
        and seller_profile.latitude is not None
        and seller_profile.longitude is not None
    ):
        distance = haversine_km(
            user_lat, user_lon, seller_profile.latitude, seller_profile.longitude
        )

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
        seller_name=seller_profile.business_name if seller_profile else "Store",
        seller_address=seller_profile.business_address if seller_profile else "",
        seller_category=seller_profile.business_category if seller_profile else "",
        seller_verified=(
            seller_profile.verification_status == VerificationStatus.APPROVED
            if seller_profile
            else False
        ),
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
        distance_km=distance,
        is_favorite=deal.id in favorite_ids,
        views_count=deal.views_count,
        saves_count=deal.saves_count,
        recommended_discount_pct=deal.recommended_discount_pct,
        seller_latitude=seller_profile.latitude if seller_profile else None,
        seller_longitude=seller_profile.longitude if seller_profile else None,
        savings_amount=savings,
        risk_level=risk,
        created_at=deal.created_at,
    )


def _resolve_effective_coords(
    db: Session,
    current_user: User | None,
    lat: float | None,
    lon: float | None,
) -> tuple[float | None, float | None, str | None, float]:
    """Use query coords if provided, otherwise fall back to saved manual consumer location."""
    if lat is not None and lon is not None:
        return lat, lon, "Current location", 10.0
    if current_user:
        pref = db.scalar(
            select(ConsumerPreference).where(ConsumerPreference.user_id == current_user.id)
        )
        if pref and pref.manual_latitude is not None and pref.manual_longitude is not None:
            return (
                pref.manual_latitude,
                pref.manual_longitude,
                pref.manual_location_name or "Selected area",
                pref.search_radius_km,
            )
    return None, None, None, 10.0


def discover_deals(
    db: Session,
    *,
    current_user: User | None = None,
    search: str | None = None,
    category_id: str | None = None,
    seller_user_id: str | None = None,
    min_price: Decimal | None = None,
    max_price: Decimal | None = None,
    max_distance_km: float | None = None,
    sort_by: str = "discount",
    lat: float | None = None,
    lon: float | None = None,
    page: int = 1,
    page_size: int = 20,
) -> PaginatedResponse[DealResponse]:
    _deactivate_stale_deals(db)
    today = local_today("UTC")
    now = utc_now()
    policy_map = load_policy_map(db)
    eff_lat, eff_lon, _, _ = _resolve_effective_coords(db, current_user, lat, lon)

    query = select(Deal).where(
        Deal.status == DealStatus.ACTIVE,
        Deal.available_quantity > 0,
        Deal.expiry_date >= today,
    )
    if category_id:
        query = query.where(Deal.category_id == category_id)
    if seller_user_id:
        query = query.where(Deal.seller_user_id == seller_user_id)
    if min_price is not None:
        query = query.where(Deal.discounted_price >= min_price)
    if max_price is not None:
        query = query.where(Deal.discounted_price <= max_price)
    if search:
        pattern = f"%{search.strip()}%"
        query = query.where(or_(Deal.title.ilike(pattern), Deal.description.ilike(pattern)))

    deals = [
        d for d in db.scalars(query).all() if _is_deal_live_and_valid(d, today, now, policy_map)
    ]
    seller_ids = {d.seller_user_id for d in deals}
    sellers = (
        db.scalars(select(SellerProfile).where(SellerProfile.user_id.in_(seller_ids))).all()
        if seller_ids
        else []
    )
    seller_map = {s.user_id: s for s in sellers}

    fav_ids: set[str] = set()
    if current_user:
        fav_ids = set(
            db.scalars(
                select(Favorite.deal_id).where(Favorite.consumer_user_id == current_user.id)
            ).all()
        )

    mapped = [
        _map_deal(d, seller_map.get(d.seller_user_id), fav_ids, eff_lat, eff_lon, policy_map)
        for d in deals
    ]
    if max_distance_km is not None and eff_lat is not None and eff_lon is not None:
        mapped = [
            d for d in mapped if d.distance_km is not None and d.distance_km <= max_distance_km
        ]

    if sort_by == "price_asc":
        mapped.sort(key=lambda d: d.discounted_price)
    elif sort_by == "price_desc":
        mapped.sort(key=lambda d: d.discounted_price, reverse=True)
    elif sort_by == "expiry":
        mapped.sort(key=lambda d: (d.expiry_date, -d.discount_percentage))
    elif sort_by == "distance":
        mapped.sort(key=lambda d: d.distance_km if d.distance_km is not None else 999999.0)
    else:  # highest discount first
        mapped.sort(key=lambda d: d.discount_percentage, reverse=True)

    total = len(mapped)
    start = (page - 1) * page_size
    total_pages = max(1, math.ceil(total / page_size)) if page_size > 0 else 1
    return PaginatedResponse(
        items=mapped[start : start + page_size],
        total=total,
        page=page,
        page_size=page_size,
        total_pages=total_pages,
    )


def get_deal_detail(
    db: Session,
    deal_id: str,
    current_user: User | None = None,
    lat: float | None = None,
    lon: float | None = None,
    track_view: bool = True,
) -> DealResponse:
    _deactivate_stale_deals(db)
    deal = db.get(Deal, deal_id)
    if deal is None:
        raise NotFoundException("Deal not found")
    policy_map = load_policy_map(db)
    eff_lat, eff_lon, _, _ = _resolve_effective_coords(db, current_user, lat, lon)

    if track_view:
        deal.views_count = (deal.views_count or 0) + 1
        if current_user:
            existing_view = db.scalar(
                select(RecentlyViewedDeal).where(
                    RecentlyViewedDeal.consumer_user_id == current_user.id,
                    RecentlyViewedDeal.deal_id == deal.id,
                )
            )
            if existing_view:
                existing_view.viewed_at = utc_now()
            else:
                db.add(
                    RecentlyViewedDeal(
                        consumer_user_id=current_user.id,
                        deal_id=deal.id,
                        viewed_at=utc_now(),
                    )
                )
        db.commit()
        db.refresh(deal)

    sp = db.scalar(select(SellerProfile).where(SellerProfile.user_id == deal.seller_user_id))
    fav_ids: set[str] = set()
    if current_user:
        exists = db.scalar(
            select(Favorite).where(
                Favorite.consumer_user_id == current_user.id, Favorite.deal_id == deal.id
            )
        )
        if exists:
            fav_ids.add(deal.id)
    return _map_deal(deal, sp, fav_ids, eff_lat, eff_lon, policy_map)


def get_seller_summary(db: Session, seller_user_id: str) -> SellerSummaryResponse:
    sp = db.scalar(select(SellerProfile).where(SellerProfile.user_id == seller_user_id))
    if sp is None:
        raise NotFoundException("Seller not found")
    u = db.get(User, seller_user_id)
    return SellerSummaryResponse(
        user_id=sp.user_id,
        business_name=sp.business_name,
        business_category=sp.business_category,
        business_address=sp.business_address,
        logo_url=sp.logo_url,
        verification_status=sp.verification_status,
        latitude=sp.latitude,
        longitude=sp.longitude,
        phone=u.phone if u else None,
    )


def discover_nearby_shops(
    db: Session,
    *,
    current_user: User | None = None,
    lat: float | None = None,
    lon: float | None = None,
    radius_km: float | None = None,
    search: str | None = None,
) -> list[NearbyShopResponse]:
    _deactivate_stale_deals(db)
    today = local_today("UTC")
    now = utc_now()
    policy_map = load_policy_map(db)
    eff_lat, eff_lon, _, pref_radius = _resolve_effective_coords(db, current_user, lat, lon)
    eff_radius = radius_km if radius_km is not None else pref_radius

    deals = [
        d
        for d in db.scalars(
            select(Deal).where(
                Deal.status == DealStatus.ACTIVE,
                Deal.available_quantity > 0,
                Deal.expiry_date >= today,
            )
        ).all()
        if _is_deal_live_and_valid(d, today, now, policy_map)
    ]
    if not deals:
        return []

    deals_by_seller: dict[str, list[Deal]] = {}
    for d in deals:
        deals_by_seller.setdefault(d.seller_user_id, []).append(d)

    sellers = db.scalars(
        select(SellerProfile).where(SellerProfile.user_id.in_(list(deals_by_seller.keys())))
    ).all()

    results: list[NearbyShopResponse] = []
    search_lower = search.strip().lower() if search else None
    for sp in sellers:
        if search_lower:
            haystack = f"{sp.business_name} {sp.business_category} {sp.business_address}".lower()
            if search_lower not in haystack:
                continue
        distance = None
        if (
            eff_lat is not None
            and eff_lon is not None
            and sp.latitude is not None
            and sp.longitude is not None
        ):
            distance = haversine_km(eff_lat, eff_lon, sp.latitude, sp.longitude)
            if eff_radius and distance > eff_radius:
                continue

        shop_deals = deals_by_seller[sp.user_id]
        cats = sorted({d.category.name for d in shop_deals if d.category and d.category.name})
        results.append(
            NearbyShopResponse(
                seller_user_id=sp.user_id,
                business_name=sp.business_name,
                business_category=sp.business_category,
                business_address=sp.business_address,
                logo_url=sp.logo_url,
                verification_status=sp.verification_status,
                latitude=sp.latitude,
                longitude=sp.longitude,
                distance_km=distance,
                active_deals_count=len(shop_deals),
                max_discount_pct=max(Decimal(d.discount_percentage) for d in shop_deals),
                min_deal_price=min(Decimal(d.discounted_price) for d in shop_deals),
                earliest_deal_expiry=min(d.expiry_date for d in shop_deals),
                categories=cats,
            )
        )

    results.sort(
        key=lambda s: (
            s.distance_km if s.distance_km is not None else 999999.0,
            -s.active_deals_count,
        )
    )
    return results


def get_consumer_preferences(db: Session, user: User) -> ConsumerPreferenceResponse:
    pref = _get_or_create_consumer_pref(db, user.id)
    db.commit()
    return ConsumerPreferenceResponse(
        preferred_category_ids=_parse_csv_ids(pref.preferred_category_ids_csv),
        max_budget=pref.max_budget,
        manual_location_name=pref.manual_location_name,
        manual_latitude=pref.manual_latitude,
        manual_longitude=pref.manual_longitude,
        search_radius_km=pref.search_radius_km,
    )


def update_consumer_preferences(
    db: Session, user: User, payload: ConsumerPreferenceUpdateRequest
) -> ConsumerPreferenceResponse:
    pref = _get_or_create_consumer_pref(db, user.id)
    if payload.preferred_category_ids is not None:
        clean = sorted({cid.strip() for cid in payload.preferred_category_ids if cid.strip()})
        pref.preferred_category_ids_csv = ",".join(clean)
    if payload.max_budget is not None:
        pref.max_budget = payload.max_budget
    if payload.manual_location_name is not None:
        pref.manual_location_name = payload.manual_location_name.strip() or None
    if payload.manual_latitude is not None:
        pref.manual_latitude = payload.manual_latitude
    if payload.manual_longitude is not None:
        pref.manual_longitude = payload.manual_longitude
    if payload.search_radius_km is not None:
        pref.search_radius_km = payload.search_radius_km
    db.commit()
    db.refresh(pref)
    return ConsumerPreferenceResponse(
        preferred_category_ids=_parse_csv_ids(pref.preferred_category_ids_csv),
        max_budget=pref.max_budget,
        manual_location_name=pref.manual_location_name,
        manual_latitude=pref.manual_latitude,
        manual_longitude=pref.manual_longitude,
        search_radius_km=pref.search_radius_km,
    )


def record_recently_viewed(db: Session, user: User, deal_id: str) -> None:
    deal = db.get(Deal, deal_id)
    if deal is None:
        raise NotFoundException("Deal not found")
    existing = db.scalar(
        select(RecentlyViewedDeal).where(
            RecentlyViewedDeal.consumer_user_id == user.id,
            RecentlyViewedDeal.deal_id == deal_id,
        )
    )
    if existing:
        existing.viewed_at = utc_now()
    else:
        db.add(
            RecentlyViewedDeal(
                consumer_user_id=user.id,
                deal_id=deal_id,
                viewed_at=utc_now(),
            )
        )
    db.commit()


def list_recently_viewed(
    db: Session,
    user: User,
    lat: float | None = None,
    lon: float | None = None,
    limit: int = 12,
) -> list[DealResponse]:
    _deactivate_stale_deals(db)
    policy_map = load_policy_map(db)
    eff_lat, eff_lon, _, _ = _resolve_effective_coords(db, user, lat, lon)
    rows = db.scalars(
        select(RecentlyViewedDeal)
        .where(RecentlyViewedDeal.consumer_user_id == user.id)
        .order_by(RecentlyViewedDeal.viewed_at.desc())
        .limit(limit)
    ).all()
    deals = [r.deal for r in rows if r.deal is not None]
    seller_ids = {d.seller_user_id for d in deals}
    sellers = (
        db.scalars(select(SellerProfile).where(SellerProfile.user_id.in_(seller_ids))).all()
        if seller_ids
        else []
    )
    seller_map = {s.user_id: s for s in sellers}
    fav_ids = set(
        db.scalars(select(Favorite.deal_id).where(Favorite.consumer_user_id == user.id)).all()
    )
    return [
        _map_deal(d, seller_map.get(d.seller_user_id), fav_ids, eff_lat, eff_lon, policy_map)
        for d in deals
    ]


def get_personalized_deals(
    db: Session,
    user: User,
    lat: float | None = None,
    lon: float | None = None,
    radius_km: float | None = None,
) -> PersonalizedDealsResponse:
    """Personalized deal feed requiring zero sensitive personal data."""
    _deactivate_stale_deals(db)
    pref = _get_or_create_consumer_pref(db, user.id)
    preferred_cats = set(_parse_csv_ids(pref.preferred_category_ids_csv))
    eff_lat, eff_lon, loc_label, pref_radius = _resolve_effective_coords(db, user, lat, lon)
    eff_radius = radius_km if radius_km is not None else pref_radius

    all_page = discover_deals(
        db,
        current_user=user,
        lat=eff_lat,
        lon=eff_lon,
        sort_by="discount",
        page=1,
        page_size=100,
    )
    active_deals = all_page.items

    def score_deal(d: DealResponse) -> float:
        score = float(d.discount_percentage) * 0.6
        if d.category_id and d.category_id in preferred_cats:
            score += 35.0
        if pref.max_budget is not None and d.discounted_price <= pref.max_budget:
            score += 20.0
        if d.distance_km is not None:
            if d.distance_km <= eff_radius:
                score += max(0.0, 25.0 - d.distance_km * 1.5)
        if 0 <= d.days_until_expiry <= 3:
            score += 12.0
        return score

    recommended = sorted(active_deals, key=score_deal, reverse=True)[:12]
    nearby = sorted(
        [
            d
            for d in active_deals
            if d.distance_km is not None and d.distance_km <= eff_radius
        ],
        key=lambda d: d.distance_km if d.distance_km is not None else 9999.0,
    )[:12]

    budget_cap = pref.max_budget
    if budget_cap is not None:
        budget_friendly = sorted(
            [d for d in active_deals if d.discounted_price <= budget_cap],
            key=lambda d: (d.discounted_price, -d.discount_percentage),
        )[:12]
    else:
        budget_friendly = sorted(
            active_deals,
            key=lambda d: (d.discounted_price, -d.discount_percentage),
        )[:12]

    recently_viewed = list_recently_viewed(db, user, lat=eff_lat, lon=eff_lon, limit=10)
    saved = list_favorites(db, user, lat=eff_lat, lon=eff_lon)

    return PersonalizedDealsResponse(
        recommended_for_you=recommended,
        nearby_deals=nearby,
        budget_friendly=budget_friendly,
        recently_viewed=recently_viewed,
        saved_offers=saved,
        effective_location_label=loc_label,
        effective_radius_km=eff_radius,
    )


def toggle_favorite(db: Session, user: User, deal_id: str) -> bool:
    deal = db.get(Deal, deal_id)
    if deal is None:
        raise NotFoundException("Deal not found")
    existing = db.scalar(
        select(Favorite).where(
            Favorite.consumer_user_id == user.id, Favorite.deal_id == deal_id
        )
    )
    if existing:
        db.delete(existing)
        deal.saves_count = max(0, (deal.saves_count or 0) - 1)
        db.commit()
        return False
    db.add(Favorite(consumer_user_id=user.id, deal_id=deal_id))
    deal.saves_count = (deal.saves_count or 0) + 1
    db.commit()
    return True


def remove_favorite(db: Session, user: User, deal_id: str) -> bool:
    """Idempotently remove a deal from the consumer's favorites."""
    existing = db.scalar(
        select(Favorite).where(
            Favorite.consumer_user_id == user.id, Favorite.deal_id == deal_id
        )
    )
    if existing is None:
        return False
    db.delete(existing)
    deal = db.get(Deal, deal_id)
    if deal is not None:
        deal.saves_count = max(0, (deal.saves_count or 0) - 1)
    db.commit()
    return True


def list_favorites(
    db: Session,
    user: User,
    lat: float | None = None,
    lon: float | None = None,
) -> list[DealResponse]:
    _deactivate_stale_deals(db)
    policy_map = load_policy_map(db)
    eff_lat, eff_lon, _, _ = _resolve_effective_coords(db, user, lat, lon)
    favs = db.scalars(
        select(Favorite)
        .where(Favorite.consumer_user_id == user.id)
        .order_by(Favorite.created_at.desc())
    ).all()
    deals = [f.deal for f in favs if f.deal is not None]
    seller_ids = {d.seller_user_id for d in deals}
    sellers = (
        db.scalars(select(SellerProfile).where(SellerProfile.user_id.in_(seller_ids))).all()
        if seller_ids
        else []
    )
    seller_map = {s.user_id: s for s in sellers}
    fav_ids = {d.id for d in deals}
    return [
        _map_deal(d, seller_map.get(d.seller_user_id), fav_ids, eff_lat, eff_lon, policy_map)
        for d in deals
    ]


def create_order(db: Session, user: User, payload: OrderCreateRequest) -> OrderResponse:
    _deactivate_stale_deals(db)
    today = local_today("UTC")
    now = utc_now()
    policy_map = load_policy_map(db)
    # Row-level lock prevents concurrent checkouts from overselling on PostgreSQL
    deal = db.scalar(select(Deal).where(Deal.id == payload.deal_id).with_for_update())
    if deal is None:
        raise NotFoundException("Deal not found")
    if not _is_deal_live_and_valid(deal, today, now, policy_map):
        raise AppException("This deal is no longer valid or safe to purchase", status_code=400)
    if payload.quantity > deal.available_quantity:
        raise AppException(
            f"Only {deal.available_quantity} units available for this deal", status_code=400
        )

    batch = None
    if deal.batch_id:
        from app.models.seller import InventoryBatch

        batch = db.scalar(
            select(InventoryBatch).where(InventoryBatch.id == deal.batch_id).with_for_update()
        )
        if batch is not None and payload.quantity > batch.quantity:
            raise AppException("Insufficient batch stock to fulfill order", status_code=400)

    # Calculate total server-side (never trust client-supplied price)
    unit_price = deal.discounted_price
    total_price = (unit_price * payload.quantity).quantize(Decimal("0.01"))

    deal.available_quantity -= payload.quantity
    if deal.available_quantity <= 0:
        deal.status = DealStatus.SOLD_OUT
        deal.deactivation_reason = "All units reserved"

    if batch is not None:
        batch.quantity -= payload.quantity
        batch.sold_quantity += payload.quantity
        if batch.quantity <= 0:
            batch.stock_status = StockStatus.OUT_OF_STOCK
        # Keep any other active deals on the same batch from exceeding remaining stock
        sibling_deals = db.scalars(
            select(Deal).where(
                Deal.batch_id == batch.id,
                Deal.id != deal.id,
                Deal.status == DealStatus.ACTIVE,
            )
        ).all()
        for sibling in sibling_deals:
            if sibling.available_quantity > batch.quantity:
                sibling.available_quantity = batch.quantity
            if sibling.available_quantity <= 0:
                sibling.status = DealStatus.SOLD_OUT
                sibling.deactivation_reason = "Batch quantity reached zero"
        db.add(
            InventoryActivityLog(
                seller_user_id=deal.seller_user_id,
                inventory_id=deal.inventory_id,
                batch_id=deal.batch_id,
                event_type=BatchEventType.SOLD,
                quantity_delta=-payload.quantity,
                revenue_impact=total_price,
                note=f"Order placed by consumer for deal '{deal.title}'",
            )
        )

    order = Order(
        consumer_user_id=user.id,
        seller_user_id=deal.seller_user_id,
        deal_id=deal.id,
        batch_id=deal.batch_id,
        item_name=deal.title,
        quantity=payload.quantity,
        unit_price=unit_price,
        total_price=total_price,
        fulfillment_type=payload.fulfillment_type,
        notes=payload.notes.strip() if payload.notes else None,
        status=OrderStatus.PENDING,
    )
    db.add(order)
    db.flush()

    create_notification(
        db,
        user_id=deal.seller_user_id,
        notification_type=NotificationType.ORDER_UPDATE,
        title="New deal reservation received",
        body=f"Order for {payload.quantity} x {deal.title} (${total_price}) is pending confirmation.",
        reference_type="order",
        reference_id=order.id,
    )
    enqueue_sync_event(
        db,
        event_type=EVENT_DEAL_UPDATED,
        entity_type="deal",
        entity_id=deal.id,
        scope="marketplace",
        payload={
            "deal_id": deal.id,
            "available_quantity": str(deal.available_quantity),
            "status": deal.status.value,
            "action": "stock_changed" if deal.status == DealStatus.ACTIVE else "deactivated",
        },
    )
    if deal.batch_id:
        enqueue_sync_event(
            db,
            event_type=EVENT_BATCH_UPDATED,
            entity_type="batch",
            entity_id=deal.batch_id,
            scope="user",
            target_user_id=deal.seller_user_id,
            target_role="seller",
            payload={
                "batch_id": deal.batch_id,
                "inventory_id": deal.inventory_id,
                "deal_id": deal.id,
                "action": "order_reserved",
            },
        )
    enqueue_sync_event(
        db,
        event_type=EVENT_ORDER_CREATED,
        entity_type="order",
        entity_id=order.id,
        scope="user",
        target_user_id=deal.seller_user_id,
        target_role="seller",
        payload={
            "order_id": order.id,
            "deal_id": deal.id,
            "status": order.status.value,
            "total_price": str(total_price),
        },
    )
    enqueue_sync_event(
        db,
        event_type=EVENT_ORDER_CREATED,
        entity_type="order",
        entity_id=order.id,
        scope="user",
        target_user_id=user.id,
        target_role="consumer",
        payload={
            "order_id": order.id,
            "deal_id": deal.id,
            "status": order.status.value,
            "total_price": str(total_price),
        },
    )
    db.commit()
    db.refresh(order)
    return _order_to_response(db, order)


def _order_to_response(db: Session, order: Order) -> OrderResponse:
    consumer = db.get(User, order.consumer_user_id)
    seller_prof = db.scalar(
        select(SellerProfile).where(SellerProfile.user_id == order.seller_user_id)
    )
    return OrderResponse(
        id=order.id,
        consumer_user_id=order.consumer_user_id,
        consumer_name=(
            consumer.consumer_profile.full_name
            if consumer and consumer.consumer_profile
            else None
        ),
        seller_user_id=order.seller_user_id,
        seller_name=seller_prof.business_name if seller_prof else None,
        deal_id=order.deal_id,
        batch_id=order.batch_id,
        item_name=order.item_name,
        quantity=order.quantity,
        unit_price=order.unit_price,
        total_price=order.total_price,
        fulfillment_type=order.fulfillment_type,
        notes=order.notes,
        status=order.status,
        created_at=order.created_at,
        updated_at=order.updated_at,
    )


def list_consumer_orders(db: Session, user: User) -> list[OrderResponse]:
    orders = db.scalars(
        select(Order)
        .where(Order.consumer_user_id == user.id)
        .order_by(Order.created_at.desc())
    ).all()
    return [_order_to_response(db, o) for o in orders]


def list_seller_orders(db: Session, user: User) -> list[OrderResponse]:
    orders = db.scalars(
        select(Order)
        .where(Order.seller_user_id == user.id)
        .order_by(Order.created_at.desc())
    ).all()
    return [_order_to_response(db, o) for o in orders]


def get_order_detail(db: Session, user: User, order_id: str) -> OrderResponse:
    from app.models.enums import UserRole

    order = db.get(Order, order_id)
    if order is None:
        raise NotFoundException("Order not found")
    if (
        user.role != UserRole.ADMIN
        and order.seller_user_id != user.id
        and order.consumer_user_id != user.id
    ):
        raise ForbiddenException("Not authorized to view this order")
    return _order_to_response(db, order)


def update_order_status(
    db: Session, user: User, order_id: str, new_status: OrderStatus
) -> OrderResponse:
    order = db.get(Order, order_id)
    if order is None:
        raise NotFoundException("Order not found")

    if order.seller_user_id != user.id and order.consumer_user_id != user.id:
        raise ForbiddenException("You do not have access to this order")

    if order.consumer_user_id == user.id and new_status != OrderStatus.CANCELLED:
        raise ForbiddenException("Consumers may only cancel pending orders")

    if order.status in (OrderStatus.COMPLETED, OrderStatus.CANCELLED):
        raise AppException("Order is already finalized", status_code=400)

    order.status = new_status
    restored_deal: Deal | None = None

    # Restore stock on cancellation (with row-level locks on PostgreSQL)
    if new_status == OrderStatus.CANCELLED and order.deal_id:
        deal = db.scalar(select(Deal).where(Deal.id == order.deal_id).with_for_update())
        if deal and deal.batch_id:
            from app.models.seller import InventoryBatch

            batch = db.scalar(
                select(InventoryBatch).where(InventoryBatch.id == deal.batch_id).with_for_update()
            )
            if batch is not None:
                batch.quantity += order.quantity
                batch.sold_quantity = max(Decimal("0"), batch.sold_quantity - order.quantity)
                deal.available_quantity += order.quantity
                if batch.stock_status == StockStatus.OUT_OF_STOCK:
                    batch.stock_status = StockStatus.IN_STOCK
                if deal.status == DealStatus.SOLD_OUT and deal.expiry_date >= local_today("UTC"):
                    deal.status = DealStatus.ACTIVE
                    deal.deactivation_reason = None
                restored_deal = deal

    create_notification(
        db,
        user_id=order.consumer_user_id,
        notification_type=NotificationType.ORDER_UPDATE,
        title=f"Order {new_status.value.replace('_', ' ')}",
        body=f"Your order for {order.item_name} is now {new_status.value.replace('_', ' ')}.",
        reference_type="order",
        reference_id=order.id,
    )
    if restored_deal:
        enqueue_sync_event(
            db,
            event_type=EVENT_DEAL_UPDATED,
            entity_type="deal",
            entity_id=restored_deal.id,
            scope="marketplace",
            payload={
                "deal_id": restored_deal.id,
                "available_quantity": str(restored_deal.available_quantity),
                "status": restored_deal.status.value,
                "action": "stock_changed",
            },
        )
        if restored_deal.batch_id:
            enqueue_sync_event(
                db,
                event_type=EVENT_BATCH_UPDATED,
                entity_type="batch",
                entity_id=restored_deal.batch_id,
                scope="user",
                target_user_id=order.seller_user_id,
                target_role="seller",
                payload={
                    "batch_id": restored_deal.batch_id,
                    "inventory_id": restored_deal.inventory_id,
                    "action": "order_cancelled_restored",
                },
            )
    enqueue_sync_event(
        db,
        event_type=EVENT_ORDER_UPDATED,
        entity_type="order",
        entity_id=order.id,
        scope="user",
        target_user_id=order.seller_user_id,
        target_role="seller",
        payload={
            "order_id": order.id,
            "deal_id": order.deal_id,
            "status": order.status.value,
        },
    )
    enqueue_sync_event(
        db,
        event_type=EVENT_ORDER_UPDATED,
        entity_type="order",
        entity_id=order.id,
        scope="user",
        target_user_id=order.consumer_user_id,
        target_role="consumer",
        payload={
            "order_id": order.id,
            "deal_id": order.deal_id,
            "status": order.status.value,
        },
    )
    db.commit()
    db.refresh(order)
    return _order_to_response(db, order)


def report_deal(db: Session, user: User, payload: ReportCreateRequest) -> ProductReport:
    deal = db.get(Deal, payload.deal_id)
    if deal is None:
        raise NotFoundException("Deal not found")
    report = ProductReport(
        reporter_user_id=user.id,
        deal_id=deal.id,
        reason=payload.reason.strip(),
        details=payload.details.strip() if payload.details else None,
    )
    db.add(report)
    db.commit()
    db.refresh(report)
    return report
