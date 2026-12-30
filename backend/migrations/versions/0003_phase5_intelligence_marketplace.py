"""phase 5 smart deals, shelf life policies, consumer preferences, and analytics fields

Revision ID: 0003_phase5_intelligence_marketplace
Revises: 0002_google_auth_and_role_selection
Create Date: 2026-12-31 00:05:00.000000
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0003_phase5_intelligence_marketplace"
down_revision: Union[str, None] = "0002_google_auth_and_role_selection"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    bind = op.get_bind()
    inspector = sa.inspect(bind)
    tables = set(inspector.get_table_names())

    if "shelf_life_policies" not in tables:
        op.create_table(
            "shelf_life_policies",
            sa.Column("id", sa.String(length=36), nullable=False),
            sa.Column("category_id", sa.String(length=36), nullable=True),
            sa.Column("policy_name", sa.String(length=100), nullable=False),
            sa.Column("base_shelf_life_days", sa.Integer(), nullable=False, server_default="30"),
            sa.Column("monitor_days", sa.Integer(), nullable=False, server_default="30"),
            sa.Column("warning_days", sa.Integer(), nullable=False, server_default="14"),
            sa.Column("urgent_days", sa.Integer(), nullable=False, server_default="7"),
            sa.Column("critical_days", sa.Integer(), nullable=False, server_default="3"),
            sa.Column("safety_buffer_days", sa.Integer(), nullable=False, server_default="0"),
            sa.Column("allow_near_expiry_sale", sa.Boolean(), nullable=False, server_default=sa.true()),
            sa.Column("min_discount_pct", sa.Numeric(precision=5, scale=2), nullable=False, server_default="10.00"),
            sa.Column("max_discount_pct", sa.Numeric(precision=5, scale=2), nullable=False, server_default="70.00"),
            sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
            sa.Column("updated_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
            sa.ForeignKeyConstraint(["category_id"], ["product_categories.id"], ondelete="CASCADE"),
            sa.PrimaryKeyConstraint("id"),
            sa.UniqueConstraint("category_id"),
        )
        op.create_index("ix_shelf_life_policies_category_id", "shelf_life_policies", ["category_id"])

    batch_cols = {c["name"] for c in inspector.get_columns("inventory_batches")}
    if "minimum_selling_price" not in batch_cols:
        op.add_column(
            "inventory_batches",
            sa.Column("minimum_selling_price", sa.Numeric(precision=12, scale=2), nullable=True),
        )

    deal_cols = {c["name"] for c in inspector.get_columns("deals")}
    if "views_count" not in deal_cols:
        op.add_column(
            "deals",
            sa.Column("views_count", sa.Integer(), nullable=False, server_default="0"),
        )
    if "saves_count" not in deal_cols:
        op.add_column(
            "deals",
            sa.Column("saves_count", sa.Integer(), nullable=False, server_default="0"),
        )
    if "recommended_discount_pct" not in deal_cols:
        op.add_column(
            "deals",
            sa.Column("recommended_discount_pct", sa.Numeric(precision=5, scale=2), nullable=True),
        )

    notif_pref_cols = {c["name"] for c in inspector.get_columns("notification_preferences")}
    if "nearby_deals_enabled" not in notif_pref_cols:
        op.add_column(
            "notification_preferences",
            sa.Column("nearby_deals_enabled", sa.Boolean(), nullable=False, server_default=sa.true()),
        )
    if "saved_offer_alerts_enabled" not in notif_pref_cols:
        op.add_column(
            "notification_preferences",
            sa.Column("saved_offer_alerts_enabled", sa.Boolean(), nullable=False, server_default=sa.true()),
        )
    if "inventory_warnings_enabled" not in notif_pref_cols:
        op.add_column(
            "notification_preferences",
            sa.Column("inventory_warnings_enabled", sa.Boolean(), nullable=False, server_default=sa.true()),
        )
    if "deal_radius_km" not in notif_pref_cols:
        op.add_column(
            "notification_preferences",
            sa.Column("deal_radius_km", sa.Float(), nullable=False, server_default="10.0"),
        )

    if "consumer_preferences" not in tables:
        op.create_table(
            "consumer_preferences",
            sa.Column("id", sa.String(length=36), nullable=False),
            sa.Column("user_id", sa.String(length=36), nullable=False),
            sa.Column("preferred_category_ids_csv", sa.Text(), nullable=False, server_default=""),
            sa.Column("max_budget", sa.Numeric(precision=12, scale=2), nullable=True),
            sa.Column("manual_location_name", sa.String(length=120), nullable=True),
            sa.Column("manual_latitude", sa.Float(), nullable=True),
            sa.Column("manual_longitude", sa.Float(), nullable=True),
            sa.Column("search_radius_km", sa.Float(), nullable=False, server_default="10.0"),
            sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
            sa.Column("updated_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
            sa.ForeignKeyConstraint(["user_id"], ["users.id"], ondelete="CASCADE"),
            sa.PrimaryKeyConstraint("id"),
            sa.UniqueConstraint("user_id"),
        )
        op.create_index("ix_consumer_preferences_user_id", "consumer_preferences", ["user_id"])

    if "recently_viewed_deals" not in tables:
        op.create_table(
            "recently_viewed_deals",
            sa.Column("id", sa.String(length=36), nullable=False),
            sa.Column("consumer_user_id", sa.String(length=36), nullable=False),
            sa.Column("deal_id", sa.String(length=36), nullable=False),
            sa.Column("viewed_at", sa.DateTime(timezone=True), nullable=False),
            sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
            sa.Column("updated_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
            sa.ForeignKeyConstraint(["consumer_user_id"], ["users.id"], ondelete="CASCADE"),
            sa.ForeignKeyConstraint(["deal_id"], ["deals.id"], ondelete="CASCADE"),
            sa.PrimaryKeyConstraint("id"),
            sa.UniqueConstraint("consumer_user_id", "deal_id", name="uq_recently_viewed_consumer_deal"),
        )
        op.create_index("ix_recently_viewed_deals_consumer_user_id", "recently_viewed_deals", ["consumer_user_id"])
        op.create_index("ix_recently_viewed_deals_deal_id", "recently_viewed_deals", ["deal_id"])
        op.create_index("ix_recently_viewed_deals_viewed_at", "recently_viewed_deals", ["viewed_at"])


def downgrade() -> None:
    op.drop_index("ix_recently_viewed_deals_viewed_at", table_name="recently_viewed_deals")
    op.drop_index("ix_recently_viewed_deals_deal_id", table_name="recently_viewed_deals")
    op.drop_index("ix_recently_viewed_deals_consumer_user_id", table_name="recently_viewed_deals")
    op.drop_table("recently_viewed_deals")

    op.drop_index("ix_consumer_preferences_user_id", table_name="consumer_preferences")
    op.drop_table("consumer_preferences")

    op.drop_column("notification_preferences", "deal_radius_km")
    op.drop_column("notification_preferences", "inventory_warnings_enabled")
    op.drop_column("notification_preferences", "saved_offer_alerts_enabled")
    op.drop_column("notification_preferences", "nearby_deals_enabled")

    op.drop_column("deals", "recommended_discount_pct")
    op.drop_column("deals", "saves_count")
    op.drop_column("deals", "views_count")

    op.drop_column("inventory_batches", "minimum_selling_price")

    op.drop_index("ix_shelf_life_policies_category_id", table_name="shelf_life_policies")
    op.drop_table("shelf_life_policies")
