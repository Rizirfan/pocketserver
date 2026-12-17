from __future__ import annotations

from fastapi import APIRouter, Depends, Query, status
from sqlalchemy.orm import Session

from app.core.config import Settings, get_settings
from app.database.session import get_db
from app.schemas.files import DirectoryListingOut, FolderCreate, FolderOut, FolderUpdate
from app.security.dependencies import AuthContext, get_current_auth
from app.services.file_service import create_folder, list_directory, trash_folder, update_folder
from app.storage.manager import StorageManager

router = APIRouter(prefix="/folders", tags=["folders"])


@router.get("", response_model=DirectoryListingOut)
def browse_directory(
    folder_id: str | None = Query(default=None),
    sort_by: str = Query(default="name", pattern="^(name|updated_at|size)$"),
    sort_order: str = Query(default="asc", pattern="^(asc|desc)$"),
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> DirectoryListingOut:
    return list_directory(
        db,
        user=auth.user,
        folder_id=folder_id,
        sort_by=sort_by,
        sort_order=sort_order,
    )


@router.post("", response_model=FolderOut, status_code=status.HTTP_201_CREATED)
def create_new_folder(
    req: FolderCreate,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> FolderOut:
    storage_mgr = StorageManager(settings)
    folder = create_folder(
        db,
        user=auth.user,
        name=req.name,
        parent_id=req.parent_id,
        storage_root=req.storage_root,
        storage_mgr=storage_mgr,
        ip_address=auth.client_ip,
    )
    return FolderOut.model_validate(folder)


@router.patch("/{folder_id}", response_model=FolderOut)
def patch_folder(
    folder_id: str,
    req: FolderUpdate,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> FolderOut:
    fields_set = req.model_fields_set
    folder = update_folder(
        db,
        user=auth.user,
        folder_id=folder_id,
        name=req.name,
        parent_id=req.parent_id,
        move_parent_provided="parent_id" in fields_set,
        ip_address=auth.client_ip,
    )
    return FolderOut.model_validate(folder)


@router.delete("/{folder_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_folder(
    folder_id: str,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> None:
    storage_mgr = StorageManager(settings)
    trash_folder(
        db,
        user=auth.user,
        folder_id=folder_id,
        storage_mgr=storage_mgr,
        ip_address=auth.client_ip,
    )
