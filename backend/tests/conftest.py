from __future__ import annotations

from collections.abc import Generator
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app.core.config import Settings, get_settings
from app.core.rate_limit import rate_limiter
from app.database.init_db import init_db_schema
from app.database.session import create_db_engine, get_db
from app.main import create_app
from sqlalchemy.orm import sessionmaker


@pytest.fixture()
def test_env(tmp_path: Path) -> Generator[tuple[TestClient, Settings], None, None]:
    rate_limiter.reset()
    storage_root = tmp_path / "PocketNode"
    storage_root.mkdir(parents=True, exist_ok=True)
    db_file = storage_root / "config" / "pocketnode.db"
    db_file.parent.mkdir(parents=True, exist_ok=True)
    db_url = f"sqlite:///{db_file.as_posix()}"

    settings = Settings(
        root=str(storage_root),
        sd_root="",
        database_url=db_url,
        secret_key="test_secret_key_for_pocketnode_pytest_suite_32bytes_min",
        access_token_minutes=15,
        refresh_token_days=30,
        qr_pairing_ttl_seconds=120,
    )
    settings.ensure_directories()

    test_engine = create_db_engine(db_url)
    init_db_schema(test_engine)
    TestSessionLocal = sessionmaker(bind=test_engine, autoflush=False, autocommit=False, expire_on_commit=False)

    app = create_app()

    def override_settings() -> Settings:
        return settings

    def override_db():
        db = TestSessionLocal()
        try:
            yield db
        finally:
            db.close()

    app.dependency_overrides[get_settings] = override_settings
    app.dependency_overrides[get_db] = override_db

    with TestClient(app) as client:
        yield client, settings

    test_engine.dispose()
