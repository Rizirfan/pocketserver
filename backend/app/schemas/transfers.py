from __future__ import annotations

from datetime import datetime
from typing import Literal

from pydantic import BaseModel, Field


class TransferInitRequest(BaseModel):
    filename: str = Field(min_length=1, max_length=240)
    total_bytes: int = Field(ge=0)
    folder_id: str | None = None
    storage_root: Literal["internal", "sd_card"] = "internal"
    mime_type: str = Field(default="application/octet-stream", max_length=128)
    sha256_expected: str | None = Field(default=None, min_length=64, max_length=64)
    chunk_size: int = Field(default=1024 * 1024, ge=65536, le=8 * 1024 * 1024)


class TransferOut(BaseModel):
    id: str
    user_id: str
    device_id: str | None
    folder_id: str | None
    file_id: str | None
    direction: str
    filename: str
    storage_root: str
    mime_type: str
    total_bytes: int
    transferred_bytes: int
    chunk_size: int
    status: str
    sha256_expected: str | None
    error_message: str | None
    created_at: datetime
    updated_at: datetime

    model_config = {"from_attributes": True}


class TransferChunkAck(BaseModel):
    transfer_id: str
    offset: int
    transferred_bytes: int
    total_bytes: int
    status: str
