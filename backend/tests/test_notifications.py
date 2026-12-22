from __future__ import annotations

import io

from fastapi.testclient import TestClient

from app.core.config import Settings
from tests.test_backend import _auth_header, _bootstrap_owner


def _create_user(client: TestClient, headers: dict, username: str) -> dict:
    resp = client.post(
        "/api/v1/users",
        json={
            "username": username,
            "password": "AlicePassword123!",
            "display_name": username.title(),
            "role": "user",
            "quota_bytes": 10 * 1024 * 1024,
        },
        headers=headers,
    )
    assert resp.status_code == 201, resp.text
    return resp.json()


def _login(client: TestClient, username: str) -> dict:
    resp = client.post(
        "/api/v1/auth/login",
        json={
            "username": username,
            "password": "AlicePassword123!",
            "device_name": "Test",
            "device_type": "android_client",
            "device_identifier": f"device-{username}",
        },
    )
    assert resp.status_code == 200, resp.text
    return resp.json()


def test_notifications_own_actions_shares_and_shared_folder(test_env: tuple[TestClient, Settings]):
    client, _settings = test_env
    owner = _bootstrap_owner(client)
    owner_headers = _auth_header(owner["access_token"])
    alice = _create_user(client, owner_headers, "alice")
    alice_headers = _auth_header(_login(client, "alice")["access_token"])

    # Alice uploads a file -> her own notification with the file name.
    up = client.post(
        "/api/v1/files/upload",
        data={"storage_root": "internal"},
        files={"file": ("alice-doc.txt", io.BytesIO(b"hello"), "text/plain")},
        headers=alice_headers,
    )
    assert up.status_code == 201, up.text
    alice_file_id = up.json()["id"]

    notes = client.get("/api/v1/notifications", headers=alice_headers)
    assert notes.status_code == 200, notes.text
    actions = [n["action"] for n in notes.json()]
    assert "file.upload" in actions
    upload_note = next(n for n in notes.json() if n["action"] == "file.upload")
    assert "alice-doc.txt" in upload_note["message"]

    # Owner shares that file with Alice... she already owns it; instead owner
    # shares his own folder, then uploads into it: Alice must be notified.
    folder = client.post("/api/v1/folders", json={"name": "SharedBox"}, headers=owner_headers).json()
    share = client.post(
        "/api/v1/shares",
        json={
            "item_type": "folder",
            "item_id": folder["id"],
            "shared_with_user_id": alice["id"],
            "permission": "read",
        },
        headers=owner_headers,
    )
    assert share.status_code == 201, share.text

    client.post(
        "/api/v1/files/upload",
        data={"folder_id": folder["id"], "storage_root": "internal"},
        files={"file": ("owner-photo.jpg", io.BytesIO(b"img"), "image/jpeg")},
        headers=owner_headers,
    )

    notes = client.get("/api/v1/notifications?limit=50", headers=alice_headers).json()
    messages = " | ".join(n["message"] for n in notes)
    actions = [n["action"] for n in notes]
    assert "share.create" in actions
    assert "owner-photo.jpg" in messages  # upload into the shared folder reached her

    # A brand-new user with no shares sees none of Alice's/owner's activity.
    _create_user(client, owner_headers, "bob")
    bob_headers = _auth_header(_login(client, "bob")["access_token"])
    bob_notes = client.get("/api/v1/notifications", headers=bob_headers).json()
    assert all("alice-doc" not in n["message"] and "owner-photo" not in n["message"] for n in bob_notes)
    assert alice_file_id not in {n["target_id"] for n in bob_notes}
