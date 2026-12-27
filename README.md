# POCK

**Your old phone. Your own private cloud.**

> POCK (the PocketNode ecosystem) is a local-first private NAS & media suite made of **three focused Android apps** — **Pock Agent**, **Pock Drive**, and **Pock Gallery** — plus **Pock Desktop** (Windows/Linux) and **Pock Web**.

<p>
  <a href="https://github.com/Rizirfan/pocketserver/releases/latest"><img src="https://img.shields.io/github/v/release/Rizirfan/pocketserver?label=Latest%20Release&color=111111&style=for-the-badge" alt="Latest Release" /></a>
  <a href="https://rizirfan.github.io/pocketserver/"><img src="https://img.shields.io/badge/Docs-GitHub%20Pages-2563EB?style=for-the-badge&logo=githubpages&logoColor=white" alt="Documentation" /></a>
</p>

## Applications

| Component | Stack | Purpose | Path |
|---|---|---|---|
| **Pock Agent** | Kotlin, Jetpack Compose | Embedded NAS server (`:8443`), owner/admin console, users, quotas, QR pairing, backups, widgets | [`android/agent/`](android/agent/) |
| **Pock Drive** | React Native (Expo 58), Kotlin, Rust SQLite WAL | Unified Apple Files–style Drive + built-in Doc/Text/PDF/ZIP viewer & editor + Audio Player + Cinema Movies Player | [`pocketdrive/`](pocketdrive/README.md) |
| **Pock Gallery** | React Native (Expo 58), Kotlin, Rust SQLite WAL | Offline-first Apple Photos–style Photo & Video Gallery with 30-day Trash, `StatFs` storage dashboard, & POCK sync | [`pocketgallery/`](pocketgallery/README.md) |
| **Pock Desktop** | Electron + React | Windows & Linux desktop app combining Drive and Movies | [`desktop/`](desktop/) |
| **Pock Web** | React, TypeScript, Vite | Embedded browser file manager, `/movies`, and `/msg` served by Pock Agent | [`web/`](web/) |
| **Python Backend** | Python, FastAPI, SQLite | Optional standalone backend (desktop / Termux), API-compatible with Pock Agent | [`backend/`](backend/) |

## Prebuilt Android APKs

Latest ARM64 / Android APKs are stored in [`assets/apks/`](assets/apks/) (and mirrored in [`dist_apks/`](dist_apks/) locally), and published as version-named assets in the [`v1.1.0` release](https://github.com/Rizirfan/pocketserver/releases/tag/v1.1.0):

- [`pock-agent.apk`](assets/apks/pock-agent.apk) — Server & admin console (`24.0 MB`, v0.2.24)
- [`pock-drive.apk`](assets/apks/pock-drive.apk) — Unified Drive, Docs/Audio studio & Cinema Movies (`15.4 MB`, v1.0.0 ARM64 release)
- [`pock-gallery.apk`](assets/apks/pock-gallery.apk) — Offline-first Photo & Video Gallery + Sync (`16.4 MB`, v1.1.0 ARM64 release)

## Quick Start (No Termux Required)

1. Install **Pock Agent** (`pock-agent.apk`) on your unused Android phone, connect to Wi-Fi, tap **Start Server**, and create the **Owner** account.
2. In **Agent → Network**, copy your LAN URL (e.g. `http://192.168.1.50:8443`) or generate a 120s **Pairing QR**.
3. Install **Pock Drive** (`pock-drive.apk`) and/or **Pock Gallery** (`pock-gallery.apk`) on your daily phone and tap **Find on Wi-Fi** or **Scan QR**.
4. Optionally visit `http://<phone-ip>:8443` in any browser for **Pock Web**, `/movies`, and `/msg`.

## Build from Source

```bash
# Pock Web (bundled into Agent assets)
cd web && npm install && npm run build

# Pock Agent
cd ../android && gradle :agent:assembleDebug

# Pock Drive (ARM64 Release APK)
cd ../pocketdrive
npm install --legacy-peer-deps && npm run typecheck && npm test
cd rust && cargo test --offline && cd ..
npx expo prebuild --platform android --no-install
cd android && ./gradlew assembleRelease --no-daemon

# Pock Gallery (ARM64 Release APK)
cd ../../pocketgallery
npm install && npm run typecheck && npm test
npx expo prebuild --platform android --no-install
cd android && ./gradlew assembleRelease --no-daemon
```

## Documentation

- **HTML Docs Portal (GitHub Pages):** https://rizirfan.github.io/pocketserver/ ([`docs/index.html`](docs/index.html))
- [Getting Started](docs/getting-started.html)
- [Apps & Features](docs/apps.html)
- [REST & WebSocket API Reference](docs/api.html)
- [Recovery & Security](docs/recovery-security.html)
- [Troubleshooting & Build Fixes](docs/troubleshooting.html)

## Developer & Support

- Developer: [Rizirfan](https://github.com/Rizirfan)
- Project: https://github.com/Rizirfan/pocketserver
- Issues: https://github.com/Rizirfan/pocketserver/issues
- Releases: https://github.com/Rizirfan/pocketserver/releases
