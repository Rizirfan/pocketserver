# PocketNode Architecture

## Overview

PocketNode turns an old Android phone into a personal NAS/private cloud. The phone runs the backend and stores the actual files. Other devices connect over local Wi‑Fi or a private Tailscale network.

```
+-------------------+         LAN / Tailscale        +----------------------+
| PocketNode Agent  | <----------------------------> |  PocketNode Server   |
| (owner/admin)     |    REST + WS (/api/v1, /ws)    |  (Android + Termux)  |
+-------------------+                                |                      |
                                                     |  FastAPI + SQLite    |
+-------------------+         LAN / Tailscale        |  File storage on     |
| PocketNode Client | <----------------------------> |  phone filesystem    |
| (users)           |                                +----------------------+
+-------------------+                                           |
                                                                v
+-------------------+                                  +------------------+
| PocketNode Web    |  (same backend API)              | Internal storage |
| (browser)         |                                  | or SD card       |
+-------------------+                                  +------------------+
        ^  same web UI                                         ^
+-------------------+         LAN / Tailscale        +--------+----------+
| PocketNode Desktop| <----------------------------> | PocketNode Movies |
| Win/Linux (Client |    REST (/api/v1) + Movies   |  (Android)        |
|  + Movies)        |    (/api/v1/movies, LAN-only)  +-------------------+
+-------------------+
+-------------------+                                  +------------------+
```

## Components

### Server (backend) — `backend/`
- **Runtime:** Python + FastAPI + Uvicorn.
- **Database:** SQLite (metadata, users, sessions, permissions, shares, transfers, audit logs). File contents are never stored in SQLite.
- **Storage:** real files on the phone filesystem under a configurable root (`POCKETNODE_ROOT`), with optional SD card root.
- **Auth:** JWT access tokens + rotating refresh tokens (hashed in DB), session revocation, rate limiting, password hashing.
- **Permissions:** owner/admin/user roles enforced server-side; per-item share permissions.

Key modules:
- `app/api/v1/` — route handlers (auth, users, devices, files, folders, shares, transfers, admin).
- `app/services/` — business logic (auth, files, permissions, admin, audit).
- `app/storage/manager.py` — safe filesystem operations (path traversal protection, atomic finalize, trash/restore, backup).
- `app/models/entities.py` — SQLAlchemy models.
- `app/core/config.py` — environment-driven settings.

### Agent (admin app) — `android/agent/`
- Native Android (Kotlin/Jetpack Compose) admin application.
- Connects to backend API for monitoring and management.
- Server process control is intended to go through a restricted, authenticated Termux integration (never unrestricted shell execution over the network).
- Must remain usable when the backend is down so it can help start/restart it.

### Client (user app) — `android/client/`
- Native Android (Kotlin/Jetpack Compose) file-management application.
- Login, browse, upload/download, organize, share, preview.
- No server administration features.

### Desktop (Windows/Linux) — `desktop/`
- Electron app reusing the React web UI (`web/`) — the Android Client feature set plus a Movies tab ported from `android/movies` (`/api/v1/movies`, Range streaming, local resume points, VLC hand-off for MKV/AC3).
- Separate release tags from Android: `windows-v0.2.27`, `linux-v0.2.27`. See [Desktop App Guide](desktop-app.md).
- Agent also exposes a Jellyfin-compatible Movies API on port 8443 for Jellyfin clients.

### Web — `web/`
- React + Vite web interface.
- Uses the same backend API and permissions.
- Provides browser-based access and a public landing/guide view.

## Data model (high level)

- **users** — accounts, roles, quotas, usage.
- **devices** — registered devices per user.
- **sessions** — refresh-token sessions (revocable).
- **folders / files** — metadata pointing to physical storage paths.
- **permissions / shares** — access grants.
- **transfers** — upload/download tracking.
- **activity_logs** — audit trail.
- **system_settings** — server configuration.
- **pairing_tokens** — QR/device pairing.

## Storage layout

```
<POCKETNODE_ROOT>/
  config/
    pocketnode.db
    .secret_key
  data/
    users/<user_id>/<file_id>_<safe_name>
    shared/
    .tmp/                 (in-progress uploads)
  trash/<user_id>/...
  backups/
  logs/
```

## Security boundaries

- Backend enforces all permissions; UI hiding is not a security control.
- File paths are sanitized and resolved to prevent traversal.
- Passwords are hashed; tokens are signed and refresh tokens are stored hashed.
- Rate limiting on sensitive auth endpoints.
- CORS configured via environment.
- No arbitrary remote command execution.

## Network model

- **Local:** clients connect to `http://<phone-lan-ip>:<port>`.
- **Remote (private):** optional Tailscale; clients use the tailnet IP. No public exposure by default.
- **Transport:** use HTTPS/TLS termination when possible for non-local networks (reverse proxy or Termux TLS setup). The default dev setup uses HTTP for LAN; treat LAN as trusted only when appropriate.

## Known platform constraints

- Android may kill background processes (battery optimization / OEM limits). Plan for restart recovery.
- Scoped storage restrictions vary by Android version; prefer app-accessible directories or explicitly granted storage paths.
- SD card paths differ by device; configure `POCKETNODE_SD_ROOT` explicitly.
