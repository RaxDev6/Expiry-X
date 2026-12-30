from collections.abc import Generator
import os

os.environ["APP_ENV"] = "test"
os.environ["SCHEDULER_ENABLED"] = "false"
os.environ["DATABASE_URL"] = "sqlite:///./test_expiryx.db"

import email_validator
from fastapi.testclient import TestClient

email_validator.TEST_ENVIRONMENT = True
import pytest
from sqlalchemy import create_engine
from sqlalchemy.orm import Session, sessionmaker

from app.core.database import Base, get_db
from app.core.rate_limit import auth_rate_limiter
from app.core.security import hash_password
from app.db.seed import seed_defaults
from app.main import app
from app.models.enums import AccountStatus, UserRole
from app.models.user import AdminProfile, User

TEST_DB_URL = "sqlite:///./test_expiryx.db"
engine = create_engine(TEST_DB_URL, connect_args={"check_same_thread": False})
TestingSessionLocal = sessionmaker(autocommit=False, autoflush=False, bind=engine)


@pytest.fixture(autouse=True)
def reset_database() -> Generator[Session, None, None]:
    Base.metadata.drop_all(bind=engine)
    Base.metadata.create_all(bind=engine)
    auth_rate_limiter.reset()

    db = TestingSessionLocal()
    seed_defaults(db)

    admin = User(
        email="admin@expiryx.test",
        password_hash=hash_password("AdminPass123!"),
        role=UserRole.ADMIN,
        status=AccountStatus.ACTIVE,
        email_verified=True,
    )
    db.add(admin)
    db.flush()
    db.add(AdminProfile(user_id=admin.id, full_name="Test Admin"))
    db.commit()

    def override_get_db():
        session = TestingSessionLocal()
        try:
            yield session
        finally:
            session.close()

    app.dependency_overrides[get_db] = override_get_db
    yield db
    db.close()
    app.dependency_overrides.clear()


@pytest.fixture
def client() -> TestClient:
    return TestClient(app)


def register_consumer(client: TestClient, email: str = "consumer@expiryx.test") -> dict:
    resp = client.post(
        "/api/v1/auth/register",
        json={
            "role": "consumer",
            "full_name": "Jane Consumer",
            "email": email,
            "phone": "5550101",
            "password": "Password123!",
            "confirm_password": "Password123!",
        },
    )
    assert resp.status_code == 201, resp.text
    return resp.json()


def register_seller(
    client: TestClient,
    email: str = "seller@expiryx.test",
    business_name: str = "Fresh Mart",
) -> dict:
    resp = client.post(
        "/api/v1/auth/register",
        json={
            "role": "seller",
            "business_name": business_name,
            "owner_name": "Sam Seller",
            "email": email,
            "phone": "5550202",
            "business_category": "Grocery",
            "business_address": "123 Market St",
            "password": "Password123!",
            "confirm_password": "Password123!",
        },
    )
    assert resp.status_code == 201, resp.text
    return resp.json()


def auth_header(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}
