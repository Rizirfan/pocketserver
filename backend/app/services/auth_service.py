from __future__ import annotations

from datetime import datetime, timedelta, timezone

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.core.config import Settings
from app.core.exceptions import AuthError, ConflictError, ForbiddenError, NotFoundError
from app.models.entities import (
    Device,
    PairingToken,
    SessionRecord,
    User,
    new_uuid,
)
from app.schemas.auth import (
    BootstrapRequest,
    LoginRequest,
    QRCreateRequest,
    QRExchangeRequest,
    TokenResponse,
    UserSummary,
)
from app.security.passwords import hash_password, verify_password
from app.security.tokens import create_access_token, generate_opaque_token, hash_token
from app.services.audit_service import log_event
from app.services.usage_service import user_summary


def _utc(dt: datetime | None) -> datetime | None:
    if dt is None:
        return None
    return dt if dt.tzinfo is not None else dt.replace(tzinfo=timezone.utc)


def needs_bootstrap(db: Session) -> bool:
    count = db.scalar(select(func.count(User.id)))
    return (count or 0) == 0


def _upsert_device(
    db: Session,
    *,
    user: User,
    device_name: str,
    device_type: str,
    device_identifier: str,
    ip_address: str | None,
) -> Device:
    now = datetime.now(timezone.utc)
    device = db.scalar(
        select(Device).where(
            Device.user_id == user.id,
            Device.device_identifier == device_identifier,
        )
    )
    tailscale_ip = ip_address if ip_address and ip_address.startswith("100.") else None
    if device is None:
        device = Device(
            user_id=user.id,
            name=device_name,
            device_type=device_type,
            device_identifier=device_identifier,
            tailscale_ip=tailscale_ip,
            is_authorized=True,
            last_seen_at=now,
        )
        db.add(device)
        db.flush()
    else:
        if not device.is_authorized or device.revoked_at is not None:
            raise AuthError("This device has been revoked by an administrator", code="DEVICE_REVOKED")
        device.name = device_name
        device.device_type = device_type
        device.last_seen_at = now
        if tailscale_ip:
            device.tailscale_ip = tailscale_ip
    return device


def _issue_session_tokens(
    db: Session,
    *,
    user: User,
    device: Device,
    settings: Settings,
    ip_address: str | None,
    user_agent: str | None,
    family_id: str | None = None,
) -> TokenResponse:
    now = datetime.now(timezone.utc)
    raw_refresh = generate_opaque_token(40)
    session = SessionRecord(
        user_id=user.id,
        device_id=device.id,
        family_id=family_id or new_uuid(),
        refresh_token_hash=hash_token(raw_refresh),
        expires_at=now + timedelta(days=settings.refresh_token_days),
        ip_address=ip_address,
        user_agent=(user_agent or "")[:255] or None,
    )
    db.add(session)
    db.flush()

    access_token, expires_in = create_access_token(
        user_id=user.id,
        role=user.role,
        device_id=device.id,
        session_id=session.id,
        settings=settings,
    )

    return TokenResponse(
        access_token=access_token,
        refresh_token=raw_refresh,
        expires_in=expires_in,
        device_id=device.id,
        session_id=session.id,
        user=user_summary(db, user),
    )


def bootstrap_owner(
    db: Session,
    *,
    req: BootstrapRequest,
    settings: Settings,
    ip_address: str | None,
    user_agent: str | None,
) -> TokenResponse:
    if not needs_bootstrap(db):
        raise ConflictError("PocketNode is already initialized", code="ALREADY_INITIALIZED")

    user = User(
        username=req.username.strip(),
        display_name=req.display_name.strip() or req.username.strip(),
        email=req.email,
        password_hash=hash_password(req.password),
        role="owner",
        is_active=True,
        quota_bytes=0,  # 0 = unlimited for owner unless explicitly restricted
        last_login_at=datetime.now(timezone.utc),
    )
    db.add(user)
    db.flush()
    settings.ensure_directories()
    (settings.users_data_dir / user.id).mkdir(parents=True, exist_ok=True)

    device = _upsert_device(
        db,
        user=user,
        device_name=req.device_name,
        device_type=req.device_type,
        device_identifier=req.device_identifier,
        ip_address=ip_address,
    )
    tokens = _issue_session_tokens(
        db,
        user=user,
        device=device,
        settings=settings,
        ip_address=ip_address,
        user_agent=user_agent,
    )
    log_event(
        db,
        action="auth.bootstrap",
        user_id=user.id,
        device_id=device.id,
        target_type="user",
        target_id=user.id,
        detail="Initial owner account created",
        ip_address=ip_address,
    )
    db.commit()
    return tokens


def login_user(
    db: Session,
    *,
    req: LoginRequest,
    settings: Settings,
    ip_address: str | None,
    user_agent: str | None,
) -> TokenResponse:
    now = datetime.now(timezone.utc)
    user = db.scalar(select(User).where(User.username == req.username.strip()))
    if user is None:
        log_event(
            db,
            action="auth.login",
            status="failure",
            detail=f"Unknown username '{req.username}'",
            ip_address=ip_address,
            commit=True,
        )
        raise AuthError("Invalid username or password", code="INVALID_CREDENTIALS")

    locked_until = _utc(user.locked_until)
    if locked_until and locked_until > now:
        log_event(
            db,
            action="auth.login",
            user_id=user.id,
            status="blocked",
            detail="Account temporarily locked due to repeated failed attempts",
            ip_address=ip_address,
            commit=True,
        )
        raise AuthError("Account temporarily locked. Try again later.", code="ACCOUNT_LOCKED")
    elif locked_until and locked_until <= now:
        # Lock expired: clear stale lock so user can sign in.
        user.locked_until = None
        user.failed_login_attempts = 0
        db.add(user)
        db.commit()
        db.refresh(user)

    if not user.is_active:
        log_event(
            db,
            action="auth.login",
            user_id=user.id,
            status="blocked",
            detail="Inactive account attempted login",
            ip_address=ip_address,
            commit=True,
        )
        raise AuthError("User account is disabled", code="ACCOUNT_DISABLED")

    if not verify_password(req.password, user.password_hash):
        user.failed_login_attempts += 1
        if user.failed_login_attempts >= settings.max_login_attempts:
            user.locked_until = now + timedelta(minutes=settings.lockout_minutes)
        log_event(
            db,
            action="auth.login",
            user_id=user.id,
            status="failure",
            detail=f"Invalid password (attempt {user.failed_login_attempts})",
            ip_address=ip_address,
        )
        db.commit()
        raise AuthError("Invalid username or password", code="INVALID_CREDENTIALS")

    user.failed_login_attempts = 0
    user.locked_until = None
    user.last_login_at = now

    device = _upsert_device(
        db,
        user=user,
        device_name=req.device_name,
        device_type=req.device_type,
        device_identifier=req.device_identifier,
        ip_address=ip_address,
    )
    tokens = _issue_session_tokens(
        db,
        user=user,
        device=device,
        settings=settings,
        ip_address=ip_address,
        user_agent=user_agent,
    )
    log_event(
        db,
        action="auth.login",
        user_id=user.id,
        device_id=device.id,
        target_type="device",
        target_id=device.id,
        detail=f"Login via {req.device_type}",
        ip_address=ip_address,
    )
    db.commit()
    return tokens


def rotate_refresh_token(
    db: Session,
    *,
    raw_refresh_token: str,
    settings: Settings,
    ip_address: str | None,
    user_agent: str | None,
) -> TokenResponse:
    now = datetime.now(timezone.utc)
    token_hash = hash_token(raw_refresh_token)
    session = db.scalar(select(SessionRecord).where(SessionRecord.refresh_token_hash == token_hash))
    if session is None:
        raise AuthError("Invalid refresh token", code="INVALID_REFRESH_TOKEN")

    if session.revoked_at is not None:
        # Refresh token reuse detected -> revoke entire token family
        family_sessions = db.scalars(
            select(SessionRecord).where(
                SessionRecord.family_id == session.family_id,
                SessionRecord.revoked_at.is_(None),
            )
        ).all()
        for fam_sess in family_sessions:
            fam_sess.revoked_at = now
        log_event(
            db,
            action="auth.refresh_reuse",
            user_id=session.user_id,
            device_id=session.device_id,
            status="blocked",
            detail="Refresh token reuse detected; session family revoked",
            ip_address=ip_address,
            commit=True,
        )
        raise AuthError("Session invalidated due to token reuse", code="TOKEN_REUSE_DETECTED")

    if _utc(session.expires_at) <= now:
        session.revoked_at = now
        db.commit()
        raise AuthError("Refresh token expired", code="REFRESH_EXPIRED")

    user = db.get(User, session.user_id)
    device = db.get(Device, session.device_id)
    if user is None or not user.is_active:
        raise AuthError("User account is disabled", code="ACCOUNT_DISABLED")
    if device is None or not device.is_authorized or device.revoked_at is not None:
        raise AuthError("Device access has been revoked", code="DEVICE_REVOKED")

    # Revoke current refresh session and issue rotated successor in same family
    session.revoked_at = now
    device.last_seen_at = now
    tokens = _issue_session_tokens(
        db,
        user=user,
        device=device,
        settings=settings,
        ip_address=ip_address,
        user_agent=user_agent,
        family_id=session.family_id,
    )
    db.commit()
    return tokens


def create_qr_pairing(
    db: Session,
    *,
    actor: User,
    req: QRCreateRequest,
    settings: Settings,
    ip_address: str | None,
) -> tuple[str, User, datetime]:
    target_user_id = req.target_user_id or actor.id
    if target_user_id != actor.id and actor.role not in ("owner", "admin"):
        raise ForbiddenError("Only owner/admin can create pairing tokens for other users")

    target_user = db.get(User, target_user_id)
    if target_user is None or not target_user.is_active:
        raise NotFoundError("Target user not found or inactive")

    raw_code = generate_opaque_token(24)
    expires_at = datetime.now(timezone.utc) + timedelta(seconds=settings.qr_pairing_ttl_seconds)
    record = PairingToken(
        code_hash=hash_token(raw_code),
        created_by_user_id=actor.id,
        target_user_id=target_user.id,
        expires_at=expires_at,
    )
    db.add(record)
    log_event(
        db,
        action="auth.qr_create",
        user_id=actor.id,
        target_type="user",
        target_id=target_user.id,
        detail="Created short-lived QR pairing token",
        ip_address=ip_address,
    )
    db.commit()
    return raw_code, target_user, expires_at


def exchange_qr_pairing(
    db: Session,
    *,
    req: QRExchangeRequest,
    settings: Settings,
    ip_address: str | None,
    user_agent: str | None,
) -> TokenResponse:
    now = datetime.now(timezone.utc)
    record = db.scalar(select(PairingToken).where(PairingToken.code_hash == hash_token(req.pairing_code)))
    if record is None or record.used_at is not None or _utc(record.expires_at) <= now:
        log_event(
            db,
            action="auth.qr_exchange",
            status="failure",
            detail="Invalid, used, or expired QR pairing code",
            ip_address=ip_address,
            commit=True,
        )
        raise AuthError("Invalid or expired pairing code", code="INVALID_PAIRING_CODE")

    user = db.get(User, record.target_user_id)
    if user is None or not user.is_active:
        raise AuthError("Target user account is disabled", code="ACCOUNT_DISABLED")

    record.used_at = now
    user.last_login_at = now

    device = _upsert_device(
        db,
        user=user,
        device_name=req.device_name,
        device_type=req.device_type,
        device_identifier=req.device_identifier,
        ip_address=ip_address,
    )
    tokens = _issue_session_tokens(
        db,
        user=user,
        device=device,
        settings=settings,
        ip_address=ip_address,
        user_agent=user_agent,
    )
    log_event(
        db,
        action="auth.qr_exchange",
        user_id=user.id,
        device_id=device.id,
        target_type="device",
        target_id=device.id,
        detail=f"Device paired via QR code ({req.device_type})",
        ip_address=ip_address,
    )
    db.commit()
    return tokens
