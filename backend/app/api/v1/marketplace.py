from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import get_optional_user, require_consumer
from app.models.user import User
from app.schemas.common import MessageResponse, PaginatedResponse
from app.schemas.intelligence import (
    ConsumerPreferenceResponse,
    ConsumerPreferenceUpdateRequest,
    NearbyShopResponse,
    PersonalizedDealsResponse,
)
from app.schemas.seller import DealResponse
from app.services import deal_service

router = APIRouter(tags=["Marketplace & Personalization"])


@router.get("/marketplace/shops", response_model=list[NearbyShopResponse])
def discover_shops(
    lat: float | None = Query(default=None, ge=-90, le=90),
    lon: float | None = Query(default=None, ge=-180, le=180),
    radius_km: float | None = Query(default=None, gt=0, le=200),
    search: str | None = None,
    current_user: User | None = Depends(get_optional_user),
    db: Session = Depends(get_db),
) -> list[NearbyShopResponse]:
    return deal_service.discover_nearby_shops(
        db,
        current_user=current_user,
        lat=lat,
        lon=lon,
        radius_km=radius_km,
        search=search,
    )


@router.get(
    "/marketplace/shops/{seller_user_id}/deals",
    response_model=PaginatedResponse[DealResponse],
)
def get_shop_deals(
    seller_user_id: str,
    lat: float | None = Query(default=None, ge=-90, le=90),
    lon: float | None = Query(default=None, ge=-180, le=180),
    page: int = Query(default=1, ge=1),
    page_size: int = Query(default=20, ge=1, le=100),
    current_user: User | None = Depends(get_optional_user),
    db: Session = Depends(get_db),
) -> PaginatedResponse[DealResponse]:
    return deal_service.discover_deals(
        db,
        current_user=current_user,
        seller_user_id=seller_user_id,
        sort_by="expiry",
        lat=lat,
        lon=lon,
        page=page,
        page_size=page_size,
    )


@router.get("/consumer/recommendations", response_model=PersonalizedDealsResponse)
def get_recommendations(
    lat: float | None = Query(default=None, ge=-90, le=90),
    lon: float | None = Query(default=None, ge=-180, le=180),
    radius_km: float | None = Query(default=None, gt=0, le=200),
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> PersonalizedDealsResponse:
    return deal_service.get_personalized_deals(
        db, user, lat=lat, lon=lon, radius_km=radius_km
    )


@router.get("/consumer/preferences", response_model=ConsumerPreferenceResponse)
def get_preferences(
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> ConsumerPreferenceResponse:
    return deal_service.get_consumer_preferences(db, user)


@router.put("/consumer/preferences", response_model=ConsumerPreferenceResponse)
def update_preferences(
    payload: ConsumerPreferenceUpdateRequest,
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> ConsumerPreferenceResponse:
    return deal_service.update_consumer_preferences(db, user, payload)


@router.get("/consumer/recently-viewed", response_model=list[DealResponse])
def get_recently_viewed(
    lat: float | None = Query(default=None, ge=-90, le=90),
    lon: float | None = Query(default=None, ge=-180, le=180),
    limit: int = Query(default=12, ge=1, le=50),
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> list[DealResponse]:
    return deal_service.list_recently_viewed(db, user, lat=lat, lon=lon, limit=limit)


@router.post("/consumer/recently-viewed/{deal_id}", response_model=MessageResponse)
def track_recently_viewed(
    deal_id: str,
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> MessageResponse:
    deal_service.record_recently_viewed(db, user, deal_id)
    return MessageResponse(message="Recorded view")
