# PocketNode

## Documentation Website

- Full docs (install, setup, features, errors): `docs/index.html` (GitHub Pages)
- Web app guide: `docs/web-app.md`



**Your old phone. Your own private cloud.**

PocketNode is a self-hosted personal NAS/private cloud platform that turns an unused Android phone into a physical storage server. Files are stored on the phone's filesystem (internal storage or SD card) and accessed from other devices over your local network or a private Tailscale network.

**New in v0.2.0 — no Termux needed:** the Agent app now contains an embedded NAS server. Connect the old phone to Wi-Fi, tap **Start Server** in PocketNode Agent, then scan its QR (or paste its connect URL, e.g. `http://192.168.1.50:8443`) in the PocketNode User app on your phone to browse photos, videos and documents. Start/Stop/Restart live in the Agent app — no Termux, no Tailscale account on the same Wi-Fi. See [docs/embedded-nas.md](docs/embedded-nas.md).

> Status: active development. Core backend, web file manager, and native Android Agent/Client apps are implemented in this repository. Validate on your target device before relying on it for important data.

## What is included

| Component | Stack | Purpose | Path |
| --- | --- | --- | --- |
| **Server (backend)** | Python, FastAPI, SQLite | REST API, auth, users, file/folder operations, shares, transfers, audit logs, backups, storage management (desktop/Termux deployment) | [`backend/`](backend/) |
| **Embedded server** | Kotlin (in Agent app) | Default on-phone NAS server: same `/api/v1` API, SQLite metadata + files on disk, no Termux/Tailscale required | [`android/agent/.../server/`](android/agent/src/main/java/com/pocketnode/agent/server/) |
| **Agent (Android)** | Kotlin, Jetpack Compose | Owner/admin console on the server phone: status, users, devices, storage, logs, settings, QR pairing, embedded server start/stop/restart | [`android/agent/`](android/agent/) |
| **Client (Android)** | Kotlin, Jetpack Compose | User app: scan/paste server URL or QR, then browse, upload/download, organize, share, recent/starred, profile | [`android/client/`](android/client/) |
| **Web** | React, TypeScript, Vite | Browser-based file manager + landing page (same backend API) | [`web/`](web/) |
| **Termux scripts** | Bash | Legacy Android/Termux install/start/stop helpers for the Python backend (no longer required by the Android apps) | [`termux/`](termux/), [`infrastructure/termux/`](infrastructure/termux/) |

## Key features (implemented)

- **Real filesystem storage:** file contents are stored on disk; SQLite stores metadata only.
- **Auth & sessions:** owner bootstrap, login, refresh-token rotation, logout, session revocation, QR pairing.
- **Roles & permissions:** `owner`, `admin`, `user` roles enforced on the backend; per-item shares.
- **File operations:** upload, download (including Range), rename, move/copy, delete/trash/restore, search, recent, starred.
- **Storage management:** internal storage + optional SD card root, quota enforcement, usage stats, low-space warnings.
- **Admin:** health/monitor endpoints, audit logs, backups, settings, device/session management.
- **Safety:** path sanitization/traversal protection, rate limiting, password hashing, no arbitrary remote command execution.

## Architecture

```text
Server phone (old Android phone, on Wi-Fi)
  └─ PocketNode Agent app
       ├─ Embedded NAS server (Kotlin + SQLite, port 8443)  ← default
       │    ├─ REST API: /api/v1/*
       │    └─ Storage: <phone storage>/PocketNode/{Images,Videos,Audio,Documents,Others}/
       │         ├─ pocketnode_nas.db (metadata, app-private)
       │         ├─ Images|Videos|Audio|Documents|Others/ (file bytes, by type)
       │         └─ .pocketnode/{tmp,backups,trash}/ (internal)
       └─ Or the Python backend under Termux (legacy, API-compatible)

Clients (same Wi-Fi / LAN, or optional Tailscale)
  ├─ PocketNode Agent   (owner/admin, on the server phone)
  ├─ PocketNode Client  (user app: scan QR or paste connect URL)
  └─ PocketNode Web     (browser)
```

See [docs/architecture.md](docs/architecture.md) for details.

Web app guide (run and open the web app, including from a mobile): [docs/web-app.md](docs/web-app.md).

## Quick start (backend)

### 1. Run on an Android phone (Termux)

```bash
pkg update && pkg upgrade -y
pkg install -y python git openssl
git clone https://github.com/Rizirfan/pocketserver.git ~/pocketnode
cd ~/pocketnode/backend
cp .env.example .env
python -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
python -m uvicorn app.main:app --host 0.0.0.0 --port 8443
```

Then open `http://<phone-ip>:8443/health` to confirm the server is running. Full setup: [docs/getting-started.md](docs/getting-started.md).

### 2. Local development (Windows/Linux)

```bash
cd backend
python -m venv .venv
# Windows: .venv\Scripts\activate
# Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
python -m uvicorn app.main:app --host 0.0.0.0 --port 8443
```

Run tests:

```bash
cd backend
python -m pytest -q
```

### 3. Web app

```bash
cd web
npm install
npm run dev
```

Build:

```bash
cd web
npm run build
```

The landing page is `web/landing.html`; the file manager app is `web/index.html`.

### 4. Android apps

Prebuilt APKs may be available under [`dist_apks/`](dist_apks/) or GitHub Releases. To build from source:

```bash
cd android
./gradlew :agent:assembleDebug :client:assembleDebug
```

Two-phone quick start (embedded server, no Termux):

1. Install the **Agent** APK on the old/server phone and the **User (Client)** APK on your phone.
2. Connect both phones to the same Wi-Fi. On the server phone open Agent → **Start Server** → create the owner account.
3. Agent → **Network**: copy the connect URL (e.g. `http://192.168.1.50:8443`) or generate a pairing QR.
4. User app → **QR / URL** → scan the QR (or paste the URL, tap Connect) → sign in with username/password (pairing QR signs you in directly).
5. Browse photos/videos/documents. Start/Stop/Restart the server anytime from Agent → **Server**.

Details: [docs/embedded-nas.md](docs/embedded-nas.md).

## Configuration

The backend is configured via environment variables (prefix `POCKETNODE_`) or `backend/.env`. See [`backend/.env.example`](backend/.env.example).

Important settings:

- `POCKETNODE_ROOT` — storage root (files, DB, logs, backups).
- `POCKETNODE_SD_ROOT` — optional SD card root.
- `POCKETNODE_HOST` / `POCKETNODE_PORT` — bind address/port.
- `POCKETNODE_SECRET_KEY` — JWT signing secret (auto-created if empty).
- `POCKETNODE_CORS_ORIGINS` — allowed web origins.

## Documentation

- **Web Docs Site (GitHub Pages)**: https://rizirfan.github.io/pocketserver/
- [All Features (v0.5.3)](docs/features.md)
- [Troubleshooting & Error Reference](docs/troubleshooting.md)
- [Getting Started](docs/getting-started.md)
- [Architecture](docs/architecture.md)
- [User Guide](docs/user-guide.md)
- [Admin Guide](docs/admin-guide.md)
- [Security](docs/security.md)
- [Termux / Tailscale (Android 11 notes)](docs/TERMUX_TAILSCALE_ANDROID11.md)
- [API Reference](docs/API_REFERENCE.md)

## Security & honesty notes

- PocketNode is intended for **private self-hosted use** (LAN or Tailscale). Do **not** expose it directly to the public internet by default.
- Backend enforces auth/permissions; the UI is not the security boundary.
- No end-to-end encryption claim is made unless implemented and verified.
- Android may kill background processes; test uptime/restart behavior on your device.

## License

See repository license/history. This project is provided as-is; validate before storing important data.


## Developer & Support

- Developer: [Rizirfan](https://github.com/Rizirfan)
- Project: https://github.com/Rizirfan/pocketserver
- Issues / support: https://github.com/Rizirfan/pocketserver/issues
- Releases: https://github.com/Rizirfan/pocketserver/releases
