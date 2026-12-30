"""add optional profile_id to consumer_products for multi-profile isolation

Revision ID: 0006_consumer_product_profile_id
Revises: 0005_firebase_uid_and_multi_profiles
Create Date: 2026-12-31 01:20:00.000000
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0006_consumer_product_profile_id"
down_revision: Union[str, None] = "0005_firebase_uid_and_multi_profiles"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    inspector = sa.inspect(op.get_bind())
    cols = {c["name"] for c in inspector.get_columns("consumer_products")}
    indexes = {i["name"] for i in inspector.get_indexes("consumer_products")}

    if "profile_id" not in cols:
        op.add_column(
            "consumer_products",
            sa.Column("profile_id", sa.String(length=36), nullable=True),
        )
    if "ix_consumer_products_profile_id" not in indexes:
        op.create_index("ix_consumer_products_profile_id", "consumer_products", ["profile_id"])


def downgrade() -> None:
    op.drop_index("ix_consumer_products_profile_id", table_name="consumer_products")
    op.drop_column("consumer_products", "profile_id")
