from datetime import date

from fastapi import APIRouter, Depends, Query, status
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import require_consumer
from app.core.realtime import EVENT_PROFILE_UPDATED, enqueue_sync_event
from app.models.consumer import ConsumerPreference
from app.models.enums import ConsumerProductOutcome, ExpiryStatus
from app.models.user import ConsumerProfile, User
from app.schemas.common import MessageResponse, PaginatedResponse
from app.schemas.consumer import (
    BarcodeLookupResponse,
    ConsumerAnalyticsResponse,
    ConsumerDashboardResponse,
    ConsumerDuplicateCheckResponse,
    ConsumerProductCreateRequest,
    ConsumerProductResponse,
    ConsumerProductUpdateRequest,
    ConsumerProfileSelfResponse,
    ConsumerProfileSelfUpdateRequest,
)
from app.schemas.seller import DealResponse
from app.services import consumer_service, deal_service
from sqlalchemy import select

router = APIRouter(prefix="/consumer", tags=["Consumer"])


def _build_consumer_profile_response(db: Session, user: User) -> ConsumerProfileSelfResponse:
    cp = user.consumer_profile
    pref = db.scalar(select(ConsumerPreference).where(ConsumerPreference.user_id == user.id))
    cat_ids = (
        [c.strip() for c in (pref.preferred_category_ids_csv or "").split(",") if c.strip()]
        if pref
        else []
    )
    fallback_name = (user.display_name or user.email.split("@")[0]).strip() or "ExpiryX User"
    return ConsumerProfileSelfResponse(
        user_id=user.id,
        email=user.email,
        full_name=cp.full_name if cp else fallback_name,
        phone=user.phone,
        avatar_url=(cp.avatar_url if cp and cp.avatar_url else user.avatar_url),
        default_currency=cp.default_currency if cp else "USD",
        timezone=user.timezone,
        preferred_category_ids=cat_ids,
        search_radius_km=pref.search_radius_km if pref else 10.0,
        max_budget=pref.max_budget if pref else None,
        manual_location_name=pref.manual_location_name if pref else None,
    )


@router.get("/profile", response_model=ConsumerProfileSelfResponse)
def get_consumer_profile(
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> ConsumerProfileSelfResponse:
    return _build_consumer_profile_response(db, user)


@router.put("/profile", response_model=ConsumerProfileSelfResponse)
def update_consumer_profile(
    payload: ConsumerProfileSelfUpdateRequest,
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> ConsumerProfileSelfResponse:
    cp = user.consumer_profile
    if cp is None:
        cp = ConsumerProfile(
            user_id=user.id,
            full_name=(payload.full_name or user.display_name or user.email.split("@")[0]).strip()[:120],
            avatar_url=payload.avatar_url or user.avatar_url,
            default_currency=(payload.default_currency or "USD").strip().upper()[:8],
        )
        db.add(cp)
    else:
        if payload.full_name is not None:
            cp.full_name = payload.full_name.strip()[:120]
        if payload.avatar_url is not None:
            cp.avatar_url = payload.avatar_url.strip() or None
        if payload.default_currency is not None:
            cp.default_currency = payload.default_currency.strip().upper()[:8]

    if payload.full_name is not None:
        user.display_name = payload.full_name.strip()[:120]
    if payload.phone is not None:
        user.phone = payload.phone.strip() or None
    if payload.avatar_url is not None:
        user.avatar_url = payload.avatar_url.strip() or None
    if payload.timezone is not None:
        user.timezone = payload.timezone.strip()[:64]

    if any(
        val is not None
        for val in (
            payload.preferred_category_ids,
            payload.search_radius_km,
            payload.max_budget,
            payload.manual_location_name,
        )
    ):
        pref = db.scalar(select(ConsumerPreference).where(ConsumerPreference.user_id == user.id))
        if pref is None:
            pref = ConsumerPreference(user_id=user.id)
            db.add(pref)
        if payload.preferred_category_ids is not None:
            pref.preferred_category_ids_csv = ",".join(
                c.strip() for c in payload.preferred_category_ids if c.strip()
            )
        if payload.search_radius_km is not None:
            pref.search_radius_km = payload.search_radius_km
        if payload.max_budget is not None:
            pref.max_budget = payload.max_budget
        if payload.manual_location_name is not None:
            pref.manual_location_name = payload.manual_location_name.strip() or None

    enqueue_sync_event(
        db,
        event_type=EVENT_PROFILE_UPDATED,
        entity_type="profile",
        entity_id=user.id,
        scope="user",
        target_user_id=user.id,
        target_role="consumer",
        payload={"user_id": user.id, "role": "consumer", "action": "updated"},
    )
    db.commit()
    db.refresh(user)
    return _build_consumer_profile_response(db, user)


@router.get("/dashboard", response_model=ConsumerDashboardResponse)
def get_dashboard(
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> ConsumerDashboardResponse:
    return consumer_service.get_dashboard(db, user)


@router.get("/products", response_model=PaginatedResponse[ConsumerProductResponse])
def list_products(
    search: str | None = None,
    category_id: str | None = None,
    status_filter: ExpiryStatus | None = Query(default=None, alias="status"),
    outcome: ConsumerProductOutcome | None = ConsumerProductOutcome.ACTIVE,
    sort_by: str = Query(default="expiry_date", pattern="^(expiry_date|name|created_at)$"),
    sort_dir: str = Query(default="asc", pattern="^(asc|desc)$"),
    page: int = Query(default=1, ge=1),
    page_size: int = Query(default=20, ge=1, le=100),
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> PaginatedResponse[ConsumerProductResponse]:
    return consumer_service.list_products(
        db,
        user,
        search=search,
        category_id=category_id,
        status_filter=status_filter,
        outcome_filter=outcome,
        sort_by=sort_by,
        sort_dir=sort_dir,
        page=page,
        page_size=page_size,
    )


@router.post(
    "/products",
    response_model=ConsumerProductResponse,
    status_code=status.HTTP_201_CREATED,
)
def create_product(
    payload: ConsumerProductCreateRequest,
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> ConsumerProductResponse:
    return consumer_service.create_product(db, user, payload)


@router.get("/products/check-duplicate", response_model=ConsumerDuplicateCheckResponse)
def check_duplicate_product(
    barcode: str | None = None,
    expiry_date: date | None = None,
    name: str | None = None,
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> ConsumerDuplicateCheckResponse:
    return consumer_service.check_duplicate_product(
        db,
        user,
        barcode=barcode,
        expiry_date=expiry_date,
        name=name,
    )


@router.get("/products/{product_id}", response_model=ConsumerProductResponse)
def get_product(
    product_id: str,
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> ConsumerProductResponse:
    return consumer_service.get_product(db, user, product_id)


@router.put("/products/{product_id}", response_model=ConsumerProductResponse)
def update_product(
    product_id: str,
    payload: ConsumerProductUpdateRequest,
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> ConsumerProductResponse:
    return consumer_service.update_product(db, user, product_id, payload)


@router.delete("/products/{product_id}", response_model=MessageResponse)
def delete_product(
    product_id: str,
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> MessageResponse:
    consumer_service.delete_product(db, user, product_id)
    return MessageResponse(message="Product deleted")


@router.get("/barcode/{barcode}", response_model=BarcodeLookupResponse)
def lookup_barcode(
    barcode: str,
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> BarcodeLookupResponse:
    return consumer_service.lookup_barcode(db, user, barcode)


@router.get("/analytics", response_model=ConsumerAnalyticsResponse)
def get_analytics(
    start_date: date | None = None,
    end_date: date | None = None,
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> ConsumerAnalyticsResponse:
    return consumer_service.get_analytics(db, user, start_date=start_date, end_date=end_date)


@router.get("/favorites", response_model=list[DealResponse])
def get_favorites(
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> list[DealResponse]:
    return deal_service.list_favorites(db, user)


@router.post("/favorites/{deal_id}", response_model=dict)
def toggle_favorite(
    deal_id: str,
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> dict:
    is_fav = deal_service.toggle_favorite(db, user, deal_id)
    return {"deal_id": deal_id, "is_favorite": is_fav}


@router.delete("/favorites/{deal_id}", response_model=dict)
def remove_favorite(
    deal_id: str,
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> dict:
    removed = deal_service.remove_favorite(db, user, deal_id)
    return {"deal_id": deal_id, "is_favorite": False, "removed": removed}
