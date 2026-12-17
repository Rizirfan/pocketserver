from __future__ import annotations

from datetime import datetime, timezone

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.exceptions import ForbiddenError
from app.models.entities import FileRecord, Folder, Permission, Share, User

_LEVEL_RANK = {"read": 1, "write": 2, "admin": 3}


def _utc(dt: datetime | None) -> datetime | None:
    if dt is None:
        return None
    return dt if dt.tzinfo is not None else dt.replace(tzinfo=timezone.utc)


def _meets(granted: str, required: str) -> bool:
    return _LEVEL_RANK.get(granted, 0) >= _LEVEL_RANK.get(required, 1)


def get_folder_access_level(db: Session, user: User, folder: Folder) -> str | None:
    if folder.owner_id == user.id:
        return "admin"

    now = datetime.now(timezone.utc)
    best: str | None = None
    current: Folder | None = folder
    depth = 0

    while current is not None and depth < 32:
        perm = db.scalar(
            select(Permission).where(
                Permission.user_id == user.id,
                Permission.target_type == "folder",
                Permission.target_id == current.id,
            )
        )
        if perm and (best is None or _LEVEL_RANK[perm.permission_level] > _LEVEL_RANK[best]):
            best = perm.permission_level

        share = db.scalar(
            select(Share).where(
                Share.item_type == "folder",
                Share.item_id == current.id,
                Share.shared_with_user_id == user.id,
                Share.revoked_at.is_(None),
            )
        )
        if share:
            exp = _utc(share.expires_at)
            if exp is None or exp > now:
                if best is None or _LEVEL_RANK[share.permission] > _LEVEL_RANK[best]:
                    best = share.permission

        if current.parent_id is None:
            break
        current = db.get(Folder, current.parent_id)
        depth += 1

    return best


def get_file_access_level(db: Session, user: User, file_rec: FileRecord) -> str | None:
    if file_rec.owner_id == user.id:
        return "admin"

    now = datetime.now(timezone.utc)
    best: str | None = None

    perm = db.scalar(
        select(Permission).where(
            Permission.user_id == user.id,
            Permission.target_type == "file",
            Permission.target_id == file_rec.id,
        )
    )
    if perm:
        best = perm.permission_level

    share = db.scalar(
        select(Share).where(
            Share.item_type == "file",
            Share.item_id == file_rec.id,
            Share.shared_with_user_id == user.id,
            Share.revoked_at.is_(None),
        )
    )
    if share:
        exp = _utc(share.expires_at)
        if exp is None or exp > now:
            if best is None or _LEVEL_RANK[share.permission] > _LEVEL_RANK[best]:
                best = share.permission

    if file_rec.folder_id:
        folder = db.get(Folder, file_rec.folder_id)
        if folder and not folder.is_trashed:
            folder_level = get_folder_access_level(db, user, folder)
            if folder_level and (best is None or _LEVEL_RANK[folder_level] > _LEVEL_RANK[best]):
                best = folder_level

    return best


def assert_folder_access(db: Session, user: User, folder: Folder, required: str = "read") -> str:
    level = get_folder_access_level(db, user, folder)
    if not level or not _meets(level, required):
        raise ForbiddenError("You do not have permission for this folder", code="FOLDER_FORBIDDEN")
    return level


def assert_file_access(db: Session, user: User, file_rec: FileRecord, required: str = "read") -> str:
    level = get_file_access_level(db, user, file_rec)
    if not level or not _meets(level, required):
        raise ForbiddenError("You do not have permission for this file", code="FILE_FORBIDDEN")
    return level
