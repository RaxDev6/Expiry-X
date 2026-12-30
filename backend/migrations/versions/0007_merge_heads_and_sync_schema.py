"""Merge divergent migration heads and ensure all normalized Neon PostgreSQL tables exist.

Revision ID: 0007_merge_heads_and_sync_schema
Revises: 0002_firebase_and_sync_outbox, 0006_consumer_product_profile_id
Create Date: 2026-12-31
"""
from collections.abc import Sequence

from alembic import op

from app.core.database import Base
import app.models  # noqa: F401

revision: str = "0007_merge_heads_and_sync_schema"
down_revision: str | tuple[str, ...] | None = (
    "0002_firebase_and_sync_outbox",
    "0006_consumer_product_profile_id",
)
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    # Idempotently create any newly added normalized tables
    # (seller_businesses, expiry_records, saved_products, user_preferences, audit_logs)
    bind = op.get_bind()
    Base.metadata.create_all(bind=bind, checkfirst=True)


def downgrade() -> None:
    # Merge revision: no destructive downgrade of shared tables
    pass
