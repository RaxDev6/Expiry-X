"""phase 7 composite performance indexes for analytics, orders, and discovery

Revision ID: 0004_phase7_performance_indexes
Revises: 0003_phase5_intelligence_marketplace
Create Date: 2026-12-31 00:15:00.000000
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0004_phase7_performance_indexes"
down_revision: Union[str, None] = "0003_phase5_intelligence_marketplace"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    inspector = sa.inspect(op.get_bind())
    specs = [
        ("ix_orders_consumer_created", "orders", ["consumer_user_id", "created_at"]),
        ("ix_orders_seller_created", "orders", ["seller_user_id", "created_at"]),
        (
            "ix_inv_activity_seller_event_created",
            "inventory_activity_logs",
            ["seller_user_id", "event_type", "created_at"],
        ),
        (
            "ix_consumer_products_owner_outcome_expiry",
            "consumer_products",
            ["consumer_user_id", "outcome", "expiry_date"],
        ),
        (
            "ix_deals_seller_status_created",
            "deals",
            ["seller_user_id", "status", "created_at"],
        ),
        ("ix_refresh_tokens_expires_at", "refresh_tokens", ["expires_at"]),
    ]
    for index_name, table_name, columns in specs:
        existing = {i["name"] for i in inspector.get_indexes(table_name)}
        if index_name not in existing:
            op.create_index(index_name, table_name, columns)


def downgrade() -> None:
    op.drop_index("ix_refresh_tokens_expires_at", table_name="refresh_tokens")
    op.drop_index("ix_deals_seller_status_created", table_name="deals")
    op.drop_index("ix_consumer_products_owner_outcome_expiry", table_name="consumer_products")
    op.drop_index("ix_inv_activity_seller_event_created", table_name="inventory_activity_logs")
    op.drop_index("ix_orders_seller_created", table_name="orders")
    op.drop_index("ix_orders_consumer_created", table_name="orders")
