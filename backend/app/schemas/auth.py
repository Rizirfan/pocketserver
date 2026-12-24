from __future__ import annotations

from datetime import datetime
from typing import Literal

from pydantic import BaseModel, Field


class BootstrapRequest(BaseModel):
    username: str = Field(min_length=3, max_length=64, pattern=r"^[a-zA-Z0-9_.-]+$")
    password: str = Field(min_length=8, max_length=128)
    display_name: str = Field(default="Owner", max_length=128)
    email: str | None = Field(default=None, max_length=255)
    device_name: str = Field(default="PocketNode Agent", max_length=128)
    device_type: Literal["agent", "android_client", "web", "desktop"] = "agent"
    device_identifier: str = Field(min_length=4, max_length=128)


class LoginRequest(BaseModel):
    username: str = Field(min_length=1, max_length=64)
    password: str = Field(min_length=1, max_length=128)
    device_name: str = Field(default="Unknown Device", max_length=128)
    device_type: Literal["agent", "android_client", "web", "desktop"] = "android_client"
    device_identifier: str = Field(min_length=4, max_length=128)


class RefreshRequest(BaseModel):
    refresh_token: str = Field(min_length=16)


class PasswordChangeRequest(BaseModel):
    current_password: str = Field(min_length=1, max_length=128)
    new_password: str = Field(min_length=8, max_length=128)


class UserSummary(BaseModel):
    id: str
    username: str
    display_name: str
    email: str | None
    role: str
    is_active: bool
    quota_bytes: int
    used_bytes: int
    # Bytes held in trash: on disk, but not counted against quota.
    trash_bytes: int = 0

    model_config = {"from_attributes": True}


class TokenResponse(BaseModel):
    access_token: str
    refresh_token: str
    token_type: str = "bearer"
    expires_in: int
    device_id: str
    session_id: str
    user: UserSummary


class QRCreateRequest(BaseModel):
    target_user_id: str | None = None
    server_url: str = Field(min_length=5, max_length=255)


class QRCreateResponse(BaseModel):
    pairing_code: str
    server_url: str
    expires_at: datetime
    target_username: str


class QRExchangeRequest(BaseModel):
    pairing_code: str = Field(min_length=12, max_length=128)
    device_name: str = Field(min_length=1, max_length=128)
    device_type: Literal["agent", "android_client", "web", "desktop"] = "android_client"
    device_identifier: str = Field(min_length=4, max_length=128)


class DeviceOut(BaseModel):
    id: str
    user_id: str
    name: str
    device_type: str
    device_identifier: str
    tailscale_ip: str | None
    is_authorized: bool
    last_seen_at: datetime | None
    created_at: datetime
    revoked_at: datetime | None

    model_config = {"from_attributes": True}


class SessionOut(BaseModel):
    id: str
    user_id: str
    device_id: str
    ip_address: str | None
    user_agent: str | None
    created_at: datetime
    expires_at: datetime
    revoked_at: datetime | None

    model_config = {"from_attributes": True}


class SetupStatusOut(BaseModel):
    needs_bootstrap: bool
    app_name: str


class RecoveryResetRequest(BaseModel):
    """Reset a forgotten username/password from the server device itself.

    Only accepted from a loopback (this-device) request or by the recovery
    CLI — never from the LAN — so a remote client cannot take over an
    account. Passwords are stored hashed, so they can never be *shown*;
    recovery always means choosing a new password.
    """

    username: str = Field(min_length=1, max_length=64, description="Current username of the account to recover")
    new_username: str | None = Field(
        default=None,
        min_length=3,
        max_length=64,
        pattern=r"^[a-zA-Z0-9_.-]+$",
        description="Optional replacement username",
    )
    new_password: str = Field(min_length=8, max_length=128)


class RecoveryAccountOut(BaseModel):
    """One account as listed by the *local* recovery flow (username recovery)."""

    id: str
    username: str
    display_name: str
    email: str | None
    role: str
    is_active: bool
    is_locked: bool = False
