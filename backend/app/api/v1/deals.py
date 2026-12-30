from decimal import Decimal

from fastapi import APIRouter, Depends, Query, status
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import get_current_user, get_optional_user, require_seller
from app.models.user import User
from app.schemas.common import MessageResponse, PaginatedResponse
from app.schemas.seller import (
    DealCleanupResponse,
    DealCreateRequest,
    DealResponse,
    DealUpdateRequest,
    ReportCreateRequest,
)
from app.services import deal_service, seller_service

router = APIRouter(tags=["Deals"])


@router.get("/deals", response_model=PaginatedResponse[DealResponse])
def discover_deals(
    search: str | None = None,
    category_id: str | None = None,
    seller_user_id: str | None = None,
    min_price: Decimal | None = Query(default=None, ge=0),
    max_price: Decimal | None = Query(default=None, ge=0),
    max_distance_km: float | None = Query(default=None, gt=0, le=200),
    sort_by: str = Query(
        default="discount", pattern="^(discount|price_asc|price_desc|expiry|distance)$"
    ),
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
        search=search,
        category_id=category_id,
        seller_user_id=seller_user_id,
        min_price=min_price,
        max_price=max_price,
        max_distance_km=max_distance_km,
        sort_by=sort_by,
        lat=lat,
        lon=lon,
        page=page,
        page_size=page_size,
    )


@router.get("/deals/{deal_id}", response_model=DealResponse)
def get_deal_detail(
    deal_id: str,
    lat: float | None = Query(default=None, ge=-90, le=90),
    lon: float | None = Query(default=None, ge=-180, le=180),
    current_user: User | None = Depends(get_optional_user),
    db: Session = Depends(get_db),
) -> DealResponse:
    return deal_service.get_deal_detail(db, deal_id, current_user=current_user, lat=lat, lon=lon)


@router.post("/deals/report", response_model=MessageResponse, status_code=status.HTTP_201_CREATED)
def report_deal(
    payload: ReportCreateRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> MessageResponse:
    deal_service.report_deal(db, user, payload)
    return MessageResponse(message="Report submitted for administrator review")


@router.get("/seller/deals", response_model=list[DealResponse])
def list_seller_deals(
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> list[DealResponse]:
    return seller_service.list_seller_deals(db, user)


@router.post("/seller/deals/cleanup-expired", response_model=DealCleanupResponse)
def cleanup_expired_deals(
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> DealCleanupResponse:
    return seller_service.cleanup_expired_deals(db, user)


@router.delete("/seller/deals/{deal_id}", response_model=MessageResponse)
def delete_seller_deal(
    deal_id: str,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> MessageResponse:
    seller_service.delete_deal(db, user, deal_id)
    return MessageResponse(message="Deal removed")


@router.post("/seller/deals", response_model=DealResponse, status_code=status.HTTP_201_CREATED)
def create_seller_deal(
    payload: DealCreateRequest,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> DealResponse:
    return seller_service.create_deal(db, user, payload)


@router.put("/seller/deals/{deal_id}", response_model=DealResponse)
def update_seller_deal(
    deal_id: str,
    payload: DealUpdateRequest,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> DealResponse:
    return seller_service.update_deal(db, user, deal_id, payload)
