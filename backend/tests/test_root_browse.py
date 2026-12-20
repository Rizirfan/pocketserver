from __future__ import annotations

from pathlib import Path

from fastapi.testclient import TestClient

from app.core.config import Settings
from tests.test_backend import _auth_header, _bootstrap_owner


def test_root_browse_owner_only_and_crud(test_env: tuple[TestClient, Settings]):
    client, settings = test_env
    owner_auth = _bootstrap_owner(client)
    owner_headers = _auth_header(owner_auth["access_token"])

    # A regular user (create via owner) must NOT get root access.
    created = client.post(
        "/api/v1/users",
        json={
            "username": "alice",
            "password": "AlicePassword123!",
            "display_name": "Alice",
            "role": "user",
        },
        headers=owner_headers,
    )
    assert created.status_code == 201, created.text
    login = client.post(
        "/api/v1/auth/login",
        json={
            "username": "alice",
            "password": "AlicePassword123!",
            "device_name": "Alice Phone",
            "device_type": "android_client",
            "device_identifier": "alice-phone-001",
        },
    )
    assert login.status_code == 200, login.text
    alice_headers = _auth_header(login.json()["access_token"])

    blocked = client.get("/api/v1/admin/root/browse", headers=alice_headers)
    assert blocked.status_code == 403, blocked.text

    # Owner can browse the storage root (settings root in tests).
    browse = client.get("/api/v1/admin/root/browse", headers=owner_headers)
    assert browse.status_code == 200, browse.text
    names = {e["name"] for e in browse.json()["entries"]}
    assert "data" in names and "config" in names

    root_path = browse.json()["path"]

    mkdir = client.post(
        "/api/v1/admin/root/mkdir",
        json={"parent_path": root_path, "name": "RootDir"},
        headers=owner_headers,
    )
    assert mkdir.status_code == 201, mkdir.text
    assert mkdir.json()["is_dir"] is True
    created_dir = Path(mkdir.json()["path"])
    assert created_dir.is_dir()

    marker = created_dir / "hello.txt"
    marker.write_text("root-browse-marker", encoding="utf-8")

    browse_sub = client.get(
        "/api/v1/admin/root/browse", params={"path": str(created_dir)}, headers=owner_headers
    )
    assert browse_sub.status_code == 200, browse_sub.text
    assert [e["name"] for e in browse_sub.json()["entries"]] == ["hello.txt"]

    download = client.get(
        "/api/v1/admin/root/download", params={"path": str(marker)}, headers=owner_headers
    )
    assert download.status_code == 200, download.text
    assert download.content == b"root-browse-marker"

    rename = client.post(
        "/api/v1/admin/root/rename",
        json={"path": str(created_dir), "new_name": "RenamedDir"},
        headers=owner_headers,
    )
    assert rename.status_code == 200, rename.text
    renamed = Path(rename.json()["path"])
    assert renamed.is_dir() and not created_dir.exists()

    # Deleting the storage root itself is refused; recursive folder delete works.
    refused = client.post(
        "/api/v1/admin/root/delete", json={"path": root_path, "recursive": True}, headers=owner_headers
    )
    assert refused.status_code == 400, refused.text

    delete = client.post(
        "/api/v1/admin/root/delete",
        json={"path": str(renamed), "recursive": True},
        headers=owner_headers,
    )
    assert delete.status_code == 204, delete.text
    assert not renamed.exists()
