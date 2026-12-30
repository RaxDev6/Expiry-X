from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import require_seller
from app.models.user import User
from app.schemas.seller import (
    SellerAnalyticsResponse,
    SellerBarcodeLookupResponse,
    SellerDashboardResponse,
    SellerExpiryBucketsResponse,
    SellerSummaryResponse,
)
from app.services import deal_service, seller_service

router = APIRouter(tags=["Seller"])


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
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> SellerAnalyticsResponse:
    return seller_service.get_analytics(db, user)


@router.get("/seller/barcode/{barcode}", response_model=SellerBarcodeLookupResponse)
def lookup_barcode(
    barcode: str,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> SellerBarcodeLookupResponse:
    return seller_service.lookup_barcode(db, user, barcode)


@router.get("/sellers/{seller_user_id}", response_model=SellerSummaryResponse)
def get_public_seller_profile(
    seller_user_id: str,
    db: Session = Depends(get_db),
) -> SellerSummaryResponse:
    return deal_service.get_seller_summary(db, seller_user_id)
