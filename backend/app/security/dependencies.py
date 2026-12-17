from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime, timezone

from fastapi import Depends, Request
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy.orm import Session

from app.core.config import Settings, get_settings
from app.core.exceptions import AuthError, ForbiddenError
from app.database.session import get_db
from app.models.entities import Device, SessionRecord, User
from app.security.tokens import decode_access_token

_bearer_scheme = HTTPBearer(auto_error=False)


@dataclass
class AuthContext:
    user: User
    device: Device
    session: SessionRecord
    client_ip: str | None


def _ensure_utc(dt: datetime | None) -> datetime | None:
    if dt is None:
        return None
    if dt.tzinfo is None:
        return dt.replace(tzinfo=timezone.utc)
    return dt


def get_client_ip(request: Request) -> str | None:
    forwarded = request.headers.get("X-Forwarded-For")
    if forwarded:
        return forwarded.split(",")[0].strip()
    return request.client.host if request.client else None


def get_current_auth(
    request: Request,
    credentials: HTTPAuthorizationCredentials | None = Depends(_bearer_scheme),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> AuthContext:
    if credentials is None or credentials.scheme.lower() != "bearer":
        raise AuthError("Missing bearer token", code="MISSING_TOKEN")

    payload = decode_access_token(credentials.credentials, settings)
    user = db.get(User, payload["sub"])
    if user is None or not user.is_active:
        raise AuthError("User account inactive or not found", code="ACCOUNT_INACTIVE")

    session = db.get(SessionRecord, payload["sid"])
    now = datetime.now(timezone.utc)
    if (
        session is None
        or session.user_id != user.id
        or session.revoked_at is not None
        or _ensure_utc(session.expires_at) <= now
    ):
        raise AuthError("Session has expired or been revoked", code="SESSION_REVOKED")

    device = db.get(Device, payload["did"])
    if (
        device is None
        or device.user_id != user.id
        or not device.is_authorized
        or device.revoked_at is not None
    ):
        raise AuthError("Device authorization has been revoked", code="DEVICE_REVOKED")

    last_seen = _ensure_utc(device.last_seen_at)
    if last_seen is None or (now - last_seen).total_seconds() > 60:
        device.last_seen_at = now
        client_ip = get_client_ip(request)
        if client_ip and client_ip.startswith("100."):
            device.tailscale_ip = client_ip
        db.commit()

    return AuthContext(
        user=user,
        device=device,
        session=session,
        client_ip=get_client_ip(request),
    )


def require_roles(*allowed_roles: str):
    def _dependency(auth: AuthContext = Depends(get_current_auth)) -> AuthContext:
        if auth.user.role not in allowed_roles:
            raise ForbiddenError(
                f"Role '{auth.user.role}' is not permitted for this operation",
                code="INSUFFICIENT_ROLE",
            )
        return auth

    return _dependency
