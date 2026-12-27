# Pock Client Desktop (Windows & Linux)

Electron port of the Android **Client** (`android/client`) and **Movies**
(`android/movies`) apps. Instead of rewriting the Jetpack Compose UIs, it
reuses the existing React web app (`../web`), which already implements the
same `/api/v1` file-manager client, and adds a Movies tab ported from
`MoviesViewModel.kt` / `MovieModels.kt` (`web/src/movies.ts`,
`web/src/components/MoviesView.tsx`): clean-title parsing, badges
(1080P/DD5.1/…), Continue Watching (localStorage resume points), search,
details, and Range streaming via `<video>` with an “Open in VLC” fallback
for MKV/AC3 files Chromium can't decode.

Current desktop version: **0.2.27** — released separately from Android:
Windows tag `windows-v0.2.27`, Linux tag `linux-v0.2.27`. Full guide: [`../docs/desktop-app.md`](../docs/desktop-app.md).

The server phone (Agent app / Python backend on port 8443) is unchanged.

## Build

Requires Node 18+.

```bash
cd desktop
npm install

npm run dist:win     # Windows: release/Pock Client Setup *.exe (NSIS) + portable *.exe
npm run dist:linux   # Linux:   release/*.AppImage + *.deb   (build on Linux for Linux)
npm run dist         # both from one machine where targets are supported

npm start            # run unpackaged (rebuilds web/ first)
```

`build:web` runs the Vite build with `--base=./` into `desktop/web-dist/`
so assets resolve under Electron's `file://` loading.

Linux note: build the Linux targets on Linux (AppImage/deb tooling, and
`fakeroot`/`dpkg` for `.deb`). Windows targets build fine on Windows;
building them on Linux needs Wine. Use GitHub Actions (`.github/workflows/desktop.yml`)
to produce both from CI.

## Run

Install, launch Pock Client, enter the server URL shown in the Agent app
(e.g. `http://192.168.1.50:8443`), sign in (or paste a QR pairing payload),
then use **Files** for the Client features and **Movies** for the movie
library. Both talk to the same server over your LAN (or Tailscale).

Dev: `POCKETNODE_DEV_URL=http://localhost:5173 npm run dev` (with `npm run dev` running in `web/`).

## Releases

| Platform | Tag | Files |
| --- | --- | --- |
| Windows | `windows-v0.2.27` | `pocketnode-desktop-windows-v0.2.27-setup.exe`, `pocketnode-desktop-windows-v0.2.27-portable.exe` |
| Linux | `linux-v0.2.27` | `pocketnode-desktop-linux-v0.2.27.AppImage`, `pocketnode-desktop-linux-v0.2.27.deb` |

