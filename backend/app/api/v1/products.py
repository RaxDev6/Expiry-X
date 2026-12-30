from fastapi import APIRouter, Depends
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.models.catalog import ProductCategory
from app.schemas.common import CategoryResponse

router = APIRouter(prefix="/products", tags=["Catalog"])


@router.get("/categories", response_model=list[CategoryResponse])
def list_categories(db: Session = Depends(get_db)) -> list[CategoryResponse]:
    cats = db.scalars(
        select(ProductCategory)
        .where(ProductCategory.is_active.is_(True))
        .order_by(ProductCategory.display_order.asc(), ProductCategory.name.asc())
    ).all()
    return [CategoryResponse.model_validate(c) for c in cats]
