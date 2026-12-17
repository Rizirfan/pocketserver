from __future__ import annotations

from datetime import datetime, timezone

from fastapi import APIRouter, Depends, Query
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.exceptions import ForbiddenError, NotFoundError
from app.database.session import get_db
from app.models.entities import Device, SessionRecord
from app.schemas.auth import DeviceOut
from app.security.dependencies import AuthContext, get_current_auth, require_roles
from app.services.audit_service import log_event

router = APIRouter(prefix="/devices", tags=["devices"])


@router.get("", response_model=list[DeviceOut])
def list_devices(
    all_users: bool = Query(default=False, alias="all"),
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> list[DeviceOut]:
    if all_users:
        if auth.user.role not in ("owner", "admin"):
            raise ForbiddenError("Only owner/admin can list all devices")
        rows = db.scalars(select(Device).order_by(Device.created_at.desc())).all()
    else:
        rows = db.scalars(
            select(Device).where(Device.user_id == auth.user.id).order_by(Device.created_at.desc())
        ).all()
    return [DeviceOut.model_validate(d) for d in rows]


@router.post("/{device_id}/revoke", response_model=DeviceOut)
def revoke_device(
    device_id: str,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> DeviceOut:
    device = db.get(Device, device_id)
    if device is None:
        raise NotFoundError("Device not found", code="DEVICE_NOT_FOUND")
    if device.user_id != auth.user.id and auth.user.role not in ("owner", "admin"):
        raise ForbiddenError("Cannot revoke another user's device")

    now = datetime.now(timezone.utc)
    device.is_authorized = False
    device.revoked_at = now

    active_sessions = db.scalars(
        select(SessionRecord).where(
            SessionRecord.device_id == device.id, SessionRecord.revoked_at.is_(None)
        )
    ).all()
    for sess in active_sessions:
        sess.revoked_at = now

    log_event(
        db,
        action="device.revoke",
        user_id=auth.user.id,
        target_type="device",
        target_id=device.id,
        detail=f"Revoked device '{device.name}'",
        ip_address=auth.client_ip,
    )
    db.commit()
    db.refresh(device)
    return DeviceOut.model_validate(device)


@router.post("/{device_id}/authorize", response_model=DeviceOut)
def authorize_device(
    device_id: str,
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
) -> DeviceOut:
    device = db.get(Device, device_id)
    if device is None:
        raise NotFoundError("Device not found", code="DEVICE_NOT_FOUND")

    device.is_authorized = True
    device.revoked_at = None
    log_event(
        db,
        action="device.authorize",
        user_id=auth.user.id,
        target_type="device",
        target_id=device.id,
        detail=f"Re-authorized device '{device.name}'",
        ip_address=auth.client_ip,
    )
    db.commit()
    db.refresh(device)
    return DeviceOut.model_validate(device)
