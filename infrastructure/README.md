# Infrastructure

This folder contains deployment/helper scripts for running PocketNode.

- `termux/` — notes and Termux-specific helpers (see also the top-level [`termux/`](../termux/) scripts used by this repo).
- `scripts/` — local development convenience scripts.

## Termux (Android server phone)

Use the scripts in [`../termux/`](../termux/) for installing and running the backend on an Android phone:

- `termux/install_pocketnode_termux.sh` — install dependencies and set up the backend.
- `termux/termux_boot_pocketnode.sh` — boot/start helper.
- `termux/bin/*` — start/stop/status helpers.

See [docs/getting-started.md](../docs/getting-started.md) and [docs/TERMUX_TAILSCALE_ANDROID11.md](../docs/TERMUX_TAILSCALE_ANDROID11.md).

## Security note

Do not expose unrestricted shell execution over the network. Any Agent-to-Termux control bridge must be local, authenticated, and limited to explicit allowlisted actions (start/stop/restart/status).
