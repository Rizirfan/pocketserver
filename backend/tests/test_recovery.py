from __future__ import annotations

import io
import os
import subprocess
import sys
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


def _login(client: TestClient, username: str, password: str, device: str = "dev-1") -> dict:
    return client.post(
        "/api/v1/auth/login",
        json={"username": username, "password": password, "device_identifier": device},
    ).json()


def test_local_recovery_lists_usernames_and_resets_owner_credentials(
    test_env: tuple[TestClient, Settings],
):
    client, _ = test_env
    owner = _setup_owner(client)
    oh = _auth(owner["access_token"])
    client.post(
        "/api/v1/users",
        json={"username": "alice", "password": "AlicePassword1!", "role": "user"},
        headers=oh,
    )

    # Username recovery: accounts on this (server) device are listable.
    accounts = client.get("/api/v1/auth/recovery/accounts")
    assert accounts.status_code == 200
    assert [a["username"] for a in accounts.json()] == ["owner", "alice"]

    # Password + username recovery for the owner account.
    reset = client.post(
        "/api/v1/auth/recovery/reset",
        json={
            "username": "owner",
            "new_username": "boss",
            "new_password": "BossNewPassword1!",
        },
    )
    assert reset.status_code == 200
    assert reset.json()["username"] == "boss"
    assert reset.json()["role"] == "owner"

    # Old credentials and sessions are dead; new ones work.
    assert client.post(
        "/api/v1/auth/login",
        json={"username": "owner", "password": "OwnerPassword123!", "device_identifier": "dev-d1"},
    ).status_code == 401
    assert client.get("/api/v1/auth/me", headers=oh).status_code == 401
    assert _login(client, "boss", "BossNewPassword1!").get("access_token")


def test_local_recovery_resets_client_user_and_unlocks_account(
    test_env: tuple[TestClient, Settings],
):
    client, _ = test_env
    owner = _setup_owner(client)
    oh = _auth(owner["access_token"])
    client.post(
        "/api/v1/users",
        json={"username": "bob", "password": "BobPassword1!", "role": "user"},
        headers=oh,
    )

    # Lock Bob out with repeated failures.
    for _ in range(5):
        client.post(
            "/api/v1/auth/login",
            json={"username": "bob", "password": "WrongPassword99!", "device_identifier": "bob-1"},
        )
    locked = client.post(
        "/api/v1/auth/login",
        json={"username": "bob", "password": "BobPassword1!", "device_identifier": "bob-1"},
    )
    assert locked.json()["detail"]["code"] == "ACCOUNT_LOCKED"

    # Local recovery (server device) unlocks him with a new password.
    reset = client.post(
        "/api/v1/auth/recovery/reset",
        json={"username": "bob", "new_password": "BobRecovered1!"},
    )
    assert reset.status_code == 200
    assert _login(client, "bob", "BobRecovered1!", "bob-1").get("access_token")

    # Unknown account / duplicate new username are rejected.
    assert client.post(
        "/api/v1/auth/recovery/reset",
        json={"username": "ghost", "new_password": "GhostPassword1!"},
    ).status_code == 404
    dup = client.post(
        "/api/v1/auth/recovery/reset",
        json={"username": "bob", "new_username": "owner", "new_password": "BobRecovered2!"},
    )
    assert dup.status_code == 409


def test_recovery_is_rejected_when_proxied_or_remote(test_env: tuple[TestClient, Settings]):
    client, _ = test_env
    _setup_owner(client)

    # A spoofed X-Forwarded-For (as a remote/proxied client would send)
    # must never be treated as "this device".
    proxied = client.get(
        "/api/v1/auth/recovery/accounts",
        headers={"X-Forwarded-For": "192.168.1.99"},
    )
    assert proxied.status_code == 403
    assert proxied.json()["detail"]["code"] == "RECOVERY_LOCAL_ONLY"

    proxied_reset = client.post(
        "/api/v1/auth/recovery/reset",
        json={"username": "owner", "new_password": "HijackedPass1!"},
        headers={"X-Forwarded-For": "192.168.1.99"},
    )
    assert proxied_reset.status_code == 403
    # Owner password unchanged.
    assert _login(client, "owner", "OwnerPassword123!").get("access_token")


def test_signed_in_admin_can_reset_client_but_not_owner_credentials(
    test_env: tuple[TestClient, Settings],
):
    client, _ = test_env
    owner = _setup_owner(client)
    oh = _auth(owner["access_token"])
    client.post(
        "/api/v1/users",
        json={"username": "subadmin", "password": "AdminPassword1!", "role": "admin"},
        headers=oh,
    )
    client.post(
        "/api/v1/users",
        json={"username": "carol", "password": "CarolPassword1!", "role": "user"},
        headers=oh,
    )
    admin_tok = _login(client, "subadmin", "AdminPassword1!", "adm-1")["access_token"]

    ok = client.post(
        "/api/v1/admin/recovery/reset",
        json={"username": "carol", "new_password": "CarolRecovered1!"},
        headers=_auth(admin_tok),
    )
    assert ok.status_code == 200
    assert _login(client, "carol", "CarolRecovered1!", "carol-1").get("access_token")

    # Admin must not reset the owner's credentials.
    denied = client.post(
        "/api/v1/admin/recovery/reset",
        json={"username": "owner", "new_password": "HijackedPass1!"},
        headers=_auth(admin_tok),
    )
    assert denied.status_code == 403
    assert _login(client, "owner", "OwnerPassword123!", "own-2").get("access_token")


def test_factory_reset_wipes_everything_and_creates_fresh_owner(
    test_env: tuple[TestClient, Settings],
):
    client, settings = test_env
    owner = _setup_owner(client)
    oh = _auth(owner["access_token"])
    client.post(
        "/api/v1/users",
        json={"username": "dave", "password": "DavePassword1!", "role": "user"},
        headers=oh,
    )
    up = client.post(
        "/api/v1/files/upload",
        files={"file": ("hello.txt", io.BytesIO(b"hello"), "text/plain")},
        headers=oh,
    )
    assert up.status_code == 201
    stored = list(settings.users_data_dir.rglob("hello.txt")) or list(
        settings.users_data_dir.rglob("*hello*")
    )
    assert stored, "uploaded file should exist on disk before reset"
    client.post("/api/v1/admin/backups?include_files=false", headers=oh)
    assert list(settings.backups_dir.glob("*.zip"))

    # Guards: wrong confirmation, wrong current password, regular user.
    bad_confirm = client.post(
        "/api/v1/admin/factory-reset",
        json={
            "current_password": "OwnerPassword123!",
            "confirmation": "yes",
            "new_username": "newboss",
            "new_password": "NewBossPassword1!",
        },
        headers=oh,
    )
    assert bad_confirm.status_code == 400

    bad_password = client.post(
        "/api/v1/admin/factory-reset",
        json={
            "current_password": "WrongPassword99!",
            "confirmation": "RESET",
            "new_username": "newboss",
            "new_password": "NewBossPassword1!",
        },
        headers=oh,
    )
    assert bad_password.status_code == 401

    dave_tok = _login(client, "dave", "DavePassword1!", "dave-1")["access_token"]
    as_user = client.post(
        "/api/v1/admin/factory-reset",
        json={
            "current_password": "DavePassword1!",
            "confirmation": "RESET",
            "new_username": "newboss",
            "new_password": "NewBossPassword1!",
        },
        headers=_auth(dave_tok),
    )
    assert as_user.status_code == 403

    # The reset itself.
    done = client.post(
        "/api/v1/admin/factory-reset",
        json={
            "current_password": "OwnerPassword123!",
            "confirmation": "RESET",
            "new_username": "newboss",
            "new_display_name": "New Boss",
            "new_password": "NewBossPassword1!",
            "device_identifier": "newboss-agent-1",
        },
        headers=oh,
    )
    assert done.status_code == 200, done.text
    body = done.json()
    assert body["user"]["username"] == "newboss"
    assert body["user"]["role"] == "owner"
    nh = _auth(body["access_token"])

    # Everything old is gone: sessions, accounts, files on disk, backups.
    assert client.get("/api/v1/auth/me", headers=oh).status_code == 401
    assert client.post(
        "/api/v1/auth/login",
        json={"username": "dave", "password": "DavePassword1!", "device_identifier": "dev-d1"},
    ).status_code == 401
    assert client.post(
        "/api/v1/auth/login",
        json={"username": "owner", "password": "OwnerPassword123!", "device_identifier": "dev-d1"},
    ).status_code == 401
    users = client.get("/api/v1/users", headers=nh).json()
    assert [u["username"] for u in users] == ["newboss"]
    assert not list(settings.users_data_dir.rglob("*hello*"))
    assert not list(settings.backups_dir.glob("*.zip"))
    assert client.get("/api/v1/auth/setup-status").json()["needs_bootstrap"] is False

    # The fresh owner can log in and use the (empty) server.
    assert _login(client, "newboss", "NewBossPassword1!", "nb-9").get("access_token")
    root = client.get("/api/v1/folders", headers=nh)
    assert root.status_code == 200
    assert root.json()["files"] == []


def test_recovery_cli_factory_reset_and_password_reset(tmp_path: Path):
    """The on-device CLI is the ultimate recovery path (no server needed)."""
    backend_dir = Path(__file__).resolve().parents[1]
    storage = tmp_path / "PocketNodeCLI"
    env = {
        **os.environ,
        "PYTHONPATH": str(backend_dir),
        "POCKETNODE_ROOT": str(storage),
        "POCKETNODE_SECRET_KEY": "cli_test_secret_key_for_pocketnode_pytest_dt32b",
    }

    def run(*argv: str) -> subprocess.CompletedProcess:
        return subprocess.run(
            [sys.executable, "-m", "app.recovery_cli", *argv],
            cwd=str(backend_dir),
            env=env,
            capture_output=True,
            text=True,
            timeout=120,
        )

    made = run(
        "factory-reset",
        "--username",
        "newboss",
        "--new-password",
        "CliBossPassword1!",
        "--confirm",
        "RESET",
    )
    assert made.returncode == 0, made.stderr + made.stdout
    assert "newboss" in made.stdout

    listed = run("list")
    assert listed.returncode == 0, listed.stderr
    assert "newboss" in listed.stdout

    reset = run(
        "reset",
        "--username",
        "newboss",
        "--new-username",
        "boss",
        "--new-password",
        "CliBossNewPass1!",
    )
    assert reset.returncode == 0, reset.stderr + reset.stdout

    # The recovered credentials really log in against that storage root.
    from app.database.session import create_db_engine
    from app.schemas.auth import LoginRequest
    from app.services.auth_service import login_user
    from sqlalchemy.orm import sessionmaker

    db_file = storage / "config" / "pocketnode.db"
    settings = Settings(
        root=str(storage),
        database_url=f"sqlite:///{db_file.as_posix()}",
        secret_key="cli_test_secret_key_for_pocketnode_pytest_dt32b",
    )
    session_local = sessionmaker(
        bind=create_db_engine(settings.database_url), expire_on_commit=False
    )
    with session_local() as db:
        tokens = login_user(
            db,
            req=LoginRequest(
                username="boss",
                password="CliBossNewPass1!",
                device_identifier="cli-login-1",
            ),
            settings=settings,
            ip_address="127.0.0.1",
            user_agent="pytest-cli",
        )
    assert tokens.user.username == "boss"
    assert tokens.user.role == "owner"
