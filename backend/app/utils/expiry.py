from datetime import date
from decimal import Decimal, ROUND_HALF_UP

from app.models.enums import ExpiryStatus


def days_until_expiry(expiry_date: date, reference_date: date | None = None) -> int:
    ref = reference_date or date.today()
    return (expiry_date - ref).days


def compute_expiry_status(
    expiry_date: date,
    reference_date: date | None = None,
    expiring_soon_days: int = 7,
) -> ExpiryStatus:
    remaining = days_until_expiry(expiry_date, reference_date)
    if remaining < 0:
        return ExpiryStatus.EXPIRED
    if remaining == 0:
        return ExpiryStatus.EXPIRING_TODAY
    if remaining <= expiring_soon_days:
        return ExpiryStatus.EXPIRING_SOON
    return ExpiryStatus.FRESH


def calculate_discounted_price(
    original_price: Decimal,
    discount_percentage: Decimal,
) -> Decimal:
    if original_price <= Decimal("0"):
        raise ValueError("Original price must be greater than zero")
    if discount_percentage < Decimal("0") or discount_percentage >= Decimal("100"):
        raise ValueError("Discount percentage must be between 0 and 99.99")
    multiplier = (Decimal("100") - discount_percentage) / Decimal("100")
    return (original_price * multiplier).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)


def calculate_discount_percentage(
    original_price: Decimal,
    discounted_price: Decimal,
) -> Decimal:
    if original_price <= Decimal("0"):
        raise ValueError("Original price must be greater than zero")
    if discounted_price < Decimal("0") or discounted_price > original_price:
        raise ValueError("Discounted price must be between 0 and original price")
    pct = ((original_price - discounted_price) / original_price) * Decimal("100")
    return pct.quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)
