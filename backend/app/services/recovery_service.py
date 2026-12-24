from __future__ import annotations

import ipaddress
import shutil
from datetime import datetime, timezone
from pathlib import Path

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.core.config import Settings
from app.core.exceptions import ConflictError, NotFoundError
from app.models.entities import (
    ActivityLog,
    Device,
    FileRecord,
    Folder,
    PairingToken,
    Permission,
    SessionRecord,
    Share,
    SystemSetting,
    Transfer,
    User,
)
from app.schemas.auth import BootstrapRequest, RecoveryAccountOut, TokenResponse
from app.security.passwords import hash_password
from app.services.audit_service import log_event
from app.services.auth_service import bootstrap_owner

# ---------------------------------------------------------------------------
# Local recovery + factory reset
#
# Trust model: PocketNode is a LAN-only, self-hosted server and passwords
# are stored hashed, so a forgotten password can never be *displayed* —
# recovery means setting a new one. That power must never be reachable by
# a remote client (anyone on the Wi-Fi could otherwise hijack the owner
# account), so every recovery path requires physical/local access to the
# server device itself:
#   * the recovery CLI run on the server (`python -m app.recovery_cli`), or
#   * an HTTP request whose direct peer is loopback (127.0.0.1 / ::1) with
#     no X-Forwarded-For proxy header (the Agent app on the server phone
#     talks to its own server over loopback), or
#   * the signed-in owner via POST /admin/factory-reset.
# ---------------------------------------------------------------------------

_LOOPBACK_HOSTS = {"127.0.0.1", "::1", "localhost", "testclient"}


def is_loopback_peer(host: str | None) -> bool:
    if not host:
        return False
    if host in _LOOPBACK_HOSTS:
        return True
    try:
        return ipaddress.ip_address(host).is_loopback
    except ValueError:
        return False


def find_user_by_username(db: Session, username: str) -> User | None:
    """Case-insensitive lookup (login itself is case-insensitive on the
    embedded server; be forgiving here too)."""
    name = username.strip()
    user = db.scalar(select(User).where(User.username == name))
    if user is None:
        user = db.scalar(
            select(User).where(func.lower(User.username) == name.lower())
        )
    return user


def _account_out(user: User, now: datetime) -> RecoveryAccountOut:
    locked_until = user.locked_until
    if locked_until is not None and locked_until.tzinfo is None:
        locked_until = locked_until.replace(tzinfo=timezone.utc)
    return RecoveryAccountOut(
        id=user.id,
        username=user.username,
        display_name=user.display_name,
        email=user.email,
        role=user.role,
        is_active=user.is_active,
        is_locked=bool(locked_until and locked_until > now),
    )


def list_accounts(db: Session) -> list[RecoveryAccountOut]:
    """All usernames on this server — used to recover a forgotten username."""
    now = datetime.now(timezone.utc)
    rows = db.scalars(select(User).order_by(User.created_at.asc())).all()
    return [_account_out(u, now) for u in rows]


def reset_credentials(
    db: Session,
    *,
    username: str,
    new_password: str,
    new_username: str | None = None,
    ip_address: str | None = None,
    source: str = "local",
) -> RecoveryAccountOut:
    """Set a new password (and optionally a new username) for any account.

    Works for the owner/admin and for regular client users alike, unlocks
    a locked/disabled account, and revokes every existing session so all
    devices must sign in again with the new credentials.
    """
    user = find_user_by_username(db, username)
    if user is None:
        raise NotFoundError("No account with that username", code="USER_NOT_FOUND")

    clean_new = (new_username or "").strip() or None
    if clean_new and clean_new.lower() != user.username.lower():
        clash = find_user_by_username(db, clean_new)
        if clash is not None and clash.id != user.id:
            raise ConflictError("New username already exists", code="USERNAME_EXISTS")
        user.username = clean_new

    user.password_hash = hash_password(new_password)
    user.failed_login_attempts = 0
    user.locked_until = None
    user.is_active = True

    now = datetime.now(timezone.utc)
    for sess in db.scalars(
        select(SessionRecord).where(
            SessionRecord.user_id == user.id, SessionRecord.revoked_at.is_(None)
        )
    ).all():
        sess.revoked_at = now

    result = _account_out(db.get(User, user.id) or user, now)
    log_event(
        db,
        action="auth.recovery_reset",
        user_id=user.id,
        target_type="user",
        target_id=user.id,
        detail=f"Credentials reset via {source} (username now '{result.username}')",
        ip_address=ip_address,
    )
    db.commit()
    db.refresh(user)
    return _account_out(user, now)


def _clear_dir(path: Path) -> list[str]:
    """Delete every child of *path* (best effort); returns error strings."""
    errors: list[str] = []
    if not path.exists():
        return errors
    for child in list(path.iterdir()):
        try:
            if child.is_dir() and not child.is_symlink():
                shutil.rmtree(child, ignore_errors=False)
            else:
                child.unlink()
        except OSError as exc:  # keep going: one stuck file must not abort the wipe
            errors.append(f"{child}: {exc}")
    return errors


def wipe_physical_data(settings: Settings, *, delete_backups: bool = True) -> list[str]:
    """Delete user files, trash, temp uploads and (optionally) backups/logs
    from the internal storage root and, when mounted, the SD-card root.

    Only PocketNode-owned sub-directories are touched — never the storage
    root itself and never anything outside it.
    """
    errors: list[str] = []
    roots = [settings.root_path]
    sd = settings.sd_root_path
    if sd is not None and sd.exists():
        roots.append(sd.resolve())

    for root in roots:
        errors += _clear_dir(root / "data" / "users")
        errors += _clear_dir(root / "data" / "shared")
        errors += _clear_dir(root / "data" / ".tmp")
        errors += _clear_dir(root / "trash")
        if delete_backups:
            errors += _clear_dir(root / "backups")
            errors += _clear_dir(root / "logs")

    # Recreate the standard layout so the fresh server starts clean.
    settings.ensure_directories()
    return errors


def wipe_database(db: Session) -> None:
    """Delete every row of every table (FK-safe order), then commit."""
    for model in (
        SessionRecord,
        PairingToken,
        Permission,
        Share,
        Transfer,
        FileRecord,
        Folder,
        ActivityLog,
        SystemSetting,
        Device,
        User,
    ):
        db.query(model).delete(synchronize_session=False)
    db.commit()


def factory_reset(
    db: Session,
    settings: Settings,
    *,
    new_username: str,
    new_password: str,
    new_display_name: str = "Owner",
    new_email: str | None = None,
    device_identifier: str = "pocketnode-factory-reset",
    device_name: str = "PocketNode Agent",
    device_type: str = "agent",
    delete_backups: bool = True,
    ip_address: str | None = None,
    user_agent: str | None = None,
    source: str = "factory-reset",
) -> TokenResponse:
    """Erase ALL data and create a brand-new owner (admin) server account.

    Every user (owner/admin/clients), device, session, file/folder record,
    share, transfer, setting and audit log is deleted, all stored files
    are removed from disk, and a fresh owner account is bootstrapped.
    Returns a login session for the new owner.
    """
    wipe_database(db)
    errors = wipe_physical_data(settings, delete_backups=delete_backups)
    settings.ensure_directories()

    tokens = bootstrap_owner(
        db,
        req=BootstrapRequest(
            username=new_username.strip(),
            password=new_password,
            display_name=new_display_name.strip() or new_username.strip(),
            email=new_email,
            device_name=device_name,
            device_type=device_type,  # type: ignore[arg-type]
            device_identifier=device_identifier,
        ),
        settings=settings,
        ip_address=ip_address,
        user_agent=user_agent,
    )
    detail = f"Factory reset via {source}: all data wiped, fresh owner '{tokens.user.username}' created"
    if errors:
        detail += f" ({len(errors)} file(s) could not be deleted: {'; '.join(errors[:3])})"
    log_event(
        db,
        action="admin.factory_reset",
        user_id=tokens.user.id,
        target_type="user",
        target_id=tokens.user.id,
        detail=detail,
        ip_address=ip_address,
    )
    db.commit()
    return tokens
