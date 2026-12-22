from __future__ import annotations

from contextlib import asynccontextmanager
import logging

from fastapi import FastAPI, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse

from app.api.v1 import admin, auth, devices, files, folders, notifications, shares, transfers, users
from app.core.config import get_settings
from app.core.logging_config import configure_logging
from app.database.init_db import init_db_schema
from app.database.session import engine


@asynccontextmanager
async def lifespan(_app: FastAPI):
    settings = get_settings()
    settings.ensure_directories()
    logger = configure_logging(settings.logs_dir)
    init_db_schema(engine)
    logger.info("PocketNode backend started (root=%s, env=%s)", settings.root_path, settings.env)
    yield
    logger.info("PocketNode backend shutting down")


def create_app() -> FastAPI:
    settings = get_settings()
    app = FastAPI(
        title="PocketNode API",
        version="0.1.3",
        description="Self-hosted personal NAS and private cloud storage platform",
        lifespan=lifespan,
    )

    @app.middleware("http")
    async def no_store_api_cache(request: Request, call_next):
        # Listings/usage must never be served from a stale cache after an
        # upload from another app; browsers heuristic-cache GETs otherwise.
        response = await call_next(request)
        if request.url.path.startswith("/api/"):
            response.headers["Cache-Control"] = "no-store"
        return response

    app.add_middleware(
        CORSMiddleware,
        allow_origins=settings.cors_origin_list,
        allow_credentials=True,
        allow_methods=["*"],
        allow_headers=["*"],
        expose_headers=["Content-Disposition", "Content-Range", "Accept-Ranges", "ETag"],
    )

    api_prefix = "/api/v1"
    app.include_router(auth.router, prefix=api_prefix)
    app.include_router(users.router, prefix=api_prefix)
    app.include_router(devices.router, prefix=api_prefix)
    app.include_router(folders.router, prefix=api_prefix)
    app.include_router(files.router, prefix=api_prefix)
    app.include_router(transfers.router, prefix=api_prefix)
    app.include_router(shares.router, prefix=api_prefix)
    app.include_router(admin.router, prefix=api_prefix)
    app.include_router(notifications.router, prefix=api_prefix)

    @app.exception_handler(Exception)
    async def unhandled_exception_handler(_request: Request, exc: Exception):
        logging.getLogger("pocketnode").exception("Unhandled server exception")
        return JSONResponse(
            status_code=500,
            content={
                "detail": {
                    "code": "INTERNAL_ERROR",
                    "message": f"{type(exc).__name__}: {exc}",
                }
            },
        )

    # Top-level health convenience endpoint
    @app.get("/health", tags=["health"])
    def root_health():
        return {"status": "ok", "service": settings.app_name, "api": "/api/v1/health"}

    return app


app = create_app()
