from __future__ import annotations

from datetime import datetime

from pydantic import BaseModel, Field


class HealthOut(BaseModel):
    status: str
    app_name: str
    version: str
    uptime_seconds: float
    database_ok: bool
    internal_storage_ok: bool
    sd_card_mounted: bool


class VolumeStatusOut(BaseModel):
    id: str
    label: str
    path: str | None
    configured: bool
    mounted: bool
    writable: bool
    total_bytes: int
    used_bytes: int
    free_bytes: int
    used_percent: float
    low_storage: bool
    # PocketNode-tracked bytes (active + trash) living on this volume.
    # Distinct from used_bytes, which is whole-device volume usage.
    pocketnode_bytes: int = 0
    error: str | None = None


class UserStorageUsageOut(BaseModel):
    user_id: str
    username: str
    display_name: str
    role: str
    quota_bytes: int
    used_bytes: int
    file_count: int
    trash_bytes: int = 0
    trash_file_count: int = 0


class StorageStatsOut(BaseModel):
    volumes: list[VolumeStatusOut]
    users: list[UserStorageUsageOut]
    # Active (non-trash) tracked bytes across all users.
    active_bytes: int = 0
    # Active + trash tracked bytes across all users.
    total_tracked_bytes: int
    trash_bytes: int


class SystemMetricsOut(BaseModel):
    uptime_seconds: float
    cpu_load_percent: float | None
    ram_total_bytes: int | None
    ram_used_bytes: int | None
    ram_used_percent: float | None
    platform: str
    python_version: str


class AdminMonitorOut(BaseModel):
    server_status: str
    metrics: SystemMetricsOut
    volumes: list[VolumeStatusOut]
    active_users_count: int
    total_users_count: int
    authorized_devices_count: int
    active_transfers_count: int
    recent_warnings: list[str]
    recent_activity: list[AuditLogOut]


class AuditLogOut(BaseModel):
    id: str
    user_id: str | None
    device_id: str | None
    action: str
    target_type: str | None
    target_id: str | None
    status: str
    detail: str | None
    ip_address: str | None
    created_at: datetime

    model_config = {"from_attributes": True}


class SettingUpdateRequest(BaseModel):
    value: str = Field(max_length=4096)


class SettingOut(BaseModel):
    key: str
    value: str
    updated_at: datetime
    updated_by: str | None

    model_config = {"from_attributes": True}


class BackupOut(BaseModel):
    filename: str
    path: str
    size_bytes: int
    sha256: str
    created_at: str


class RootEntryOut(BaseModel):
    name: str
    path: str
    is_dir: bool
    size_bytes: int
    modified_at: str | None = None
    mime_type: str | None = None


class RootBrowseOut(BaseModel):
    path: str
    parent_path: str | None = None
    entries: list[RootEntryOut]


class RootMkdirRequest(BaseModel):
    parent_path: str
    name: str = Field(max_length=255)


class RootRenameRequest(BaseModel):
    path: str
    new_name: str = Field(max_length=255)


class RootDeleteRequest(BaseModel):
    path: str
    recursive: bool = False


class FactoryResetRequest(BaseModel):
    """Owner-only factory reset: wipe ALL data, create a fresh owner account.

    Requires the owner's current password plus typing RESET, so a stolen
    session token alone cannot wipe the server. The response is a fresh
    login for the new owner account.
    """

    current_password: str = Field(min_length=1, max_length=128)
    confirmation: str = Field(min_length=1, max_length=16, description='Must be exactly "RESET"')
    new_username: str = Field(min_length=3, max_length=64, pattern=r"^[a-zA-Z0-9_.-]+$")
    new_password: str = Field(min_length=8, max_length=128)
    new_display_name: str = Field(default="Owner", max_length=128)
    new_email: str | None = Field(default=None, max_length=255)
    device_identifier: str = Field(default="pocketnode-factory-reset", min_length=4, max_length=128)
    delete_backups: bool = Field(
        default=True,
        description="Also delete existing backups/logs so nothing can be restored from them",
    )
