from __future__ import annotations

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models.entities import ActivityLog, FileRecord, Share, User

# Audit actions that become user-facing notifications. This is the same set
# the embedded Kotlin server reports, so both deployments behave alike.
RELEVANT_ACTIONS = {
    "file.upload",
    "file.upload_chunked",
    "file.copy",
    "file.update",
    "file.trash",
    "file.restore",
    "file.delete_permanent",
    "folder.create",
    "folder.update",
    "folder.trash",
    "share.create",
    "share.revoke",
}

TITLES = {
    "file.upload": "File uploaded",
    "file.upload_chunked": "File uploaded",
    "file.copy": "File copied",
    "file.update": "File updated",
    "file.trash": "Moved to trash",
    "file.restore": "File restored",
    "file.delete_permanent": "Deleted permanently",
    "folder.create": "Folder created",
    "folder.update": "Folder updated",
    "folder.trash": "Folder moved to trash",
    "share.create": "New share",
    "share.revoke": "Share revoked",
}


def _is_visible(db: Session, user: User, entry: ActivityLog, shared_item_ids: set[str], shared_folder_ids: set[str]) -> bool:
    if entry.user_id == user.id:
        return True
    if user.role in ("owner", "admin"):
        return True
    if entry.action in ("share.create", "share.revoke") and entry.target_id in shared_item_ids:
        return True
    if entry.target_type == "file" and entry.target_id:
        if entry.target_id in shared_item_ids:
            return True
        record = db.get(FileRecord, entry.target_id)
        if record is not None and (record.owner_id == user.id or record.folder_id in shared_folder_ids):
            return True
    if entry.target_type == "folder" and entry.target_id in shared_item_ids:
        return True
    return False


def list_notifications(db: Session, user: User, limit: int = 30) -> list[dict]:
    """Recent server activity relevant to this user, newest first.

    Includes the user's own actions plus events from other users affecting
    files/folders shared with them (and, for owner/admin, all server
    activity). Clients poll this and turn new entries into notifications
    and auto-refreshes.
    """
    shares = db.scalars(select(Share).where(Share.shared_with_user_id == user.id)).all()
    shared_item_ids = {s.item_id for s in shares}
    shared_folder_ids = {s.item_id for s in shares if s.item_type == "folder"}

    entries = db.scalars(
        select(ActivityLog)
        .where(ActivityLog.action.in_(RELEVANT_ACTIONS))
        .order_by(ActivityLog.created_at.desc())
        .limit(200)
    ).all()

    out: list[dict] = []
    for entry in entries:
        if not _is_visible(db, user, entry, shared_item_ids, shared_folder_ids):
            continue
        title = TITLES.get(entry.action, entry.action)
        out.append(
            {
                "id": entry.id,
                "action": entry.action,
                "title": title,
                "message": entry.detail or title,
                "target_type": entry.target_type,
                "target_id": entry.target_id,
                "actor_id": entry.user_id,
                "created_at": entry.created_at,
            }
        )
        if len(out) >= limit:
            break
    return out
