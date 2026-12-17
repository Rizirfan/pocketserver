from __future__ import annotations

import hashlib
import io
import zipfile
from pathlib import Path

from fastapi.testclient import TestClient

from app.core.config import Settings


def _bootstrap_owner(client: TestClient) -> dict:
    r = client.get("/api/v1/auth/setup-status")
    assert r.status_code == 200
    assert r.json()["needs_bootstrap"] is True

    resp = client.post(
        "/api/v1/auth/bootstrap",
        json={
            "username": "owner",
            "password": "OwnerPassword123!",
            "display_name": "NAS Owner",
            "device_name": "Oppo A73 Agent",
            "device_type": "agent",
            "device_identifier": "agent-oppo-001",
        },
    )
    assert resp.status_code == 201, resp.text
    return resp.json()


def _auth_header(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}


def test_real_upload_download_range_and_trash(test_env: tuple[TestClient, Settings]):
    client, settings = test_env
    owner_auth = _bootstrap_owner(client)
    headers = _auth_header(owner_auth["access_token"])

    # Second bootstrap must fail
    dup_boot = client.post(
        "/api/v1/auth/bootstrap",
        json={
            "username": "owner2",
            "password": "OwnerPassword123!",
            "device_identifier": "agent-002",
        },
    )
    assert dup_boot.status_code == 409

    # Create folder
    folder_resp = client.post("/api/v1/folders", json={"name": "Documents"}, headers=headers)
    assert folder_resp.status_code == 201
    folder_id = folder_resp.json()["id"]

    # Upload real binary payload
    payload = b"PocketNode-NAS-Payload-" * 500
    expected_sha = hashlib.sha256(payload).hexdigest()

    up = client.post(
        "/api/v1/files/upload",
        data={"folder_id": folder_id, "storage_root": "internal"},
        files={"file": ("report.txt", io.BytesIO(payload), "text/plain")},
        headers=headers,
    )
    assert up.status_code == 201, up.text
    file_meta = up.json()
    assert file_meta["name"] == "report.txt"
    assert file_meta["size_bytes"] == len(payload)
    assert file_meta["sha256"] == expected_sha

    # Verify physical file exists on disk under data/users/<owner_id>/
    owner_dir = settings.users_data_dir / owner_auth["user"]["id"]
    stored_files = list(owner_dir.glob(f"{file_meta['id']}_*"))
    assert len(stored_files) == 1
    assert stored_files[0].read_bytes() == payload

    # Duplicate filename auto-disambiguation
    up2 = client.post(
        "/api/v1/files/upload",
        data={"folder_id": folder_id},
        files={"file": ("report.txt", io.BytesIO(b"second version"), "text/plain")},
        headers=headers,
    )
    assert up2.status_code == 201
    assert up2.json()["name"] == "report (1).txt"

    # Full download
    dl = client.get(f"/api/v1/files/{file_meta['id']}/download", headers=headers)
    assert dl.status_code == 200
    assert dl.content == payload

    # Range partial download
    dl_range = client.get(
        f"/api/v1/files/{file_meta['id']}/download",
        headers={**headers, "Range": "bytes=0-22"},
    )
    assert dl_range.status_code == 206
    assert dl_range.content == payload[:23]
    assert dl_range.headers["Content-Range"] == f"bytes 0-22/{len(payload)}"

    # Move to trash and verify physical move
    tr = client.delete(f"/api/v1/files/{file_meta['id']}", headers=headers)
    assert tr.status_code == 204
    assert not stored_files[0].exists()
    trash_files = list((settings.trash_dir / owner_auth["user"]["id"]).glob(f"{file_meta['id']}_*"))
    assert len(trash_files) == 1

    # Restore from trash
    rest = client.post(f"/api/v1/files/{file_meta['id']}/restore", headers=headers)
    assert rest.status_code == 200
    assert stored_files[0].exists()

    # Permanent delete frees space
    perm_del = client.delete(f"/api/v1/files/{file_meta['id']}?permanent=true", headers=headers)
    assert perm_del.status_code == 204
    assert not stored_files[0].exists()


def test_resumable_chunked_upload_atomic_visibility(test_env: tuple[TestClient, Settings]):
    client, _ = test_env
    owner_auth = _bootstrap_owner(client)
    headers = _auth_header(owner_auth["access_token"])

    part1 = b"A" * 4096
    part2 = b"B" * 2048
    full_data = part1 + part2
    sha = hashlib.sha256(full_data).hexdigest()

    init_r = client.post(
        "/api/v1/transfers/upload/init",
        json={
            "filename": "firmware.bin",
            "total_bytes": len(full_data),
            "mime_type": "application/octet-stream",
            "sha256_expected": sha,
        },
        headers=headers,
    )
    assert init_r.status_code == 201
    tid = init_r.json()["id"]

    # Chunk 1
    c1 = client.put(
        f"/api/v1/transfers/{tid}/chunk?offset=0",
        content=part1,
        headers=headers,
    )
    assert c1.status_code == 200
    assert c1.json()["transferred_bytes"] == len(part1)

    # Pause & verify incomplete file is NOT visible in folder listing
    p = client.post(f"/api/v1/transfers/{tid}/pause", headers=headers)
    assert p.status_code == 200
    assert p.json()["status"] == "paused"
    listing = client.get("/api/v1/folders", headers=headers).json()
    assert len(listing["files"]) == 0

    # Resume chunk 2
    c2 = client.put(
        f"/api/v1/transfers/{tid}/chunk?offset={len(part1)}",
        content=part2,
        headers=headers,
    )
    assert c2.status_code == 200

    # Complete
    comp = client.post(f"/api/v1/transfers/{tid}/complete", headers=headers)
    assert comp.status_code == 200, comp.text
    file_id = comp.json()["id"]
    assert comp.json()["sha256"] == sha

    dl = client.get(f"/api/v1/files/{file_id}/download", headers=headers)
    assert dl.status_code == 200
    assert dl.content == full_data


def test_multi_user_isolation_quotas_and_sharing(test_env: tuple[TestClient, Settings]):
    client, _ = test_env
    owner_auth = _bootstrap_owner(client)
    owner_headers = _auth_header(owner_auth["access_token"])

    # Create Alice (100 byte quota) and Bob
    alice_res = client.post(
        "/api/v1/users",
        json={
            "username": "alice",
            "password": "AlicePassword1!",
            "role": "user",
            "quota_bytes": 100,
        },
        headers=owner_headers,
    )
    assert alice_res.status_code == 201
    alice_id = alice_res.json()["id"]

    bob_res = client.post(
        "/api/v1/users",
        json={
            "username": "bob",
            "password": "BobPassword1!",
            "role": "user",
            "quota_bytes": 1024 * 1024,
        },
        headers=owner_headers,
    )
    assert bob_res.status_code == 201
    bob_id = bob_res.json()["id"]

    alice_login = client.post(
        "/api/v1/auth/login",
        json={
            "username": "alice",
            "password": "AlicePassword1!",
            "device_name": "Alice Phone",
            "device_type": "android_client",
            "device_identifier": "alice-phone-1",
        },
    ).json()
    alice_headers = _auth_header(alice_login["access_token"])

    bob_login = client.post(
        "/api/v1/auth/login",
        json={
            "username": "bob",
            "password": "BobPassword1!",
            "device_name": "Bob Laptop",
            "device_type": "web",
            "device_identifier": "bob-web-1",
        },
    ).json()
    bob_headers = _auth_header(bob_login["access_token"])

    # User cannot access admin endpoint
    assert client.get("/api/v1/admin/monitor", headers=alice_headers).status_code == 403

    # Alice exceeds 100-byte quota
    over = client.post(
        "/api/v1/files/upload",
        files={"file": ("big.txt", io.BytesIO(b"X" * 150), "text/plain")},
        headers=alice_headers,
    )
    assert over.status_code == 413

    # Alice uploads within quota
    ok = client.post(
        "/api/v1/files/upload",
        files={"file": ("note.txt", io.BytesIO(b"hello bob"), "text/plain")},
        headers=alice_headers,
    )
    assert ok.status_code == 201
    alice_file_id = ok.json()["id"]

    # Bob and Owner cannot read Alice's private file
    assert client.get(f"/api/v1/files/{alice_file_id}", headers=bob_headers).status_code == 403
    assert client.get(f"/api/v1/files/{alice_file_id}", headers=owner_headers).status_code == 403

    # Alice shares read-only with Bob
    sh = client.post(
        "/api/v1/shares",
        json={
            "item_type": "file",
            "item_id": alice_file_id,
            "shared_with_user_id": bob_id,
            "permission": "read",
        },
        headers=alice_headers,
    )
    assert sh.status_code == 201

    # Bob can download, cannot rename or delete
    assert client.get(f"/api/v1/files/{alice_file_id}/download", headers=bob_headers).content == b"hello bob"
    assert client.patch(f"/api/v1/files/{alice_file_id}", json={"name": "hacked.txt"}, headers=bob_headers).status_code == 403
    assert client.delete(f"/api/v1/files/{alice_file_id}", headers=bob_headers).status_code == 403


def test_security_refresh_rotation_device_revoke_qr_and_backup(test_env: tuple[TestClient, Settings]):
    client, settings = test_env
    owner_auth = _bootstrap_owner(client)
    headers = _auth_header(owner_auth["access_token"])

    # Refresh token rotation
    r1 = client.post("/api/v1/auth/refresh", json={"refresh_token": owner_auth["refresh_token"]})
    assert r1.status_code == 200
    rotated = r1.json()
    assert rotated["refresh_token"] != owner_auth["refresh_token"]

    # Reusing old refresh token must fail AND revoke the entire session family
    reuse = client.post("/api/v1/auth/refresh", json={"refresh_token": owner_auth["refresh_token"]})
    assert reuse.status_code == 401
    reuse_followup = client.post("/api/v1/auth/refresh", json={"refresh_token": rotated["refresh_token"]})
    assert reuse_followup.status_code == 401

    # Re-login and create QR pairing token (no password embedded)
    relogin = client.post(
        "/api/v1/auth/login",
        json={
            "username": "owner",
            "password": "OwnerPassword123!",
            "device_name": "Oppo A73 Agent",
            "device_type": "agent",
            "device_identifier": "agent-oppo-001",
        },
    ).json()
    headers = _auth_header(relogin["access_token"])

    qr = client.post(
        "/api/v1/auth/qr-pairing",
        json={"server_url": "http://100.64.0.10:8443"},
        headers=headers,
    )
    assert qr.status_code == 200
    qr_code = qr.json()["pairing_code"]

    # Exchange QR once
    ex = client.post(
        "/api/v1/auth/qr-exchange",
        json={
            "pairing_code": qr_code,
            "device_name": "Paired Laptop",
            "device_type": "desktop",
            "device_identifier": "laptop-qr-01",
        },
    )
    assert ex.status_code == 200
    paired_device_id = ex.json()["device_id"]
    paired_headers = _auth_header(ex.json()["access_token"])

    # Second QR exchange rejected
    ex2 = client.post(
        "/api/v1/auth/qr-exchange",
        json={
            "pairing_code": qr_code,
            "device_name": "Attacker",
            "device_type": "web",
            "device_identifier": "evil-01",
        },
    )
    assert ex2.status_code == 401

    # Revoke paired device -> immediate denial
    rev = client.post(f"/api/v1/devices/{paired_device_id}/revoke", headers=headers)
    assert rev.status_code == 200
    assert client.get("/api/v1/auth/me", headers=paired_headers).status_code == 401

    # Path traversal / invalid filename blocked
    bad_folder = client.post("/api/v1/folders", json={"name": ".."}, headers=headers)
    assert bad_folder.status_code == 400

    # Backup creation & SD offline status check
    bkp = client.post("/api/v1/admin/backups?include_files=true", headers=headers)
    assert bkp.status_code == 200
    bkp_path = Path(bkp.json()["path"])
    assert bkp_path.exists()
    with zipfile.ZipFile(bkp_path, "r") as zf:
        assert "config/pocketnode.db" in zf.namelist()

    storage = client.get("/api/v1/admin/storage", headers=headers)
    assert storage.status_code == 200
    vols = {v["id"]: v for v in storage.json()["volumes"]}
    assert vols["internal"]["mounted"] is True
    assert vols["sd_card"]["mounted"] is False
