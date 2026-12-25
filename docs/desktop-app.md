# PocketNode Desktop — Windows & Linux Guide

PocketNode Desktop is the Windows/Linux version of the **PocketNode Client**
and **Movies** apps. It is a separate download from the Android APKs, but it
talks to exactly the same server (PocketNode Agent on your old phone, or the
Python backend) over your LAN or Tailscale network. Nothing about your
server, accounts, or files changes when you add a desktop.

| Release | Tag | Installer files |
| --- | --- | --- |
| Android (Agent + Client + Movies) | `v0.2.27` | `pocketnode-agent-v0.2.24.apk`, `pocketnode-client-v0.2.27.apk`, `pocketnode-movies-v0.1.0.apk` |
| Windows Desktop | `windows-v0.2.27` | `pocketnode-desktop-windows-v0.2.27-setup.exe` (installer), `pocketnode-desktop-windows-v0.2.27-portable.exe` (no install) |
| Linux Desktop | `linux-v0.2.27` | `pocketnode-desktop-linux-v0.2.27.AppImage`, `pocketnode-desktop-linux-v0.2.27.deb` |

Download links: <https://github.com/Rizirfan/pocketserver/releases>

## Current versions (this release)

| Component | Version | Notes |
| --- | --- | --- |
| PocketNode Client (Android) | **0.2.27** (versionCode 32) | Video buffering/retry improvements |
| PocketNode Agent (Android) | **0.2.24** (versionCode 29) | Jellyfin-compatible Movies API, manual-stop reconnect fix |
| PocketNode Movies (Android) | **0.1.0** (versionCode 1) | First release of the standalone Movies app |
| PocketNode Desktop (Windows/Linux) | **0.2.27** | First desktop release; Client + Movies in one app |
| PocketNode Web | **0.2.0** | Movies tab added |
| PocketNode Backend (Python) | 0.1.3 | Unchanged in this release |

## How the desktop app works

The desktop app (`desktop/`) is built with Electron and reuses the React
web app in `web/` — the same code that powers the browser file manager.
Sign-in, folders, uploads/downloads, sharing, previews, and transfers work
exactly as in the web UI, plus a dedicated **Movies** section ported from
the Android Movies app (`GET /api/v1/movies` library in
`PocketNode/Movies/` on the server phone, HTTP Range streaming, resume
points saved locally per computer).

## Install — Windows

1. Download `pocketnode-desktop-windows-v0.2.27-setup.exe` from the
   `windows-v0.2.27` release, or run the portable `.exe` directly.
2. Run the installer (unsigned build: if Windows SmartScreen warns, choose
   **More info → Run anyway**).
3. Start **PocketNode** from the desktop/Start menu.

## Install — Linux

- **AppImage (any distro):** download `pocketnode-desktop-linux-v0.2.27.AppImage`,
  then `chmod +x PocketNode-...AppImage && ./PocketNode-...AppImage`.
  If it won't start due to FUSE, run with `--appimage-extract-and-run`.
- **Debian/Ubuntu (.deb):** `sudo apt install ./pocketnode-desktop-linux-v0.2.27.deb`,
  then launch **PocketNode** from your app menu.

## Connect to your server

1. On the server phone, open **PocketNode Agent → Start Server** (same
   Wi-Fi/LAN as the computer, or connect the computer to your Tailscale).
2. Copy the connect URL from Agent → **Network**, e.g.
   `http://192.168.1.50:8443`.
3. In PocketNode Desktop, enter that URL on the sign-in screen and sign in
   with your username/password — or paste a QR pairing payload generated
   in Agent (camera QR scanning is a phone/web feature; paste works
   everywhere).
4. You land on the dashboard. Everything is stored on the server phone;
   the desktop holds only your session token and movie resume points.

## Using PocketNode Desktop

- **Dashboard** — storage/quota, server status, quick folders, recent files.
- **Files** — browse folders (list/grid), upload with drag-and-drop, create
  folders, search, sort/filter, star, rename, duplicate, share, trash/restore,
  and preview images/video/audio/PDF/text. Downloads save through your
  browser download flow to your normal Downloads folder.
- **Movies** — the movie library from `PocketNode/Movies/` on the server:
  featured film, **Continue Watching** (resume points), poster grid, and
  search by title/language/quality (e.g. `1080P`, `DD 5.1`). Play streams
  over HTTP Range so seeking is instant; playback position resumes where
  you left off on that computer.
  - **MKV/AC3 note:** Chromium (Electron) cannot decode some MKV + DD 5.1
    files. If a movie shows a codec error, use **Open in VLC / External
    Player** (install VLC) or **Save** to download it. MP4/WebM play natively.
- **Shared** — items shared with you / by you.
- **Transfers** — in-session upload/download progress.
- **Profile** — account, server URL, change password, active sessions.

## Build from source

Requires Node 18+ (CI uses Node 22):

```bash
cd desktop
npm install
npm run dist:win     # Windows installers -> desktop/release/
npm run dist:linux   # Linux AppImage + deb (run on a Linux host)
npm start            # run unpackaged
```

Linux installers must be built on Linux. The GitHub Actions workflow
`.github/workflows/desktop.yml` builds both platforms on every
`windows-v*` / `linux-v*` tag or manual run.

## Troubleshooting

- **Can't sign in / server unreachable** — confirm the phone's Agent server
  is started, both devices are on the same Wi-Fi/LAN (or Tailscale), and the
  URL includes port `8443` with no trailing slash issues.
- **Movies list is empty** — add `.mp4/.mkv/.webm/.mov` files to
  `PocketNode/Movies/` on the server phone, then tap **Refresh**.
- **Movie plays silently or not at all** — MKV/AC3 codec issue; use
  **Open in VLC** as described above.
- **SmartScreen / unsigned warning (Windows)** — expected for unsigned
  builds; verify the download came from the GitHub release above.

See also: [Getting Started](getting-started.md) ·
[User Guide](user-guide.md) · [Features](features.md) ·
[Embedded NAS](embedded-nas.md) · [Web App](web-app.md)
