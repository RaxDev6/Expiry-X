from datetime import date

from fastapi import APIRouter, Depends, Query, status
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import require_consumer
from app.models.enums import ConsumerProductOutcome, ExpiryStatus
from app.models.user import User
from app.schemas.common import MessageResponse, PaginatedResponse
from app.schemas.consumer import (
    BarcodeLookupResponse,
    ConsumerAnalyticsResponse,
    ConsumerDashboardResponse,
    ConsumerDuplicateCheckResponse,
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
