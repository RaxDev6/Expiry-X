from fastapi import APIRouter, Depends, Query
from pydantic import BaseModel, Field
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.monitoring import metrics
from app.core.permissions import get_current_user, require_admin
from app.models.user import User
from app.schemas.common import MessageResponse
from app.services import privacy_service

router = APIRouter(tags=["Privacy & Account Management"])


class DeleteAccountRequest(BaseModel):
    confirmation: str = Field(min_length=1, max_length=32)


@router.get("/account/export")
def export_my_data(
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> dict:
    return privacy_service.export_user_data(db, user)


@router.delete("/account", response_model=MessageResponse)
def delete_my_account(
    payload: DeleteAccountRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> MessageResponse:
    privacy_service.delete_user_account(db, user, payload.confirmation)
    return MessageResponse(message="Your account and personal data have been permanently deleted.")


@router.get("/account/sessions")
def list_sessions(
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> list[dict]:
    return privacy_service.list_active_sessions(db, user)


@router.delete("/account/sessions/{session_id}", response_model=MessageResponse)
def revoke_session(
    session_id: str,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> MessageResponse:
    privacy_service.revoke_session(db, user, session_id)
    return MessageResponse(message="Session revoked")


@router.post("/account/sessions/revoke-all", response_model=MessageResponse)
def revoke_all_sessions(
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> MessageResponse:
    count = privacy_service.revoke_all_sessions(db, user)
    return MessageResponse(message=f"Revoked {count} active session(s)")


@router.get("/admin/diagnostics")
def get_diagnostics(
    _admin: User = Depends(require_admin),
) -> dict:
    return metrics.snapshot()
