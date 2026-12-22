from __future__ import annotations

import hashlib
import os
import re
import shutil
import sqlite3
import zipfile
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import BinaryIO

from app.core.config import Settings
from app.core.exceptions import StorageOfflineError, ValidationError

_INVALID_FILENAME_RE = re.compile(r'[<>:"/\\|?*\x00-\x1f]')
_RESERVED_NAMES = {".", "..", "CON", "PRN", "AUX", "NUL"}


@dataclass
class VolumeStatus:
    id: str
    label: str
    path: str | None
    configured: bool
    mounted: bool
    writable: bool
    total_bytes: int
    used_bytes: int
    free_bytes: int
    used_percent: float
    low_storage: bool
    pocketnode_bytes: int = 0
    error: str | None = None


def sanitize_filename(raw_name: str) -> str:
    name = (raw_name or "").strip()
    name = _INVALID_FILENAME_RE.sub("_", name)
    name = name.strip(" .")
    if not name or name.upper() in _RESERVED_NAMES or ".." in name:
        raise ValidationError("Invalid filename", code="INVALID_FILENAME")
    if len(name) > 240:
        stem, dot, ext = name.rpartition(".")
        if dot and len(ext) <= 16:
            name = f"{stem[: 240 - len(ext) - 1]}.{ext}"
        else:
            name = name[:240]
    return name


def split_filename(name: str) -> tuple[str, str]:
    p = Path(name)
    return p.stem, p.suffix


class StorageManager:
    """Manages physical file operations on internal storage and optional SD card."""

    def __init__(self, settings: Settings) -> None:
        self.settings = settings
        self.settings.ensure_directories()

    def get_volume_root(self, storage_root: str) -> Path:
        if storage_root == "internal":
            self.settings.ensure_directories()
            return self.settings.root_path
        if storage_root == "sd_card":
            sd = self.settings.sd_root_path
            if sd is None:
                raise StorageOfflineError("SD card storage path is not configured", code="SD_NOT_CONFIGURED")
            try:
                accessible = sd.exists() and os.access(sd, os.R_OK | os.W_OK)
            except OSError as exc:
                raise StorageOfflineError("SD card is disconnected or not writable", code="SD_OFFLINE") from exc
            if not accessible:
                raise StorageOfflineError("SD card is disconnected or not writable", code="SD_OFFLINE")
            for sub in ("data/users", "data/shared", "data/.tmp", "trash"):
                (sd / sub).mkdir(parents=True, exist_ok=True)
            return sd.resolve()
        raise ValidationError(f"Unknown storage root: {storage_root}", code="INVALID_STORAGE_ROOT")

    def resolve_rel_path(self, storage_root: str, rel_path: str) -> Path:
        root = self.get_volume_root(storage_root)
        if not rel_path or rel_path.startswith(("/", "\\")) or "\x00" in rel_path:
            raise ValidationError("Invalid relative storage path", code="INVALID_PATH")
        candidate = (root / rel_path).resolve()
        if not candidate.is_relative_to(root):
            raise ValidationError("Path traversal detected", code="PATH_TRAVERSAL")
        return candidate

    def get_volume_status(self, storage_root: str) -> VolumeStatus:
        threshold = self.settings.low_storage_threshold_percent
        if storage_root == "internal":
            root = self.settings.root_path
            try:
                root.mkdir(parents=True, exist_ok=True)
                usage = shutil.disk_usage(root)
                writable = os.access(root, os.W_OK)
                used_pct = round((usage.used / usage.total) * 100, 2) if usage.total > 0 else 0.0
                return VolumeStatus(
                    id="internal",
                    label="Internal Storage",
                    path=str(root),
                    configured=True,
                    mounted=True,
                    writable=writable,
                    total_bytes=usage.total,
                    used_bytes=usage.used,
                    free_bytes=usage.free,
                    used_percent=used_pct,
                    low_storage=used_pct >= threshold,
                )
            except OSError as exc:
                return VolumeStatus(
                    id="internal",
                    label="Internal Storage",
                    path=str(root),
                    configured=True,
                    mounted=False,
                    writable=False,
                    total_bytes=0,
                    used_bytes=0,
                    free_bytes=0,
                    used_percent=0.0,
                    low_storage=False,
                    error=str(exc),
                )

        if storage_root == "sd_card":
            sd = self.settings.sd_root_path
            if sd is None:
                return VolumeStatus(
                    id="sd_card",
                    label="SD Card",
                    path=None,
                    configured=False,
                    mounted=False,
                    writable=False,
                    total_bytes=0,
                    used_bytes=0,
                    free_bytes=0,
                    used_percent=0.0,
                    low_storage=False,
                    error="Not configured",
                )
            try:
                if not sd.exists():
                    raise OSError("SD card mount path does not exist")
                usage = shutil.disk_usage(sd)
                writable = os.access(sd, os.W_OK)
                used_pct = round((usage.used / usage.total) * 100, 2) if usage.total > 0 else 0.0
                return VolumeStatus(
                    id="sd_card",
                    label="SD Card",
                    path=str(sd),
                    configured=True,
                    mounted=True,
                    writable=writable,
                    total_bytes=usage.total,
                    used_bytes=usage.used,
                    free_bytes=usage.free,
                    used_percent=used_pct,
                    low_storage=used_pct >= threshold,
                )
            except OSError as exc:
                return VolumeStatus(
                    id="sd_card",
                    label="SD Card",
                    path=str(sd),
                    configured=True,
                    mounted=False,
                    writable=False,
                    total_bytes=0,
                    used_bytes=0,
                    free_bytes=0,
                    used_percent=0.0,
                    low_storage=False,
                    error=str(exc),
                )

        raise ValidationError("Invalid storage root", code="INVALID_STORAGE_ROOT")

    def create_temp_rel_path(self, transfer_id: str, storage_root: str = "internal") -> str:
        root = self.get_volume_root(storage_root)
        tmp_dir = root / "data" / ".tmp"
        tmp_dir.mkdir(parents=True, exist_ok=True)
        rel = f"data/.tmp/{transfer_id}.part"
        full = self.resolve_rel_path(storage_root, rel)
        full.touch(exist_ok=True)
        return rel

    def write_stream_to_temp(
        self,
        stream: BinaryIO,
        storage_root: str,
        temp_rel_path: str,
        max_bytes: int | None = None,
    ) -> tuple[int, str]:
        temp_path = self.resolve_rel_path(storage_root, temp_rel_path)
        temp_path.parent.mkdir(parents=True, exist_ok=True)
        hasher = hashlib.sha256()
        total_written = 0
        chunk_size = 1024 * 1024

        try:
            with open(temp_path, "wb") as out:
                while True:
                    chunk = stream.read(chunk_size)
                    if not chunk:
                        break
                    total_written += len(chunk)
                    if max_bytes is not None and total_written > max_bytes:
                        raise ValueError("QUOTA_OR_LIMIT_EXCEEDED")
                    hasher.update(chunk)
                    out.write(chunk)
                out.flush()
                os.fsync(out.fileno())
        except Exception:
            if temp_path.exists():
                temp_path.unlink(missing_ok=True)
            raise

        return total_written, hasher.hexdigest()

    def write_chunk_to_temp(
        self,
        storage_root: str,
        temp_rel_path: str,
        offset: int,
        data: bytes,
        max_total_bytes: int | None = None,
    ) -> int:
        if offset < 0:
            raise ValidationError("Chunk offset cannot be negative", code="INVALID_OFFSET")
        if max_total_bytes is not None and offset + len(data) > max_total_bytes:
            raise ValidationError("Chunk exceeds allowed size/quota", code="QUOTA_EXCEEDED")

        temp_path = self.resolve_rel_path(storage_root, temp_rel_path)
        temp_path.parent.mkdir(parents=True, exist_ok=True)
        mode = "r+b" if temp_path.exists() else "wb"
        with open(temp_path, mode) as f:
            f.seek(offset)
            f.write(data)
            f.flush()
            os.fsync(f.fileno())
        return temp_path.stat().st_size

    def compute_sha256(self, path: Path) -> str:
        hasher = hashlib.sha256()
        with open(path, "rb") as f:
            while True:
                buf = f.read(1024 * 1024)
                if not buf:
                    break
                hasher.update(buf)
        return hasher.hexdigest()

    def finalize_upload(
        self,
        *,
        storage_root: str,
        temp_rel_path: str,
        user_id: str,
        file_id: str,
        safe_filename: str,
    ) -> tuple[str, int, str]:
        temp_path = self.resolve_rel_path(storage_root, temp_rel_path)
        if not temp_path.exists():
            raise ValidationError("Temporary upload file not found", code="TEMP_NOT_FOUND")

        dest_rel = f"data/users/{user_id}/{file_id}_{safe_filename}"
        dest_path = self.resolve_rel_path(storage_root, dest_rel)
        dest_path.parent.mkdir(parents=True, exist_ok=True)

        size_bytes = temp_path.stat().st_size
        sha256 = self.compute_sha256(temp_path)
        os.replace(temp_path, dest_path)
        return dest_rel, size_bytes, sha256

    def move_to_trash(
        self,
        *,
        storage_root: str,
        current_rel_path: str,
        user_id: str,
        file_id: str,
        safe_filename: str,
    ) -> str:
        src = self.resolve_rel_path(storage_root, current_rel_path)
        trash_rel = f"trash/{user_id}/{file_id}_{safe_filename}"
        dst = self.resolve_rel_path(storage_root, trash_rel)
        dst.parent.mkdir(parents=True, exist_ok=True)
        if src.exists():
            os.replace(src, dst)
        return trash_rel

    def restore_from_trash(
        self,
        *,
        storage_root: str,
        trash_rel_path: str,
        user_id: str,
        file_id: str,
        safe_filename: str,
    ) -> str:
        src = self.resolve_rel_path(storage_root, trash_rel_path)
        dest_rel = f"data/users/{user_id}/{file_id}_{safe_filename}"
        dst = self.resolve_rel_path(storage_root, dest_rel)
        dst.parent.mkdir(parents=True, exist_ok=True)
        if src.exists():
            os.replace(src, dst)
        return dest_rel

    def delete_physical_file(self, storage_root: str, rel_path: str) -> bool:
        try:
            target = self.resolve_rel_path(storage_root, rel_path)
            if target.exists() and target.is_file():
                target.unlink()
                return True
            return False
        except StorageOfflineError:
            raise
        except OSError:
            return False

    def copy_physical_file(
        self,
        *,
        storage_root: str,
        src_rel_path: str,
        dest_user_id: str,
        new_file_id: str,
        safe_filename: str,
    ) -> tuple[str, int, str]:
        src = self.resolve_rel_path(storage_root, src_rel_path)
        if not src.exists():
            raise ValidationError("Source file missing on disk", code="PHYSICAL_FILE_MISSING")

        tmp_rel = f"data/.tmp/copy_{new_file_id}.part"
        tmp_path = self.resolve_rel_path(storage_root, tmp_rel)
        tmp_path.parent.mkdir(parents=True, exist_ok=True)
        dest_rel = f"data/users/{dest_user_id}/{new_file_id}_{safe_filename}"
        dest_path = self.resolve_rel_path(storage_root, dest_rel)
        dest_path.parent.mkdir(parents=True, exist_ok=True)

        try:
            shutil.copy2(src, tmp_path)
            sha256 = self.compute_sha256(tmp_path)
            size_bytes = tmp_path.stat().st_size
            os.replace(tmp_path, dest_path)
            return dest_rel, size_bytes, sha256
        finally:
            if tmp_path.exists():
                tmp_path.unlink(missing_ok=True)

    def create_backup(self, include_files: bool = False) -> dict[str, str | int]:
        self.settings.ensure_directories()
        stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        db_url = self.settings.effective_database_url
        if db_url.startswith("sqlite:///"):
            db_file = Path(db_url[len("sqlite:///"):])
        else:
            db_file = self.settings.config_dir / "pocketnode.db"
        backup_db_tmp = self.settings.backups_dir / f".pocketnode_{stamp}.db.tmp"
        backup_zip = self.settings.backups_dir / f"pocketnode_backup_{stamp}.zip"

        if db_file.exists():
            src_conn = sqlite3.connect(str(db_file))
            dst_conn = sqlite3.connect(str(backup_db_tmp))
            try:
                src_conn.backup(dst_conn)
            finally:
                dst_conn.close()
                src_conn.close()

        with zipfile.ZipFile(backup_zip, "w", compression=zipfile.ZIP_DEFLATED) as zf:
            if backup_db_tmp.exists():
                zf.write(backup_db_tmp, arcname="config/pocketnode.db")
            if include_files and self.settings.users_data_dir.exists():
                for file_path in self.settings.users_data_dir.rglob("*"):
                    if file_path.is_file():
                        arcname = file_path.relative_to(self.settings.root_path).as_posix()
                        zf.write(file_path, arcname=arcname)

        if backup_db_tmp.exists():
            backup_db_tmp.unlink(missing_ok=True)

        sha256 = self.compute_sha256(backup_zip)
        return {
            "filename": backup_zip.name,
            "path": str(backup_zip),
            "size_bytes": backup_zip.stat().st_size,
            "sha256": sha256,
            "created_at": stamp,
        }
