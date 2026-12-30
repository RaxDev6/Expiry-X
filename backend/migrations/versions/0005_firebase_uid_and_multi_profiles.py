"""add firebase_uid to users, active_profile_id to refresh_tokens, and user_profiles table

Revision ID: 0005_firebase_uid_and_multi_profiles
Revises: 0004_phase7_performance_indexes
Create Date: 2026-12-31 01:15:00.000000
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0005_firebase_uid_and_multi_profiles"
down_revision: Union[str, None] = "0004_phase7_performance_indexes"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    inspector = sa.inspect(op.get_bind())
    tables = set(inspector.get_table_names())
    user_cols = {c["name"] for c in inspector.get_columns("users")}
    user_indexes = {i["name"] for i in inspector.get_indexes("users")}

    if "firebase_uid" not in user_cols:
        op.add_column("users", sa.Column("firebase_uid", sa.String(length=128), nullable=True))
    if "ix_users_firebase_uid" not in user_indexes:
        op.create_index("ix_users_firebase_uid", "users", ["firebase_uid"], unique=True)

    if "user_profiles" not in tables:
        op.create_table(
            "user_profiles",
            sa.Column("id", sa.String(length=36), nullable=False),
            sa.Column("user_id", sa.String(length=36), nullable=False),
            sa.Column("role", sa.String(length=20), nullable=False),
            sa.Column("profile_name", sa.String(length=120), nullable=False),
            sa.Column("avatar_url", sa.String(length=512), nullable=True),
            sa.Column("phone", sa.String(length=32), nullable=True),
            sa.Column("registration_complete", sa.Boolean(), nullable=False, server_default=sa.false()),
            sa.Column("is_default", sa.Boolean(), nullable=False, server_default=sa.false()),
            sa.Column("preferences_json", sa.Text(), nullable=True),
            sa.Column("business_name", sa.String(length=150), nullable=True),
            sa.Column("owner_name", sa.String(length=120), nullable=True),
            sa.Column("business_category", sa.String(length=80), nullable=True),
            sa.Column("business_address", sa.Text(), nullable=True),
            sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
            sa.Column("updated_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
            sa.ForeignKeyConstraint(["user_id"], ["users.id"], ondelete="CASCADE"),
            sa.PrimaryKeyConstraint("id"),
        )
        op.create_index("ix_user_profiles_user_id", "user_profiles", ["user_id"])
        op.create_index("ix_user_profiles_role", "user_profiles", ["role"])
        op.create_index("ix_user_profiles_user_role", "user_profiles", ["user_id", "role"])

    rt_cols = {c["name"] for c in inspector.get_columns("refresh_tokens")}
    if "active_profile_id" not in rt_cols:
        op.add_column(
            "refresh_tokens",
            sa.Column("active_profile_id", sa.String(length=36), nullable=True),
        )


def downgrade() -> None:
    op.drop_column("refresh_tokens", "active_profile_id")
    op.drop_index("ix_user_profiles_user_role", table_name="user_profiles")
    op.drop_index("ix_user_profiles_role", table_name="user_profiles")
    op.drop_index("ix_user_profiles_user_id", table_name="user_profiles")
    op.drop_table("user_profiles")
    op.drop_index("ix_users_firebase_uid", table_name="users")
    op.drop_column("users", "firebase_uid")
