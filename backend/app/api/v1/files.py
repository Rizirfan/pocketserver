from __future__ import annotations

import os
from pathlib import Path
from typing import Iterator

from fastapi import APIRouter, Depends, File, Form, Header, Query, UploadFile, status
from fastapi.responses import FileResponse, StreamingResponse
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import Settings, get_settings
from app.core.exceptions import ValidationError
from app.database.session import get_db
from app.models.entities import FileRecord
from app.schemas.files import FileCopyMoveRequest, FileOut, FileUpdate, FolderOut, SearchResponse
from app.security.dependencies import AuthContext, get_current_auth
from app.services.file_service import (
    copy_file,
    get_authorized_file,
    list_recent_files,
    permanently_delete_file,
    resolve_physical_file_for_download,
    restore_file,
    search_items,
    trash_file,
    update_file_metadata,
    upload_file_direct,
)
from app.storage.manager import StorageManager

router = APIRouter(prefix="/files", tags=["files"])


def _iter_file_range(path: Path, start: int, length: int, chunk_size: int = 262144) -> Iterator[bytes]:
    with open(path, "rb") as f:
        f.seek(start)
        remaining = length
        while remaining > 0:
            chunk = f.read(min(chunk_size, remaining))
            if not chunk:
                break
            remaining -= len(chunk)
            yield chunk


@router.post("/upload", response_model=FileOut, status_code=status.HTTP_201_CREATED)
def upload_file(
    file: UploadFile = File(...),
    folder_id: str | None = Form(default=None),
    storage_root: str = Form(default="internal"),
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> FileOut:
    storage_mgr = StorageManager(settings)
    record = upload_file_direct(
        db,
        user=auth.user,
        device_id=auth.device.id,
        raw_filename=file.filename or "upload.bin",
        stream=file.file,
        mime_type=file.content_type,
        folder_id=folder_id or None,
        storage_root=storage_root,
        storage_mgr=storage_mgr,
        ip_address=auth.client_ip,
    )
    return FileOut.model_validate(record)


@router.get("/search", response_model=SearchResponse)
def search_files(
    q: str = Query(min_length=1, max_length=128),
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> SearchResponse:
    folders, files = search_items(db, user=auth.user, query=q)
    return SearchResponse(
        query=q,
        folders=[FolderOut.model_validate(f) for f in folders],
        files=[FileOut.model_validate(f) for f in files],
    )


@router.get("/recent", response_model=list[FileOut])
def get_recent_files(
    mode: str = Query(default="all", pattern="^(all|opened|uploaded|modified)$"),
    limit: int = Query(default=40, ge=1, le=200),
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> list[FileOut]:
    rows = list_recent_files(db, user=auth.user, mode=mode, limit=limit)
    return [FileOut.model_validate(f) for f in rows]


@router.get("/starred", response_model=list[FileOut])
def get_starred_files(
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> list[FileOut]:
    rows = db.scalars(
        select(FileRecord)
        .where(
            FileRecord.owner_id == auth.user.id,
            FileRecord.is_starred.is_(True),
            FileRecord.is_trashed.is_(False),
        )
        .order_by(FileRecord.updated_at.desc())
    ).all()
    return [FileOut.model_validate(f) for f in rows]


@router.get("/trash", response_model=list[FileOut])
def get_trashed_files(
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> list[FileOut]:
    rows = db.scalars(
        select(FileRecord)
        .where(FileRecord.owner_id == auth.user.id, FileRecord.is_trashed.is_(True))
        .order_by(FileRecord.trashed_at.desc())
    ).all()
    return [FileOut.model_validate(f) for f in rows]


@router.get("/{file_id}", response_model=FileOut)
def get_file_info(
    file_id: str,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> FileOut:
    file_rec = get_authorized_file(db, user=auth.user, file_id=file_id, required_level="read")
    return FileOut.model_validate(file_rec)


@router.get("/{file_id}/download")
def download_file(
    file_id: str,
    inline: bool = Query(default=False),
    range_header: str | None = Header(default=None, alias="Range"),
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
):
    storage_mgr = StorageManager(settings)
    file_rec, path = resolve_physical_file_for_download(
        db, user=auth.user, file_id=file_id, storage_mgr=storage_mgr
    )
    total_size = path.stat().st_size
    disposition = "inline" if inline else "attachment"
    safe_disp_name = file_rec.name.replace('"', "_")
    common_headers = {
        "Accept-Ranges": "bytes",
        "ETag": f'"{file_rec.sha256}"',
        "Content-Disposition": f'{disposition}; filename="{safe_disp_name}"',
    }

    if range_header and range_header.startswith("bytes=") and total_size > 0:
        spec = range_header[6:].strip().split(",")[0]
        if "-" not in spec:
            raise ValidationError("Malformed Range header", code="INVALID_RANGE")
        start_s, end_s = spec.split("-", 1)
        if start_s == "":
            suffix = int(end_s)
            start = max(0, total_size - suffix)
            end = total_size - 1
        else:
            start = int(start_s)
            end = int(end_s) if end_s else total_size - 1
        if start < 0 or start >= total_size or end < start:
            raise ValidationError("Requested range not satisfiable", code="RANGE_NOT_SATISFIABLE")
        end = min(end, total_size - 1)
        length = end - start + 1
        headers = {
            **common_headers,
            "Content-Range": f"bytes {start}-{end}/{total_size}",
            "Content-Length": str(length),
        }
        return StreamingResponse(
            _iter_file_range(path, start, length),
            status_code=status.HTTP_206_PARTIAL_CONTENT,
            media_type=file_rec.mime_type,
            headers=headers,
        )

    return FileResponse(
        path=path,
        media_type=file_rec.mime_type,
        filename=file_rec.name,
        headers=common_headers,
    )


@router.patch("/{file_id}", response_model=FileOut)
def patch_file(
    file_id: str,
    req: FileUpdate,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> FileOut:
    fields_set = req.model_fields_set
    updated = update_file_metadata(
        db,
        user=auth.user,
        file_id=file_id,
        name=req.name,
        folder_id=req.folder_id,
        move_folder_provided="folder_id" in fields_set,
        is_starred=req.is_starred,
        ip_address=auth.client_ip,
    )
    return FileOut.model_validate(updated)


@router.post("/{file_id}/copy", response_model=FileOut, status_code=status.HTTP_201_CREATED)
def copy_existing_file(
    file_id: str,
    req: FileCopyMoveRequest,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> FileOut:
    storage_mgr = StorageManager(settings)
    copied = copy_file(
        db,
        user=auth.user,
        file_id=file_id,
        target_folder_id=req.target_folder_id,
        new_name=req.new_name,
        storage_mgr=storage_mgr,
        ip_address=auth.client_ip,
    )
    return FileOut.model_validate(copied)


@router.delete("/{file_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_file(
    file_id: str,
    permanent: bool = Query(default=False),
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> None:
    storage_mgr = StorageManager(settings)
    if permanent:
        permanently_delete_file(
            db,
            user=auth.user,
            file_id=file_id,
            storage_mgr=storage_mgr,
            ip_address=auth.client_ip,
        )
    else:
        trash_file(
            db,
            user=auth.user,
            file_id=file_id,
            storage_mgr=storage_mgr,
            ip_address=auth.client_ip,
        )


@router.post("/{file_id}/restore", response_model=FileOut)
def restore_trashed_file(
    file_id: str,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> FileOut:
    storage_mgr = StorageManager(settings)
    restored = restore_file(
        db,
        user=auth.user,
        file_id=file_id,
        storage_mgr=storage_mgr,
        ip_address=auth.client_ip,
    )
    return FileOut.model_validate(restored)
