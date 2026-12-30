from datetime import date

from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import require_seller
from app.core.realtime import EVENT_PROFILE_UPDATED, enqueue_sync_event
from app.models.user import SellerBusiness, SellerProfile, User
from app.schemas.common import PaginatedResponse
from app.schemas.seller import (
    InventoryActivityResponse,
    SellerAnalyticsResponse,
    SellerBarcodeLookupResponse,
    SellerDashboardResponse,
    SellerExpiryBucketsResponse,
    SellerProfileSelfResponse,
    SellerProfileSelfUpdateRequest,
    SellerSummaryResponse,
)
from app.services import deal_service, seller_service
from sqlalchemy import select

router = APIRouter(tags=["Seller"])


def _build_seller_profile_response(db: Session, user: User) -> SellerProfileSelfResponse:
    sp = user.seller_profile
    biz = (
        db.scalar(
            select(SellerBusiness).where(
                SellerBusiness.owner_user_id == user.id,
                SellerBusiness.is_primary.is_(True),
            )
        )
        if sp
        else None
    )
    fallback_name = (user.display_name or user.email.split("@")[0]).strip() or "My Store"
    return SellerProfileSelfResponse(
        user_id=user.id,
        email=user.email,
        business_name=sp.business_name if sp else fallback_name,
        owner_name=sp.owner_name if sp else fallback_name,
        business_category=sp.business_category if sp else "Grocery",
        business_address=sp.business_address if sp else "Pending setup",
        description=biz.description if biz else None,
        phone=user.phone,
        logo_url=(sp.logo_url if sp and sp.logo_url else user.avatar_url),
        latitude=sp.latitude if sp else None,
        longitude=sp.longitude if sp else None,
        verification_status=sp.verification_status if sp else "pending",
        default_currency=sp.default_currency if sp else "USD",
        timezone=user.timezone,
    )


@router.get("/seller/profile", response_model=SellerProfileSelfResponse)
def get_seller_profile(
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> SellerProfileSelfResponse:
    return _build_seller_profile_response(db, user)


@router.put("/seller/profile", response_model=SellerProfileSelfResponse)
def update_seller_profile(
    payload: SellerProfileSelfUpdateRequest,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> SellerProfileSelfResponse:
    sp = user.seller_profile
    if sp is None:
        fallback_name = (user.display_name or user.email.split("@")[0]).strip() or "My Store"
        sp = SellerProfile(
            user_id=user.id,
            business_name=(payload.business_name or fallback_name).strip()[:150],
            owner_name=(payload.owner_name or fallback_name).strip()[:120],
            business_category=(payload.business_category or "Grocery").strip()[:80],
            business_address=(payload.business_address or "Pending setup").strip()[:500],
            logo_url=payload.logo_url or user.avatar_url,
            latitude=payload.latitude,
            longitude=payload.longitude,
            default_currency=(payload.default_currency or "USD").strip().upper()[:8],
        )
        db.add(sp)
        db.flush()
    else:
        if payload.business_name is not None:
            sp.business_name = payload.business_name.strip()[:150]
        if payload.owner_name is not None:
            sp.owner_name = payload.owner_name.strip()[:120]
        if payload.business_category is not None:
            sp.business_category = payload.business_category.strip()[:80]
        if payload.business_address is not None:
            sp.business_address = payload.business_address.strip()[:500]
        if payload.logo_url is not None:
            sp.logo_url = payload.logo_url.strip() or None
        if payload.latitude is not None:
            sp.latitude = payload.latitude
        if payload.longitude is not None:
            sp.longitude = payload.longitude
        if payload.default_currency is not None:
            sp.default_currency = payload.default_currency.strip().upper()[:8]

    if payload.phone is not None:
        user.phone = payload.phone.strip() or None
    if payload.timezone is not None:
        user.timezone = payload.timezone.strip()[:64]
    if payload.logo_url is not None:
        user.avatar_url = payload.logo_url.strip() or None

    # Keep primary SellerBusiness synchronized when description or business fields change
    biz = db.scalar(
        select(SellerBusiness).where(
            SellerBusiness.owner_user_id == user.id,
            SellerBusiness.is_primary.is_(True),
        )
    )
    if biz is None and payload.description is not None:
        biz = SellerBusiness(
            seller_profile_id=sp.id,
            owner_user_id=user.id,
            business_name=sp.business_name,
            category=sp.business_category,
            address=sp.business_address,
            description=payload.description.strip() or None,
            contact_email=user.email,
            contact_phone=user.phone,
            latitude=sp.latitude,
            longitude=sp.longitude,
            logo_url=sp.logo_url,
            verification_status=sp.verification_status,
            is_primary=True,
        )
        db.add(biz)
    elif biz is not None:
        biz.business_name = sp.business_name
        biz.category = sp.business_category
        biz.address = sp.business_address
        biz.contact_phone = user.phone
        biz.latitude = sp.latitude
        biz.longitude = sp.longitude
        biz.logo_url = sp.logo_url
        if payload.description is not None:
            biz.description = payload.description.strip() or None

    enqueue_sync_event(
        db,
        event_type=EVENT_PROFILE_UPDATED,
        entity_type="profile",
        entity_id=user.id,
        scope="user",
        target_user_id=user.id,
        target_role="seller",
        payload={"user_id": user.id, "role": "seller", "action": "updated"},
    )
    db.commit()
    db.refresh(user)
    return _build_seller_profile_response(db, user)


@router.get("/seller/dashboard", response_model=SellerDashboardResponse)
def get_dashboard(
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> SellerDashboardResponse:
    return seller_service.get_dashboard(db, user)


@router.get("/seller/expiry", response_model=SellerExpiryBucketsResponse)
def get_expiry_buckets(
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> SellerExpiryBucketsResponse:
    return seller_service.get_expiry_buckets(db, user)


@router.get("/seller/analytics", response_model=SellerAnalyticsResponse)
def get_analytics(
    start_date: date | None = None,
    end_date: date | None = None,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> SellerAnalyticsResponse:
    return seller_service.get_analytics(db, user, start_date=start_date, end_date=end_date)


@router.get("/seller/barcode/{barcode}", response_model=SellerBarcodeLookupResponse)
def lookup_barcode(
    barcode: str,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> SellerBarcodeLookupResponse:
    return seller_service.lookup_barcode(db, user, barcode)


@router.get("/seller/activity", response_model=PaginatedResponse[InventoryActivityResponse])
def get_seller_activity(
    page: int = Query(default=1, ge=1),
    page_size: int = Query(default=40, ge=1, le=100),
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> PaginatedResponse[InventoryActivityResponse]:
    return seller_service.list_activity(db, user, page=page, page_size=page_size)


@router.get("/sellers", response_model=list[SellerSummaryResponse])
def list_participating_shops(
    search: str | None = None,
    category: str | None = None,
    lat: float | None = Query(default=None, ge=-90, le=90),
    lon: float | None = Query(default=None, ge=-180, le=180),
    db: Session = Depends(get_db),
) -> list[SellerSummaryResponse]:
    return seller_service.list_participating_shops(
        db, search=search, category=category, lat=lat, lon=lon
    )


@router.get("/sellers/{seller_user_id}", response_model=SellerSummaryResponse)
def get_public_seller_profile(
    seller_user_id: str,
    db: Session = Depends(get_db),
) -> SellerSummaryResponse:
    return deal_service.get_seller_summary(db, seller_user_id)
