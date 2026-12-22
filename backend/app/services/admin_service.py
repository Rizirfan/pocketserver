from __future__ import annotations

import os
import platform
import time
from pathlib import Path

from sqlalchemy import func, select, text
from sqlalchemy.orm import Session

from app.core.config import Settings
from app.models.entities import ActivityLog, Device, Transfer, User
from app.schemas.admin import (
    AdminMonitorOut,
    AuditLogOut,
    HealthOut,
    StorageStatsOut,
    SystemMetricsOut,
    UserStorageUsageOut,
    VolumeStatusOut,
)
from app.services.usage_service import (
    UserUsage,
    reconcile_file_sizes,
    tracked_bytes_by_volume,
    usage_for_all_users,
)
from app.storage.manager import StorageManager

_START_TIME = time.monotonic()
_PREV_CPU_TIMES: tuple[int, int] | None = None


def get_uptime_seconds() -> float:
    return round(time.monotonic() - _START_TIME, 2)


def _read_linux_cpu_percent() -> float | None:
    global _PREV_CPU_TIMES
    # Don't gate on Path.exists(): on Android/Termux stat("/proc/stat") can
    # raise PermissionError (Python 3.13 exists() only suppresses
    # FileNotFoundError). Just try to read and fall through on any OSError.
    try:
        line = Path("/proc/stat").read_text(encoding="utf-8").splitlines()[0]
        parts = [int(x) for x in line.split()[1:8]]
        idle = parts[3] + (parts[4] if len(parts) > 4 else 0)
        total = sum(parts)
        if _PREV_CPU_TIMES is not None:
            prev_idle, prev_total = _PREV_CPU_TIMES
            _PREV_CPU_TIMES = (idle, total)
            delta_total = total - prev_total
            delta_idle = idle - prev_idle
            if delta_total > 0:
                return round(((delta_total - delta_idle) / delta_total) * 100.0, 1)
            return None
        _PREV_CPU_TIMES = (idle, total)
    except Exception:
        # /proc/stat unavailable (e.g. Android): report "unknown" instead of
        # a loadavg estimate, which saturates at 100% under Termux/Android.
        return None

    # First successful sample only: no delta yet, estimate from load average.
    try:
        if hasattr(os, "getloadavg"):
            load1 = os.getloadavg()[0]
            cores = os.cpu_count() or 1
            return round(min(100.0, (load1 / cores) * 100.0), 1)
    except Exception:
        pass
    return None


def _read_linux_meminfo() -> tuple[int | None, int | None, float | None]:
    # Same as /proc/stat above: read directly, don't call exists() first.
    try:
        values: dict[str, int] = {}
        for line in Path("/proc/meminfo").read_text(encoding="utf-8").splitlines():
            if ":" not in line:
                continue
            k, v = line.split(":", 1)
            num_str = v.strip().split()[0]
            if num_str.isdigit():
                values[k.strip()] = int(num_str) * 1024
        total = values.get("MemTotal")
        avail = values.get("MemAvailable", values.get("MemFree"))
        if total and avail is not None:
            used = max(0, total - avail)
            pct = round((used / total) * 100.0, 1)
            return total, used, pct
    except Exception:
        pass
    return None, None, None


def get_system_metrics() -> SystemMetricsOut:
    cpu_pct = _read_linux_cpu_percent()
    ram_total, ram_used, ram_pct = _read_linux_meminfo()
    return SystemMetricsOut(
        uptime_seconds=get_uptime_seconds(),
        cpu_load_percent=cpu_pct,
        ram_total_bytes=ram_total,
        ram_used_bytes=ram_used,
        ram_used_percent=ram_pct,
        platform=f"{platform.system()} {platform.release()} ({platform.machine()})",
        python_version=platform.python_version(),
    )


def get_health(db: Session, settings: Settings, storage_mgr: StorageManager) -> HealthOut:
    db_ok = False
    try:
        db.execute(text("SELECT 1"))
        db_ok = True
    except Exception:
        db_ok = False

    internal_status = storage_mgr.get_volume_status("internal")
    sd_status = storage_mgr.get_volume_status("sd_card")
    overall = "healthy" if (db_ok and internal_status.mounted and internal_status.writable) else "degraded"

    return HealthOut(
        status=overall,
        app_name=settings.app_name,
        version="0.1.3",
        uptime_seconds=get_uptime_seconds(),
        database_ok=db_ok,
        internal_storage_ok=internal_status.mounted and internal_status.writable,
        sd_card_mounted=sd_status.mounted,
    )


def _volumes_with_pocketnode(db: Session, storage_mgr: StorageManager) -> list[VolumeStatusOut]:
    tracked = tracked_bytes_by_volume(db)
    volumes: list[VolumeStatusOut] = []
    for root in ("internal", "sd_card"):
        status = storage_mgr.get_volume_status(root)
        status.pocketnode_bytes = tracked.get(root, 0)
        volumes.append(VolumeStatusOut(**status.__dict__))
    return volumes


def get_storage_stats(db: Session, storage_mgr: StorageManager) -> StorageStatsOut:
    # Reconcile first so externally deleted/resized files stop inflating
    # usage; this is the screen admins trust for "how much space is used".
    if reconcile_file_sizes(db, storage_mgr):
        db.commit()

    volumes = _volumes_with_pocketnode(db, storage_mgr)

    users = db.scalars(select(User).order_by(User.username.asc())).all()
    usages = usage_for_all_users(db)
    empty = UserUsage()
    user_rows = [
        UserStorageUsageOut(
            user_id=u.id,
            username=u.username,
            display_name=u.display_name,
            role=u.role,
            quota_bytes=u.quota_bytes,
            used_bytes=usages.get(u.id, empty).active_bytes,
            file_count=usages.get(u.id, empty).active_count,
            trash_bytes=usages.get(u.id, empty).trash_bytes,
            trash_file_count=usages.get(u.id, empty).trash_count,
        )
        for u in users
    ]

    active_bytes = sum(u.active_bytes for u in usages.values())
    trash_bytes = sum(u.trash_bytes for u in usages.values())

    return StorageStatsOut(
        volumes=volumes,
        users=user_rows,
        active_bytes=active_bytes,
        total_tracked_bytes=active_bytes + trash_bytes,
        trash_bytes=trash_bytes,
    )


def get_admin_monitor(db: Session, storage_mgr: StorageManager) -> AdminMonitorOut:
    internal = storage_mgr.get_volume_status("internal")
    sd = storage_mgr.get_volume_status("sd_card")
    volumes = _volumes_with_pocketnode(db, storage_mgr)

    warnings: list[str] = []
    if internal.low_storage:
        warnings.append(f"Internal storage usage is high ({internal.used_percent}%).")
    if not internal.writable:
        warnings.append("Internal storage volume is not writable.")
    if sd.configured and not sd.mounted:
        warnings.append("Configured SD card is disconnected or offline.")
    elif sd.configured and sd.low_storage:
        warnings.append(f"SD card storage usage is high ({sd.used_percent}%).")

    active_users_count = db.scalar(select(func.count(User.id)).where(User.is_active.is_(True))) or 0
    total_users_count = db.scalar(select(func.count(User.id))) or 0
    authorized_devices_count = (
        db.scalar(
            select(func.count(Device.id)).where(Device.is_authorized.is_(True), Device.revoked_at.is_(None))
        )
        or 0
    )
    active_transfers_count = (
        db.scalar(select(func.count(Transfer.id)).where(Transfer.status.in_(["pending", "in_progress"]))) or 0
    )
    recent_logs = db.scalars(select(ActivityLog).order_by(ActivityLog.created_at.desc()).limit(15)).all()

    return AdminMonitorOut(
        server_status="running" if internal.mounted and internal.writable else "degraded",
        metrics=get_system_metrics(),
        volumes=volumes,
        active_users_count=int(active_users_count),
        total_users_count=int(total_users_count),
        authorized_devices_count=int(authorized_devices_count),
        active_transfers_count=int(active_transfers_count),
        recent_warnings=warnings,
        recent_activity=[AuditLogOut.model_validate(item) for item in recent_logs],
    )
