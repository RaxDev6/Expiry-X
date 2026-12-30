"""Pydantic schemas for Phase 6 AI-assisted product scanning and recognition."""
from datetime import date
from decimal import Decimal
from typing import Literal

from pydantic import BaseModel, Field

ConfidenceLevel = Literal["high", "medium", "low", "none"]
DateRole = Literal["expiry", "best_before", "manufacturing", "unlabeled"]


class OcrLineInput(BaseModel):
    text: str = Field(min_length=1, max_length=500)
    left: float = 0.0
    top: float = 0.0
    right: float = 0.0
    bottom: float = 0.0


class TextRecognitionRequest(BaseModel):
    raw_text: str | None = Field(default=None, max_length=20000)
    lines: list[OcrLineInput] = Field(default_factory=list, max_length=300)
    reference_date: date | None = None


class RecognitionBarcodeRequest(BaseModel):
    barcode: str = Field(min_length=1, max_length=64)
    mode: Literal["consumer", "seller"] = "consumer"
    expiry_date: date | None = None
    allow_external_lookup: bool = True


class DateCandidateResponse(BaseModel):
    parsed_date: date
    raw_token: str
    role: DateRole
    source_label: str | None = None
    confidence: ConfidenceLevel
    confidence_score: float = Field(ge=0.0, le=1.0)
    is_month_year_only: bool = False
    is_ambiguous_order: bool = False
    is_computed_from_shelf_life: bool = False


class NetQuantityInfo(BaseModel):
    raw_text: str
    value: Decimal
    unit: str


class RecognitionResultResponse(BaseModel):
    engine: str
    ocr_available: bool = True
    product_name: str | None = None
    product_name_confidence: ConfidenceLevel = "none"
    product_name_confidence_score: float = Field(default=0.0, ge=0.0, le=1.0)
    brand: str | None = None
    brand_confidence: ConfidenceLevel = "none"
    brand_confidence_score: float = Field(default=0.0, ge=0.0, le=1.0)
    category_id: str | None = None
    category_name: str | None = None
    category_confidence: ConfidenceLevel = "none"
    category_confidence_score: float = Field(default=0.0, ge=0.0, le=1.0)
    mrp: Decimal | None = None
    mrp_confidence: ConfidenceLevel = "none"
    net_quantity: NetQuantityInfo | None = None
    manufacturing_date: date | None = None
    manufacturing_date_source: str | None = None
    manufacturing_confidence: ConfidenceLevel = "none"
    manufacturing_confidence_score: float = Field(default=0.0, ge=0.0, le=1.0)
    expiry_date: date | None = None
    expiry_date_source: str | None = None
    expiry_confidence: ConfidenceLevel = "none"
    expiry_confidence_score: float = Field(default=0.0, ge=0.0, le=1.0)
    best_before_date: date | None = None
    best_before_source: str | None = None
    batch_number: str | None = None
    is_expiry_computed_from_shelf_life: bool = False
    is_already_expired: bool = False
    date_conflict_warning: str | None = None
    has_ambiguous_dates: bool = False
    requires_manual_confirmation: bool = True
    overall_confidence_score: float = Field(default=0.0, ge=0.0, le=1.0)
    unlabeled_date_candidates: list[DateCandidateResponse] = Field(default_factory=list)
    all_date_candidates: list[DateCandidateResponse] = Field(default_factory=list)
    warnings: list[str] = Field(default_factory=list)
    raw_text: str = ""
    image_stored: bool = False


class RecognitionBarcodeLookupResponse(BaseModel):
    found: bool
    barcode: str
    normalized_barcode: str
    format_hint: str | None = None
    is_checksum_valid: bool | None = None
    name: str | None = None
    brand: str | None = None
    category_id: str | None = None
    category_name: str | None = None
    default_unit: str | None = None
    image_url: str | None = None
    net_quantity: str | None = None
    source: str = "not_found"
    existing_record_id: str | None = None
    existing_record_name: str | None = None
    existing_batch_count: int = 0
    existing_batches: list[str] = Field(default_factory=list)
    duplicate_found: bool = False
    requires_manual_entry: bool = False
    warnings: list[str] = Field(default_factory=list)
