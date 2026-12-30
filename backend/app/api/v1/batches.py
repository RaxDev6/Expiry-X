from fastapi import APIRouter, Depends, status
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import require_seller
from app.models.enums import StockStatus
from app.models.user import User
from app.schemas.seller import (
    BatchActionRequest,
    InventoryBatchCreateRequest,
    InventoryBatchResponse,
    InventoryBatchUpdateRequest,
)
from app.services import seller_service

router = APIRouter(prefix="/seller/batches", tags=["Seller Batches"])


@router.get("", response_model=list[InventoryBatchResponse])
def list_batches(
    inventory_id: str | None = None,
    status_filter: StockStatus | None = None,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> list[InventoryBatchResponse]:
    return seller_service.list_batches(
        db, user, inventory_id=inventory_id, status_filter=status_filter
    )


@router.post("", response_model=InventoryBatchResponse, status_code=status.HTTP_201_CREATED)
def create_batch(
    payload: InventoryBatchCreateRequest,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> InventoryBatchResponse:
    return seller_service.create_batch(db, user, payload)


@router.put("/{batch_id}", response_model=InventoryBatchResponse)
def update_batch(
    batch_id: str,
    payload: InventoryBatchUpdateRequest,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> InventoryBatchResponse:
    return seller_service.update_batch(db, user, batch_id, payload)


@router.post("/{batch_id}/action", response_model=InventoryBatchResponse)
def batch_action(
    batch_id: str,
    payload: BatchActionRequest,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> InventoryBatchResponse:
    return seller_service.apply_batch_action(db, user, batch_id, payload)
