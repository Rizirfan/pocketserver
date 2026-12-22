from __future__ import annotations

from datetime import datetime
from typing import Literal

from pydantic import BaseModel, Field


class UserCreate(BaseModel):
    username: str = Field(min_length=3, max_length=64, pattern=r"^[a-zA-Z0-9_.-]+$")
    password: str = Field(min_length=8, max_length=128)
    display_name: str = Field(default="", max_length=128)
    email: str | None = Field(default=None, max_length=255)
    role: Literal["owner", "admin", "user"] = "user"
    quota_bytes: int = Field(default=10 * 1024 * 1024 * 1024, ge=0)


class UserUpdate(BaseModel):
    username: str | None = Field(default=None, min_length=3, max_length=64, pattern=r"^[a-zA-Z0-9_.-]+$")
    display_name: str | None = Field(default=None, max_length=128)
    email: str | None = Field(default=None, max_length=255)
    role: Literal["owner", "admin", "user"] | None = None
    is_active: bool | None = None
    quota_bytes: int | None = Field(default=None, ge=0)
    password: str | None = Field(default=None, min_length=8, max_length=128)


class UserOut(BaseModel):
    id: str
    username: str
    email: str | None
    display_name: str
    role: str
    is_active: bool
    quota_bytes: int
    used_bytes: int
    trash_bytes: int = 0
    created_at: datetime
    updated_at: datetime
    last_login_at: datetime | None

    model_config = {"from_attributes": True}


class PermissionGrantRequest(BaseModel):
    user_id: str
    target_type: Literal["folder", "file"]
    target_id: str
    permission_level: Literal["read", "write", "admin"] = "read"


class PermissionOut(BaseModel):
    id: str
    user_id: str
    target_type: str
    target_id: str
    permission_level: str
    granted_by: str | None
    created_at: datetime

    model_config = {"from_attributes": True}
