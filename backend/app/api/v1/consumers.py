from fastapi import APIRouter, Depends, Query, status
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import require_consumer
from app.core.realtime import realtime_manager
from app.models.enums import ConsumerProductOutcome, ExpiryStatus
from app.models.user import User
from app.schemas.common import MessageResponse, PaginatedResponse
from app.schemas.consumer import (
    BarcodeLookupResponse,
    ConsumerAnalyticsResponse,
    ConsumerCalendarResponse,
    ConsumerDashboardResponse,
    ConsumerProductCreateRequest,
    ConsumerProductResponse,
    ConsumerProductUpdateRequest,
)
from app.schemas.seller import DealResponse
from app.services import consumer_service, deal_service

router = APIRouter(prefix="/consumer", tags=["Consumer"])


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
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> ConsumerAnalyticsResponse:
    return consumer_service.get_analytics(db, user)


@router.get("/calendar", response_model=ConsumerCalendarResponse)
def get_calendar(
    year: int = Query(..., ge=2000, le=2100),
    month: int = Query(..., ge=1, le=12),
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> ConsumerCalendarResponse:
    return consumer_service.get_calendar(db, user, year=year, month=month)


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
    realtime_manager.notify_user(user.id, "favorites_changed", deal_id)
    return {"deal_id": deal_id, "is_favorite": is_fav}
