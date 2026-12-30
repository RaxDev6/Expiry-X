"""add google auth fields and role_selected to users

Revision ID: 0002_google_auth_and_role_selection
Revises: 0001_initial_schema
Create Date: 2026-12-30 23:46:20.000000
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0002_google_auth_and_role_selection"
down_revision: Union[str, None] = "0001_initial_schema"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    bind = op.get_bind()
    inspector = sa.inspect(bind)
    user_cols = {c["name"] for c in inspector.get_columns("users")}
    user_indexes = {i["name"] for i in inspector.get_indexes("users")}

    if "auth_provider" not in user_cols:
        op.add_column(
            "users",
            sa.Column("auth_provider", sa.String(length=32), nullable=False, server_default="email"),
        )
    if "google_sub" not in user_cols:
        op.add_column("users", sa.Column("google_sub", sa.String(length=255), nullable=True))
    if "display_name" not in user_cols:
        op.add_column("users", sa.Column("display_name", sa.String(length=120), nullable=True))
    if "avatar_url" not in user_cols:
        op.add_column("users", sa.Column("avatar_url", sa.String(length=512), nullable=True))
    if "role_selected" not in user_cols:
        op.add_column(
            "users",
            sa.Column("role_selected", sa.Boolean(), nullable=False, server_default=sa.true()),
        )
    if "ix_users_google_sub" not in user_indexes:
        op.create_index("ix_users_google_sub", "users", ["google_sub"], unique=True)


def downgrade() -> None:
    op.drop_index("ix_users_google_sub", table_name="users")
    op.drop_column("users", "role_selected")
    op.drop_column("users", "avatar_url")
    op.drop_column("users", "display_name")
    op.drop_column("users", "google_sub")
    op.drop_column("users", "auth_provider")
