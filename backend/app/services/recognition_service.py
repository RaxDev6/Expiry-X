"""Free, open-source product recognition, OCR parsing, and expiry date intelligence.

Design guarantees:
- Zero paid AI APIs or external credentials.
- Uploaded scan images are validated strictly in memory and NEVER stored on disk.
- Manufacturing/packing dates (MFG, MFD, PKD, DOM, PROD) are NEVER promoted to expiry.
- Ambiguous dates (DD/MM where both <= 12 and unequal, or unlabeled dates) are flagged
  with reduced confidence and `requires_manual_confirmation = True`.
- Invalid calendar dates and inverted date ranges (expiry < mfg) are rejected/flagged
  without silent swapping.
"""
from __future__ import annotations

import calendar
from dataclasses import dataclass
from datetime import date, timedelta
from decimal import Decimal, InvalidOperation
import io
import logging
import re

from fastapi import UploadFile
import httpx
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.core.config import settings
from app.core.exceptions import AppException
from app.models.catalog import ProductCategory
from app.models.user import User
from app.schemas.recognition import (
    ConfidenceLevel,
    DateCandidateResponse,
    NetQuantityInfo,
    OcrLineInput,
    RecognitionBarcodeLookupResponse,
    RecognitionResultResponse,
)
from app.services import consumer_service, seller_service
from app.utils.uploads import ALLOWED_IMAGE_TYPES, _matches_signature

logger = logging.getLogger(__name__)

MIN_YEAR = 2015
MAX_YEAR = 2045

_MONTH_MAP: dict[str, int] = {
    "JAN": 1, "JANUARY": 1, "JN": 1,
    "FEB": 2, "FEBRUARY": 2, "FE": 2,
    "MAR": 3, "MARCH": 3, "MR": 3,
    "APR": 4, "APRIL": 4, "AP": 4,
    "MAY": 5, "MY": 5,
    "JUN": 6, "JUNE": 6,
    "JUL": 7, "JULY": 7, "JL": 7,
    "AUG": 8, "AUGUST": 8, "AU": 8,
    "SEP": 9, "SEPT": 9, "SEPTEMBER": 9, "SE": 9,
    "OCT": 10, "OCTOBER": 10, "OC": 10,
    "NOV": 11, "NOVEMBER": 11, "NV": 11, "NO": 11,
    "DEC": 12, "DECEMBER": 12, "DE": 12,
}

_NUMBER_WORDS: dict[str, int] = {
    "ONE": 1, "TWO": 2, "THREE": 3, "FOUR": 4, "FIVE": 5,
    "SIX": 6, "SEVEN": 7, "EIGHT": 8, "NINE": 9, "TEN": 10,
    "ELEVEN": 11, "TWELVE": 12, "EIGHTEEN": 18, "TWENTY": 20,
    "TWENTYFOUR": 24, "THIRTY": 30, "THIRTYSIX": 36,
}

_MONTH_ALT = (
    r"JAN(?:UARY)?|FEB(?:RUARY)?|MAR(?:CH)?|APR(?:IL)?|MAY|JUN(?:E)?|"
    r"JUL(?:Y)?|AUG(?:UST)?|SEPT?|SEPTEMBER|OCT(?:OBER)?|NOV(?:EMBER)?|DEC(?:EMBER)?"
)
_SEP = r"[/\-.\s]+"

_ISO_DATE_RE = re.compile(
    r"(?<![A-Za-z0-9])(20\d{2})[/\-.\s]+([01]?\d)[/\-.\s]+([0-3]?\d)(?![A-Za-z0-9])"
)
_DMY_MONTH_NAME_RE = re.compile(
    rf"(?<![A-Za-z0-9])([0-3]?\d)[/\-.\s]*({_MONTH_ALT})[.,/\-.\s]*(\d{{4}}|\d{{2}})(?![A-Za-z0-9])",
    re.IGNORECASE,
)
_MDY_MONTH_NAME_RE = re.compile(
    rf"(?<![A-Za-z0-9])({_MONTH_ALT})[.,/\-.\s]+([0-3]?\d)[,\s/\-.]+(\d{{4}}|\d{{2}})(?![A-Za-z0-9])",
    re.IGNORECASE,
)
_NUMERIC_DMY_RE = re.compile(
    rf"(?<![A-Za-z0-9])([0-3]?\d){_SEP}([0-3]?\d){_SEP}(\d{{4}}|\d{{2}})(?![A-Za-z0-9])"
)
_MONTH_NAME_YEAR_RE = re.compile(
    rf"(?<![A-Za-z0-9])({_MONTH_ALT})[.,/\-.\s']*(\d{{4}}|\d{{2}})(?![A-Za-z0-9])",
    re.IGNORECASE,
)
_NUMERIC_MY_RE = re.compile(
    r"(?<![A-Za-z0-9/.\-])([01]?\d)[/\-.](\d{4}|\d{2})(?![A-Za-z0-9/.\-])"
)
_COMPACT_DATE_RE = re.compile(r"(?<![A-Za-z0-9])(\d{8}|\d{6})(?![A-Za-z0-9])")

_SHELF_LIFE_RE = re.compile(
    r"(?:BEST\s*BEFORE|USE\s*WITHIN|CONSUME\s*WITHIN|SHELF\s*LIFE|VALID\s*(?:FOR|UPTO|UP\s*TO))\s*"
    r"(?:OF\s*)?(\d{1,3}|ONE|TWO|THREE|FOUR|FIVE|SIX|SEVEN|EIGHT|NINE|TEN|ELEVEN|TWELVE|EIGHTEEN|TWENTY\s*FOUR|THIRTY\s*SIX)\s*"
    r"(DAYS?|WEEKS?|WKS?|MONTHS?|MTHS?|MOS?|MONS?|YEARS?|YRS?|YR)",
    re.IGNORECASE,
)

_EXPIRY_LABEL_RE = re.compile(
    r"(?<![A-Za-z0-9])("
    r"BEST\s*BEFORE\s*END|BEST\s*BEFORE\s*DATE|BEST\s*BEFORE|"
    r"EXPIRY\s*DATE|EXPIRY\s*DT\.?|EXP\.?\s*DATE|EXP\.?\s*DT\.?|"
    r"USE\s*BEFORE|USE\s*BY\s*DATE|USE\s*BY|CONSUME\s*BEFORE|CONSUME\s*BY|"
    r"VALID\s*UP\s*TO|VALID\s*UPTO|VALID\s*TILL|"
    r"EXPIRES?\s*ON|EXPIRES?|EXPIRY|B\.?B\.?D\.?|B\.?B\.?|B\.?E\.?|EXP\.?|EX\.?"
    r")(?=[\s:.,/\-=]|\d|$)",
    re.IGNORECASE,
)

_MFG_LABEL_RE = re.compile(
    r"(?<![A-Za-z0-9])("
    r"DATE\s*OF\s*MANUFACTUR(?:E|ING)|DATE\s*OF\s*PACKAG(?:E|ING)|DATE\s*OF\s*PACKING|"
    r"MANUFACTURING\s*DATE|MANUFACTURED\s*ON|MANUFACTURED|PRODUCTION\s*DATE|"
    r"PACKAGING\s*DATE|PACKING\s*DATE|PACKED\s*DATE|PACKED\s*ON|"
    r"MFG\.?\s*DATE|MFG\.?\s*DT\.?|MFD\.?\s*DATE|MFD\.?\s*DT\.?|"
    r"PKD\.?\s*DATE|PKD\.?\s*DT\.?|PKG\.?\s*DATE|PROD\.?\s*DATE|"
    r"D\.?O\.?M\.?|D\.?O\.?P\.?|MFG\.?|MFD\.?|PKD\.?|PKG\.?|PACKED|PROD\.?"
    r")(?=[\s:.,/\-=]|\d|$)",
    re.IGNORECASE,
)

_PAIRED_HEADER_RE = re.compile(
    r"(MFG|MFD|PKD)\.?\s*[/&\-]\s*(EXP|EX|BB|BBD|USE\s*BY)\.?",
    re.IGNORECASE,
)

_BATCH_LABEL_RE = re.compile(
    r"(?<![A-Za-z0-9])(?:BATCH\s*NO\.?|B\.?\s*NO\.?|BATCH\.?|LOT\s*NO\.?|L\.?\s*NO\.?|LOT\.?|B/N)"
    r"\s*[:.\-]?\s*([A-Z0-9][A-Z0-9\-/]{2,20})(?![A-Za-z0-9])",
    re.IGNORECASE,
)

_MRP_LABEL_RE = re.compile(
    r"(?:M\.?\s*R\.?\s*P\.?|MAX(?:IMUM)?\s*RETAIL\s*PRICE|SALE\s*PRICE)"
    r"\s*(?:\([^)]*\))?\s*[:\-]?\s*(?:RS\.?|INR|₹|F)?\s*(\d{1,6}(?:[.,]\d{1,2})?)",
    re.IGNORECASE,
)

_CURRENCY_MRP_RE = re.compile(
    r"(?:₹|INR|RS\.)\s*(\d{1,6}(?:[.,]\d{1,2})?)",
    re.IGNORECASE,
)

_NET_QTY_RE = re.compile(
    r"(?:(?:NET\s*(?:WT\.?|WEIGHT|QTY\.?|QUANTITY|VOL\.?|VOLUME|CONTENTS?)\s*[:\-]?)\s*)?"
    r"(?<![A-Za-z0-9.])(\d{1,5}(?:\.\d{1,2})?)\s*"
    r"(kg|kgs|g|gm|gms|grams?|mg|ml|l|ltr|ltrs|litres?|liters?|pcs|pieces?|pack|packs|sachets?|tabs?|tablets?|caps?|capsules?)\b",
    re.IGNORECASE,
)

_NOISE_LINE_RE = re.compile(
    r"\b(?:MRP|M\.?R\.?P|MAX\s*RETAIL|INCL\.?\s*OF|ALL\s*TAXES|MFG|MFD|PKD|PKG|EXP|EXPIRY|"
    r"USE\s*BY|BEST\s*BEFORE|BATCH|B\.?NO|LOT|FSSAI|LIC\.?\s*NO|LICENSE|NET\s*WT|NET\s*WEIGHT|"
    r"NET\s*QTY|VOLUME|INGREDIENTS|NUTRITION|ENERGY|PROTEIN|CARBOHYDRATE|SUGAR|SODIUM|FAT|"
    r"STORE\s*IN|KEEP\s*AWAY|KEEP\s*OUT|CUSTOMER\s*CARE|TOLL\s*FREE|CONSUMER|FEEDBACK|EMAIL|"
    r"WWW\.|HTTP|\.COM|\.IN|ADDRESS|PLOT\s*NO|SECTOR|PIN\s*\d|PVT\.?\s*LTD|PRIVATE\s*LIMITED|"
    r"LTD\.?|MANUFACTURED\s*BY|MARKETED\s*BY|PACKED\s*BY|DISTRIBUTED\s*BY|COUNTRY\s*OF\s*ORIGIN|"
    r"INDIA|VEG|NON-VEG|CONTAINS|ALLERGEN|PER\s*100|PER\s*SERVING|SERVING\s*SIZE|DOSAGE|"
    r"COMPOSITION|SCHEDULE\s*[HG]|WARNING|CAUTION|RX|USP|₹|RS\.|INR)\b",
    re.IGNORECASE,
)

_KNOWN_BRANDS = (
    "AMUL", "MOTHER DAIRY", "NANDINI", "BRITANNIA", "PARLE", "SUNFEAST", "ITC", "AASHIRVAAD",
    "NESTLE", "MAGGI", "KITKAT", "NESCAFE", "CADBURY", "DAIRY MILK", "TATA", "TATA SALT",
    "DABUR", "HIMALAYA", "PATANJALI", "COLGATE", "PEPSODENT", "DETTOL", "LIFEBUOY", "DOVE",
    "LUX", "POND'S", "PONDS", "GARNIER", "NIVEA", "VASELINE", "LAKME", "LOREAL", "L'OREAL",
    "HALDIRAM'S", "HALDIRAMS", "BIKANO", "BIKAJI", "LAY'S", "LAYS", "KURKURE", "BINGO",
    "TROPICANA", "REAL", "FROOTI", "MAAZA", "COCA-COLA", "PEPSI", "SPRITE", "THUMS UP",
    "HORLICKS", "BOURNVITA", "COMPLAN", "FORTUNE", "SAFFOLA", "SUNDROP", "MDH", "EVEREST",
    "KISSAN", "KNORR", "CHING'S", "CHINGS", "MTR", "ID FRESH", "EPIGAMIA", "YAKULT",
    "CIPLA", "SUN PHARMA", "DR REDDY", "MANKIND", "GLENMARK", "LUPIN", "ZYDUS",
    "ABBOTT", "PFIZER", "GSK", "CROCIN", "DOLO", "COMBIFLAM", "VICKS", "STREPSILS", "ENO",
)

# Maps ONLY to existing seeded ProductCategory names in app/db/seed.py
_CATEGORY_KEYWORDS: dict[str, tuple[str, ...]] = {
    "Medicines": (
        "tablet", "tablets", "capsule", "capsules", "syrup", "paracetamol", "ibuprofen",
        "ointment", "vitamin", "supplement", "antacid", "cough", "medicine", "rx", "mg",
        "crocin", "dolo", "combiflam", "strepsils", "eno", "vicks", "cipla", "mankind",
    ),
    "Beverages": (
        "milk", "juice", "tea", "coffee", "water", "soda", "cola", "drink", "beverage",
        "lassi", "buttermilk", "shake", "nectar", "tropicana", "frooti", "maaza", "pepsi",
        "sprite", "nescafe", "horlicks", "bournvita", "complan", "yakult",
    ),
    "Cosmetics": (
        "serum", "lipstick", "foundation", "mascara", "eyeliner", "moisturizer", "sunscreen",
        "cream", "lotion", "toner", "cleanser", "makeup", "skincare", "lakme", "loreal",
        "garnier", "ponds", "nivea",
    ),
    "Personal care": (
        "shampoo", "conditioner", "soap", "toothpaste", "toothbrush", "deodorant", "handwash",
        "face wash", "body wash", "sanitizer", "colgate", "pepsodent", "dettol", "lifebuoy",
        "dove", "lux", "vaseline",
    ),
    "Household": (
        "detergent", "dishwash", "cleaner", "bleach", "disinfectant", "fabric softener",
        "floor cleaner", "glass cleaner", "sponge", "toilet cleaner", "mosquito", "surface",
    ),
    "Food": (
        "biscuit", "biscuits", "bread", "butter", "cheese", "paneer", "curd", "yogurt",
        "noodles", "pasta", "rice", "flour", "atta", "oil", "ghee", "salt", "sugar", "spice",
        "masala", "sauce", "ketchup", "jam", "honey", "chocolate", "chips", "snack", "namkeen",
        "cereal", "oats", "dal", "maggi", "parle", "britannia", "aashirvaad", "haldiram",
        "kissan", "knorr", "cadbury", "amul", "mdh", "everest", "fortune", "saffola",
    ),
}

_CONF_SCORES: dict[ConfidenceLevel, float] = {
    "high": 0.92,
    "medium": 0.68,
    "low": 0.38,
    "none": 0.0,
}
_CONF_ORDER: dict[ConfidenceLevel, int] = {"high": 3, "medium": 2, "low": 1, "none": 0}


@dataclass(frozen=True)
class _ParsedDate:
    parsed_date: date
    raw_token: str
    start: int
    end: int
    is_month_year_only: bool = False
    is_ambiguous_order: bool = False


@dataclass(frozen=True)
class _ShelfLife:
    amount: int
    unit: str
    raw_text: str

    def apply_to(self, base: date) -> date:
        if self.unit == "DAYS":
            return base + timedelta(days=self.amount)
        if self.unit == "WEEKS":
            return base + timedelta(weeks=self.amount)
        if self.unit == "MONTHS":
            month_idx = base.month - 1 + self.amount
            year = base.year + month_idx // 12
            month = month_idx % 12 + 1
            day = min(base.day, calendar.monthrange(year, month)[1])
            return date(year, month, day)
        if self.unit == "YEARS":
            year = base.year + self.amount
            day = min(base.day, calendar.monthrange(year, base.month)[1])
            return date(year, base.month, day)
        return base

    def display_label(self) -> str:
        unit_name = self.unit.lower()
        if self.amount == 1 and unit_name.endswith("s"):
            unit_name = unit_name[:-1]
        return f"{self.amount} {unit_name}"


def _normalize_ocr_date_fragment(text: str) -> str:
    cleaned = text.replace("—", "-").replace("–", "-").replace("−", "-").replace(":", "/")
    cleaned = re.sub(r"(?<=\d)[Oo](?=[\d/\-.])", "0", cleaned)
    cleaned = re.sub(r"(?<=[\d/\-.])[Oo](?=\d)", "0", cleaned)
    cleaned = re.sub(r"(?<=\d)[Il|](?=[\d/\-.])", "1", cleaned)
    cleaned = re.sub(r"(?<=[\d/\-.])[Il|](?=\d)", "1", cleaned)
    cleaned = re.sub(r"(?<=[/\-.])[Oo](?=\d)", "0", cleaned)
    cleaned = re.sub(r"(?<=\d)[Ss](?=[/\-.\d])", "5", cleaned)
    cleaned = re.sub(r"0CT", "OCT", cleaned, flags=re.IGNORECASE)
    cleaned = re.sub(r"N0V", "NOV", cleaned, flags=re.IGNORECASE)
    return cleaned


def _normalize_year(raw: str) -> int | None:
    try:
        value = int(raw)
    except ValueError:
        return None
    full = value if len(raw) == 4 else (2000 + value if len(raw) == 2 else -1)
    return full if MIN_YEAR <= full <= MAX_YEAR else None


def _build_valid_date(year: int, month: int, day: int) -> date | None:
    if not (MIN_YEAR <= year <= MAX_YEAR and 1 <= month <= 12 and 1 <= day <= 31):
        return None
    try:
        return date(year, month, day)
    except ValueError:
        return None


def _resolve_month_year(year: int, month: int, prefer_end_of_month: bool) -> date | None:
    if not (MIN_YEAR <= year <= MAX_YEAR and 1 <= month <= 12):
        return None
    last_day = calendar.monthrange(year, month)[1]
    return date(year, month, last_day if prefer_end_of_month else 1)


def _resolve_day_month(first: int, second: int) -> tuple[int, int, bool] | None:
    if 1 <= first <= 31 and 1 <= second <= 12:
        ambiguous = first <= 12 and second <= 12 and first != second
        return first, second, ambiguous
    if 1 <= first <= 12 and 13 <= second <= 31:
        return second, first, False
    return None


def parse_all_dates(
    input_text: str,
    *,
    prefer_end_of_month: bool = True,
    allow_compact_digits: bool = False,
) -> list[_ParsedDate]:
    text = _normalize_ocr_date_fragment(input_text)
    occupied: list[tuple[int, int]] = []
    results: list[_ParsedDate] = []

    def is_free(start: int, end: int) -> bool:
        return all(end <= o_start or start >= o_end for o_start, o_end in occupied)

    def record(token: _ParsedDate) -> None:
        if is_free(token.start, token.end):
            occupied.append((token.start, token.end))
            results.append(token)

    for m in _ISO_DATE_RE.finditer(text):
        d = _build_valid_date(int(m.group(1)), int(m.group(2)), int(m.group(3)))
        if d:
            record(_ParsedDate(d, m.group(0).strip(), m.start(), m.end()))

    for m in _DMY_MONTH_NAME_RE.finditer(text):
        month = _MONTH_MAP.get(m.group(2).upper().replace(".", ""))
        year = _normalize_year(m.group(3))
        if month and year:
            d = _build_valid_date(year, month, int(m.group(1)))
            if d:
                record(_ParsedDate(d, m.group(0).strip(), m.start(), m.end()))

    for m in _MDY_MONTH_NAME_RE.finditer(text):
        month = _MONTH_MAP.get(m.group(1).upper().replace(".", ""))
        year = _normalize_year(m.group(3))
        if month and year:
            d = _build_valid_date(year, month, int(m.group(2)))
            if d:
                record(_ParsedDate(d, m.group(0).strip(), m.start(), m.end()))

    for m in _NUMERIC_DMY_RE.finditer(text):
        year = _normalize_year(m.group(3))
        if not year:
            continue
        has_punct = any(ch in "/-." for ch in m.group(0))
        if not has_punct and len(m.group(3)) == 2 and not (2020 <= year <= 2035):
            continue
        resolved = _resolve_day_month(int(m.group(1)), int(m.group(2)))
        if not resolved:
            continue
        day, month, ambiguous = resolved
        d = _build_valid_date(year, month, day)
        if d:
            record(_ParsedDate(d, m.group(0).strip(), m.start(), m.end(), is_ambiguous_order=ambiguous))

    for m in _MONTH_NAME_YEAR_RE.finditer(text):
        month = _MONTH_MAP.get(m.group(1).upper().replace(".", ""))
        year = _normalize_year(m.group(2))
        if month and year:
            d = _resolve_month_year(year, month, prefer_end_of_month)
            if d:
                record(_ParsedDate(d, m.group(0).strip(), m.start(), m.end(), is_month_year_only=True))

    for m in _NUMERIC_MY_RE.finditer(text):
        month = int(m.group(1))
        raw_year = m.group(2)
        if not (1 <= month <= 12):
            continue
        # Reject decimal prices / weights like "MRP Rs. 10.26" or "12.25g"
        if "." in m.group(0) and len(raw_year) == 2:
            prefix = text[max(0, m.start() - 12):m.start()].rstrip().upper()
            suffix = text[m.end():m.end() + 4].lstrip().upper()
            if prefix.endswith(("RS.", "RS", "INR", "₹")) or "MRP" in prefix or "M.R.P" in prefix:
                continue
            if suffix.startswith(("G", "KG", "ML", "L ", "%")) or suffix == "L":
                continue
        year = _normalize_year(raw_year)
        if not year or (len(raw_year) == 2 and not (2020 <= year <= 2038)):
            continue
        d = _resolve_month_year(year, month, prefer_end_of_month)
        if d:
            record(_ParsedDate(d, m.group(0).strip(), m.start(), m.end(), is_month_year_only=True))

    if allow_compact_digits:
        for m in _COMPACT_DATE_RE.finditer(text):
            digits = m.group(1)
            parsed = _parse_compact_digits(digits, prefer_end_of_month)
            if parsed:
                record(_ParsedDate(parsed[0], digits, m.start(), m.end(), is_month_year_only=parsed[1]))

    results.sort(key=lambda item: item.start)
    return results


def _parse_compact_digits(digits: str, prefer_end_of_month: bool) -> tuple[date, bool] | None:
    if len(digits) == 8:
        d = _build_valid_date(int(digits[4:8]), int(digits[2:4]), int(digits[0:2]))
        return (d, False) if d else None
    if len(digits) == 6:
        year = _normalize_year(digits[4:6])
        if year and 2018 <= year <= 2040:
            d = _build_valid_date(year, int(digits[2:4]), int(digits[0:2]))
            if d:
                return d, False
        mm = int(digits[0:2])
        yyyy = int(digits[2:6])
        if 1 <= mm <= 12 and MIN_YEAR <= yyyy <= MAX_YEAR:
            d = _resolve_month_year(yyyy, mm, prefer_end_of_month)
            if d:
                return d, True
    return None


def _parse_shelf_life(text: str) -> _ShelfLife | None:
    m = _SHELF_LIFE_RE.search(text)
    if not m:
        return None
    amount_raw = re.sub(r"\s+", "", m.group(1).upper())
    amount = int(amount_raw) if amount_raw.isdigit() else _NUMBER_WORDS.get(amount_raw)
    if not amount or amount <= 0 or amount > 1825:
        return None
    unit_token = m.group(2).upper()
    if unit_token.startswith("D"):
        unit = "DAYS"
    elif unit_token.startswith("W"):
        unit = "WEEKS"
    elif unit_token.startswith("M"):
        unit = "MONTHS"
    elif unit_token.startswith("Y"):
        unit = "YEARS"
    else:
        return None
    if unit == "YEARS" and amount > 10:
        return None
    if unit == "MONTHS" and amount > 120:
        return None
    return _ShelfLife(amount=amount, unit=unit, raw_text=m.group(0).strip())


def _extract_batch(line: str) -> str | None:
    m = _BATCH_LABEL_RE.search(line)
    if not m:
        return None
    val = m.group(1).strip(".,;").upper()
    if len(val) < 3 or val in {"DATE", "EXP", "MFG", "MRP", "INR", "NET", "QTY", "FOR"}:
        return None
    return val


def _extract_mrp(lines: list[OcrLineInput]) -> tuple[Decimal | None, ConfidenceLevel]:
    for line in lines:
        m = _MRP_LABEL_RE.search(line.text)
        if not m:
            continue
        if re.search(r"\b(EXP|MFG|PKD|MFD)\b", line.text, re.IGNORECASE) and not re.search(
            r"(₹|RS\.|INR)", line.text, re.IGNORECASE
        ):
            continue
        val = _normalize_decimal(m.group(1))
        if val is not None:
            return val, "high"
    for line in lines:
        if re.search(r"\b(SAVE|OFF|DISCOUNT|CASHBACK|WIN|FREE)\b", line.text, re.IGNORECASE):
            continue
        m = _CURRENCY_MRP_RE.search(line.text)
        if m:
            val = _normalize_decimal(m.group(1))
            if val is not None:
                return val, "medium"
    return None, "none"


def _normalize_decimal(raw: str) -> Decimal | None:
    try:
        val = Decimal(raw.replace(",", ".").strip())
    except (InvalidOperation, ValueError):
        return None
    if val <= Decimal("0") or val > Decimal("500000"):
        return None
    return val.quantize(Decimal("0.01"))


def _extract_net_quantity(lines: list[OcrLineInput]) -> NetQuantityInfo | None:
    unit_map = {
        "g": "g", "gm": "g", "gms": "g", "gram": "g", "grams": "g",
        "kg": "kg", "kgs": "kg",
        "mg": "mg",
        "ml": "ml",
        "l": "L", "ltr": "L", "ltrs": "L", "litre": "L", "litres": "L", "liter": "L", "liters": "L",
        "pcs": "pcs", "piece": "pcs", "pieces": "pcs",
        "pack": "pack", "packs": "pack",
        "sachet": "sachet", "sachets": "sachet",
        "tab": "tablet", "tabs": "tablet", "tablet": "tablet", "tablets": "tablet",
        "cap": "capsule", "caps": "capsule", "capsule": "capsule", "capsules": "capsule",
    }
    # Prefer lines explicitly mentioning NET WT / NET QTY / VOLUME first
    ordered = sorted(
        lines,
        key=lambda l: 0 if re.search(r"NET\s*(WT|WEIGHT|QTY|QUANTITY|VOL|CONTENT)", l.text, re.IGNORECASE) else 1,
    )
    for line in ordered:
        for m in _NET_QTY_RE.finditer(line.text):
            try:
                val = Decimal(m.group(1))
            except (InvalidOperation, ValueError):
                continue
            if val <= Decimal("0") or val > Decimal("100000"):
                continue
            raw_unit = m.group(2).lower()
            norm_unit = unit_map.get(raw_unit, raw_unit)
            # Avoid matching dosage like "500 mg" only when it isn't part of a line we already skipped
            return NetQuantityInfo(
                raw_text=f"{m.group(1)} {norm_unit}",
                value=val,
                unit=norm_unit,
            )
    return None


def _is_likely_title_line(text: str) -> bool:
    if len(text) < 3 or len(text) > 60:
        return False
    if _NOISE_LINE_RE.search(text):
        return False
    letters = sum(1 for c in text if c.isalpha())
    digits = sum(1 for c in text if c.isdigit())
    if letters < 3 or digits > letters:
        return False
    if re.match(r"^\d+(\.\d+)?\s*(g|gm|gms|kg|ml|l|ltr|pcs|tabs?|caps?|units?)$", text, re.IGNORECASE):
        return False
    return True


def _extract_brand_and_name(
    lines: list[OcrLineInput],
) -> tuple[str | None, ConfidenceLevel, str | None, ConfidenceLevel]:
    candidates = [l for l in lines if _is_likely_title_line(l.text)]
    if not candidates:
        return None, "none", None, "none"

    detected_brand: str | None = None
    brand_conf: ConfidenceLevel = "none"
    brand_line_text: str | None = None
    upper_full = "\n".join(c.text.upper() for c in candidates)
    for known in _KNOWN_BRANDS:
        pat = re.compile(rf"(?<![A-Z0-9]){re.escape(known)}(?![A-Z0-9])")
        if pat.search(upper_full):
            detected_brand = " ".join(w.capitalize() for w in known.split())
            brand_conf = "high"
            for c in candidates:
                if pat.search(c.text.upper()):
                    brand_line_text = c.text
                    break
            break

    has_bounds = any((c.bottom - c.top) > 0 for c in candidates)
    max_h = max(((c.bottom - c.top) for c in candidates), default=1.0) or 1.0
    min_top = min((c.top for c in candidates), default=0.0) if has_bounds else 0.0
    max_bot = max((c.bottom for c in candidates), default=1.0) if has_bounds else 1.0
    span_y = max(max_bot - min_top, 1.0)

    scored: list[tuple[OcrLineInput, float]] = []
    for idx, line in enumerate(candidates):
        h = max(line.bottom - line.top, 0.0)
        h_score = (h / max_h) * 50.0 if has_bounds else max(0.1, 1.0 - idx * 0.08) * 35.0
        pos_score = max(0.0, min(1.0, 1.0 - ((line.top - min_top) / span_y))) * 20.0 if has_bounds else 10.0
        length = len(line.text)
        len_score = 20.0 if 4 <= length <= 32 else (12.0 if 3 <= length <= 45 else 4.0)
        letter_ratio = sum(1 for ch in line.text if ch.isalpha()) / max(length, 1)
        clean_score = letter_ratio * 15.0
        penalty = -25.0 if (brand_line_text and line.text.lower() == brand_line_text.lower()) else 0.0
        scored.append((line, h_score + pos_score + len_score + clean_score + penalty))

    scored.sort(key=lambda item: item[1], reverse=True)
    best_line, best_score = scored[0]
    product_name = best_line.text[:120]
    name_conf: ConfidenceLevel = "medium" if (has_bounds and best_score >= 65.0) else "low"

    if detected_brand is None and len(scored) >= 2:
        for cand_line, _ in scored[:2]:
            if cand_line.text != product_name and len(cand_line.text.split()) <= 2 and 3 <= len(cand_line.text) <= 18:
                detected_brand = cand_line.text[:80]
                brand_conf = "low"
                break

    return detected_brand, brand_conf, product_name, name_conf


def _infer_category(
    db: Session,
    *,
    product_name: str | None,
    brand: str | None,
    raw_text: str,
) -> tuple[str | None, str | None, ConfidenceLevel]:
    corpus = " ".join(part for part in (product_name, brand, raw_text) if part).lower()
    if not corpus.strip():
        return None, None, "none"

    best_cat: str | None = None
    best_hits = 0
    for cat_name, keywords in _CATEGORY_KEYWORDS.items():
        hits = sum(1 for kw in keywords if re.search(rf"(?<![a-z0-9]){re.escape(kw)}(?![a-z0-9])", corpus))
        if hits > best_hits:
            best_hits = hits
            best_cat = cat_name

    if not best_cat:
        return None, None, "none"

    cat = db.scalar(select(ProductCategory).where(func.lower(ProductCategory.name) == best_cat.lower()))
    cat_id = cat.id if cat else None
    conf: ConfidenceLevel = "medium" if best_hits >= 2 else "low"
    return cat_id, (cat.name if cat else best_cat), conf


def _find_label_hits(text: str) -> list[tuple[str, str, int, int]]:
    """Return list of (role, label, start, end) sorted by position."""
    raw_hits: list[tuple[str, str, int, int]] = []
    for m in _EXPIRY_LABEL_RE.finditer(text):
        label = m.group(1).strip()
        upper = label.upper().replace(".", "").strip()
        if upper == "BE":
            after = text[m.end():m.end() + 1]
            if not after or (not after.isdigit() and after not in ":.-/ "):
                continue
        role = "best_before" if ("BEST" in upper or upper in {"BB", "BBD", "BE"}) else "expiry"
        raw_hits.append((role, label, m.start(), m.end()))
    for m in _MFG_LABEL_RE.finditer(text):
        raw_hits.append(("manufacturing", m.group(1).strip(), m.start(), m.end()))

    raw_hits.sort(key=lambda h: (h[2], -(h[3] - h[2])))
    merged: list[tuple[str, str, int, int]] = []
    for hit in raw_hits:
        if all(hit[3] <= m[2] or hit[2] >= m[3] for m in merged):
            merged.append(hit)
    merged.sort(key=lambda h: h[2])
    return merged


def _make_candidate(
    parsed: _ParsedDate,
    role: str,
    source_label: str | None,
    confidence: ConfidenceLevel,
    *,
    is_computed: bool = False,
) -> DateCandidateResponse:
    score = _CONF_SCORES[confidence]
    if parsed.is_ambiguous_order:
        score = min(score, 0.62)
    return DateCandidateResponse(
        parsed_date=parsed.parsed_date,
        raw_token=parsed.raw_token,
        role=role,  # type: ignore[arg-type]
        source_label=source_label,
        confidence=confidence,
        confidence_score=round(score, 2),
        is_month_year_only=parsed.is_month_year_only,
        is_ambiguous_order=parsed.is_ambiguous_order,
        is_computed_from_shelf_life=is_computed,
    )


def parse_ocr_lines(
    db: Session,
    lines: list[OcrLineInput],
    *,
    engine: str = "text_parser",
    ocr_available: bool = True,
    reference_date: date | None = None,
    extra_warnings: list[str] | None = None,
) -> RecognitionResultResponse:
    today = reference_date or date.today()
    cleaned_lines = [
        OcrLineInput(
            text=re.sub(r"\s+", " ", l.text.strip()),
            left=l.left,
            top=l.top,
            right=l.right,
            bottom=l.bottom,
        )
        for l in lines
        if l.text.strip()
    ]
    warnings: list[str] = list(extra_warnings or [])

    if not cleaned_lines:
        return RecognitionResultResponse(
            engine=engine,
            ocr_available=ocr_available,
            requires_manual_confirmation=True,
            warnings=warnings or ["No readable text was detected."],
            image_stored=False,
        )

    raw_text = "\n".join(l.text for l in cleaned_lines)
    candidates: list[DateCandidateResponse] = []
    consumed: set[int] = set()
    shelf_life: _ShelfLife | None = None
    batch_number: str | None = None

    for idx, line in enumerate(cleaned_lines):
        text = line.text
        if shelf_life is None:
            shelf_life = _parse_shelf_life(text)
        if batch_number is None:
            batch_number = _extract_batch(text)

        # 1. Paired header e.g. "MFG/EXP: 01/26 12/27"
        paired = _PAIRED_HEADER_RE.search(text)
        if paired:
            after = text[paired.end():]
            exp_dates = parse_all_dates(after, prefer_end_of_month=True, allow_compact_digits=True)
            mfg_dates = parse_all_dates(after, prefer_end_of_month=False, allow_compact_digits=True)
            if len(exp_dates) >= 2:
                candidates.append(
                    _make_candidate(mfg_dates[0], "manufacturing", paired.group(1).upper(), "high")
                )
                candidates.append(
                    _make_candidate(exp_dates[1], "expiry", paired.group(2).upper(), "high")
                )
                consumed.add(idx)
                continue
            elif idx + 1 < len(cleaned_lines) and (idx + 1) not in consumed:
                next_text = cleaned_lines[idx + 1].text
                n_exp = parse_all_dates(next_text, prefer_end_of_month=True, allow_compact_digits=True)
                n_mfg = parse_all_dates(next_text, prefer_end_of_month=False, allow_compact_digits=True)
                if len(n_exp) >= 2:
                    candidates.append(
                        _make_candidate(n_mfg[0], "manufacturing", paired.group(1).upper(), "medium")
                    )
                    candidates.append(
                        _make_candidate(n_exp[1], "expiry", paired.group(2).upper(), "medium")
                    )
                    consumed.add(idx)
                    consumed.add(idx + 1)
                    continue

        # 2. Inline labels (supports multi-label lines like "MFG 01/26 EXP 12/27")
        hits = _find_label_hits(text)
        if hits:
            matched_any = False
            for h_idx, (role, label, _start, end) in enumerate(hits):
                span_end = hits[h_idx + 1][2] if h_idx + 1 < len(hits) else len(text)
                span = text[end:span_end]
                is_exp = role in {"expiry", "best_before"}
                found = parse_all_dates(span, prefer_end_of_month=is_exp, allow_compact_digits=True)
                norm_label = re.sub(r"\s+", " ", label.upper())
                if found:
                    d_tok = found[0]
                    conf: ConfidenceLevel = "medium" if d_tok.is_ambiguous_order else "high"
                    candidates.append(_make_candidate(d_tok, role, norm_label, conf))
                    matched_any = True
                elif h_idx == len(hits) - 1 and idx + 1 < len(cleaned_lines) and (idx + 1) not in consumed:
                    next_line = cleaned_lines[idx + 1]
                    if not _find_label_hits(next_line.text):
                        next_found = parse_all_dates(
                            next_line.text, prefer_end_of_month=is_exp, allow_compact_digits=True
                        )
                        if len(next_found) == 1:
                            candidates.append(_make_candidate(next_found[0], role, norm_label, "medium"))
                            consumed.add(idx + 1)
                            matched_any = True
            if matched_any:
                consumed.add(idx)

    # 3. Unlabeled dates — NEVER auto-promoted to expiry
    for idx, line in enumerate(cleaned_lines):
        if idx in consumed:
            continue
        for tok in parse_all_dates(line.text, prefer_end_of_month=True, allow_compact_digits=False):
            if any(c.parsed_date == tok.parsed_date for c in candidates):
                continue
            candidates.append(_make_candidate(tok, "unlabeled", None, "low"))

    mfg_cand = _pick_best([c for c in candidates if c.role == "manufacturing"], prefer_latest=False)
    exp_direct = _pick_best([c for c in candidates if c.role == "expiry"], prefer_latest=True)
    bb_cand = _pick_best([c for c in candidates if c.role == "best_before"], prefer_latest=True)
    exp_cand = exp_direct or bb_cand

    is_computed = False
    if exp_cand is None and mfg_cand is not None and shelf_life is not None:
        computed_date = shelf_life.apply_to(mfg_cand.parsed_date)
        if computed_date > mfg_cand.parsed_date:
            exp_cand = DateCandidateResponse(
                parsed_date=computed_date,
                raw_token=shelf_life.raw_text,
                role="expiry",
                source_label=f"Computed: {shelf_life.display_label()} from {mfg_cand.source_label or 'MFG'}",
                confidence="medium",
                confidence_score=_CONF_SCORES["medium"],
                is_month_year_only=mfg_cand.is_month_year_only,
                is_computed_from_shelf_life=True,
            )
            candidates.append(exp_cand)
            is_computed = True
            warnings.append(
                f"Expiry computed as {shelf_life.display_label()} after {mfg_cand.source_label or 'MFG'} "
                f"({mfg_cand.parsed_date.isoformat()}). Please verify on packaging."
            )

    date_conflict: str | None = None
    if exp_cand and mfg_cand and exp_cand.parsed_date < mfg_cand.parsed_date:
        date_conflict = (
            f"Extracted expiry ({exp_cand.parsed_date.isoformat()}) is earlier than manufacturing date "
            f"({mfg_cand.parsed_date.isoformat()}). Please verify and correct both dates."
        )
        warnings.append(date_conflict)
        exp_cand = exp_cand.model_copy(update={"confidence": "low", "confidence_score": _CONF_SCORES["low"]})

    if exp_cand and exp_cand.parsed_date > date(today.year + 15, today.month, min(today.day, 28)):
        warnings.append(
            f"Expiry date ({exp_cand.parsed_date.isoformat()}) is more than 15 years away. Please double-check."
        )
        exp_cand = exp_cand.model_copy(update={"confidence": "low", "confidence_score": _CONF_SCORES["low"]})

    is_already_expired = bool(exp_cand and exp_cand.parsed_date < today)
    if is_already_expired and exp_cand:
        warnings.append(f"Detected expiry date ({exp_cand.parsed_date.isoformat()}) is in the past.")

    unlabeled = [c for c in candidates if c.role == "unlabeled"]
    has_ambiguous = bool(
        unlabeled
        or any(c.is_ambiguous_order for c in candidates)
    )
    if any(c.is_ambiguous_order for c in candidates if c.role in {"expiry", "best_before"}):
        warnings.append(
            "Detected date could be interpreted as DD/MM or MM/DD (day and month both <= 12). Please confirm."
        )
    if exp_cand is None and mfg_cand is not None:
        warnings.append(
            f"Only manufacturing/packing date ({mfg_cand.parsed_date.isoformat()}) was detected. "
            "It was NOT used as the expiry date."
        )
    elif exp_cand is None and unlabeled:
        warnings.append(
            "Found date(s) without an EXP/USE BY/BEST BEFORE label. Please confirm which date is the expiry date."
        )

    brand, brand_conf, product_name, name_conf = _extract_brand_and_name(cleaned_lines)
    mrp, mrp_conf = _extract_mrp(cleaned_lines)
    net_qty = _extract_net_quantity(cleaned_lines)
    cat_id, cat_name, cat_conf = _infer_category(
        db, product_name=product_name, brand=brand, raw_text=raw_text
    )

    exp_conf: ConfidenceLevel = exp_cand.confidence if exp_cand else "none"
    exp_score = exp_cand.confidence_score if exp_cand else 0.0
    mfg_conf: ConfidenceLevel = mfg_cand.confidence if mfg_cand else "none"
    mfg_score = mfg_cand.confidence_score if mfg_cand else 0.0

    # Overall weighted confidence (expiry date matters most)
    overall = round(
        0.45 * exp_score
        + 0.20 * _CONF_SCORES[name_conf]
        + 0.15 * _CONF_SCORES[brand_conf]
        + 0.10 * mfg_score
        + 0.10 * _CONF_SCORES[cat_conf],
        2,
    )

    requires_confirmation = bool(
        exp_cand is None
        or exp_conf in {"low", "medium", "none"}
        or date_conflict is not None
        or has_ambiguous
        or is_computed
        or is_already_expired
        or exp_score < 0.85
    )

    return RecognitionResultResponse(
        engine=engine,
        ocr_available=ocr_available,
        product_name=product_name,
        product_name_confidence=name_conf,
        product_name_confidence_score=_CONF_SCORES[name_conf],
        brand=brand,
        brand_confidence=brand_conf,
        brand_confidence_score=_CONF_SCORES[brand_conf],
        category_id=cat_id,
        category_name=cat_name,
        category_confidence=cat_conf,
        category_confidence_score=_CONF_SCORES[cat_conf],
        mrp=mrp,
        mrp_confidence=mrp_conf,
        net_quantity=net_qty,
        manufacturing_date=mfg_cand.parsed_date if mfg_cand else None,
        manufacturing_date_source=mfg_cand.source_label if mfg_cand else None,
        manufacturing_confidence=mfg_conf,
        manufacturing_confidence_score=mfg_score,
        expiry_date=exp_cand.parsed_date if exp_cand else None,
        expiry_date_source=exp_cand.source_label if exp_cand else None,
        expiry_confidence=exp_conf,
        expiry_confidence_score=exp_score,
        best_before_date=bb_cand.parsed_date if bb_cand else None,
        best_before_source=bb_cand.source_label if bb_cand else None,
        batch_number=batch_number,
        is_expiry_computed_from_shelf_life=is_computed,
        is_already_expired=is_already_expired,
        date_conflict_warning=date_conflict,
        has_ambiguous_dates=has_ambiguous,
        requires_manual_confirmation=requires_confirmation,
        overall_confidence_score=overall,
        unlabeled_date_candidates=unlabeled,
        all_date_candidates=candidates,
        warnings=warnings,
        raw_text=raw_text,
        image_stored=False,
    )


def _pick_best(items: list[DateCandidateResponse], *, prefer_latest: bool) -> DateCandidateResponse | None:
    if not items:
        return None
    if prefer_latest:
        return max(items, key=lambda c: (_CONF_ORDER[c.confidence], c.parsed_date))
    return min(items, key=lambda c: (-_CONF_ORDER[c.confidence], c.parsed_date))


async def read_and_validate_scan_image(file: UploadFile) -> bytes:
    """Validate uploaded scan image strictly in memory without persisting to disk."""
    content_type = (file.content_type or "").lower()
    if content_type not in ALLOWED_IMAGE_TYPES:
        supported = ", ".join(sorted(ALLOWED_IMAGE_TYPES.keys()))
        raise AppException(
            message=f"Unsupported image format '{content_type}'. Allowed: {supported}",
            status_code=400,
            code="INVALID_FILE_TYPE",
        )

    max_bytes = settings.max_upload_size_bytes
    chunks: list[bytes] = []
    total_size = 0
    while True:
        chunk = await file.read(64 * 1024)
        if not chunk:
            break
        total_size += len(chunk)
        if total_size > max_bytes:
            raise AppException(
                message=f"Image exceeds maximum allowed size of {settings.max_upload_size_mb} MB",
                status_code=413,
                code="FILE_TOO_LARGE",
            )
        chunks.append(chunk)

    data = b"".join(chunks)
    if not data:
        raise AppException(message="Uploaded image is empty", status_code=400, code="EMPTY_FILE")

    extension = ALLOWED_IMAGE_TYPES[content_type]
    if not _matches_signature(data, extension):
        raise AppException(
            message="File content does not match declared image type",
            status_code=400,
            code="INVALID_FILE_CONTENT",
        )
    return data


def _run_open_source_ocr(image_bytes: bytes) -> tuple[list[OcrLineInput], bool, list[str]]:
    """Run optional local Tesseract OCR (free & open-source). Never sends images externally."""
    try:
        from PIL import Image  # type: ignore[import-not-found]
        import pytesseract  # type: ignore[import-not-found]
    except ImportError:
        return (
            [],
            False,
            [
                "Server-side OCR (pytesseract/Pillow) is not installed in this environment. "
                "Use Android on-device ML Kit OCR or POST extracted text to /api/v1/recognition/parse-text."
            ],
        )

    try:
        with Image.open(io.BytesIO(image_bytes)) as img:
            gray = img.convert("L")
            text = pytesseract.image_to_string(gray)
    except Exception as exc:
        logger.warning("Tesseract OCR failed: %s", exc)
        return (
            [],
            False,
            [
                "Server-side OCR could not process the image. "
                "Retry with a clearer photo or submit text manually."
            ],
        )

    lines = [OcrLineInput(text=line.strip()) for line in text.splitlines() if line.strip()]
    return lines, True, []


def recognize_image_bytes(
    db: Session,
    image_bytes: bytes,
    *,
    reference_date: date | None = None,
) -> RecognitionResultResponse:
    lines, ocr_available, warnings = _run_open_source_ocr(image_bytes)
    engine = "tesseract_ocr" if ocr_available else "ocr_unavailable"
    return parse_ocr_lines(
        db,
        lines,
        engine=engine,
        ocr_available=ocr_available,
        reference_date=reference_date,
        extra_warnings=warnings,
    )


def _validate_gs1_checksum(digits: str) -> bool:
    if not digits.isdigit() or len(digits) not in (8, 12, 13, 14):
        return False
    total = 0
    for i, ch in enumerate(digits[:-1]):
        pos_from_right = (len(digits) - 1) - i
        weight = 3 if pos_from_right % 2 == 1 else 1
        total += int(ch) * weight
    expected = (10 - (total % 10)) % 10
    return expected == int(digits[-1])


def _detect_barcode_format(code: str) -> tuple[str, bool]:
    if code.isdigit():
        if len(code) == 13:
            return "EAN-13", _validate_gs1_checksum(code)
        if len(code) == 12:
            return "UPC-A", _validate_gs1_checksum(code)
        if len(code) == 8:
            return "EAN-8", _validate_gs1_checksum(code)
        if len(code) == 14:
            return "GTIN-14", _validate_gs1_checksum(code)
    return "CODE", len(code) >= 3


def lookup_open_food_facts(barcode: str) -> dict | None:
    """Query the free, open-source Open Food Facts API v2 with a short timeout."""
    if not settings.external_barcode_lookup_enabled:
        return None
    if not barcode.isdigit() or len(barcode) not in (8, 12, 13, 14):
        return None

    url = f"https://world.openfoodfacts.org/api/v2/product/{barcode}.json"
    params = {"fields": "product_name,brands,quantity,categories_tags,image_front_url"}
    headers = {"User-Agent": "ExpiryX/1.0 (open-source expiry tracker)"}
    try:
        with httpx.Client(timeout=settings.external_barcode_timeout_seconds) as client:
            resp = client.get(url, params=params, headers=headers)
            if resp.status_code != 200:
                return None
            payload = resp.json()
    except Exception as exc:
        logger.info("Open Food Facts lookup skipped for %s: %s", barcode, exc)
        return None

    if payload.get("status") != 1 or not isinstance(payload.get("product"), dict):
        return None
    prod = payload["product"]
    name = (prod.get("product_name") or "").strip()
    if not name:
        return None
    return {
        "name": name[:160],
        "brand": ((prod.get("brands") or "").split(",")[0].strip()[:120]) or None,
        "net_quantity": (prod.get("quantity") or "").strip()[:64] or None,
        "image_url": (prod.get("image_front_url") or "").strip()[:512] or None,
        "categories_tags": prod.get("categories_tags") or [],
    }


def _map_off_category(db: Session, tags: list[str]) -> tuple[str | None, str | None]:
    joined = " ".join(str(t).lower() for t in tags)
    target_name = "Food"
    if any(k in joined for k in ("beverage", "drink", "milk", "juice", "water", "coffee", "tea")):
        target_name = "Beverages"
    elif any(k in joined for k in ("cosmetic", "beauty", "skincare")):
        target_name = "Cosmetics"
    elif any(k in joined for k in ("personal-care", "hygiene", "soap", "shampoo", "toothpaste")):
        target_name = "Personal care"
    elif any(k in joined for k in ("household", "cleaning", "detergent")):
        target_name = "Household"
    elif any(k in joined for k in ("medicine", "supplement", "vitamin", "pharma")):
        target_name = "Medicines"
    cat = db.scalar(select(ProductCategory).where(func.lower(ProductCategory.name) == target_name.lower()))
    return (cat.id, cat.name) if cat else (None, target_name)


def unified_barcode_lookup(
    db: Session,
    user: User,
    *,
    barcode_raw: str,
    mode: str = "consumer",
    expiry_date: date | None = None,
    allow_external_lookup: bool = True,
) -> RecognitionBarcodeLookupResponse:
    normalized = re.sub(r"\s+", "", barcode_raw.strip())
    if not normalized:
        return RecognitionBarcodeLookupResponse(
            found=False,
            barcode=barcode_raw,
            normalized_barcode="",
            requires_manual_entry=True,
            warnings=["Barcode is empty."],
        )

    fmt, checksum_ok = _detect_barcode_format(normalized)
    warnings: list[str] = []
    if fmt in {"EAN-13", "EAN-8", "UPC-A", "GTIN-14"} and not checksum_ok:
        warnings.append(f"Barcode checksum appears invalid for {fmt}. Please verify digits.")

    if mode == "seller":
        seller_res = seller_service.lookup_barcode(db, user, normalized)
        if seller_res.found:
            return RecognitionBarcodeLookupResponse(
                found=True,
                barcode=barcode_raw,
                normalized_barcode=normalized,
                format_hint=fmt,
                is_checksum_valid=checksum_ok,
                name=seller_res.name,
                brand=seller_res.brand,
                category_id=seller_res.category_id,
                category_name=seller_res.category_name,
                default_unit=seller_res.default_unit,
                image_url=seller_res.image_url,
                source=seller_res.source,
                existing_record_id=seller_res.existing_inventory_id,
                existing_record_name=seller_res.existing_inventory_name,
                existing_batch_count=seller_res.existing_batch_count,
                existing_batches=seller_res.existing_batches,
                duplicate_found=bool(seller_res.existing_inventory_id),
                warnings=warnings,
            )
    else:
        consumer_res = consumer_service.lookup_barcode(db, user, normalized)
        dup_found = False
        existing_id = None
        existing_name = None
        if expiry_date is not None:
            dup = consumer_service.check_duplicate_product(
                db, user, barcode=normalized, expiry_date=expiry_date
            )
            dup_found = dup.duplicate_found
            existing_id = dup.existing_product_id
            existing_name = dup.existing_product_name
        if consumer_res.found:
            return RecognitionBarcodeLookupResponse(
                found=True,
                barcode=barcode_raw,
                normalized_barcode=normalized,
                format_hint=fmt,
                is_checksum_valid=checksum_ok,
                name=consumer_res.name,
                brand=consumer_res.brand,
                category_id=consumer_res.category_id,
                category_name=consumer_res.category_name,
                default_unit=consumer_res.default_unit,
                image_url=consumer_res.image_url,
                source=consumer_res.source,
                existing_record_id=existing_id,
                existing_record_name=existing_name,
                duplicate_found=dup_found,
                warnings=warnings,
            )

    # Free open-source Open Food Facts fallback for unknown barcodes
    if allow_external_lookup and checksum_ok:
        off = lookup_open_food_facts(normalized)
        if off:
            cat_id, cat_name = _map_off_category(db, off.get("categories_tags", []))
            return RecognitionBarcodeLookupResponse(
                found=True,
                barcode=barcode_raw,
                normalized_barcode=normalized,
                format_hint=fmt,
                is_checksum_valid=checksum_ok,
                name=off["name"],
                brand=off.get("brand"),
                category_id=cat_id,
                category_name=cat_name,
                net_quantity=off.get("net_quantity"),
                image_url=off.get("image_url"),
                source="open_food_facts",
                warnings=warnings,
            )

    warnings.append("Product not found for this barcode. Please enter details manually.")
    return RecognitionBarcodeLookupResponse(
        found=False,
        barcode=barcode_raw,
        normalized_barcode=normalized,
        format_hint=fmt,
        is_checksum_valid=checksum_ok,
        source="not_found",
        requires_manual_entry=True,
        warnings=warnings,
    )
