from __future__ import annotations

from fastapi import APIRouter, Depends, Query, Request, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import Settings, get_settings
from app.core.exceptions import NotFoundError
from app.database.session import get_db
from app.models.entities import Transfer
from app.schemas.files import FileOut
from app.schemas.transfers import TransferChunkAck, TransferInitRequest, TransferOut
from app.security.dependencies import AuthContext, get_current_auth
from app.services.file_service import (
    complete_chunked_upload,
    init_chunked_upload,
    write_upload_chunk,
)
from app.storage.manager import StorageManager

router = APIRouter(prefix="/transfers", tags=["transfers"])


@router.get("", response_model=list[TransferOut])
def list_transfers(
    limit: int = Query(default=50, ge=1, le=200),
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> list[TransferOut]:
    rows = db.scalars(
        select(Transfer)
        .where(Transfer.user_id == auth.user.id)
        .order_by(Transfer.updated_at.desc())
        .limit(limit)
    ).all()
    return [TransferOut.model_validate(t) for t in rows]


@router.post("/upload/init", response_model=TransferOut, status_code=status.HTTP_201_CREATED)
def init_upload(
    req: TransferInitRequest,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> TransferOut:
    storage_mgr = StorageManager(settings)
    transfer = init_chunked_upload(
        db,
        user=auth.user,
        device_id=auth.device.id,
        filename=req.filename,
        total_bytes=req.total_bytes,
        folder_id=req.folder_id,
        storage_root=req.storage_root,
        mime_type=req.mime_type,
        sha256_expected=req.sha256_expected,
        chunk_size=req.chunk_size,
        storage_mgr=storage_mgr,
    )
    return TransferOut.model_validate(transfer)


@router.put("/{transfer_id}/chunk", response_model=TransferChunkAck)
async def upload_chunk(
    transfer_id: str,
    request: Request,
    offset: int = Query(ge=0),
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> TransferChunkAck:
    chunk_data = await request.body()
    storage_mgr = StorageManager(settings)
    transfer = write_upload_chunk(
        db,
        user=auth.user,
        transfer_id=transfer_id,
        offset=offset,
        chunk_data=chunk_data,
        storage_mgr=storage_mgr,
    )
    return TransferChunkAck(
        transfer_id=transfer.id,
        offset=offset,
        transferred_bytes=transfer.transferred_bytes,
        total_bytes=transfer.total_bytes,
        status=transfer.status,
    )


@router.post("/{transfer_id}/pause", response_model=TransferOut)
def pause_transfer(
    transfer_id: str,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> TransferOut:
    transfer = db.get(Transfer, transfer_id)
    if transfer is None or transfer.user_id != auth.user.id:
        raise NotFoundError("Transfer not found", code="TRANSFER_NOT_FOUND")
    if transfer.status == "in_progress":
        transfer.status = "paused"
        db.commit()
        db.refresh(transfer)
    return TransferOut.model_validate(transfer)


@router.post("/{transfer_id}/cancel", response_model=TransferOut)
def cancel_transfer(
    transfer_id: str,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> TransferOut:
    transfer = db.get(Transfer, transfer_id)
    if transfer is None or transfer.user_id != auth.user.id:
        raise NotFoundError("Transfer not found", code="TRANSFER_NOT_FOUND")
    if transfer.temp_rel_path:
        StorageManager(settings).delete_physical_file(transfer.storage_root, transfer.temp_rel_path)
        transfer.temp_rel_path = None
    transfer.status = "cancelled"
    db.commit()
    db.refresh(transfer)
    return TransferOut.model_validate(transfer)


@router.post("/{transfer_id}/complete", response_model=FileOut)
def complete_upload(
    transfer_id: str,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> FileOut:
    storage_mgr = StorageManager(settings)
    file_rec = complete_chunked_upload(
        db,
        user=auth.user,
        device_id=auth.device.id,
        transfer_id=transfer_id,
        storage_mgr=storage_mgr,
        ip_address=auth.client_ip,
    )
    return FileOut.model_validate(file_rec)
