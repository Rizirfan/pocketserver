# PocketNode (PocketServer)

A reliable, lightweight, self-hosted personal NAS and private cloud storage platform designed to turn an Android 11 smartphone (e.g., Oppo A73 5G running Termux + Tailscale) into a physical private cloud server, paired with dedicated Android and Web clients.

---

## Architecture

All applications share a single FastAPI + SQLite + physical filesystem backend:

| Component | Stack | Purpose | Path |
| --- | --- | --- | --- |
| **PocketNode Backend** | Python 3.11, FastAPI, SQLite, Alembic | REST/WebSocket API, RBAC, quota enforcement, chunked atomic uploads, SHA-256 verification, backups, audit logs | [backend/](backend/) |
| **PocketNode Agent** | Kotlin, Jetpack Compose, Foreground Service | Owner/Admin NAS console: independent supervisor service, restricted Termux bridge, Tailscale/LAN status, short-lived QR pairing, internal & SD storage monitoring, user/device/audit administration | [android/agent/](android/agent/) |
| **PocketNode Client** | Kotlin, Jetpack Compose, Room, WorkManager | User file manager: SAF file & folder uploads, background resumable transfers, image/PDF/text previews, Open With, sharing, starred, recent, trash, profile | [android/client/](android/client/) |
| **PocketNode Web** | React 18, TypeScript, Vite | Responsive browser file manager for laptops and mobile browsers | [web/](web/) |
| **Shared Android Core** | Jetpack Compose, Retrofit, OkHttp, EncryptedSharedPreferences, Room | Shared minimalist design tokens (`:core-ui`) and authenticated networking/cache (`:core-network`) | [android/core-ui/](android/core-ui/), [android/core-network/](android/core-network/) |
| **Termux & Tailscale Scripts** | Bash, `termux-wake-lock` | Non-rooted Android 11 installer and allowlisted start/stop/restart/status scripts | [termux/](termux/) |

---

## Key Features

- **Physical Filesystem Storage:** Uploaded files are written to configurable internal storage and optional SD card directories (`PocketNode/data/users/`, `data/.tmp/`, `trash/`, `backups/`, `logs/`), never inside SQLite.
- **Resumable & Atomic Transfers:** Uploads write to `.tmp/*.part`, verify size and SHA-256 integrity, and atomically move into place only upon completion. Downloads support HTTP `Range` (`206 Partial Content`).
- **Role-Based Security:** `Owner`, `Admin`, and `User` roles enforced at API level; `scrypt` password hashing; short-lived JWT access tokens; refresh token rotation with reuse detection; account lockout & rate limiting; device authorization & revocation; single-use 120s QR pairing tokens without embedded passwords.
- **Safe SD Card & Recovery Handling:** Detached/missing SD card paths return `503 SD_OFFLINE` without affecting internal storage or database integrity. SQLite online backups archive cleanly to ZIP snapshots.

---

## Releases (Pre-Built Android APKs)

Download the signed installable APKs from the **[GitHub Releases](https://github.com/Rizirfan/pocketserver/releases)** page:
- `pocketnode-agent-v0.1.0.apk` — Install on the host NAS phone (Owner/Admin).
- `pocketnode-client-v0.1.0.apk` — Install on client Android phones.

---

## Quick Start

### 1. NAS Host Setup (Oppo A73 5G / Android 11 in Termux)
See [docs/TERMUX_TAILSCALE_ANDROID11.md](docs/TERMUX_TAILSCALE_ANDROID11.md) for full details.
```bash
git clone https://github.com/Rizirfan/pocketserver.git ~/pocketnode
cd ~/pocketnode
bash termux/install_pocketnode_termux.sh
~/.pocketnode/bin/start_backend.sh 8443
```

### 2. Local Backend Development & Tests
```bash
cd backend
python -m venv .venv
.venv/Scripts/activate   # or source .venv/bin/activate
pip install -r requirements.txt
alembic upgrade head
pytest -v
uvicorn app.main:app --host 0.0.0.0 --port 8443
```

### 3. Web Client
```bash
cd web
npm install
npm run dev
```

### 4. Build Android Apps from Source
```bash
cd android
gradle :agent:assembleDebug :client:assembleDebug
```

---

## Documentation
- [Deployment Guide (Android 11 / Termux / Tailscale)](docs/TERMUX_TAILSCALE_ANDROID11.md)
- [REST & WebSocket API Reference](docs/API_REFERENCE.md)
