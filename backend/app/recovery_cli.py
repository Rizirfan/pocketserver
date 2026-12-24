"""Server-device recovery CLI for the Python (Termux/desktop) backend.

Run it ON the server device (where the PocketNode_Storage folder lives):

    python -m app.recovery_cli list
    python -m app.recovery_cli reset --username alice --new-password 'NewPass123!'
    python -m app.recovery_cli reset --username alice --new-username alice2
    python -m app.recovery_cli factory-reset --username owner --new-password 'NewPass123!' --confirm RESET

`list` recovers forgotten usernames. `reset` sets a new password (passwords
are hashed, so they can never be shown) and/or a new username for the
owner, an admin, or any client user, unlocks the account and signs out
every device. `factory-reset` deletes ALL accounts, files, shares,
backups and logs and creates a fresh owner account.

Stop the server first for factory-reset. This tool needs direct access
to the server's storage folder, which is exactly why it is the safe
recovery path: it cannot be invoked remotely.
"""

from __future__ import annotations

import argparse
import getpass
import sys
from collections.abc import Callable

from sqlalchemy.orm import Session

from app.core.config import Settings
from app.core.exceptions import PocketNodeError
from app.services.recovery_service import factory_reset, list_accounts, reset_credentials


def _prompt_password(args: argparse.Namespace) -> str:
    password = args.new_password or getpass.getpass("New password: ")
    if len(password) < 8:
        raise SystemExit("Password must be at least 8 characters")
    if args.new_password is None and getpass.getpass("Confirm new password: ") != password:
        raise SystemExit("Passwords do not match")
    return password


def main(
    argv: list[str] | None = None,
    *,
    settings_factory: Callable[[], Settings] | None = None,
    session_factory: Callable[[], Session] | None = None,
) -> int:
    parser = argparse.ArgumentParser(prog="pocketnode-recovery", description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)

    sub.add_parser("list", help="List all usernames/roles on this server")

    p_reset = sub.add_parser("reset", help="Reset a forgotten username/password")
    p_reset.add_argument("--username", required=True, help="Current username to recover")
    p_reset.add_argument("--new-username", default=None, help="Optional replacement username")
    p_reset.add_argument("--new-password", default=None, help="New password (prompted if omitted)")

    p_factory = sub.add_parser("factory-reset", help="Wipe ALL data and create a fresh owner account")
    p_factory.add_argument("--username", required=True, help="New owner username")
    p_factory.add_argument("--display-name", default="Owner")
    p_factory.add_argument("--new-password", default=None, help="New owner password (prompted if omitted)")
    p_factory.add_argument("--keep-backups", action="store_true", help="Keep existing backups/logs")
    p_factory.add_argument("--confirm", required=True, help='Must be exactly "RESET"')

    args = parser.parse_args(argv)

    if settings_factory is None:
        from app.core.config import get_settings

        settings_factory = get_settings
    if session_factory is None:
        from app.database.init_db import init_db_schema
        from app.database.session import SessionLocal, create_db_engine, engine

        # Make sure tables exist even if the server was never started here.
        try:
            init_db_schema(engine)
        except Exception:
            init_db_schema(create_db_engine())
        session_factory = SessionLocal

    settings = settings_factory()
    settings.ensure_directories()

    try:
        with session_factory() as db:
            if args.command == "list":
                accounts = list_accounts(db)
                if not accounts:
                    print("No accounts yet — bootstrap the first owner from the app.")
                    return 0
                for a in accounts:
                    state = "locked" if a.is_locked else ("active" if a.is_active else "disabled")
                    print(f"{a.username}\t{a.role}\t{state}\t{a.display_name}")
                return 0

            if args.command == "reset":
                account = reset_credentials(
                    db,
                    username=args.username,
                    new_password=_prompt_password(args),
                    new_username=args.new_username,
                    source="recovery CLI on server device",
                )
                print(
                    f"Recovered account '{account.username}' ({account.role}). "
                    "It is unlocked and every device must sign in again with the new credentials."
                )
                return 0

            if args.command == "factory-reset":
                if args.confirm.strip() != "RESET":
                    raise SystemExit('Refusing: pass --confirm RESET to wipe all data')
                tokens = factory_reset(
                    db,
                    settings,
                    new_username=args.username,
                    new_password=_prompt_password(args),
                    new_display_name=args.display_name,
                    delete_backups=not args.keep_backups,
                    source="recovery CLI on server device",
                )
                print(
                    f"Factory reset complete. Fresh owner account '{tokens.user.username}' created; "
                    "all previous users, files and backups are gone."
                )
                return 0
    except PocketNodeError as exc:
        detail = exc.detail if isinstance(exc.detail, dict) else {}
        print(f"Error: {detail.get('message', exc.detail)}", file=sys.stderr)
        return 1
    except FileNotFoundError as exc:
        print(f"Error: storage not found ({exc}). Run this on the server device.", file=sys.stderr)
        return 1

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
