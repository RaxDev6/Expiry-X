from datetime import date, datetime
from decimal import Decimal

from sqlalchemy import (
    Boolean,
    Date,
    DateTime,
    Enum,
    Float,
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
    profile_id: Mapped[str | None] = mapped_column(
        String(36), ForeignKey("user_profiles.id", ondelete="CASCADE"), nullable=True, index=True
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
    nearby_deals_enabled: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    saved_offer_alerts_enabled: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    inventory_warnings_enabled: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    deal_radius_km: Mapped[float] = mapped_column(Float, default=10.0, nullable=False)


class ConsumerPreference(TimestampMixin, Base):
    """Non-sensitive consumer preferences for deal personalization and manual discovery area."""

    __tablename__ = "consumer_preferences"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=generate_uuid)
    user_id: Mapped[str] = mapped_column(
        String(36), ForeignKey("users.id", ondelete="CASCADE"), unique=True, nullable=False, index=True
    )
    preferred_category_ids_csv: Mapped[str] = mapped_column(Text, default="", nullable=False)
    max_budget: Mapped[Decimal | None] = mapped_column(Numeric(12, 2), nullable=True)
    manual_location_name: Mapped[str | None] = mapped_column(String(120), nullable=True)
    manual_latitude: Mapped[float | None] = mapped_column(Float, nullable=True)
    manual_longitude: Mapped[float | None] = mapped_column(Float, nullable=True)
    search_radius_km: Mapped[float] = mapped_column(Float, default=10.0, nullable=False)


class RecentlyViewedDeal(TimestampMixin, Base):
    """Tracks recently viewed marketplace offers for consumer personalization."""

    __tablename__ = "recently_viewed_deals"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=generate_uuid)
    consumer_user_id: Mapped[str] = mapped_column(
        String(36), ForeignKey("users.id", ondelete="CASCADE"), nullable=False, index=True
    )
    deal_id: Mapped[str] = mapped_column(
        String(36), ForeignKey("deals.id", ondelete="CASCADE"), nullable=False, index=True
    )
    viewed_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, index=True)

    deal = relationship("Deal", lazy="joined")

    __table_args__ = (
        UniqueConstraint("consumer_user_id", "deal_id", name="uq_recently_viewed_consumer_deal"),
    )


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


class SavedProduct(TimestampMixin, Base):
    """Products bookmarked/saved by a user for tracking or price/expiry alerts."""

    __tablename__ = "saved_products"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=generate_uuid)
    user_id: Mapped[str] = mapped_column(
        String(36), ForeignKey("users.id", ondelete="CASCADE"), nullable=False, index=True
    )
    product_id: Mapped[str] = mapped_column(
        String(36), ForeignKey("products.id", ondelete="CASCADE"), nullable=False, index=True
    )
    deal_id: Mapped[str | None] = mapped_column(
        String(36), ForeignKey("deals.id", ondelete="SET NULL"), nullable=True, index=True
    )
    notes: Mapped[str | None] = mapped_column(Text, nullable=True)

    product = relationship("Product", lazy="joined")
    deal = relationship("Deal", lazy="joined")

    __table_args__ = (
        UniqueConstraint("user_id", "product_id", name="uq_saved_products_user_product"),
    )


class UserPreference(TimestampMixin, Base):
    """General application-wide preferences for any ExpiryX user (consumer, seller, admin)."""

    __tablename__ = "user_preferences"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=generate_uuid)
    user_id: Mapped[str] = mapped_column(
        String(36), ForeignKey("users.id", ondelete="CASCADE"), unique=True, nullable=False, index=True
    )
    theme: Mapped[str] = mapped_column(String(16), default="system", nullable=False)
    language: Mapped[str] = mapped_column(String(16), default="en", nullable=False)
    currency: Mapped[str] = mapped_column(String(8), default="USD", nullable=False)
    timezone: Mapped[str] = mapped_column(String(64), default="UTC", nullable=False)
    email_notifications_enabled: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    push_notifications_enabled: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    marketing_emails_enabled: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
    default_dashboard_view: Mapped[str | None] = mapped_column(String(32), nullable=True)
