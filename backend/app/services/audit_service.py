from __future__ import annotations

from sqlalchemy.orm import Session

from app.models.entities import ActivityLog


def log_event(
    db: Session,
    *,
    action: str,
    user_id: str | None = None,
    device_id: str | None = None,
    target_type: str | None = None,
    target_id: str | None = None,
    status: str = "success",
    detail: str | None = None,
    ip_address: str | None = None,
    commit: bool = False,
) -> ActivityLog:
    entry = ActivityLog(
        user_id=user_id,
        device_id=device_id,
        action=action,
        target_type=target_type,
        target_id=target_id,
        status=status,
        detail=detail,
        ip_address=ip_address,
    )
    db.add(entry)
    if commit:
        db.commit()
    return entry
