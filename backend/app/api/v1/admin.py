from __future__ import annotations

import mimetypes
import shutil
from datetime import datetime, timezone
from pathlib import Path

from fastapi import APIRouter, Depends, Query, WebSocket, WebSocketDisconnect
from fastapi.responses import FileResponse
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import Settings, get_settings
from app.core.exceptions import (
    AuthError,
    ConflictError,
    ForbiddenError,
    NotFoundError,
    ValidationError,
)
from app.database.session import get_db
from app.models.entities import ActivityLog, SystemSetting
from app.schemas.admin import (
    AdminMonitorOut,
    AuditLogOut,
    BackupOut,
    FactoryResetRequest,
    HealthOut,
    RootBrowseOut,
    RootDeleteRequest,
    RootEntryOut,
    RootMkdirRequest,
    RootRenameRequest,
    SettingOut,
    SettingUpdateRequest,
    StorageStatsOut,
)
from app.schemas.auth import RecoveryAccountOut, RecoveryResetRequest, TokenResponse
from app.security.dependencies import AuthContext, require_roles
from app.security.passwords import verify_password
from app.security.tokens import decode_access_token
from app.services.admin_service import get_admin_monitor, get_health, get_storage_stats
from app.services.recovery_service import factory_reset, find_user_by_username, reset_credentials
from app.services.audit_service import log_event
from app.storage.manager import StorageManager, sanitize_filename

router = APIRouter(tags=["admin"])


# ---------- Agent-only root filesystem browsing (owner/admin) ----------
# Lets the Agent (owner) app browse the whole phone storage like a file
# manager. Regular User roles never reach these endpoints (403) and only
# ever see NAS-managed data through the files/folders APIs.

def _root_candidates(settings: Settings) -> list[Path]:
    candidates: list[Path] = []
    for raw in ("/storage/emulated/0", "/storage"):
        p = Path(raw)
        if p.exists():
            candidates.append(p.resolve())
    candidates.append(settings.root_path.resolve())
    return candidates


def _resolve_root_path(path: str | None, settings: Settings) -> Path:
    candidates = _root_candidates(settings)
    default = candidates[0]
    target = Path(path).expanduser() if path else default
    resolved = target.resolve(strict=False)
    if not any(resolved == c or c in resolved.parents for c in candidates):
        raise ForbiddenError("Path is outside phone storage")
    return resolved


def _root_entry(p: Path) -> RootEntryOut:
    is_dir = p.is_dir()
    stat = p.stat()
    mime = None if is_dir else mimetypes.guess_type(p.name)[0]
    return RootEntryOut(
        name=p.name or str(p),
        path=str(p),
        is_dir=is_dir,
        size_bytes=0 if is_dir else stat.st_size,
        modified_at=datetime.fromtimestamp(stat.st_mtime, tz=timezone.utc).isoformat(),
        mime_type=mime,
    )


@router.get("/admin/root/browse", response_model=RootBrowseOut)
def browse_root(
    path: str | None = Query(default=None),
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    settings: Settings = Depends(get_settings),
) -> RootBrowseOut:
    target = _resolve_root_path(path, settings)
    if not target.exists():
        raise NotFoundError("Folder not found")
    if not target.is_dir():
        raise ValidationError("Path is not a folder")
    try:
        children = list(target.iterdir())
    except PermissionError:
        raise ForbiddenError("Cannot read this folder (permission denied)")
    children.sort(key=lambda p: (not p.is_dir(), p.name.lower()))
    parent = target.parent if target.parent != target else None
    return RootBrowseOut(
        path=str(target),
        parent_path=str(parent) if parent else None,
        entries=[_root_entry(p) for p in children[:1000]],
    )


@router.get("/admin/root/download")
def download_root_file(
    path: str = Query(...),
    inline: bool = Query(default=False),
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    settings: Settings = Depends(get_settings),
):
    target = _resolve_root_path(path, settings)
    if not target.is_file():
        raise NotFoundError("File not found")
    mime = mimetypes.guess_type(target.name)[0] or "application/octet-stream"
    return FileResponse(
        path=target,
        media_type=mime,
        filename=target.name,
        content_disposition_type="inline" if inline else "attachment",
    )


@router.post("/admin/root/mkdir", response_model=RootEntryOut, status_code=201)
def mkdir_root(
    req: RootMkdirRequest,
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> RootEntryOut:
    parent = _resolve_root_path(req.parent_path, settings)
    if not parent.is_dir():
        raise NotFoundError("Parent folder not found")
    name = sanitize_filename(req.name)
    if not name:
        raise ValidationError("Folder name is required")
    dest = parent / name
    if dest.exists():
        raise ConflictError("Folder already exists")
    try:
        dest.mkdir(parents=False, exist_ok=False)
    except PermissionError:
        raise ForbiddenError("Cannot create folder here (permission denied)")
    log_event(
        db, action="root.mkdir", user_id=auth.user.id, device_id=auth.device.id,
        target_type="folder", target_id=str(dest), detail=str(dest),
        ip_address=auth.client_ip, commit=True,
    )
    return _root_entry(dest)


@router.post("/admin/root/rename", response_model=RootEntryOut)
def rename_root(
    req: RootRenameRequest,
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> RootEntryOut:
    target = _resolve_root_path(req.path, settings)
    if not target.exists():
        raise NotFoundError("Not found")
    new_name = sanitize_filename(req.new_name)
    if not new_name:
        raise ValidationError("New name is required")
    dest = target.parent / new_name
    if dest.exists():
        raise ConflictError("A file or folder with that name already exists")
    try:
        target.rename(dest)
    except PermissionError:
        raise ForbiddenError("Cannot rename here (permission denied)")
    log_event(
        db, action="root.rename", user_id=auth.user.id, device_id=auth.device.id,
        target_type="file", target_id=str(dest), detail=f"{target} -> {dest}",
        ip_address=auth.client_ip, commit=True,
    )
    return _root_entry(dest)


@router.post("/admin/root/delete", status_code=204)
def delete_root(
    req: RootDeleteRequest,
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> None:
    target = _resolve_root_path(req.path, settings)
    if not target.exists():
        raise NotFoundError("Not found")
    protected = {str(c) for c in _root_candidates(settings)} | {"/storage"}
    if str(target) in protected:
        raise ValidationError("Refusing to delete the storage root")
    if target.is_dir() and not req.recursive:
        raise ConflictError("Folder is not empty — confirm recursive delete")
    try:
        if target.is_dir():
            shutil.rmtree(target)
        else:
            target.unlink()
    except PermissionError:
        raise ForbiddenError("Cannot delete here (permission denied)")
    log_event(
        db, action="root.delete", user_id=auth.user.id, device_id=auth.device.id,
        target_type="file", target_id=str(target), detail=str(target),
        ip_address=auth.client_ip, commit=True,
    )
    return None


@router.get("/health", response_model=HealthOut)
def health_check(
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> HealthOut:
    return get_health(db, settings, StorageManager(settings))


@router.get("/admin/monitor", response_model=AdminMonitorOut)
def admin_monitor(
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> AdminMonitorOut:
    return get_admin_monitor(db, StorageManager(settings))


@router.get("/admin/status", response_model=AdminMonitorOut)
def admin_status(
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> AdminMonitorOut:
    """Alias for /admin/monitor for compatibility."""
    return get_admin_monitor(db, StorageManager(settings))


@router.get("/admin/storage", response_model=StorageStatsOut)
def admin_storage(
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> StorageStatsOut:
    return get_storage_stats(db, StorageManager(settings))


@router.get("/admin/audit-logs", response_model=list[AuditLogOut])
def admin_audit_logs(
    limit: int = Query(default=100, ge=1, le=500),
    action: str | None = Query(default=None),
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
) -> list[AuditLogOut]:
    stmt = select(ActivityLog)
    if action:
        stmt = stmt.where(ActivityLog.action == action)
    rows = db.scalars(stmt.order_by(ActivityLog.created_at.desc()).limit(limit)).all()
    return [AuditLogOut.model_validate(r) for r in rows]


@router.get("/admin/logs")
def read_backend_logs(
    lines: int = Query(default=150, ge=10, le=1000),
    auth: AuthContext = Depends(require_roles("owner")),
    settings: Settings = Depends(get_settings),
) -> dict[str, list[str]]:
    log_file = settings.logs_dir / "pocketnode.log"
    if not log_file.exists():
        return {"lines": []}
    all_lines = log_file.read_text(encoding="utf-8", errors="replace").splitlines()
    return {"lines": all_lines[-lines:]}


@router.get("/admin/settings", response_model=list[SettingOut])
def list_settings(
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
) -> list[SettingOut]:
    rows = db.scalars(select(SystemSetting).order_by(SystemSetting.key.asc())).all()
    return [SettingOut.model_validate(r) for r in rows]


@router.put("/admin/settings/{key}", response_model=SettingOut)
def update_setting(
    key: str,
    req: SettingUpdateRequest,
    auth: AuthContext = Depends(require_roles("owner")),
    db: Session = Depends(get_db),
) -> SettingOut:
    safe_key = sanitize_filename(key)
    setting = db.get(SystemSetting, safe_key)
    if setting is None:
        setting = SystemSetting(key=safe_key, value=req.value, updated_by=auth.user.id)
        db.add(setting)
    else:
        setting.value = req.value
        setting.updated_by = auth.user.id
        setting.updated_at = datetime.now(timezone.utc)

    log_event(
        db,
        action="settings.update",
        user_id=auth.user.id,
        target_type="setting",
        target_id=safe_key,
        detail=f"Updated setting '{safe_key}'",
        ip_address=auth.client_ip,
    )
    db.commit()
    db.refresh(setting)
    return SettingOut.model_validate(setting)


@router.post("/admin/backups", response_model=BackupOut)
def create_backup(
    include_files: bool = Query(default=False),
    auth: AuthContext = Depends(require_roles("owner")),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> BackupOut:
    storage_mgr = StorageManager(settings)
    info = storage_mgr.create_backup(include_files=include_files)
    log_event(
        db,
        action="backup.create",
        user_id=auth.user.id,
        target_type="backup",
        target_id=str(info["filename"]),
        detail=f"Created backup ({info['size_bytes']} bytes, include_files={include_files})",
        ip_address=auth.client_ip,
        commit=True,
    )
    return BackupOut(**info)


@router.get("/admin/backups", response_model=list[BackupOut])
def list_backups(
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    settings: Settings = Depends(get_settings),
) -> list[BackupOut]:
    storage_mgr = StorageManager(settings)
    settings.ensure_directories()
    items: list[BackupOut] = []
    for p in sorted(settings.backups_dir.glob("pocketnode_backup_*.zip"), reverse=True):
        items.append(
            BackupOut(
                filename=p.name,
                path=str(p),
                size_bytes=p.stat().st_size,
                sha256=storage_mgr.compute_sha256(p),
                created_at=datetime.fromtimestamp(p.stat().st_mtime, tz=timezone.utc).isoformat(),
            )
        )
    return items


@router.get("/admin/backups/{filename}/download")
def download_backup(
    filename: str,
    auth: AuthContext = Depends(require_roles("owner")),
    settings: Settings = Depends(get_settings),
):
    safe_name = sanitize_filename(filename)
    target = (settings.backups_dir / safe_name).resolve()
    if not target.is_relative_to(settings.backups_dir.resolve()) or not target.exists():
        raise NotFoundError("Backup file not found")
    return FileResponse(path=target, media_type="application/zip", filename=safe_name)


@router.post("/admin/recovery/reset", response_model=RecoveryAccountOut)
def admin_recovery_reset(
    req: RecoveryResetRequest,
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
) -> RecoveryAccountOut:
    """Signed-in owner/admin resetting a forgotten username/password.

    Mirrors the local recovery flow for when an admin is signed in but a
    client (or another admin) is locked out. An admin cannot reset the
    owner's credentials — only an owner can.
    """
    target = find_user_by_username(db, req.username)
    if target is None:
        raise NotFoundError("No account with that username", code="USER_NOT_FOUND")
    if target.role == "owner" and auth.user.role != "owner":
        raise ForbiddenError("Only the owner can reset the owner account's credentials")
    return reset_credentials(
        db,
        username=req.username,
        new_password=req.new_password,
        new_username=req.new_username,
        ip_address=auth.client_ip,
        source=f"signed-in admin recovery by '{auth.user.username}'",
    )


@router.post("/admin/factory-reset", response_model=TokenResponse)
def admin_factory_reset(
    req: FactoryResetRequest,
    auth: AuthContext = Depends(require_roles("owner")),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> TokenResponse:
    """Erase ALL data and create a fresh owner (admin) server account.

    Owner-only, and requires the owner's current password plus the RESET
    confirmation, so a borrowed/unlocked signed-in session alone cannot
    wipe the server. Returns a fresh login for the new owner account;
    every old account, session, file record and stored file is gone.
    """
    if req.confirmation.strip() != "RESET":
        raise ValidationError('Type RESET to confirm wiping all data', code="CONFIRMATION_REQUIRED")
    if not verify_password(req.current_password, auth.user.password_hash):
        raise AuthError("Current password is incorrect", code="INVALID_PASSWORD")
    return factory_reset(
        db,
        settings,
        new_username=req.new_username,
        new_password=req.new_password,
        new_display_name=req.new_display_name,
        new_email=req.new_email,
        device_identifier=req.device_identifier,
        delete_backups=req.delete_backups,
        ip_address=auth.client_ip,
        source="signed-in owner factory-reset",
    )


@router.websocket("/ws/events")
async def websocket_events(websocket: WebSocket, token: str = Query(...)):
    settings = get_settings()
    try:
        payload = decode_access_token(token, settings)
    except Exception:
        await websocket.close(code=4001)
        return

    await websocket.accept()
    await websocket.send_json({"type": "connected", "user_id": payload["sub"]})
    try:
        while True:
            msg = await websocket.receive_text()
            if msg == "ping":
                await websocket.send_json({"type": "pong"})
    except WebSocketDisconnect:
        return
