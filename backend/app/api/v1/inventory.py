from fastapi import APIRouter, Depends, File, Query, UploadFile, status
from fastapi.responses import PlainTextResponse
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import require_seller
from app.models.user import User
from app.schemas.common import MessageResponse, PaginatedResponse
from app.schemas.seller import (
    BulkInventoryRequest,
    BulkInventoryResponse,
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


@router.get("/csv-template", response_class=PlainTextResponse)
def get_csv_template(
    _user: User = Depends(require_seller),
) -> str:
    return (
        "name,brand,category,sku,barcode,unit,batch_number,manufacturing_date,expiry_date,quantity,purchase_price,selling_price\n"
        "Amul Taaza Milk 1L,Amul,Beverages,AMUL-MILK-1L,8901262010016,carton,B-001,2026-01-10,2026-07-10,24,48.00,54.00\n"
    )


@router.post("/bulk", response_model=BulkInventoryResponse, status_code=status.HTTP_201_CREATED)
def bulk_create_inventory(
    payload: BulkInventoryRequest,
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> BulkInventoryResponse:
    return seller_service.bulk_create_inventory(db, user, payload)


@router.post("/import-csv", response_model=BulkInventoryResponse, status_code=status.HTTP_201_CREATED)
async def import_inventory_csv(
    file: UploadFile = File(...),
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> BulkInventoryResponse:
    content = await file.read()
    return seller_service.import_inventory_csv(db, user, content)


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
