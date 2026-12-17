from __future__ import annotations

import os
import secrets
from functools import lru_cache
from pathlib import Path

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """Runtime settings loaded from environment variables and .env."""

    model_config = SettingsConfigDict(
        env_prefix="POCKETNODE_",
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )

    app_name: str = "PocketNode"
    env: str = "development"
    host: str = "0.0.0.0"
    port: int = 8443

    # Storage paths
    root: str = "./PocketNode_Storage"
    sd_root: str = ""
    database_url: str = ""

    # Security
    secret_key: str = ""
    access_token_minutes: int = 15
    refresh_token_days: int = 30
    qr_pairing_ttl_seconds: int = 120
    max_login_attempts: int = 5
    lockout_minutes: int = 15

    # Quotas & thresholds
    default_quota_bytes: int = 10 * 1024 * 1024 * 1024  # 10 GiB
    low_storage_threshold_percent: int = 90
    max_upload_chunk_bytes: int = 8 * 1024 * 1024  # 8 MiB

    # CORS
    cors_origins: str = "http://localhost:5173,http://127.0.0.1:5173"

    # Termux / Bridge integration (optional local token file)
    agent_bridge_token: str = ""

    @property
    def root_path(self) -> Path:
        return Path(self.root).expanduser().resolve()

    @property
    def sd_root_path(self) -> Path | None:
        if not self.sd_root or not self.sd_root.strip():
            return None
        return Path(self.sd_root.strip()).expanduser()

    @property
    def config_dir(self) -> Path:
        return self.root_path / "config"

    @property
    def data_dir(self) -> Path:
        return self.root_path / "data"

    @property
    def users_data_dir(self) -> Path:
        return self.data_dir / "users"

    @property
    def shared_data_dir(self) -> Path:
        return self.data_dir / "shared"

    @property
    def tmp_dir(self) -> Path:
        return self.data_dir / ".tmp"

    @property
    def trash_dir(self) -> Path:
        return self.root_path / "trash"

    @property
    def backups_dir(self) -> Path:
        return self.root_path / "backups"

    @property
    def logs_dir(self) -> Path:
        return self.root_path / "logs"

    @property
    def effective_database_url(self) -> str:
        if self.database_url:
            return self.database_url
        db_file = self.config_dir / "pocketnode.db"
        return f"sqlite:///{db_file.as_posix()}"

    @property
    def cors_origin_list(self) -> list[str]:
        return [o.strip() for o in self.cors_origins.split(",") if o.strip()]

    def ensure_directories(self) -> None:
        for directory in (
            self.root_path,
            self.config_dir,
            self.data_dir,
            self.users_data_dir,
            self.shared_data_dir,
            self.tmp_dir,
            self.trash_dir,
            self.backups_dir,
            self.logs_dir,
        ):
            directory.mkdir(parents=True, exist_ok=True)

    def get_or_create_secret_key(self) -> str:
        if self.secret_key:
            return self.secret_key
        self.ensure_directories()
        key_file = self.config_dir / ".secret_key"
        if key_file.exists():
            stored = key_file.read_text(encoding="utf-8").strip()
            if len(stored) >= 32:
                return stored
        generated = secrets.token_hex(48)
        key_file.write_text(generated, encoding="utf-8")
        try:
            os.chmod(key_file, 0o600)
        except OSError:
            pass
        return generated


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    settings = Settings()
    settings.ensure_directories()
    return settings
