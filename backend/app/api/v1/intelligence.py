from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import require_admin, require_seller
from app.models.user import User
from app.schemas.intelligence import (
    BatchIntelligenceItem,
    DiscountRecommendation,
    OfferPerformanceItem,
    SellerIntelligenceDashboardResponse,
    ShelfLifePolicyResponse,
    ShelfLifePolicyUpdateRequest,
    StockMovementItem,
    WasteStatisticsResponse,
)
from app.services import intelligence_service

router = APIRouter(tags=["Expiry Intelligence"])


@router.get("/intelligence/policies", response_model=list[ShelfLifePolicyResponse])
def list_policies(db: Session = Depends(get_db)) -> list[ShelfLifePolicyResponse]:
    return intelligence_service.list_shelf_life_policies(db)


@router.put(
    "/admin/intelligence/policies/{category_id}",
    response_model=ShelfLifePolicyResponse,
)
def update_policy(
    category_id: str,
    payload: ShelfLifePolicyUpdateRequest,
    _admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> ShelfLifePolicyResponse:
    return intelligence_service.upsert_shelf_life_policy(db, category_id, payload)


@router.get(
    "/seller/intelligence/dashboard",
    response_model=SellerIntelligenceDashboardResponse,
)
def seller_intelligence_dashboard(
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> SellerIntelligenceDashboardResponse:
    return intelligence_service.get_seller_intelligence_dashboard(db, user)


@router.get(
    "/seller/intelligence/recommendations",
    response_model=list[DiscountRecommendation],
)
def seller_recommendations(
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> list[DiscountRecommendation]:
    return intelligence_service.get_seller_intelligence_dashboard(db, user).recommendations


@router.get(
    "/seller/intelligence/batches/{batch_id}/recommendation",
    response_model=DiscountRecommendation,
)
def seller_batch_recommendation(
    batch_id: str,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> DiscountRecommendation:
    return intelligence_service.get_batch_recommendation(db, user, batch_id)


@router.get(
    "/seller/intelligence/reports/near-expiry",
    response_model=list[BatchIntelligenceItem],
)
def near_expiry_report(
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> list[BatchIntelligenceItem]:
    return intelligence_service.get_seller_intelligence_dashboard(db, user).near_expiry_report


@router.get(
    "/seller/intelligence/reports/expired",
    response_model=list[BatchIntelligenceItem],
)
def expired_report(
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> list[BatchIntelligenceItem]:
    return intelligence_service.get_seller_intelligence_dashboard(db, user).expired_report


@router.get(
    "/seller/intelligence/offer-performance",
    response_model=list[OfferPerformanceItem],
)
def offer_performance(
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> list[OfferPerformanceItem]:
    return intelligence_service.get_seller_intelligence_dashboard(db, user).offer_performance


@router.get(
    "/seller/intelligence/waste",
    response_model=WasteStatisticsResponse,
)
def waste_statistics(
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> WasteStatisticsResponse:
    return intelligence_service.get_seller_intelligence_dashboard(db, user).waste_stats


@router.get(
    "/seller/intelligence/stock-movement",
    response_model=list[StockMovementItem],
)
def stock_movement_insights(
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> list[StockMovementItem]:
    return intelligence_service.get_seller_intelligence_dashboard(db, user).stock_movement
