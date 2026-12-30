from enum import Enum


class UserRole(str, Enum):
    CONSUMER = "consumer"
    SELLER = "seller"
    ADMIN = "admin"


class AccountStatus(str, Enum):
    ACTIVE = "active"
    PENDING_VERIFICATION = "pending_verification"
    SUSPENDED = "suspended"
    DEACTIVATED = "deactivated"


class VerificationStatus(str, Enum):
    PENDING = "pending"
    APPROVED = "approved"
    REJECTED = "rejected"


class ExpiryStatus(str, Enum):
    FRESH = "fresh"
    EXPIRING_SOON = "expiring_soon"
    EXPIRING_TODAY = "expiring_today"
    EXPIRED = "expired"


class ExpiryRiskLevel(str, Enum):
    SAFE = "safe"
    MONITOR = "monitor"
    WARNING = "warning"
    URGENT = "urgent"
    CRITICAL = "critical"
    EXPIRED = "expired"


class ConsumerProductOutcome(str, Enum):
    ACTIVE = "active"
    CONSUMED = "consumed"
    EXPIRED_DISCARDED = "expired_discarded"


class StockStatus(str, Enum):
    IN_STOCK = "in_stock"
    LOW_STOCK = "low_stock"
    OUT_OF_STOCK = "out_of_stock"
    EXPIRED = "expired"
    REMOVED = "removed"


class BatchEventType(str, Enum):
    CREATED = "created"
    STOCK_ADDED = "stock_added"
    SOLD = "sold"
    DAMAGED = "damaged"
    REMOVED_EXPIRED = "removed_expired"
    ADJUSTED = "adjusted"
    DEAL_CREATED = "deal_created"


class DealStatus(str, Enum):
    ACTIVE = "active"
    INACTIVE = "inactive"
    EXPIRED = "expired"
    SOLD_OUT = "sold_out"
    REMOVED_BY_ADMIN = "removed_by_admin"


class FulfillmentType(str, Enum):
    PICKUP = "pickup"
    DELIVERY = "delivery"
    BOTH = "both"


class OrderStatus(str, Enum):
    PENDING = "pending"
    CONFIRMED = "confirmed"
    READY_FOR_PICKUP = "ready_for_pickup"
    COMPLETED = "completed"
    CANCELLED = "cancelled"


class NotificationType(str, Enum):
    EXPIRY_REMINDER = "expiry_reminder"
    EXPIRED_ALERT = "expired_alert"
    DEAL_DEACTIVATED = "deal_deactivated"
    VERIFICATION_UPDATE = "verification_update"
    ORDER_UPDATE = "order_update"
    NEW_NEARBY_DEAL = "new_nearby_deal"
    SAVED_OFFER_UPDATE = "saved_offer_update"
    OFFER_EXPIRING = "offer_expiring"
    SELLER_EXPIRY_ALERT = "seller_expiry_alert"
    INVENTORY_WARNING = "inventory_warning"
    SYSTEM = "system"


class ReportStatus(str, Enum):
    OPEN = "open"
    REVIEWED = "reviewed"
    RESOLVED = "resolved"
    DISMISSED = "dismissed"


class TokenPurpose(str, Enum):
    EMAIL_VERIFICATION = "email_verification"
    PASSWORD_RESET = "password_reset"
