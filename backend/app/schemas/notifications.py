from __future__ import annotations

from datetime import datetime

from pydantic import BaseModel


class NotificationOut(BaseModel):
    id: str
    action: str
    title: str
    message: str
    target_type: str | None = None
    target_id: str | None = None
    actor_id: str | None = None
    created_at: datetime
