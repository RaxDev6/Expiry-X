"""Add firebase_uid, auth_provider, and sync_outbox_events table.

Revision ID: 0002_firebase_and_sync_outbox
Revises: 0001_initial_schema
Create Date: 2026-12-30
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa

revision: str = "0002_firebase_and_sync_outbox"
down_revision: Union[str, None] = "0001_initial_schema"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column("users", sa.Column("firebase_uid", sa.String(length=128), nullable=True))
    op.add_column(
        "users",
        sa.Column("auth_provider", sa.String(length=32), nullable=False, server_default="password"),
    )
    op.create_index("ix_users_firebase_uid", "users", ["firebase_uid"], unique=True)

    op.create_table(
        "sync_outbox_events",
        sa.Column("id", sa.String(length=36), primary_key=True),
        sa.Column("event_type", sa.String(length=80), nullable=False),
        sa.Column("entity_type", sa.String(length=64), nullable=False),
        sa.Column("entity_id", sa.String(length=64), nullable=True),
        sa.Column("scope", sa.String(length=20), nullable=False, server_default="user"),
        sa.Column("target_user_id", sa.String(length=36), nullable=True),
        sa.Column("target_role", sa.String(length=32), nullable=True),
        sa.Column("payload_json", sa.Text(), nullable=False, server_default="{}"),
        sa.Column("published", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("published_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_sync_outbox_events_event_type", "sync_outbox_events", ["event_type"])
    op.create_index("ix_sync_outbox_events_entity_type", "sync_outbox_events", ["entity_type"])
    op.create_index("ix_sync_outbox_events_target_user_id", "sync_outbox_events", ["target_user_id"])
    op.create_index("ix_sync_outbox_events_published", "sync_outbox_events", ["published"])
    op.create_index("ix_sync_outbox_unpublished", "sync_outbox_events", ["published", "created_at"])


def downgrade() -> None:
    op.drop_index("ix_sync_outbox_unpublished", table_name="sync_outbox_events")
    op.drop_index("ix_sync_outbox_events_published", table_name="sync_outbox_events")
    op.drop_index("ix_sync_outbox_events_target_user_id", table_name="sync_outbox_events")
    op.drop_index("ix_sync_outbox_events_entity_type", table_name="sync_outbox_events")
    op.drop_index("ix_sync_outbox_events_event_type", table_name="sync_outbox_events")
    op.drop_table("sync_outbox_events")
    op.drop_index("ix_users_firebase_uid", table_name="users")
    op.drop_column("users", "auth_provider")
    op.drop_column("users", "firebase_uid")
