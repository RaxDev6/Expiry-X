from fastapi import APIRouter, Depends, status
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import get_current_user, require_consumer, require_seller
from app.models.user import User
from app.schemas.seller import OrderCreateRequest, OrderResponse, OrderStatusUpdateRequest
from app.services import deal_service

router = APIRouter(prefix="/orders", tags=["Orders"])


@router.post("", response_model=OrderResponse, status_code=status.HTTP_201_CREATED)
def create_order(
    payload: OrderCreateRequest,
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> OrderResponse:
    return deal_service.create_order(db, user, payload)


@router.get("/consumer", response_model=list[OrderResponse])
def consumer_orders(
    user: User = Depends(require_consumer),
    db: Session = Depends(get_db),
) -> list[OrderResponse]:
    return deal_service.list_consumer_orders(db, user)


@router.get("/seller", response_model=list[OrderResponse])
def seller_orders(
    user: User = Depends(require_seller),
    db: Session = Depends(get_db),
) -> list[OrderResponse]:
    return deal_service.list_seller_orders(db, user)


@router.get("/{order_id}", response_model=OrderResponse)
def get_order_detail(
    order_id: str,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> OrderResponse:
    return deal_service.get_order_detail(db, user, order_id)


@router.put("/{order_id}/status", response_model=OrderResponse)
def update_order_status(
    order_id: str,
    payload: OrderStatusUpdateRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> OrderResponse:
    return deal_service.update_order_status(db, user, order_id, payload.status)
