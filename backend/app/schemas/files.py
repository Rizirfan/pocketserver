from __future__ import annotations

from datetime import datetime
from typing import Literal

from pydantic import BaseModel, Field


class FolderCreate(BaseModel):
    name: str = Field(min_length=1, max_length=240)
    parent_id: str | None = None
    storage_root: Literal["internal", "sd_card"] = "internal"


class FolderUpdate(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=240)
    parent_id: str | None = None


class FolderOut(BaseModel):
    id: str
    owner_id: str
    parent_id: str | None
    name: str
    storage_root: str
    is_shared_root: bool
    is_trashed: bool
    trashed_at: datetime | None
    created_at: datetime
    updated_at: datetime

    model_config = {"from_attributes": True}


class FileUpdate(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=240)
    folder_id: str | None = None
    is_starred: bool | None = None


class FileCopyMoveRequest(BaseModel):
    target_folder_id: str | None = None
    new_name: str | None = Field(default=None, min_length=1, max_length=240)


class FileOut(BaseModel):
    id: str
    owner_id: str
    folder_id: str | None
    name: str
    storage_root: str
    size_bytes: int
    mime_type: str
    sha256: str
    is_starred: bool
    is_trashed: bool
    trashed_at: datetime | None
    created_at: datetime
    updated_at: datetime
    last_accessed_at: datetime | None

    model_config = {"from_attributes": True}


class BreadcrumbItem(BaseModel):
    id: str | None
    name: str


class DirectoryListingOut(BaseModel):
    folder: FolderOut | None
    breadcrumbs: list[BreadcrumbItem]
    folders: list[FolderOut]
    files: list[FileOut]


class SearchResponse(BaseModel):
    query: str
    folders: list[FolderOut]
    files: list[FileOut]
