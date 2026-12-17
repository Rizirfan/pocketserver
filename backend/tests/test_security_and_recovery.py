from __future__ import annotations

import io
import sqlite3
import zipfile
from pathlib import Path

from fastapi.testclient import TestClient

from app.core.config import Settings


def _auth(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}


def _setup_owner(client: TestClient) -> dict:
    r = client.post(
        "/api/v1/auth/bootstrap",
        json={
            "username": "owner",
            "password": "OwnerPassword123!",
            "device_identifier": "owner-agent-1",
        },
    )
    assert r.status_code == 201
    return r.json()


def test_account_lockout_and_disabled_user(test_env: tuple[TestClient, Settings]):
    client, _ = test_env
    owner = _setup_owner(client)
    oh = _auth(owner["access_token"])

    u = client.post(
        "/api/v1/users",
        json={"username": "charlie", "password": "CharliePassword1!"},
        headers=oh,
    )
    assert u.status_code == 201
    cid = u.json()["id"]

    # 5 failed attempts trigger lockout
    for _ in range(5):
        bad = client.post(
            "/api/v1/auth/login",
            json={
                "username": "charlie",
                "password": "WrongPassword99!",
                "device_identifier": "charlie-dev-1",
            },
        )
        assert bad.status_code == 401

    locked = client.post(
        "/api/v1/auth/login",
        json={
            "username": "charlie",
            "password": "CharliePassword1!",
            "device_identifier": "charlie-dev-1",
        },
    )
    assert locked.status_code == 401
    assert locked.json()["detail"]["code"] == "ACCOUNT_LOCKED"

    # Admin disables account; existing/new logins blocked
    dis = client.patch(f"/api/v1/users/{cid}", json={"is_active": False}, headers=oh)
    assert dis.status_code == 200
    assert dis.json()["is_active"] is False


def test_role_hierarchy_and_folder_share_inheritance(test_env: tuple[TestClient, Settings]):
    client, _ = test_env
    owner = _setup_owner(client)
    oh = _auth(owner["access_token"])

    admin = client.post(
        "/api/v1/users",
        json={"username": "subadmin", "password": "AdminPassword1!", "role": "admin"},
        headers=oh,
    ).json()
    bob = client.post(
        "/api/v1/users",
        json={"username": "bob", "password": "BobPassword1!", "role": "user"},
        headers=oh,
    ).json()

    admin_tok = client.post(
        "/api/v1/auth/login",
        json={"username": "subadmin", "password": "AdminPassword1!", "device_identifier": "adm-1"},
    ).json()["access_token"]
    bob_tok = client.post(
        "/api/v1/auth/login",
        json={"username": "bob", "password": "BobPassword1!", "device_identifier": "bob-1"},
    ).json()["access_token"]

    # Admin cannot modify or delete Owner, nor create Owner
    assert (
        client.post(
            "/api/v1/users",
            json={"username": "rogue", "password": "RoguePassword1!", "role": "owner"},
            headers=_auth(admin_tok),
        ).status_code
        == 403
    )
    assert client.patch(f"/api/v1/users/{owner['user']['id']}", json={"is_active": False}, headers=_auth(admin_tok)).status_code == 403

    # Owner creates parent -> child folder, uploads file in child, shares parent with Bob (write)
    parent = client.post("/api/v1/folders", json={"name": "Projects"}, headers=oh).json()
    child = client.post("/api/v1/folders", json={"name": "Sub", "parent_id": parent["id"]}, headers=oh).json()
    f = client.post(
        "/api/v1/files/upload",
        data={"folder_id": child["id"]},
        files={"file": ("spec.md", io.BytesIO(b"# Spec"), "text/markdown")},
        headers=oh,
    ).json()

    sh = client.post(
        "/api/v1/shares",
        json={
            "item_type": "folder",
            "item_id": parent["id"],
            "shared_with_user_id": bob["id"],
            "permission": "write",
        },
        headers=oh,
    )
    assert sh.status_code == 201

    # Bob inherits access to child folder and file inside it
    listing = client.get(f"/api/v1/folders?folder_id={child['id']}", headers=_auth(bob_tok))
    assert listing.status_code == 200
    assert len(listing.json()["files"]) == 1
    assert client.get(f"/api/v1/files/{f['id']}/download", headers=_auth(bob_tok)).content == b"# Spec"


def test_sd_card_disconnection_and_interrupted_transfer_cleanup(test_env: tuple[TestClient, Settings], tmp_path: Path):
    client, settings = test_env
    owner = _setup_owner(client)
    oh = _auth(owner["access_token"])

    # Simulate mounted SD card, upload file to SD, then simulate SD disconnection
    sd_dir = tmp_path / "sdcard"
    sd_dir.mkdir()
    settings.sd_root = str(sd_dir)

    sd_up = client.post(
        "/api/v1/files/upload",
        data={"storage_root": "sd_card"},
        files={"file": ("sd_doc.txt", io.BytesIO(b"on sd card"), "text/plain")},
        headers=oh,
    )
    assert sd_up.status_code == 201
    assert sd_up.json()["storage_root"] == "sd_card"

    # Point sd_root to non-existent mount path (simulating ejected SD card)
    settings.sd_root = str(tmp_path / "missing_sdcard")
    sd_fail = client.post(
        "/api/v1/files/upload",
        data={"storage_root": "sd_card"},
        files={"file": ("fail.txt", io.BytesIO(b"data"), "text/plain")},
        headers=oh,
    )
    assert sd_fail.status_code == 503
    assert sd_fail.json()["detail"]["code"] == "SD_OFFLINE"

    # Internal storage remains healthy
    int_up = client.post(
        "/api/v1/files/upload",
        data={"storage_root": "internal"},
        files={"file": ("internal.txt", io.BytesIO(b"safe internal"), "text/plain")},
        headers=oh,
    )
    assert int_up.status_code == 201

    # Interrupted transfer cancel cleans up temp .part file
    init_r = client.post(
        "/api/v1/transfers/upload/init",
        json={"filename": "aborted.bin", "total_bytes": 1024},
        headers=oh,
    ).json()
    tid = init_r["id"]
    client.put(f"/api/v1/transfers/{tid}/chunk?offset=0", content=b"partial", headers=oh)
    part_file = settings.tmp_dir / f"{tid}.part"
    assert part_file.exists()

    cancel = client.post(f"/api/v1/transfers/{tid}/cancel", headers=oh)
    assert cancel.status_code == 200
    assert cancel.json()["status"] == "cancelled"
    assert not part_file.exists()


def test_backup_sqlite_integrity_and_audit_logs(test_env: tuple[TestClient, Settings], tmp_path: Path):
    client, _ = test_env
    owner = _setup_owner(client)
    oh = _auth(owner["access_token"])

    bkp = client.post("/api/v1/admin/backups?include_files=false", headers=oh)
    assert bkp.status_code == 200
    zip_path = Path(bkp.json()["path"])
    assert zip_path.exists()

    extract_dir = tmp_path / "restore_check"
    with zipfile.ZipFile(zip_path, "r") as zf:
        zf.extractall(extract_dir)
    restored_db = extract_dir / "config" / "pocketnode.db"
    assert restored_db.exists()

    conn = sqlite3.connect(str(restored_db))
    integrity = conn.execute("PRAGMA integrity_check").fetchone()[0]
    user_count = conn.execute("SELECT COUNT(*) FROM users").fetchone()[0]
    conn.close()
    assert integrity == "ok"
    assert user_count == 1

    logs = client.get("/api/v1/admin/audit-logs", headers=oh)
    assert logs.status_code == 200
    actions = [row["action"] for row in logs.json()]
    assert "auth.bootstrap" in actions
    assert "backup.create" in actions


def test_admin_monitor_survives_proc_permission_error(test_env: tuple[TestClient, Settings], monkeypatch):
    client, _ = test_env
    owner = _setup_owner(client)
    oh = _auth(owner["access_token"])

    orig_exists = Path.exists
    orig_read_text = Path.read_text

    def _is_proc_file(p: Path) -> bool:
        return str(p).replace("\\", "/") in ("/proc/stat", "/proc/meminfo")

    # Python 3.13 Path.exists() takes follow_symlinks; accept *args/**kwargs.
    def fake_exists(self: Path, *args, **kwargs) -> bool:
        if _is_proc_file(self):
            raise PermissionError(13, "Permission denied", str(self))
        return orig_exists(self, *args, **kwargs)

    def fake_read_text(self: Path, *args, **kwargs) -> str:
        if _is_proc_file(self):
            raise PermissionError(13, "Permission denied", str(self))
        return orig_read_text(self, *args, **kwargs)

    monkeypatch.setattr(Path, "exists", fake_exists)
    monkeypatch.setattr(Path, "read_text", fake_read_text)
    mon = client.get("/api/v1/admin/monitor", headers=oh)
    assert mon.status_code == 200
    body = mon.json()
    assert body["server_status"] == "running"
    # Denied /proc/meminfo degrades to "unknown", not a 500.
    assert body["metrics"]["ram_total_bytes"] is None
    assert body["metrics"]["ram_used_percent"] is None
    # Denied /proc/stat also degrades to "unknown" -- no bogus loadavg 100%.
    assert body["metrics"]["cpu_load_percent"] is None
