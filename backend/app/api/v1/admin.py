from __future__ import annotations

from datetime import datetime, timezone

from fastapi import APIRouter, Depends, Query, WebSocket, WebSocketDisconnect
from fastapi.responses import FileResponse
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import Settings, get_settings
from app.core.exceptions import NotFoundError
from app.database.session import get_db
from app.models.entities import ActivityLog, SystemSetting
from app.schemas.admin import (
    AdminMonitorOut,
    AuditLogOut,
    BackupOut,
    HealthOut,
    SettingOut,
    SettingUpdateRequest,
    StorageStatsOut,
)
from app.security.dependencies import AuthContext, require_roles
from app.security.tokens import decode_access_token
from app.services.admin_service import get_admin_monitor, get_health, get_storage_stats
from app.services.audit_service import log_event
from app.storage.manager import StorageManager, sanitize_filename

router = APIRouter(tags=["admin"])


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
