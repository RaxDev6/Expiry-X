"""Consumer deal discovery, favorites, real order records, and reporting service."""
from decimal import Decimal
import math

from sqlalchemy import or_, select
from sqlalchemy.orm import Session

from app.core.exceptions import AppException, ForbiddenException, NotFoundException
from app.models.consumer import Favorite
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
from app.schemas.seller import (
    DealResponse,
    OrderCreateRequest,
    OrderResponse,
    ReportCreateRequest,
    SellerSummaryResponse,
)
from app.services.notification_service import create_notification
from app.utils.expiry import days_until_expiry
from app.utils.geo import haversine_km
from app.utils.time import ensure_utc, local_today, utc_now


def _deactivate_stale_deals(db: Session) -> None:
    today = local_today("UTC")
    now = utc_now()
    active_deals = db.scalars(select(Deal).where(Deal.status == DealStatus.ACTIVE)).all()
    changed = False
    for deal in active_deals:
        valid_until = ensure_utc(deal.valid_until)
        if deal.expiry_date < today:
            deal.status = DealStatus.EXPIRED
            deal.deactivation_reason = "Batch has expired"
            changed = True
        elif valid_until and valid_until <= now:
            deal.status = DealStatus.EXPIRED
            deal.deactivation_reason = "Listing validity ended"
            changed = True
        elif deal.available_quantity <= 0 or (deal.batch and deal.batch.quantity <= 0):
            deal.status = DealStatus.SOLD_OUT
            deal.deactivation_reason = "Available quantity reached zero"
            changed = True
        elif deal.batch and deal.batch.stock_status in (StockStatus.EXPIRED, StockStatus.REMOVED):
            deal.status = DealStatus.EXPIRED
            deal.deactivation_reason = "Underlying batch expired or removed"
            changed = True
    if changed:
        db.commit()


def _map_deal(
    deal: Deal,
    seller_profile: SellerProfile | None,
    favorite_ids: set[str],
    user_lat: float | None,
    user_lon: float | None,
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
        days_until_expiry=days_until_expiry(deal.expiry_date, today),
        valid_from=deal.valid_from,
        valid_until=deal.valid_until,
        fulfillment_type=deal.fulfillment_type,
        status=deal.status,
        deactivation_reason=deal.deactivation_reason,
        distance_km=distance,
        is_favorite=deal.id in favorite_ids,
        created_at=deal.created_at,
    )


def discover_deals(
    db: Session,
    *,
    current_user: User | None = None,
    search: str | None = None,
    category_id: str | None = None,
    min_price: Decimal | None = None,
    max_price: Decimal | None = None,
    sort_by: str = "discount",
    lat: float | None = None,
    lon: float | None = None,
    page: int = 1,
    page_size: int = 20,
) -> PaginatedResponse[DealResponse]:
    _deactivate_stale_deals(db)
    today = local_today("UTC")

    query = select(Deal).where(
        Deal.status == DealStatus.ACTIVE,
        Deal.available_quantity > 0,
        Deal.expiry_date >= today,
    )
    if category_id:
        query = query.where(Deal.category_id == category_id)
    if min_price is not None:
        query = query.where(Deal.discounted_price >= min_price)
    if max_price is not None:
        query = query.where(Deal.discounted_price <= max_price)
    if search:
        pattern = f"%{search.strip()}%"
        query = query.where(or_(Deal.title.ilike(pattern), Deal.description.ilike(pattern)))

    deals = db.scalars(query).all()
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

    mapped = [_map_deal(d, seller_map.get(d.seller_user_id), fav_ids, lat, lon) for d in deals]

    if sort_by == "price_asc":
        mapped.sort(key=lambda d: d.discounted_price)
    elif sort_by == "price_desc":
        mapped.sort(key=lambda d: d.discounted_price, reverse=True)
    elif sort_by == "expiry":
        mapped.sort(key=lambda d: d.expiry_date)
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
) -> DealResponse:
    _deactivate_stale_deals(db)
    deal = db.get(Deal, deal_id)
    if deal is None:
        raise NotFoundException("Deal not found")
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
    return _map_deal(deal, sp, fav_ids, lat, lon)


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
        db.commit()
        return False
    db.add(Favorite(consumer_user_id=user.id, deal_id=deal_id))
    db.commit()
    return True


def list_favorites(db: Session, user: User) -> list[DealResponse]:
    _deactivate_stale_deals(db)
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
    return [_map_deal(d, seller_map.get(d.seller_user_id), fav_ids, None, None) for d in deals]


def create_order(db: Session, user: User, payload: OrderCreateRequest) -> OrderResponse:
    _deactivate_stale_deals(db)
    deal = db.get(Deal, payload.deal_id)
    if deal is None:
        raise NotFoundException("Deal not found")
    if deal.status != DealStatus.ACTIVE:
        raise AppException("This deal is no longer available", status_code=400)
    if payload.quantity > deal.available_quantity:
        raise AppException(
            f"Only {deal.available_quantity} units available for this deal", status_code=400
        )
    if deal.batch and payload.quantity > deal.batch.quantity:
        raise AppException("Insufficient batch stock to fulfill order", status_code=400)

    # Calculate total server-side (never trust client-supplied price)
    unit_price = deal.discounted_price
    total_price = (unit_price * payload.quantity).quantize(Decimal("0.01"))

    deal.available_quantity -= payload.quantity
    if deal.available_quantity <= 0:
        deal.status = DealStatus.SOLD_OUT
        deal.deactivation_reason = "All units reserved"

    if deal.batch:
        deal.batch.quantity -= payload.quantity
        deal.batch.sold_quantity += payload.quantity
        if deal.batch.quantity <= 0:
            deal.batch.stock_status = StockStatus.OUT_OF_STOCK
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

    # Restore stock on cancellation
    if new_status == OrderStatus.CANCELLED and order.deal_id:
        deal = db.get(Deal, order.deal_id)
        if deal and deal.batch:
            deal.batch.quantity += order.quantity
            deal.batch.sold_quantity = max(Decimal("0"), deal.batch.sold_quantity - order.quantity)
            deal.available_quantity += order.quantity
            if deal.batch.stock_status == StockStatus.OUT_OF_STOCK:
                deal.batch.stock_status = StockStatus.IN_STOCK
            if deal.status == DealStatus.SOLD_OUT and deal.expiry_date >= local_today("UTC"):
                deal.status = DealStatus.ACTIVE
                deal.deactivation_reason = None

    create_notification(
        db,
        user_id=order.consumer_user_id,
        notification_type=NotificationType.ORDER_UPDATE,
        title=f"Order {new_status.value.replace('_', ' ')}",
        body=f"Your order for {order.item_name} is now {new_status.value.replace('_', ' ')}.",
        reference_type="order",
        reference_id=order.id,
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
