"""Phase 6 AI-assisted product scanning & recognition endpoints."""
from datetime import date

from fastapi import APIRouter, Depends, File, Query, UploadFile
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.exceptions import ForbiddenException
from app.core.permissions import get_current_user
from app.core.rate_limit import rate_limit_upload
from app.models.enums import UserRole
from app.models.user import User
from app.schemas.recognition import (
    OcrLineInput,
    RecognitionBarcodeLookupResponse,
    RecognitionBarcodeRequest,
    RecognitionResultResponse,
    TextRecognitionRequest,
)
from app.services import recognition_service

router = APIRouter(prefix="/recognition", tags=["Recognition"])


@router.post(
    "/ocr",
    response_model=RecognitionResultResponse,
    dependencies=[Depends(rate_limit_upload)],
)
async def recognize_product_image(
    file: UploadFile = File(...),
    reference_date: date | None = Query(default=None),
    _user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> RecognitionResultResponse:
    """Validate uploaded image in memory (never stored) and run open-source OCR + date intelligence."""
    image_bytes = await recognition_service.read_and_validate_scan_image(file)
    return recognition_service.recognize_image_bytes(
        db,
        image_bytes,
        reference_date=reference_date,
    )


@router.post("/parse-text", response_model=RecognitionResultResponse)
def parse_recognized_text(
    payload: TextRecognitionRequest,
    _user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> RecognitionResultResponse:
    """Parse OCR text/lines (e.g., from Android on-device ML Kit) with expiry date intelligence."""
    lines: list[OcrLineInput] = list(payload.lines)
    if not lines and payload.raw_text:
        lines = [OcrLineInput(text=line.strip()) for line in payload.raw_text.splitlines() if line.strip()]
    return recognition_service.parse_ocr_lines(
        db,
        lines,
        engine="on_device_text_parser",
        ocr_available=True,
        reference_date=payload.reference_date,
    )


@router.post("/barcode-lookup", response_model=RecognitionBarcodeLookupResponse)
def recognition_barcode_lookup(
    payload: RecognitionBarcodeRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> RecognitionBarcodeLookupResponse:
    """Unified barcode lookup reusing internal catalog, user/seller history, and Open Food Facts."""
    if payload.mode == "seller" and user.role not in (UserRole.SELLER, UserRole.ADMIN):
        raise ForbiddenException("Seller access required for seller barcode lookup")
    if payload.mode == "consumer" and user.role not in (UserRole.CONSUMER, UserRole.ADMIN):
        raise ForbiddenException("Consumer access required for consumer barcode lookup")

    return recognition_service.unified_barcode_lookup(
        db,
        user,
        barcode_raw=payload.barcode,
        mode=payload.mode,
        expiry_date=payload.expiry_date,
        allow_external_lookup=payload.allow_external_lookup,
    )
