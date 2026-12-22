from __future__ import annotations

from dataclasses import dataclass

from sqlalchemy import case, func, select
from sqlalchemy.orm import Session

from app.models.entities import FileRecord, User
from app.schemas.auth import UserSummary
from app.storage.manager import StorageManager


@dataclass(frozen=True)
class UserUsage:
    """Live storage usage derived from file metadata (never a stale counter).

    ``active_*`` counts non-trashed files and is what counts against the
    user's quota. ``trash_*`` files still occupy disk until permanently
    deleted, so they are reported separately instead of being silently
    included in (or excluded from) the headline number.
    """

    active_bytes: int = 0
    trash_bytes: int = 0
    active_count: int = 0
    trash_count: int = 0

    @property
    def total_bytes(self) -> int:
        return self.active_bytes + self.trash_bytes


def usage_for_user(db: Session, user_id: str) -> UserUsage:
    row = db.execute(
        select(
            func.coalesce(func.sum(case((FileRecord.is_trashed.is_(False), FileRecord.size_bytes), else_=0)), 0),
            func.coalesce(func.sum(case((FileRecord.is_trashed.is_(True), FileRecord.size_bytes), else_=0)), 0),
            func.coalesce(func.sum(case((FileRecord.is_trashed.is_(False), 1), else_=0)), 0),
            func.coalesce(func.sum(case((FileRecord.is_trashed.is_(True), 1), else_=0)), 0),
        ).where(FileRecord.owner_id == user_id)
    ).one()
    return UserUsage(int(row[0]), int(row[1]), int(row[2]), int(row[3]))


def usage_for_all_users(db: Session) -> dict[str, UserUsage]:
    rows = db.execute(
        select(
            FileRecord.owner_id,
            func.coalesce(func.sum(case((FileRecord.is_trashed.is_(False), FileRecord.size_bytes), else_=0)), 0),
            func.coalesce(func.sum(case((FileRecord.is_trashed.is_(True), FileRecord.size_bytes), else_=0)), 0),
            func.coalesce(func.sum(case((FileRecord.is_trashed.is_(False), 1), else_=0)), 0),
            func.coalesce(func.sum(case((FileRecord.is_trashed.is_(True), 1), else_=0)), 0),
        ).group_by(FileRecord.owner_id)
    ).all()
    return {r[0]: UserUsage(int(r[1]), int(r[2]), int(r[3]), int(r[4])) for r in rows}


def tracked_bytes_by_volume(db: Session) -> dict[str, int]:
    """Active + trashed bytes per storage root (real PocketNode footprint)."""
    rows = db.execute(
        select(FileRecord.storage_root, func.coalesce(func.sum(FileRecord.size_bytes), 0)).group_by(
            FileRecord.storage_root
        )
    ).all()
    return {r[0]: int(r[1]) for r in rows}


def repair_cached_used_bytes(db: Session, user: User, usage: UserUsage | None = None) -> bool:
    """Keep the legacy ``users.used_bytes`` column equal to live active bytes.

    The column is no longer authoritative (all reads derive live values);
    this exists so anything still reading the column converges instead of
    drifting forever. Flushes only — the caller owns the transaction.
    Returns True when the cached value had drifted.
    """
    live = usage.active_bytes if usage is not None else usage_for_user(db, user.id).active_bytes
    if user.used_bytes != live:
        user.used_bytes = live
        db.flush()
        return True
    return False


def user_summary(db: Session, user: User) -> UserSummary:
    usage = usage_for_user(db, user.id)
    repair_cached_used_bytes(db, user, usage)
    return UserSummary(
        id=user.id,
        username=user.username,
        display_name=user.display_name,
        email=user.email,
        role=user.role,
        is_active=user.is_active,
        quota_bytes=user.quota_bytes,
        used_bytes=usage.active_bytes,
        trash_bytes=usage.trash_bytes,
    )


def reconcile_file_sizes(db: Session, storage_mgr: StorageManager) -> int:
    """Sync tracked sizes with the bytes actually on disk.

    Files deleted or resized outside PocketNode (phone file manager, the
    Agent root browser, a replaced SD card) otherwise leave ghost rows
    inflating usage forever. Rows whose physical file is gone are removed;
    rows whose size changed are corrected. Returns the correction count.
    Caller commits.
    """
    corrections = 0
    records = db.scalars(select(FileRecord)).all()
    for rec in records:
        try:
            path = storage_mgr.resolve_rel_path(rec.storage_root, rec.storage_rel_path)
            actual = path.stat().st_size if path.is_file() else None
        except Exception:
            actual = None
        if actual is None:
            db.delete(rec)
            corrections += 1
        elif actual != rec.size_bytes:
            rec.size_bytes = actual
            corrections += 1
    if corrections:
        db.flush()
    return corrections
