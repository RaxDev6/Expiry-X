from datetime import date, datetime
from decimal import Decimal

from sqlalchemy import (
    Boolean,
    Date,
    DateTime,
    Enum,
    ForeignKey,
    Index,
    Numeric,
    String,
    Text,
    UniqueConstraint,
)
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.core.database import Base
from app.models.base import TimestampMixin, generate_uuid
from app.models.enums import ConsumerProductOutcome


class ConsumerProduct(TimestampMixin, Base):
    __tablename__ = "consumer_products"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=generate_uuid)
    consumer_user_id: Mapped[str] = mapped_column(
        String(36), ForeignKey("users.id", ondelete="CASCADE"), nullable=False, index=True
    )
    product_id: Mapped[str | None] = mapped_column(
        String(36), ForeignKey("products.id", ondelete="SET NULL"), nullable=True
    )
    category_id: Mapped[str | None] = mapped_column(
        String(36), ForeignKey("product_categories.id", ondelete="SET NULL"), nullable=True, index=True
    )
    name: Mapped[str] = mapped_column(String(160), nullable=False, index=True)
    brand: Mapped[str | None] = mapped_column(String(120), nullable=True)
    purchase_date: Mapped[date | None] = mapped_column(Date, nullable=True)
    expiry_date: Mapped[date] = mapped_column(Date, nullable=False, index=True)
    quantity: Mapped[Decimal] = mapped_column(Numeric(12, 2), default=Decimal("1"), nullable=False)
    unit: Mapped[str] = mapped_column(String(32), default="unit", nullable=False)
    storage_location: Mapped[str | None] = mapped_column(String(100), nullable=True)
    estimated_value: Mapped[Decimal | None] = mapped_column(Numeric(12, 2), nullable=True)
    image_url: Mapped[str | None] = mapped_column(String(512), nullable=True)
    barcode: Mapped[str | None] = mapped_column(String(64), nullable=True, index=True)
    notes: Mapped[str | None] = mapped_column(Text, nullable=True)
    outcome: Mapped[ConsumerProductOutcome] = mapped_column(
        Enum(ConsumerProductOutcome, native_enum=False),
        default=ConsumerProductOutcome.ACTIVE,
        nullable=False,
        index=True,
    )
    outcome_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)

    category = relationship("ProductCategory", lazy="joined")

    __table_args__ = (
        Index("ix_consumer_products_owner_expiry", "consumer_user_id", "expiry_date"),
    )


class NotificationPreference(TimestampMixin, Base):
    __tablename__ = "notification_preferences"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=generate_uuid)
    user_id: Mapped[str] = mapped_column(
        String(36), ForeignKey("users.id", ondelete="CASCADE"), unique=True, nullable=False, index=True
    )
    push_enabled: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    reminder_days_csv: Mapped[str] = mapped_column(String(64), default="7,3,1,0", nullable=False)
    daily_digest_enabled: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
    deal_updates_enabled: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    expiry_alerts_enabled: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    low_stock_alerts_enabled: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    deal_alerts_enabled: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    promotional_enabled: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
    email_enabled: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
    quiet_hours_enabled: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
    quiet_hours_start: Mapped[str] = mapped_column(String(5), default="22:00", nullable=False)
    quiet_hours_end: Mapped[str] = mapped_column(String(5), default="07:00", nullable=False)


class Favorite(TimestampMixin, Base):
    __tablename__ = "favorites"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=generate_uuid)
    consumer_user_id: Mapped[str] = mapped_column(
        String(36), ForeignKey("users.id", ondelete="CASCADE"), nullable=False, index=True
    )
    deal_id: Mapped[str] = mapped_column(
        String(36), ForeignKey("deals.id", ondelete="CASCADE"), nullable=False, index=True
    )

    deal = relationship("Deal", lazy="joined")

    __table_args__ = (
        UniqueConstraint("consumer_user_id", "deal_id", name="uq_favorites_consumer_deal"),
    )
