from decimal import Decimal

from sqlalchemy import Boolean, ForeignKey, Integer, Numeric, String, Text
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.core.database import Base
from app.models.base import TimestampMixin, generate_uuid


class ProductCategory(TimestampMixin, Base):
    __tablename__ = "product_categories"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=generate_uuid)
    name: Mapped[str] = mapped_column(String(80), unique=True, nullable=False, index=True)
    slug: Mapped[str] = mapped_column(String(80), unique=True, nullable=False, index=True)
    description: Mapped[str | None] = mapped_column(String(255), nullable=True)
    is_active: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    display_order: Mapped[int] = mapped_column(Integer, default=0, nullable=False)

    products: Mapped[list["Product"]] = relationship(back_populates="category")


class Product(TimestampMixin, Base):
    """Canonical product definition reusable across inventory and barcode lookups."""

    __tablename__ = "products"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=generate_uuid)
    category_id: Mapped[str | None] = mapped_column(
        String(36), ForeignKey("product_categories.id", ondelete="SET NULL"), nullable=True, index=True
    )
    name: Mapped[str] = mapped_column(String(160), nullable=False, index=True)
    brand: Mapped[str | None] = mapped_column(String(120), nullable=True, index=True)
    barcode: Mapped[str | None] = mapped_column(String(64), nullable=True, unique=True, index=True)
    default_unit: Mapped[str] = mapped_column(String(32), default="unit", nullable=False)
    description: Mapped[str | None] = mapped_column(Text, nullable=True)
    image_url: Mapped[str | None] = mapped_column(String(512), nullable=True)
    created_by_user_id: Mapped[str | None] = mapped_column(
        String(36), ForeignKey("users.id", ondelete="SET NULL"), nullable=True
    )

    category: Mapped["ProductCategory | None"] = relationship(back_populates="products")


class ShelfLifePolicy(TimestampMixin, Base):
    """Configurable per-category rules for expiry intelligence and discount recommendations."""

    __tablename__ = "shelf_life_policies"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=generate_uuid)
    category_id: Mapped[str | None] = mapped_column(
        String(36), ForeignKey("product_categories.id", ondelete="CASCADE"), unique=True, nullable=True, index=True
    )
    policy_name: Mapped[str] = mapped_column(String(100), nullable=False)
    base_shelf_life_days: Mapped[int] = mapped_column(Integer, default=30, nullable=False)
    monitor_days: Mapped[int] = mapped_column(Integer, default=30, nullable=False)
    warning_days: Mapped[int] = mapped_column(Integer, default=14, nullable=False)
    urgent_days: Mapped[int] = mapped_column(Integer, default=7, nullable=False)
    critical_days: Mapped[int] = mapped_column(Integer, default=3, nullable=False)
    safety_buffer_days: Mapped[int] = mapped_column(Integer, default=0, nullable=False)
    allow_near_expiry_sale: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    min_discount_pct: Mapped[Decimal] = mapped_column(Numeric(5, 2), default=Decimal("10.00"), nullable=False)
    max_discount_pct: Mapped[Decimal] = mapped_column(Numeric(5, 2), default=Decimal("70.00"), nullable=False)

    category: Mapped["ProductCategory | None"] = relationship(lazy="joined")
