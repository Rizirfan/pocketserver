from __future__ import annotations

from datetime import datetime
from typing import Literal

from pydantic import BaseModel


class ShareCreateRequest(BaseModel):
    item_type: Literal["file", "folder"]
    item_id: str
    shared_with_user_id: str
    permission: Literal["read", "write"] = "read"
    expires_at: datetime | None = None


class ShareOut(BaseModel):
    id: str
    item_type: str
    item_id: str
    item_name: str = ""
    owner_id: str
    owner_username: str = ""
    shared_with_user_id: str | None
    shared_with_username: str = ""
    permission: str
    expires_at: datetime | None
    created_at: datetime
    revoked_at: datetime | None

    model_config = {"from_attributes": True}
