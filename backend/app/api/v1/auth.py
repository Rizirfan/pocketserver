from __future__ import annotations

from datetime import datetime, timezone

from fastapi import APIRouter, Depends, Request, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import Settings, get_settings
from app.core.exceptions import AuthError, ForbiddenError, NotFoundError
from app.core.rate_limit import rate_limiter
from app.database.session import get_db
from app.models.entities import SessionRecord
from app.schemas.auth import (
    BootstrapRequest,
    LoginRequest,
    PasswordChangeRequest,
    QRCreateRequest,
    QRCreateResponse,
    QRExchangeRequest,
    RecoveryAccountOut,
    RecoveryResetRequest,
    RefreshRequest,
    SessionOut,
    SetupStatusOut,
    TokenResponse,
    UserSummary,
)
from app.security.dependencies import AuthContext, get_client_ip, get_current_auth
from app.security.passwords import hash_password, verify_password
from app.services.audit_service import log_event
from app.services.usage_service import user_summary
from app.services.auth_service import (
    bootstrap_owner,
    create_qr_pairing,
    exchange_qr_pairing,
    login_user,
    needs_bootstrap,
    rotate_refresh_token,
)
from app.services.recovery_service import is_loopback_peer, list_accounts, reset_credentials

router = APIRouter(prefix="/auth", tags=["auth"])


@router.get("/setup-status", response_model=SetupStatusOut)
def get_setup_status(
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> SetupStatusOut:
    return SetupStatusOut(
        needs_bootstrap=needs_bootstrap(db),
        app_name=settings.app_name,
    )


@router.post("/bootstrap", response_model=TokenResponse, status_code=status.HTTP_201_CREATED)
def bootstrap(
    req: BootstrapRequest,
    request: Request,
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> TokenResponse:
    ip = get_client_ip(request)
    rate_limiter.check(f"bootstrap:{ip}", max_requests=5, window_seconds=60)
    return bootstrap_owner(
        db,
        req=req,
        settings=settings,
        ip_address=ip,
        user_agent=request.headers.get("User-Agent"),
    )


@router.post("/login", response_model=TokenResponse)
def login(
    req: LoginRequest,
    request: Request,
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> TokenResponse:
    ip = get_client_ip(request)
    rate_limiter.check(f"login:{ip}:{req.username.strip().lower()}", max_requests=10, window_seconds=60)
    return login_user(
        db,
        req=req,
        settings=settings,
        ip_address=ip,
        user_agent=request.headers.get("User-Agent"),
    )


@router.post("/refresh", response_model=TokenResponse)
def refresh(
    req: RefreshRequest,
    request: Request,
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> TokenResponse:
    ip = get_client_ip(request)
    rate_limiter.check(f"refresh:{ip}", max_requests=30, window_seconds=60)
    return rotate_refresh_token(
        db,
        raw_refresh_token=req.refresh_token,
        settings=settings,
        ip_address=ip,
        user_agent=request.headers.get("User-Agent"),
    )


@router.post("/logout", status_code=status.HTTP_204_NO_CONTENT)
def logout(
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> None:
    auth.session.revoked_at = datetime.now(timezone.utc)
    log_event(
        db,
        action="auth.logout",
        user_id=auth.user.id,
        device_id=auth.device.id,
        target_type="session",
        target_id=auth.session.id,
        ip_address=auth.client_ip,
    )
    db.commit()


@router.get("/me", response_model=UserSummary)
def get_me(
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> UserSummary:
    # Always live: uploads/deletes from any other app are reflected here
    # immediately instead of waiting for a re-login.
    summary = user_summary(db, auth.user)
    db.commit()  # persist any drift repair made while reading
    return summary


@router.post("/password", status_code=status.HTTP_204_NO_CONTENT)
def change_password(
    req: PasswordChangeRequest,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> None:
    if not verify_password(req.current_password, auth.user.password_hash):
        raise AuthError("Current password is incorrect", code="INVALID_PASSWORD")
    auth.user.password_hash = hash_password(req.new_password)
    # Revoke all other active sessions for security
    now = datetime.now(timezone.utc)
    other_sessions = db.scalars(
        select(SessionRecord).where(
            SessionRecord.user_id == auth.user.id,
            SessionRecord.id != auth.session.id,
            SessionRecord.revoked_at.is_(None),
        )
    ).all()
    for sess in other_sessions:
        sess.revoked_at = now

    log_event(
        db,
        action="auth.password_change",
        user_id=auth.user.id,
        device_id=auth.device.id,
        detail="User changed password and revoked other sessions",
        ip_address=auth.client_ip,
    )
    db.commit()


@router.get("/sessions", response_model=list[SessionOut])
def list_my_sessions(
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> list[SessionOut]:
    rows = db.scalars(
        select(SessionRecord)
        .where(SessionRecord.user_id == auth.user.id)
        .order_by(SessionRecord.created_at.desc())
        .limit(50)
    ).all()
    return [SessionOut.model_validate(r) for r in rows]


@router.delete("/sessions/{session_id}", status_code=status.HTTP_204_NO_CONTENT)
def revoke_session(
    session_id: str,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> None:
    sess = db.get(SessionRecord, session_id)
    if sess is None or (sess.user_id != auth.user.id and auth.user.role not in ("owner", "admin")):
        raise NotFoundError("Session not found", code="SESSION_NOT_FOUND")
    if sess.revoked_at is None:
        sess.revoked_at = datetime.now(timezone.utc)
        log_event(
            db,
            action="auth.session_revoke",
            user_id=auth.user.id,
            target_type="session",
            target_id=sess.id,
            ip_address=auth.client_ip,
        )
        db.commit()


def _require_local_recovery(request: Request) -> str:
    """Local recovery is only for someone physically on the server device.

    The direct peer must be loopback and no proxy header may be present
    (X-Forwarded-For could be spoofed by a remote client). Using the
    direct peer — not get_client_ip() — is deliberate.
    """
    peer = request.client.host if request.client else None
    if request.headers.get("X-Forwarded-For") or not is_loopback_peer(peer):
        raise ForbiddenError(
            "Account recovery is only available on the server device itself "
            "(PocketNode Agent app on the server phone, or the recovery CLI). "
            "It cannot be used remotely.",
            code="RECOVERY_LOCAL_ONLY",
        )
    return peer or "127.0.0.1"


@router.get("/recovery/accounts", response_model=list[RecoveryAccountOut])
def recovery_accounts(
    request: Request,
    db: Session = Depends(get_db),
) -> list[RecoveryAccountOut]:
    """List usernames — recover a forgotten username (this device only)."""
    _require_local_recovery(request)
    return list_accounts(db)


@router.post("/recovery/reset", response_model=RecoveryAccountOut)
def recovery_reset(
    req: RecoveryResetRequest,
    request: Request,
    db: Session = Depends(get_db),
) -> RecoveryAccountOut:
    """Reset a forgotten password/username (owner, admin or client user).

    Local-device only; see _require_local_recovery. The account is
    unlocked and all of its sessions are revoked.
    """
    ip = _require_local_recovery(request)
    rate_limiter.check(f"recovery_reset:{ip}", max_requests=5, window_seconds=60)
    return reset_credentials(
        db,
        username=req.username,
        new_password=req.new_password,
        new_username=req.new_username,
        ip_address=ip,
        source="local HTTP recovery (loopback)",
    )


@router.post("/qr-pairing", response_model=QRCreateResponse)
def create_pairing_qr(
    req: QRCreateRequest,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> QRCreateResponse:
    raw_code, target_user, expires_at = create_qr_pairing(
        db,
        actor=auth.user,
        req=req,
        settings=settings,
        ip_address=auth.client_ip,
    )
    return QRCreateResponse(
        pairing_code=raw_code,
        server_url=req.server_url.rstrip("/"),
        expires_at=expires_at,
        target_username=target_user.username,
    )


@router.post("/qr-exchange", response_model=TokenResponse)
def redeem_pairing_qr(
    req: QRExchangeRequest,
    request: Request,
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> TokenResponse:
    ip = get_client_ip(request)
    rate_limiter.check(f"qr_exchange:{ip}", max_requests=10, window_seconds=60)
    return exchange_qr_pairing(
        db,
        req=req,
        settings=settings,
        ip_address=ip,
        user_agent=request.headers.get("User-Agent"),
    )
