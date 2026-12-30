"""Normalized expiry tracking records across consumer items and seller inventory batches."""
from datetime import date, datetime

from sqlalchemy import (
    CheckConstraint,
    Date,
    DateTime,
    Enum,
    ForeignKey,
    Index,
    String,
    Text,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.core.database import Base
from app.models.base import TimestampMixin, generate_uuid
from app.models.enums import ExpiryRiskLevel, ExpiryStatus


class ExpiryRecord(TimestampMixin, Base):
    """Unified expiry record linked to either a consumer product or a seller inventory batch."""

    __tablename__ = "expiry_records"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=generate_uuid)
    user_id: Mapped[str] = mapped_column(
        String(36), ForeignKey("users.id", ondelete="CASCADE"), nullable=False, index=True
    )
    product_id: Mapped[str | None] = mapped_column(
        String(36), ForeignKey("products.id", ondelete="SET NULL"), nullable=True, index=True
    )
    consumer_product_id: Mapped[str | None] = mapped_column(
        String(36),
        ForeignKey("consumer_products.id", ondelete="CASCADE"),
        nullable=True,
        index=True,
    )
    inventory_batch_id: Mapped[str | None] = mapped_column(
        String(36),
        ForeignKey("inventory_batches.id", ondelete="CASCADE"),
        nullable=True,
        index=True,
    )
    source_type: Mapped[str] = mapped_column(
        String(32), nullable=False, index=True
    )  # "consumer_product" | "inventory_batch"
    expiry_date: Mapped[date] = mapped_column(Date, nullable=False, index=True)
    status: Mapped[ExpiryStatus] = mapped_column(
        Enum(ExpiryStatus, native_enum=False),
        default=ExpiryStatus.FRESH,
        nullable=False,
        index=True,
    )
    risk_level: Mapped[ExpiryRiskLevel] = mapped_column(
        Enum(ExpiryRiskLevel, native_enum=False),
        default=ExpiryRiskLevel.SAFE,
        nullable=False,
        index=True,
    )
    last_checked_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    last_notified_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    notes: Mapped[str | None] = mapped_column(Text, nullable=True)

    __table_args__ = (
        CheckConstraint(
            "source_type IN ('consumer_product', 'inventory_batch')",
            name="ck_expiry_records_source_type",
        ),
        Index("ix_expiry_records_user_date", "user_id", "expiry_date"),
        Index("ix_expiry_records_status_date", "status", "expiry_date"),
    )
