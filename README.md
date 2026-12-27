# POCK

**Your old phone. Your own private cloud.**

> POCK (short for the PocketNode/PocketGallery ecosystem) — a unified local-first app suite: **Pock Agent**, **Pock Client**, **Pock Reel**, and **Pock Gallery**. Internal package IDs/storage paths keep the `pocketnode` name for backward compatibility.

<p>
  <a href="https://github.com/Rizirfan/pocketserver/releases/latest"><img src="https://img.shields.io/github/v/release/Rizirfan/pocketserver?label=Latest%20Release&color=111111&style=for-the-badge" alt="Latest Release" /></a>
  <a href="https://github.com/Rizirfan/pocketserver/releases/tag/v0.2.27"><img src="https://img.shields.io/badge/Client-v0.2.27-000000?style=for-the-badge&logo=android&logoColor=white" alt="Client v0.2.27" /></a>
  <a href="https://github.com/Rizirfan/pocketserver/releases/tag/v0.2.27"><img src="https://img.shields.io/badge/Agent-v0.2.24-333333?style=for-the-badge&logo=android&logoColor=white" alt="Agent v0.2.24" /></a>
  <a href="https://github.com/Rizirfan/pocketserver/releases/tag/windows-v0.2.27"><img src="https://img.shields.io/badge/Desktop%20Windows-v0.2.27-0078D6?style=for-the-badge&logo=windows&logoColor=white" alt="Desktop Windows v0.2.27" /></a>
  <a href="https://github.com/Rizirfan/pocketserver/releases/tag/linux-v0.2.27"><img src="https://img.shields.io/badge/Desktop%20Linux-v0.2.27-FCC624?style=for-the-badge&logo=linux&logoColor=black" alt="Desktop Linux v0.2.27" /></a>
  <a href="https://rizirfan.github.io/pocketserver/"><img src="https://img.shields.io/badge/Docs-GitHub%20Pages-222222?style=for-the-badge&logo=githubpages&logoColor=white" alt="Documentation" /></a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Kotlin-2.2-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Media3-ExoPlayer-000000?style=flat-square" alt="Media3 ExoPlayer" />
  <img src="https://img.shields.io/badge/Backend-FastAPI%20%2B%20SQLite-009688?style=flat-square&logo=fastapi&logoColor=white" alt="FastAPI" />
  <img src="https://img.shields.io/badge/Web-React%20%2B%20Vite-61DAFB?style=flat-square&logo=react&logoColor=black" alt="React + Vite" />
  <a href="https://github.com/Rizirfan/pocketserver/stargazers"><img src="https://img.shields.io/github/stars/Rizirfan/pocketserver?style=flat-square&color=111111" alt="GitHub Stars" /></a>
</p>

## Download (Latest: Android, Windows & Linux v0.2.27)

<p>
  <a href="https://github.com/Rizirfan/pocketserver/releases/download/v0.2.27/pocketnode-client-v0.2.27.apk"><img src="https://img.shields.io/badge/Download%20Client%20APK-v0.2.27-000000?style=for-the-badge&logo=android&logoColor=white" alt="Download Pock Client APK" /></a>
  &nbsp;
  <a href="https://github.com/Rizirfan/pocketserver/releases/download/v0.2.27/pocketnode-agent-v0.2.24.apk"><img src="https://img.shields.io/badge/Download%20Agent%20APK-v0.2.24-333333?style=for-the-badge&logo=android&logoColor=white" alt="Download Pock Agent APK" /></a>
  &nbsp;
  <a href="https://github.com/Rizirfan/pocketserver/releases/download/v0.2.27/pocketnode-movies-v0.1.0.apk"><img src="https://img.shields.io/badge/Download%20Movies%20APK-v0.1.0-555555?style=for-the-badge&logo=android&logoColor=white" alt="Download Pock Reel APK" /></a>
  &nbsp;
  <a href="https://github.com/Rizirfan/pocketserver/releases/download/pocketgallery-v1.0.0/pocketgallery-v1.0.0-arm64.apk"><img src="https://img.shields.io/badge/Download%20PocketGallery%20APK-v1.0.0-007AFF?style=for-the-badge&logo=android&logoColor=white" alt="Download Pock Gallery APK" /></a>
  &nbsp;
  <a href="https://github.com/Rizirfan/pocketserver/releases/latest"><img src="https://img.shields.io/badge/All%20Releases-GitHub-555555?style=for-the-badge&logo=github&logoColor=white" alt="All GitHub Releases" /></a>
</p>

### Desktop — Windows & Linux (separate releases)

| Platform | Release tag | Downloads |
| --- | --- | --- |
| **Windows** | [`windows-v0.2.27`](https://github.com/Rizirfan/pocketserver/releases/tag/windows-v0.2.27) | `pock-client-windows-v0.2.27-setup.exe (built as Pock Client) / pocketnode-desktop-windows-v0.2.27-setup.exe (legacy name)` (installer), `pock-client-windows-v0.2.27-portable.exe / pocketnode-desktop-windows-v0.2.27-portable.exe (legacy)` (portable) |
| **Linux** | [`linux-v0.2.27`](https://github.com/Rizirfan/pocketserver/releases/tag/linux-v0.2.27) | `pock-client-linux-v0.2.27.AppImage / pocketnode-desktop-linux-v0.2.27.AppImage (legacy)`, `pock-client-linux-v0.2.27.deb / pocketnode-desktop-linux-v0.2.27.deb (legacy)` |

Pock Client Desktop combines the Android **Pock Client** and **Pock Reel** apps for your computer — same server, same account. Full guide: [docs/desktop-app.md](docs/desktop-app.md).

### Current versions

| Component | Version | Notes |
| --- | --- | --- |
| Pock Client (Android) | **0.2.27** (versionCode 32) | Video buffering/retry improvements |
| Pock Agent (Android) | **0.2.24** (versionCode 29) | Jellyfin-compatible Movies API; manual-stop reconnect fix |
| Pock Reel (Android) | **0.1.0** (versionCode 1) | First release of the standalone Movies app |
| **Pock Gallery (Android — `pocketgallery` branch)** | **1.0.0** ([`pocketgallery-v1.0.0`](https://github.com/Rizirfan/pocketserver/releases/tag/pocketgallery-v1.0.0)) | Apple Photos–inspired offline-first gallery + PocketNode LAN/HTTPS sync (`16.51 MB` ARM64 APK) |
| Pock Client Desktop (Windows/Linux) | **0.2.27** | First desktop release — Client + Movies in one app |
| Pock Web | **0.2.0** | Movies tab added (rebranded to POCK) |
| Backend (Python/FastAPI) | 0.1.3 | Visible name rebranded to POCK (env/storage IDs unchanged) |

## Documentation Website

- Full docs (install, setup, features, errors): [`docs/index.html`](docs/index.html) ([GitHub Pages](https://rizirfan.github.io/pocketserver/))
- Web app guide: [`docs/web-app.md`](docs/web-app.md)
- Recovery & factory reset guide: [`docs/recovery.md`](docs/recovery.md)

POCK (PocketNode) is a self-hosted personal NAS/private cloud platform that turns an unused Android phone into a physical storage server. Files are stored on the phone's filesystem (internal storage or SD card) and accessed from other devices over your local network or a private Tailscale network.

**No Termux needed:** the Agent app contains an embedded NAS server. Connect the old phone to Wi-Fi, tap **Start Server** in **Pock Agent**, then scan its QR (or paste its connect URL, e.g. `http://192.168.1.50:8443`) in **Pock Client** on your phone to browse photos, videos and documents. Start/Stop/Restart live in the Agent app — no Termux, no Tailscale account on the same Wi-Fi. See [docs/embedded-nas.md](docs/embedded-nas.md).

> Status: active development. Core backend, web file manager, and native Android Agent/Client apps are implemented in this repository. Validate on your target device before relying on it for important data.

## What is included

| Component | Stack | Purpose | Path |
| --- | --- | --- | --- |
| **Server (backend)** | Python, FastAPI, SQLite | REST API, auth, users, file/folder operations, shares, transfers, audit logs, backups, storage management (desktop/Termux deployment) | [`backend/`](backend/) |
| **Embedded server** | Kotlin (in Agent app) | Default on-phone NAS server: same `/api/v1` API, SQLite metadata + files on disk, no Termux/Tailscale required | [`android/agent/.../server/`](android/agent/src/main/java/com/pocketnode/agent/server/) |
| **Pock Agent (Android)** | Kotlin, Jetpack Compose | Owner/admin console on the server phone: status, users, devices, storage, logs, settings, QR pairing, embedded server start/stop/restart | [`android/agent/`](android/agent/) |
| **Pock Client (Android)** | Kotlin, Jetpack Compose | User app: scan/paste server URL or QR, then browse, upload/download, organize, share, recent/starred, profile | [`android/client/`](android/client/) |
| **Pock Reel (Android)** | Kotlin, Jetpack Compose | Standalone no-login movies app: `PocketNode/Movies/` library, Continue Watching, ExoPlayer streaming, VLC hand-off | [`android/movies/`](android/movies/) |
| **Pock Gallery (Android)** | Expo, React Native, Kotlin, Rust + SQLite | Offline-first Apple Photos–style Android gallery with 30-day Trash, `StatFs` storage dashboard, & optional POCK server sync/upload (`pocketgallery` branch) | [`pocketgallery/`](pocketgallery/README.md) |
| **Pock Client Desktop (Windows/Linux)** | Electron (React web UI) | Client + Reel for computers: Files, Movies, Shared, Transfers, Profile — separate `windows-v0.2.27` / `linux-v0.2.27` releases | [`desktop/`](desktop/) |
| **Pock Web** | React, TypeScript, Vite | Browser-based file manager + landing page (same backend API) | [`web/`](web/) |
| **Termux scripts** | Bash | Legacy Android/Termux install/start/stop helpers for the Python backend (no longer required by the Android apps) | [`termux/`](termux/), [`infrastructure/termux/`](infrastructure/termux/) |

## Key features (implemented)

- **Real filesystem storage:** file contents are stored on disk; SQLite stores metadata only.
- **Auth & sessions:** owner bootstrap, login, refresh-token rotation, logout, session revocation, QR pairing.
- **Roles & permissions:** `owner`, `admin`, `user` roles enforced on the backend; per-item shares.
- **File operations:** upload, download (including Range), rename, move/copy, delete/trash/restore, search, recent, starred.
- **Storage management:** internal storage + optional SD card root, quota enforcement, usage stats, low-space warnings.
- **Admin:** health/monitor endpoints, audit logs, backups, settings, device/session management.
- **Safety:** path sanitization/traversal protection, rate limiting, password hashing, no arbitrary remote command execution.
- **Automatic LAN reconnect (no rescan):** Agent advertises `_pocketnode._tcp.` via mDNS/NSD with a stable `server_id`; Client auto-discovers changed Wi-Fi IPs and reconnects immediately when returning home or resuming the app.
- **Fast media streaming & B/W gallery viewers:** Client streams videos directly via Media3 ExoPlayer (HTTP Range seeking with `RandomAccessFile.seek()` on server) and loads images via authenticated Coil with memory + 128 MB disk cache. Both Agent and Client feature full-screen monochrome black & white image/video viewers with pinch-to-zoom, double-tap seek, playback speed (`0.5×`–`2×`), fullscreen landscape toggle, and info sheets.
- **Pill bottom navigation:** Smooth Material 3–style expanding pill indicator with haptic feedback in both Agent and Client apps.
- **Quick Msg (`/msg`) & Movies (`/movies`) web apps:** LAN-only, no-login web pages served directly by Agent matching PocketNode's default blue palette and sidebar/bottom-nav layout with crisp SVG icons and 3 themes (Light, Dark, Midnight). Quick Msg stores compact snippets in minimal bytes (`quick_msg.json`, max 100 entries); Movies auto-creates `PocketNode/Movies/` and streams video directly with HTTP `Range` seeking.
- **Connection stability & LAN speed:** HTTP/1.1 Keep-Alive on `EmbeddedNasServer`, locked server port with IPv4-only NSD discovery, `WIFI_MODE_FULL_LOW_LATENCY` `WifiLock` + `PARTIAL_WAKE_LOCK` in Agent, and direct HTTP Range streaming in the Web file preview modal.
- **Share & immersive video fixes:** Sharing works by username or UUID with proper recipient read/write permissions; video rotation is seamless (`configChanges`) with true immersive system-bar hiding.
- **Desktop apps (Windows & Linux):** Electron builds of Client + Movies (`desktop/`, v0.2.27) with drag-and-drop uploads, Range previews, and a Movies tab with Continue Watching; MKV/AC3 hands off to VLC. Separate releases: `windows-v0.2.27`, `linux-v0.2.27` — see [docs/desktop-app.md](docs/desktop-app.md).
- **Jellyfin-compatible Movies API:** Agent serves a minimal Jellyfin API on port 8443 backed by `PocketNode/Movies/`, so official Jellyfin Android/TV/Web clients can browse and stream your movies directly.
- **Faster, stall-free video:** Client video player uses tuned ExoPlayer buffering (1s fast-start, 60s read-ahead, 10s back-buffer) with one automatic retry from the current position; the server-stopped state is now remembered so reconnect doesn't fight a manual stop.
- **Recovery & factory reset:** forgotten usernames can be listed and passwords reset (owner/admin/client) **only on the server device** (Agent app “Forgot username or password?”, loopback API, or `python -m app.recovery_cli`), and an owner-only factory reset erases all data and creates a fresh admin server account. See [docs/recovery.md](docs/recovery.md).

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
  ├─ PocketNode Movies  (Android movies app, no login)
  ├─ PocketNode Desktop (Windows/Linux Electron app: Client + Movies)
  └─ PocketNode Web     (browser)
```

See [docs/architecture.md](docs/architecture.md) for details.

Web app guide (run and open the web app, including from a mobile): [docs/web-app.md](docs/web-app.md).

## Quick start (backend / POCK server)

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

### 5. Pock Client Desktop (Windows & Linux)

Download the installer from the separate desktop releases
([Windows `windows-v0.2.27`](https://github.com/Rizirfan/pocketserver/releases/tag/windows-v0.2.27) ·
[Linux `linux-v0.2.27`](https://github.com/Rizirfan/pocketserver/releases/tag/linux-v0.2.27)),
or build from source:

```bash
cd desktop
npm install
npm run dist:win     # Windows setup + portable .exe
npm run dist:linux   # Linux AppImage + .deb (build on Linux)
```

Then: start the server in Agent → enter its connect URL in Pock Client Desktop
Desktop → sign in → use **Files** and **Movies**. Full guide:
[docs/desktop-app.md](docs/desktop-app.md).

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
- [Recovery & Factory Reset](docs/recovery.md)
- [Desktop App Guide (Windows/Linux)](docs/desktop-app.md)
- [Embedded NAS Server Guide](docs/embedded-nas.md)
- [All Features](docs/features.md)
- [Troubleshooting & Error Reference](docs/troubleshooting.md)
- [Getting Started](docs/getting-started.md)
- [Architecture](docs/architecture.md)
- [User Guide](docs/user-guide.md)
- [Admin Guide](docs/admin-guide.md)
- [Security](docs/security.md)
- [Termux / Tailscale (Android 11 notes)](docs/TERMUX_TAILSCALE_ANDROID11.md)
- [API Reference](docs/API_REFERENCE.md)

## Security & honesty notes

- POCK is intended for **private self-hosted use** (LAN or Tailscale). Do **not** expose it directly to the public internet by default.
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
