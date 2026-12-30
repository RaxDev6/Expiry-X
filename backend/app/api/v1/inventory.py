from fastapi import APIRouter, Depends, Query, status
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import require_seller
from app.models.user import User
from app.schemas.common import MessageResponse, PaginatedResponse
from app.schemas.seller import (
    InventoryCreateRequest,
    InventoryResponse,
    InventoryUpdateRequest,
)
from app.services import seller_service

router = APIRouter(prefix="/seller/inventory", tags=["Seller Inventory"])


@router.get("", response_model=PaginatedResponse[InventoryResponse])
def list_inventory(
    search: str | None = None,
    category_id: str | None = None,
    page: int = Query(default=1, ge=1),
    page_size: int = Query(default=20, ge=1, le=100),
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> PaginatedResponse[InventoryResponse]:
    return seller_service.list_inventory(
        db, user, search=search, category_id=category_id, page=page, page_size=page_size
    )


@router.post("", response_model=InventoryResponse, status_code=status.HTTP_201_CREATED)
def create_inventory(
    payload: InventoryCreateRequest,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> InventoryResponse:
    return seller_service.create_inventory_item(db, user, payload)


@router.get("/{inventory_id}", response_model=InventoryResponse)
def get_inventory(
    inventory_id: str,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> InventoryResponse:
    return seller_service.get_inventory_item(db, user, inventory_id)


@router.put("/{inventory_id}", response_model=InventoryResponse)
def update_inventory(
    inventory_id: str,
    payload: InventoryUpdateRequest,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> InventoryResponse:
    return seller_service.update_inventory_item(db, user, inventory_id, payload)


@router.delete("/{inventory_id}", response_model=MessageResponse)
def delete_inventory(
    inventory_id: str,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> MessageResponse:
    seller_service.delete_inventory_item(db, user, inventory_id)
    return MessageResponse(message="Inventory item deleted")
