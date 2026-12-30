from functools import lru_cache
from pathlib import Path

from pydantic import field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        case_sensitive=False,
        extra="ignore",
    )

    app_name: str = "ExpiryX API"
    app_env: str = "development"
    debug: bool = True
    api_v1_prefix: str = "/api/v1"

    database_url: str = "sqlite:///./expiryx_dev.db"

    jwt_secret_key: str = "dev-only-insecure-secret-change-in-production-expiryx-2026"
    jwt_algorithm: str = "HS256"
    access_token_expire_minutes: int = 30
    refresh_token_expire_days: int = 30

    cors_origins: str = "http://localhost:3000,http://127.0.0.1:8000,http://10.0.2.2:8000"

    rate_limit_auth_requests: int = 15
    rate_limit_window_seconds: int = 60

    upload_dir: str = "./uploads"
    max_upload_size_mb: int = 5

    scheduler_enabled: bool = True
    expiry_check_interval_minutes: int = 60

    firebase_credentials_path: str = ""
    firebase_project_id: str = ""
    fcm_credentials_path: str = ""
    firebase_credentials_path: str = ""
    firebase_project_id: str = ""
    google_client_id: str = ""

    smtp_host: str = ""
    smtp_port: int = 587
    smtp_username: str = ""
    smtp_password: str = ""
    smtp_from_email: str = "noreply@expiryx.local"

    bootstrap_admin_email: str = ""
    bootstrap_admin_password: str = ""
    bootstrap_admin_name: str = "ExpiryX Admin"

    default_currency: str = "USD"

    @property
    def cors_origin_list(self) -> list[str]:
        origins = [item.strip() for item in self.cors_origins.split(",") if item.strip()]
        if self.is_production:
            return [o for o in origins if o != "*"]
        return origins or ["http://localhost:3000"]

    @property
    def upload_path(self) -> Path:
        path = Path(self.upload_dir)
        path.mkdir(parents=True, exist_ok=True)
        return path

    @property
    def is_production(self) -> bool:
        return self.app_env.lower() == "production"

    @property
    def max_upload_size_bytes(self) -> int:
        return self.max_upload_size_mb * 1024 * 1024

    @field_validator("database_url")
    @classmethod
    def validate_db_url(cls, value: str) -> str:
        if not value or not value.strip():
            raise ValueError("DATABASE_URL cannot be empty")
        return value.strip()


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    return Settings()


settings = get_settings()
