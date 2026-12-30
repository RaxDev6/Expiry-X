from contextlib import asynccontextmanager
import asyncio
import logging
import time
import uuid

from fastapi import FastAPI, Request
from fastapi.encoders import jsonable_encoder
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from fastapi.staticfiles import StaticFiles
from sqlalchemy import text

from app.api.v1.router import api_router
from app.core.config import settings
from app.core.database import Base, SessionLocal, engine
from app.core.exceptions import AppException
from app.core.logging import configure_logging
from app.core.monitoring import metrics
from app.core.realtime import start_outbox_dispatcher, stop_outbox_dispatcher
from app.core.websocket import realtime_hub
from app.db.seed import seed_defaults
import app.models  # noqa: F401
from app.workers.scheduler import start_scheduler, stop_scheduler

logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(_app: FastAPI):
    configure_logging(debug=settings.debug)
    realtime_hub.bind_loop(asyncio.get_running_loop())
    logger.info("Starting %s (%s)", settings.app_name, settings.app_env)
    # Create tables automatically only for local SQLite dev; PostgreSQL uses Alembic migrations
    if not settings.is_production and not settings.is_postgres:
        Base.metadata.create_all(bind=engine)
    db = SessionLocal()
    try:
        seed_defaults(db)
    except Exception as exc:
        logger.warning("Seed skipped or failed during startup: %s", exc)
    finally:
        db.close()

    start_scheduler()
    start_outbox_dispatcher()
    try:
        yield
    finally:
        await stop_outbox_dispatcher()
        stop_scheduler()


def create_app() -> FastAPI:
    app = FastAPI(
        title=settings.app_name,
        version="1.0.0",
        description=(
            "Production-oriented REST API for ExpiryX — consumer expiry tracking, "
            "seller batch-based inventory management, near-expiry deal discovery, and administration."
        ),
        openapi_url=None if settings.is_production else f"{settings.api_v1_prefix}/openapi.json",
        docs_url=None if settings.is_production else "/docs",
        redoc_url=None if settings.is_production else "/redoc",
        lifespan=lifespan,
    )

    app.add_middleware(
        CORSMiddleware,
        allow_origins=settings.cors_origin_list,
        allow_credentials=True,
        allow_methods=["GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"],
        allow_headers=["Authorization", "Content-Type", "X-Request-ID", "Accept"],
    )

    @app.middleware("http")
    async def request_context_and_security_headers(request: Request, call_next):
        request_id = request.headers.get("X-Request-ID") or str(uuid.uuid4())
        start = time.perf_counter()
        response = await call_next(request)
        duration_ms = round((time.perf_counter() - start) * 1000, 2)
        metrics.record_request(request.url.path, request.method, response.status_code, duration_ms)

        response.headers["X-Request-ID"] = request_id
        response.headers["X-Content-Type-Options"] = "nosniff"
        response.headers["X-Frame-Options"] = "DENY"
        response.headers["Referrer-Policy"] = "strict-origin-when-cross-origin"
        response.headers["Permissions-Policy"] = "geolocation=(self), camera=(self), microphone=()"
        if settings.is_production:
            response.headers["Strict-Transport-Security"] = "max-age=31536000; includeSubDomains"
        if request.url.path.startswith("/uploads/documents/"):
            response.headers["Cache-Control"] = "private, no-store"
            response.headers["Content-Disposition"] = "attachment"

        log_level = logging.WARNING if duration_ms >= 500 else logging.INFO
        logger.log(
            log_level,
            "http_request",
            extra={
                "request_id": request_id,
                "method": request.method,
                "path": request.url.path,
                "status_code": response.status_code,
                "duration_ms": duration_ms,
            },
        )
        return response

    @app.exception_handler(AppException)
    async def app_exception_handler(_request: Request, exc: AppException):
        return JSONResponse(
            status_code=exc.status_code,
            content={
                "error": {
                    "code": exc.code,
                    "message": exc.message,
                    "details": exc.details,
                }
            },
        )

    @app.exception_handler(RequestValidationError)
    async def validation_exception_handler(_request: Request, exc: RequestValidationError):
        return JSONResponse(
            status_code=422,
            content={
                "error": {
                    "code": "VALIDATION_ERROR",
                    "message": "Invalid request payload",
                    "details": jsonable_encoder(exc.errors()),
                }
            },
        )

    @app.exception_handler(Exception)
    async def unhandled_exception_handler(_request: Request, exc: Exception):
        logger.exception("Unhandled server error: %s", exc)
        return JSONResponse(
            status_code=500,
            content={
                "error": {
                    "code": "INTERNAL_ERROR",
                    "message": "An unexpected error occurred",
                }
            },
        )

    app.mount("/uploads", StaticFiles(directory=str(settings.upload_path)), name="uploads")
    app.include_router(api_router, prefix=settings.api_v1_prefix)

    @app.get("/health", tags=["System"])
    def health_check() -> dict:
        db_ok = False
        try:
            with engine.connect() as conn:
                conn.execute(text("SELECT 1"))
            db_ok = True
        except Exception as exc:
            logger.error("Database health check failed: %s", exc)
        return {
            "status": "ok" if db_ok else "degraded",
            "database": "connected" if db_ok else "unreachable",
            "service": settings.app_name,
            "environment": settings.app_env,
        }

    @app.get("/health/db", tags=["System"])
    def database_health_check() -> JSONResponse:
        start = time.perf_counter()
        try:
            with engine.connect() as conn:
                dialect = conn.dialect.name
                conn.execute(text("SELECT 1"))
                if dialect == "postgresql":
                    table_count = conn.execute(
                        text(
                            "SELECT COUNT(*) FROM information_schema.tables "
                            "WHERE table_schema = 'public' AND table_type = 'BASE TABLE'"
                        )
                    ).scalar_one()
                    pg_version = conn.execute(text("SHOW server_version")).scalar_one()
                else:
                    table_count = conn.execute(
                        text("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table'")
                    ).scalar_one()
                    pg_version = None
            latency_ms = round((time.perf_counter() - start) * 1000, 2)
            payload = {
                "status": "connected",
                "dialect": dialect,
                "latency_ms": latency_ms,
                "table_count": int(table_count),
            }
            if pg_version:
                payload["server_version"] = str(pg_version)
            return JSONResponse(status_code=200, content=payload)
        except Exception as exc:
            logger.error("Database connectivity check failed: %s", exc)
            return JSONResponse(
                status_code=503,
                content={
                    "status": "unreachable",
                    "error": "Database connectivity check failed",
                },
            )

    return app


app = create_app()
