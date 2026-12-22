"""Storage usage must be derived live from tracked files, not a counter.

Regression tests for: stale ``used_bytes`` after trash/delete/externally
removed files, trash counting against quota, and stale-cache listings.
"""

from __future__ import annotations

import io

from fastapi.testclient import TestClient

from app.core.config import Settings
from app.database.session import create_db_engine
from sqlalchemy import text

from tests.test_backend import _auth_header, _bootstrap_owner


def _upload(client: TestClient, headers: dict, name: str, payload: bytes) -> dict:
    up = client.post(
        "/api/v1/files/upload",
        data={"storage_root": "internal"},
        files={"file": (name, io.BytesIO(payload), "application/octet-stream")},
        headers=headers,
    )
    assert up.status_code == 201, up.text
    return up.json()


def test_usage_is_live_across_trash_restore_and_permanent_delete(test_env: tuple[TestClient, Settings]):
    client, settings = test_env
    owner = _bootstrap_owner(client)
    headers = _auth_header(owner["access_token"])

    payload = b"x" * 1000
    meta = _upload(client, headers, "a.bin", payload)

    me = client.get("/api/v1/auth/me", headers=headers).json()
    assert me["used_bytes"] == 1000
    assert me["trash_bytes"] == 0

    # Trash frees quota immediately but the bytes stay accounted as trash.
    client.delete(f"/api/v1/files/{meta['id']}", headers=headers)
    me = client.get("/api/v1/auth/me", headers=headers).json()
    assert me["used_bytes"] == 0
    assert me["trash_bytes"] == 1000

    stats = client.get("/api/v1/admin/storage", headers=headers).json()
    assert stats["active_bytes"] == 0
    assert stats["trash_bytes"] == 1000
    assert stats["total_tracked_bytes"] == 1000
    vols = {v["id"]: v for v in stats["volumes"]}
    assert vols["internal"]["pocketnode_bytes"] == 1000
    # Volume used_bytes is whole-device usage, separate from PocketNode bytes.
    assert vols["internal"]["used_bytes"] >= 0

    # Restore makes it active again.
    client.post(f"/api/v1/files/{meta['id']}/restore", headers=headers)
    me = client.get("/api/v1/auth/me", headers=headers).json()
    assert (me["used_bytes"], me["trash_bytes"]) == (1000, 0)

    # Permanent delete removes it from every total.
    client.delete(f"/api/v1/files/{meta['id']}", headers=headers)
    client.delete(f"/api/v1/files/{meta['id']}?permanent=true", headers=headers)
    stats = client.get("/api/v1/admin/storage", headers=headers).json()
    assert stats["total_tracked_bytes"] == 0
    assert stats["trash_bytes"] == 0


def test_corrupted_counter_is_repaired_on_read(test_env: tuple[TestClient, Settings]):
    client, settings = test_env
    owner = _bootstrap_owner(client)
    headers = _auth_header(owner["access_token"])
    _upload(client, headers, "keep.bin", b"y" * 500)

    # Simulate historical drift in the legacy cached column.
    engine = create_db_engine(settings.effective_database_url)
    with engine.begin() as conn:
        conn.execute(text("UPDATE users SET used_bytes = 999999"))
    engine.dispose()

    me = client.get("/api/v1/auth/me", headers=headers).json()
    assert me["used_bytes"] == 500

    # And the cached column converges for any other legacy reader.
    engine = create_db_engine(settings.effective_database_url)
    with engine.connect() as conn:
        cached = conn.execute(text("SELECT used_bytes FROM users")).scalar()
    engine.dispose()
    assert cached == 500


def test_externally_deleted_file_is_reconciled(test_env: tuple[TestClient, Settings]):
    client, settings = test_env
    owner = _bootstrap_owner(client)
    headers = _auth_header(owner["access_token"])
    meta = _upload(client, headers, "gone.bin", b"z" * 700)

    # User deletes the bytes via the phone file manager instead of the app.
    stored = list((settings.users_data_dir / owner["user"]["id"]).glob(f"{meta['id']}_*"))
    assert len(stored) == 1
    stored[0].unlink()

    stats = client.get("/api/v1/admin/storage", headers=headers)
    assert stats.status_code == 200
    assert stats.json()["total_tracked_bytes"] == 0
    # Ghost row is gone from listings too.
    listing = client.get("/api/v1/folders", headers=headers).json()
    assert all(f["id"] != meta["id"] for f in listing["files"])


def test_api_responses_are_not_cacheable(test_env: tuple[TestClient, Settings]):
    client, _settings = test_env
    owner = _bootstrap_owner(client)
    headers = _auth_header(owner["access_token"])

    for path in ("/api/v1/auth/me", "/api/v1/folders", "/api/v1/admin/storage"):
        resp = client.get(path, headers=headers)
        assert resp.status_code == 200, path
        assert resp.headers.get("cache-control") == "no-store", path
