from __future__ import annotations

import mimetypes
from datetime import datetime, timezone
from pathlib import Path
from typing import BinaryIO

from sqlalchemy import func, or_, select
from sqlalchemy.orm import Session

from app.core.config import Settings
from app.core.exceptions import ConflictError, ForbiddenError, NotFoundError, QuotaExceededError, ValidationError
from app.models.entities import FileRecord, Folder, Transfer, User, new_uuid
from app.schemas.files import BreadcrumbItem, DirectoryListingOut, FileOut, FolderOut
from app.services.audit_service import log_event
from app.services.permission_service import assert_file_access, assert_folder_access
from app.services.usage_service import usage_for_user
from app.storage.manager import StorageManager, sanitize_filename, split_filename


def _remaining_quota_bytes(db: Session, user: User) -> int | None:
    # Live value, not the cached counter: the counter drifts (trash, root
    # deletions, external edits), which made quotas and usage bars wrong.
    if user.quota_bytes <= 0:
        return None
    return max(0, user.quota_bytes - usage_for_user(db, user.id).active_bytes)


def _check_quota(db: Session, user: User, incoming_bytes: int) -> None:
    remaining = _remaining_quota_bytes(db, user)
    if remaining is not None and incoming_bytes > remaining:
        raise QuotaExceededError(
            f"Upload of {incoming_bytes} bytes exceeds remaining quota ({remaining} bytes)",
            code="QUOTA_EXCEEDED",
        )


def _resolve_unique_file_name(db: Session, owner_id: str, folder_id: str | None, safe_name: str) -> str:
    existing_names = set(
        db.scalars(
            select(FileRecord.name).where(
                FileRecord.owner_id == owner_id,
                FileRecord.folder_id == folder_id,
                FileRecord.is_trashed.is_(False),
            )
        ).all()
    )
    if safe_name not in existing_names:
        return safe_name

    stem, ext = split_filename(safe_name)
    idx = 1
    while True:
        candidate = f"{stem} ({idx}){ext}"
        if candidate not in existing_names:
            return candidate
        idx += 1


def _guess_mime(filename: str, provided_mime: str | None = None) -> str:
    if provided_mime and provided_mime != "application/octet-stream":
        return provided_mime
    guessed, _ = mimetypes.guess_type(filename)
    return guessed or "application/octet-stream"


def _build_breadcrumbs(db: Session, folder: Folder | None) -> list[BreadcrumbItem]:
    crumbs: list[BreadcrumbItem] = []
    cur = folder
    depth = 0
    while cur is not None and depth < 32:
        crumbs.append(BreadcrumbItem(id=cur.id, name=cur.name))
        cur = db.get(Folder, cur.parent_id) if cur.parent_id else None
        depth += 1
    crumbs.append(BreadcrumbItem(id=None, name="Home"))
    crumbs.reverse()
    return crumbs


def list_directory(
    db: Session,
    *,
    user: User,
    folder_id: str | None,
    sort_by: str = "name",
    sort_order: str = "asc",
) -> DirectoryListingOut:
    current_folder: Folder | None = None
    if folder_id is not None:
        current_folder = db.get(Folder, folder_id)
        if current_folder is None or current_folder.is_trashed:
            raise NotFoundError("Folder not found", code="FOLDER_NOT_FOUND")
        assert_folder_access(db, user, current_folder, "read")

    if current_folder is None:
        folder_stmt = select(Folder).where(
            Folder.owner_id == user.id,
            Folder.parent_id.is_(None),
            Folder.is_trashed.is_(False),
        )
        file_stmt = select(FileRecord).where(
            FileRecord.owner_id == user.id,
            FileRecord.folder_id.is_(None),
            FileRecord.is_trashed.is_(False),
        )
    else:
        folder_stmt = select(Folder).where(
            Folder.parent_id == current_folder.id,
            Folder.is_trashed.is_(False),
        )
        file_stmt = select(FileRecord).where(
            FileRecord.folder_id == current_folder.id,
            FileRecord.is_trashed.is_(False),
        )

    desc = sort_order.lower() == "desc"
    if sort_by == "updated_at":
        folder_order = Folder.updated_at.desc() if desc else Folder.updated_at.asc()
        file_order = FileRecord.updated_at.desc() if desc else FileRecord.updated_at.asc()
    elif sort_by == "size":
        folder_order = Folder.name.asc()
        file_order = FileRecord.size_bytes.desc() if desc else FileRecord.size_bytes.asc()
    else:
        folder_order = func.lower(Folder.name).desc() if desc else func.lower(Folder.name).asc()
        file_order = func.lower(FileRecord.name).desc() if desc else func.lower(FileRecord.name).asc()

    folders = db.scalars(folder_stmt.order_by(folder_order)).all()
    files = db.scalars(file_stmt.order_by(file_order)).all()

    return DirectoryListingOut(
        folder=FolderOut.model_validate(current_folder) if current_folder else None,
        breadcrumbs=_build_breadcrumbs(db, current_folder),
        folders=[FolderOut.model_validate(f) for f in folders],
        files=[FileOut.model_validate(f) for f in files],
    )


def create_folder(
    db: Session,
    *,
    user: User,
    name: str,
    parent_id: str | None,
    storage_root: str,
    storage_mgr: StorageManager,
    ip_address: str | None,
) -> Folder:
    safe_name = sanitize_filename(name)
    storage_mgr.get_volume_root(storage_root)

    target_owner_id = user.id
    if parent_id is not None:
        parent = db.get(Folder, parent_id)
        if parent is None or parent.is_trashed:
            raise NotFoundError("Parent folder not found", code="FOLDER_NOT_FOUND")
        assert_folder_access(db, user, parent, "write")
        target_owner_id = parent.owner_id
        storage_root = parent.storage_root

    existing = db.scalar(
        select(Folder).where(
            Folder.owner_id == target_owner_id,
            Folder.parent_id == parent_id,
            Folder.name == safe_name,
            Folder.is_trashed.is_(False),
        )
    )
    if existing is not None:
        raise ConflictError("A folder with this name already exists here", code="FOLDER_EXISTS")

    folder = Folder(
        owner_id=target_owner_id,
        parent_id=parent_id,
        name=safe_name,
        storage_root=storage_root,
    )
    db.add(folder)
    db.flush()
    log_event(
        db,
        action="folder.create",
        user_id=user.id,
        target_type="folder",
        target_id=folder.id,
        detail=f"Created folder '{safe_name}'",
        ip_address=ip_address,
    )
    db.commit()
    db.refresh(folder)
    return folder


def update_folder(
    db: Session,
    *,
    user: User,
    folder_id: str,
    name: str | None,
    parent_id: str | None,
    move_parent_provided: bool,
    ip_address: str | None,
) -> Folder:
    folder = db.get(Folder, folder_id)
    if folder is None or folder.is_trashed:
        raise NotFoundError("Folder not found", code="FOLDER_NOT_FOUND")
    assert_folder_access(db, user, folder, "write")

    if name is not None:
        safe_name = sanitize_filename(name)
        dup = db.scalar(
            select(Folder).where(
                Folder.owner_id == folder.owner_id,
                Folder.parent_id == folder.parent_id,
                Folder.name == safe_name,
                Folder.id != folder.id,
                Folder.is_trashed.is_(False),
            )
        )
        if dup is not None:
            raise ConflictError("A folder with this name already exists", code="FOLDER_EXISTS")
        folder.name = safe_name

    if move_parent_provided:
        if parent_id == folder.id:
            raise ValidationError("Cannot move a folder into itself", code="INVALID_MOVE")
        if parent_id is not None:
            target_parent = db.get(Folder, parent_id)
            if target_parent is None or target_parent.is_trashed:
                raise NotFoundError("Target folder not found", code="FOLDER_NOT_FOUND")
            assert_folder_access(db, user, target_parent, "write")
            # Prevent cycle
            cur = target_parent
            depth = 0
            while cur is not None and depth < 32:
                if cur.id == folder.id:
                    raise ValidationError("Cannot move a folder into its descendant", code="INVALID_MOVE")
                cur = db.get(Folder, cur.parent_id) if cur.parent_id else None
                depth += 1
        folder.parent_id = parent_id

    log_event(
        db,
        action="folder.update",
        user_id=user.id,
        target_type="folder",
        target_id=folder.id,
        detail=f"Updated folder '{folder.name}'",
        ip_address=ip_address,
    )
    db.commit()
    db.refresh(folder)
    return folder


def upload_file_direct(
    db: Session,
    *,
    user: User,
    device_id: str | None,
    raw_filename: str,
    stream: BinaryIO,
    mime_type: str | None,
    folder_id: str | None,
    storage_root: str,
    storage_mgr: StorageManager,
    ip_address: str | None,
) -> FileRecord:
    safe_name = sanitize_filename(raw_filename)
    if folder_id is not None:
        folder = db.get(Folder, folder_id)
        if folder is None or folder.is_trashed:
            raise NotFoundError("Destination folder not found", code="FOLDER_NOT_FOUND")
        assert_folder_access(db, user, folder, "write")
        storage_root = folder.storage_root

    storage_mgr.get_volume_root(storage_root)
    remaining = _remaining_quota_bytes(db, user)
    if remaining is not None and remaining <= 0:
        raise QuotaExceededError("Storage quota exceeded", code="QUOTA_EXCEEDED")

    transfer_id = new_uuid()
    file_id = new_uuid()
    temp_rel = storage_mgr.create_temp_rel_path(transfer_id, storage_root=storage_root)

    try:
        size_bytes, _ = storage_mgr.write_stream_to_temp(
            stream=stream,
            storage_root=storage_root,
            temp_rel_path=temp_rel,
            max_bytes=remaining,
        )
    except ValueError as exc:
        if "QUOTA_OR_LIMIT_EXCEEDED" in str(exc):
            raise QuotaExceededError("Upload exceeds user storage quota", code="QUOTA_EXCEEDED") from exc
        raise

    final_name = _resolve_unique_file_name(db, user.id, folder_id, safe_name)
    rel_path, final_size, sha256 = storage_mgr.finalize_upload(
        storage_root=storage_root,
        temp_rel_path=temp_rel,
        user_id=user.id,
        file_id=file_id,
        safe_filename=final_name,
    )

    resolved_mime = _guess_mime(final_name, mime_type)
    file_rec = FileRecord(
        id=file_id,
        owner_id=user.id,
        folder_id=folder_id,
        name=final_name,
        storage_root=storage_root,
        storage_rel_path=rel_path,
        size_bytes=final_size,
        mime_type=resolved_mime,
        sha256=sha256,
    )
    db.add(file_rec)

    transfer = Transfer(
        id=transfer_id,
        user_id=user.id,
        device_id=device_id,
        folder_id=folder_id,
        file_id=file_id,
        direction="upload",
        filename=final_name,
        storage_root=storage_root,
        mime_type=resolved_mime,
        total_bytes=final_size,
        transferred_bytes=final_size,
        status="completed",
    )
    db.add(transfer)

    log_event(
        db,
        action="file.upload",
        user_id=user.id,
        device_id=device_id,
        target_type="file",
        target_id=file_id,
        detail=f"Uploaded '{final_name}' ({final_size} bytes)",
        ip_address=ip_address,
    )
    db.commit()
    db.refresh(file_rec)
    return file_rec


def init_chunked_upload(
    db: Session,
    *,
    user: User,
    device_id: str | None,
    filename: str,
    total_bytes: int,
    folder_id: str | None,
    storage_root: str,
    mime_type: str,
    sha256_expected: str | None,
    chunk_size: int,
    storage_mgr: StorageManager,
) -> Transfer:
    safe_name = sanitize_filename(filename)
    if folder_id is not None:
        folder = db.get(Folder, folder_id)
        if folder is None or folder.is_trashed:
            raise NotFoundError("Destination folder not found", code="FOLDER_NOT_FOUND")
        assert_folder_access(db, user, folder, "write")
        storage_root = folder.storage_root

    _check_quota(db, user, total_bytes)
    storage_mgr.get_volume_root(storage_root)

    transfer_id = new_uuid()
    temp_rel = storage_mgr.create_temp_rel_path(transfer_id, storage_root=storage_root)
    transfer = Transfer(
        id=transfer_id,
        user_id=user.id,
        device_id=device_id,
        folder_id=folder_id,
        direction="upload",
        filename=safe_name,
        storage_root=storage_root,
        mime_type=_guess_mime(safe_name, mime_type),
        total_bytes=total_bytes,
        transferred_bytes=0,
        chunk_size=chunk_size,
        status="in_progress",
        temp_rel_path=temp_rel,
        sha256_expected=sha256_expected.lower() if sha256_expected else None,
    )
    db.add(transfer)
    db.commit()
    db.refresh(transfer)
    return transfer


def write_upload_chunk(
    db: Session,
    *,
    user: User,
    transfer_id: str,
    offset: int,
    chunk_data: bytes,
    storage_mgr: StorageManager,
) -> Transfer:
    transfer = db.get(Transfer, transfer_id)
    if transfer is None or transfer.user_id != user.id:
        raise NotFoundError("Transfer not found", code="TRANSFER_NOT_FOUND")
    if transfer.status not in ("in_progress", "paused", "pending"):
        raise ValidationError(f"Cannot upload chunk in state '{transfer.status}'", code="INVALID_TRANSFER_STATE")
    if not transfer.temp_rel_path:
        raise ValidationError("Temporary upload path missing", code="TEMP_NOT_FOUND")

    remaining = _remaining_quota_bytes(db, user)
    max_allowed = transfer.total_bytes
    if remaining is not None:
        max_allowed = min(max_allowed, remaining)

    new_size = storage_mgr.write_chunk_to_temp(
        storage_root=transfer.storage_root,
        temp_rel_path=transfer.temp_rel_path,
        offset=offset,
        data=chunk_data,
        max_total_bytes=max_allowed,
    )
    transfer.transferred_bytes = max(transfer.transferred_bytes, offset + len(chunk_data), new_size)
    transfer.status = "in_progress"
    db.commit()
    db.refresh(transfer)
    return transfer


def complete_chunked_upload(
    db: Session,
    *,
    user: User,
    device_id: str | None,
    transfer_id: str,
    storage_mgr: StorageManager,
    ip_address: str | None,
) -> FileRecord:
    transfer = db.get(Transfer, transfer_id)
    if transfer is None or transfer.user_id != user.id:
        raise NotFoundError("Transfer not found", code="TRANSFER_NOT_FOUND")
    if transfer.status == "completed" and transfer.file_id:
        existing = db.get(FileRecord, transfer.file_id)
        if existing:
            return existing
    if transfer.status not in ("in_progress", "paused"):
        raise ValidationError(f"Transfer cannot be completed from state '{transfer.status}'", code="INVALID_TRANSFER_STATE")
    if not transfer.temp_rel_path:
        raise ValidationError("Temporary upload file missing", code="TEMP_NOT_FOUND")

    temp_path = storage_mgr.resolve_rel_path(transfer.storage_root, transfer.temp_rel_path)
    if not temp_path.exists():
        transfer.status = "failed"
        transfer.error_message = "Temporary file missing"
        db.commit()
        raise ValidationError("Temporary upload file missing on disk", code="TEMP_NOT_FOUND")

    actual_size = temp_path.stat().st_size
    if actual_size != transfer.total_bytes:
        raise ValidationError(
            f"Incomplete upload: received {actual_size} of {transfer.total_bytes} bytes",
            code="INCOMPLETE_UPLOAD",
        )

    _check_quota(db, user, actual_size)
    actual_sha256 = storage_mgr.compute_sha256(temp_path)
    if transfer.sha256_expected and actual_sha256 != transfer.sha256_expected:
        transfer.status = "failed"
        transfer.error_message = "SHA-256 checksum mismatch"
        db.commit()
        raise ValidationError("File integrity verification failed (SHA-256 mismatch)", code="CHECKSUM_MISMATCH")

    file_id = new_uuid()
    final_name = _resolve_unique_file_name(db, user.id, transfer.folder_id, transfer.filename)
    rel_path, final_size, sha256 = storage_mgr.finalize_upload(
        storage_root=transfer.storage_root,
        temp_rel_path=transfer.temp_rel_path,
        user_id=user.id,
        file_id=file_id,
        safe_filename=final_name,
    )

    file_rec = FileRecord(
        id=file_id,
        owner_id=user.id,
        folder_id=transfer.folder_id,
        name=final_name,
        storage_root=transfer.storage_root,
        storage_rel_path=rel_path,
        size_bytes=final_size,
        mime_type=transfer.mime_type,
        sha256=sha256,
    )
    db.add(file_rec)
    transfer.file_id = file_id
    transfer.transferred_bytes = final_size
    transfer.status = "completed"
    transfer.temp_rel_path = None

    log_event(
        db,
        action="file.upload_chunked",
        user_id=user.id,
        device_id=device_id,
        target_type="file",
        target_id=file_id,
        detail=f"Completed chunked upload '{final_name}' ({final_size} bytes)",
        ip_address=ip_address,
    )
    db.commit()
    db.refresh(file_rec)
    return file_rec


def get_authorized_file(
    db: Session,
    *,
    user: User,
    file_id: str,
    required_level: str = "read",
    allow_trashed: bool = False,
) -> FileRecord:
    file_rec = db.get(FileRecord, file_id)
    if file_rec is None:
        raise NotFoundError("File not found", code="FILE_NOT_FOUND")
    if file_rec.is_trashed and not allow_trashed:
        raise NotFoundError("File is in trash", code="FILE_TRASHED")
    assert_file_access(db, user, file_rec, required_level)
    return file_rec


def resolve_physical_file_for_download(
    db: Session,
    *,
    user: User,
    file_id: str,
    storage_mgr: StorageManager,
) -> tuple[FileRecord, Path]:
    file_rec = get_authorized_file(db, user=user, file_id=file_id, required_level="read")
    path = storage_mgr.resolve_rel_path(file_rec.storage_root, file_rec.storage_rel_path)
    if not path.exists() or not path.is_file():
        raise NotFoundError("Physical file missing from storage volume", code="PHYSICAL_FILE_MISSING")
    file_rec.last_accessed_at = datetime.now(timezone.utc)
    db.commit()
    return file_rec, path


def update_file_metadata(
    db: Session,
    *,
    user: User,
    file_id: str,
    name: str | None,
    folder_id: str | None,
    move_folder_provided: bool,
    is_starred: bool | None,
    ip_address: str | None,
) -> FileRecord:
    file_rec = get_authorized_file(db, user=user, file_id=file_id, required_level="write")
    if name is not None:
        safe_name = sanitize_filename(name)
        file_rec.name = _resolve_unique_file_name(db, file_rec.owner_id, file_rec.folder_id, safe_name)
    if move_folder_provided:
        if folder_id is not None:
            dest_folder = db.get(Folder, folder_id)
            if dest_folder is None or dest_folder.is_trashed:
                raise NotFoundError("Destination folder not found", code="FOLDER_NOT_FOUND")
            assert_folder_access(db, user, dest_folder, "write")
        file_rec.folder_id = folder_id
        file_rec.name = _resolve_unique_file_name(db, file_rec.owner_id, folder_id, file_rec.name)
    if is_starred is not None:
        file_rec.is_starred = is_starred

    log_event(
        db,
        action="file.update",
        user_id=user.id,
        target_type="file",
        target_id=file_rec.id,
        detail=f"Updated '{file_rec.name}'",
        ip_address=ip_address,
    )
    db.commit()
    db.refresh(file_rec)
    return file_rec


def copy_file(
    db: Session,
    *,
    user: User,
    file_id: str,
    target_folder_id: str | None,
    new_name: str | None,
    storage_mgr: StorageManager,
    ip_address: str | None,
) -> FileRecord:
    src = get_authorized_file(db, user=user, file_id=file_id, required_level="read")
    _check_quota(db, user, src.size_bytes)

    target_storage_root = src.storage_root
    if target_folder_id is not None:
        dest_folder = db.get(Folder, target_folder_id)
        if dest_folder is None or dest_folder.is_trashed:
            raise NotFoundError("Destination folder not found", code="FOLDER_NOT_FOUND")
        assert_folder_access(db, user, dest_folder, "write")
        target_storage_root = dest_folder.storage_root

    base_name = sanitize_filename(new_name) if new_name else src.name
    final_name = _resolve_unique_file_name(db, user.id, target_folder_id, base_name)
    new_file_id = new_uuid()
    rel_path, size_bytes, sha256 = storage_mgr.copy_physical_file(
        storage_root=src.storage_root,
        src_rel_path=src.storage_rel_path,
        dest_user_id=user.id,
        new_file_id=new_file_id,
        safe_filename=final_name,
    )

    copied = FileRecord(
        id=new_file_id,
        owner_id=user.id,
        folder_id=target_folder_id,
        name=final_name,
        storage_root=target_storage_root,
        storage_rel_path=rel_path,
        size_bytes=size_bytes,
        mime_type=src.mime_type,
        sha256=sha256,
    )
    db.add(copied)
    log_event(
        db,
        action="file.copy",
        user_id=user.id,
        target_type="file",
        target_id=copied.id,
        detail=f"Copied '{src.name}' -> '{final_name}'",
        ip_address=ip_address,
    )
    db.commit()
    db.refresh(copied)
    return copied


def trash_file(
    db: Session,
    *,
    user: User,
    file_id: str,
    storage_mgr: StorageManager,
    ip_address: str | None,
) -> FileRecord:
    file_rec = get_authorized_file(db, user=user, file_id=file_id, required_level="write")
    if file_rec.owner_id != user.id and user.role not in ("owner", "admin"):
        raise ForbiddenError("Only the owner can delete this file", code="DELETE_FORBIDDEN")

    trash_rel = storage_mgr.move_to_trash(
        storage_root=file_rec.storage_root,
        current_rel_path=file_rec.storage_rel_path,
        user_id=file_rec.owner_id,
        file_id=file_rec.id,
        safe_filename=file_rec.name,
    )
    file_rec.trashed_from_folder_id = file_rec.folder_id
    file_rec.folder_id = None
    file_rec.storage_rel_path = trash_rel
    file_rec.is_trashed = True
    file_rec.trashed_at = datetime.now(timezone.utc)

    log_event(
        db,
        action="file.trash",
        user_id=user.id,
        target_type="file",
        target_id=file_rec.id,
        detail=f"Moved '{file_rec.name}' to recycle bin",
        ip_address=ip_address,
    )
    db.commit()
    db.refresh(file_rec)
    return file_rec


def restore_file(
    db: Session,
    *,
    user: User,
    file_id: str,
    storage_mgr: StorageManager,
    ip_address: str | None,
) -> FileRecord:
    file_rec = get_authorized_file(db, user=user, file_id=file_id, required_level="write", allow_trashed=True)
    if not file_rec.is_trashed:
        return file_rec

    target_folder_id = file_rec.trashed_from_folder_id
    if target_folder_id:
        parent = db.get(Folder, target_folder_id)
        if parent is None or parent.is_trashed:
            target_folder_id = None

    restored_name = _resolve_unique_file_name(db, file_rec.owner_id, target_folder_id, file_rec.name)
    restored_rel = storage_mgr.restore_from_trash(
        storage_root=file_rec.storage_root,
        trash_rel_path=file_rec.storage_rel_path,
        user_id=file_rec.owner_id,
        file_id=file_rec.id,
        safe_filename=restored_name,
    )
    file_rec.name = restored_name
    file_rec.folder_id = target_folder_id
    file_rec.storage_rel_path = restored_rel
    file_rec.is_trashed = False
    file_rec.trashed_at = None
    file_rec.trashed_from_folder_id = None

    log_event(
        db,
        action="file.restore",
        user_id=user.id,
        target_type="file",
        target_id=file_rec.id,
        detail=f"Restored '{file_rec.name}' from recycle bin",
        ip_address=ip_address,
    )
    db.commit()
    db.refresh(file_rec)
    return file_rec


def permanently_delete_file(
    db: Session,
    *,
    user: User,
    file_id: str,
    storage_mgr: StorageManager,
    ip_address: str | None,
) -> None:
    file_rec = get_authorized_file(db, user=user, file_id=file_id, required_level="write", allow_trashed=True)
    if file_rec.owner_id != user.id and user.role not in ("owner", "admin"):
        raise ForbiddenError("Only the owner can permanently delete this file", code="DELETE_FORBIDDEN")

    storage_mgr.delete_physical_file(file_rec.storage_root, file_rec.storage_rel_path)

    log_event(
        db,
        action="file.delete_permanent",
        user_id=user.id,
        target_type="file",
        target_id=file_rec.id,
        detail=f"Permanently deleted '{file_rec.name}' ({file_rec.size_bytes} bytes)",
        ip_address=ip_address,
    )
    db.delete(file_rec)
    db.commit()


def trash_folder(
    db: Session,
    *,
    user: User,
    folder_id: str,
    storage_mgr: StorageManager,
    ip_address: str | None,
) -> None:
    folder = db.get(Folder, folder_id)
    if folder is None or folder.is_trashed:
        raise NotFoundError("Folder not found", code="FOLDER_NOT_FOUND")
    assert_folder_access(db, user, folder, "write")
    if folder.owner_id != user.id and user.role not in ("owner", "admin"):
        raise ForbiddenError("Only the owner can delete this folder", code="DELETE_FORBIDDEN")

    now = datetime.now(timezone.utc)
    # Recursively trash child files and subfolders
    queue = [folder]
    while queue:
        cur = queue.pop(0)
        cur.is_trashed = True
        cur.trashed_at = now
        child_files = db.scalars(
            select(FileRecord).where(FileRecord.folder_id == cur.id, FileRecord.is_trashed.is_(False))
        ).all()
        for f in child_files:
            trash_rel = storage_mgr.move_to_trash(
                storage_root=f.storage_root,
                current_rel_path=f.storage_rel_path,
                user_id=f.owner_id,
                file_id=f.id,
                safe_filename=f.name,
            )
            f.trashed_from_folder_id = f.folder_id
            f.folder_id = None
            f.storage_rel_path = trash_rel
            f.is_trashed = True
            f.trashed_at = now
        child_folders = db.scalars(
            select(Folder).where(Folder.parent_id == cur.id, Folder.is_trashed.is_(False))
        ).all()
        queue.extend(child_folders)

    log_event(
        db,
        action="folder.trash",
        user_id=user.id,
        target_type="folder",
        target_id=folder.id,
        detail=f"Moved folder '{folder.name}' to recycle bin",
        ip_address=ip_address,
    )
    db.commit()


def search_items(db: Session, *, user: User, query: str, limit: int = 50) -> tuple[list[Folder], list[FileRecord]]:
    q = f"%{query.strip()}%"
    folders = db.scalars(
        select(Folder)
        .where(
            Folder.owner_id == user.id,
            Folder.is_trashed.is_(False),
            Folder.name.ilike(q),
        )
        .order_by(func.lower(Folder.name))
        .limit(limit)
    ).all()
    files = db.scalars(
        select(FileRecord)
        .where(
            FileRecord.owner_id == user.id,
            FileRecord.is_trashed.is_(False),
            FileRecord.name.ilike(q),
        )
        .order_by(FileRecord.updated_at.desc())
        .limit(limit)
    ).all()
    return list(folders), list(files)


def list_recent_files(db: Session, *, user: User, mode: str = "all", limit: int = 40) -> list[FileRecord]:
    stmt = select(FileRecord).where(FileRecord.owner_id == user.id, FileRecord.is_trashed.is_(False))
    if mode == "opened":
        stmt = stmt.where(FileRecord.last_accessed_at.is_not(None)).order_by(FileRecord.last_accessed_at.desc())
    elif mode == "uploaded":
        stmt = stmt.order_by(FileRecord.created_at.desc())
    elif mode == "modified":
        stmt = stmt.order_by(FileRecord.updated_at.desc())
    else:
        stmt = stmt.order_by(
            func.coalesce(FileRecord.last_accessed_at, FileRecord.updated_at).desc()
        )
    return list(db.scalars(stmt.limit(limit)).all())
