"""Idempotent database seed script.

Run with:
    python -m app.db.seed

Admin accounts are NEVER hardcoded. Set BOOTSTRAP_ADMIN_EMAIL and
BOOTSTRAP_ADMIN_PASSWORD in your environment to create the initial admin.
"""
import logging

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import settings
from app.core.database import Base, SessionLocal, engine
from app.core.security import hash_password
import app.models  # noqa: F401
from app.models.catalog import ProductCategory
from app.models.enums import AccountStatus, UserRole
from app.models.system import AppConfig
from app.models.user import AdminProfile, User

logger = logging.getLogger(__name__)

DEFAULT_CATEGORIES = [
    ("Food", "food", "Fresh produce, dairy, pantry staples, and packaged food", 1),
    ("Beverages", "beverages", "Juices, soft drinks, milk, coffee, and bottled water", 2),
    ("Medicines", "medicines", "Prescription, OTC medicines, and supplements", 3),
    ("Cosmetics", "cosmetics", "Makeup, skincare serums, and beauty items", 4),
    ("Personal care", "personal-care", "Hygiene, haircare, and bath essentials", 5),
    ("Household", "household", "Cleaning supplies, detergents, and home items", 6),
    ("Other", "other", "General items with an expiration date", 7),
]

DEFAULT_CONFIGS = [
    ("expiring_soon_threshold_days", "7", "Days threshold to classify a product as expiring soon"),
    ("default_reminder_days", "7,3,1,0", "Default reminder intervals before expiry"),
    ("max_deal_discount_percent", "95", "Maximum allowed discount percentage for near-expiry deals"),
    ("allow_unverified_seller_deals", "false", "Whether unverified sellers can publish live consumer deals"),
]


def seed_defaults(db: Session) -> None:
    for name, slug, description, order in DEFAULT_CATEGORIES:
        exists = db.scalar(select(ProductCategory).where(ProductCategory.slug == slug))
        if exists is None:
            db.add(
                ProductCategory(
                    name=name,
                    slug=slug,
                    description=description,
                    display_order=order,
                    is_active=True,
                )
            )

    for key, value, description in DEFAULT_CONFIGS:
        exists = db.scalar(select(AppConfig).where(AppConfig.key == key))
        if exists is None:
            db.add(AppConfig(key=key, value=value, description=description))

    if settings.bootstrap_admin_email and settings.bootstrap_admin_password:
        email = settings.bootstrap_admin_email.strip().lower()
        existing_admin = db.scalar(select(User).where(User.email == email))
        if existing_admin is None:
            admin = User(
                email=email,
                password_hash=hash_password(settings.bootstrap_admin_password),
                role=UserRole.ADMIN,
                status=AccountStatus.ACTIVE,
                email_verified=True,
            )
            db.add(admin)
            db.flush()
            db.add(
                AdminProfile(
                    user_id=admin.id,
                    full_name=settings.bootstrap_admin_name or "ExpiryX Admin",
                )
            )
            logger.info("Bootstrapped admin account for %s", email)

    db.commit()


def main() -> None:
    Base.metadata.create_all(bind=engine)
    db = SessionLocal()
    try:
        seed_defaults(db)
        print("ExpiryX seed completed successfully.")
    finally:
        db.close()


if __name__ == "__main__":
    main()
