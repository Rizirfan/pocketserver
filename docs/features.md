# PocketNode Features (Client v0.2.27 / Agent v0.2.24 / Desktop v0.2.27)

PocketNode turns an unused Android phone into a private, self-hosted NAS / personal cloud with **zero cloud accounts** required. All files stay on your device's physical storage.

## 1. PocketNode Agent (Server Phone Console)

- **Embedded NAS Server (No Termux Needed)**: Built-in Kotlin HTTP server + SQLite metadata store running on port `8443` over your local Wi-Fi / LAN.
- **Enterprise Monitoring Dashboard (`Home`)**:
  - Live `● Online / Offline` status pill, owner/uptime header, and 4 circular ring gauges (**CPU**, **RAM**, **Disk**, **Net**).
  - Status summary strip (warnings, authorized devices, active users).
  - Side-by-side **CPU Load** and **Memory** sparkline charts.
  - **Quick Actions** deck (**Restart / Start NAS**, **Pair QR**, **Backups**, **Logs**).
  - **Live Upload & Download Monitor** right on the Home screen powered by `LiveTransferTracker` — shows real-time speed (`↑ / ↓`), active counts, session bytes, segmented filter tabs (`All / Up / Down`), per-file progress bars, username/IP metadata, and history clear.
- **Server Control (`Server`)**: 2×2 service control deck (`Start NAS`, `Restart`, `Stop NAS`, `Health Check`), CPU sparkline, RAM allocation bar, auto-restart & boot policies, inline port config, and dark monospace **Live Console** (Backend / Agent logs).
- **Network & Pairing (`Network`)**: Live throughput sparkline, Latency / Transfers / Devices strip, highlighted copyable **Connect URL**, LAN & optional Tailscale IPs, MagicDNS config, **QR Pairing** with custom `PocketDropdownCard` account selector, diagnostics, and authorized devices revocation.
- **Storage & Backups (`Storage`)**: Aggregate **Array Health** summary, per-volume cards (**Used / Free / PocketNode**), **DB Backup** & **Full Backup** snapshots, and external SD card path config.
- **Root File Explorer (`Files`)**: Full server-phone filesystem access (owner/admin enforced on backend) with `.. (Parent Directory)` card, breadcrumbs, and custom `PocketDropdownCard` (**Rename / Delete**).
- **Administration (`More`)**: Users & quotas management (eye-icon password toggle on Create & Edit dialogs), Devices & Audit logs, NAS settings, minimal **3-icon Theme Switcher (`Default / Light / Dark`)**, and **Home Screen Widgets**.
- **Native Dark Home Screen Widgets**:
  - **2×2 Status Widget**: Live online/offline dot, RAM %, Disk %, live transfer count, status pill.
  - **4×2 Telemetry & Controls Widget**: Live `↑ / ↓` counts, RAM & Storage progress bars, and working **Open Console / Restart NAS / Refresh** buttons.
  - One-tap **Add to Home Screen** pinning from **More → Home Screen Widgets**.

## 2. PocketNode Client (User Mobile App)

- **Enterprise Cloud Redesign (5 Tabs)**:
  - **Home**: Connection selector pill + notifications/transfers bell, time-based greeting, search bar, **Storage Pool** card with multi-color segmented bar (`Photos / Documents / Media / Archive`) and **Upload File / Pair Device** buttons, 2×2 **Pinned Folders**, and **Priority Activity**.
  - **Files**: Grid/List toggle, underline tabs (**My Files / Starred / Trash**), search & sort bar, 2×2 folder cards with `Drive` badge, colored file-type badges (`PDF` red, `W` blue, `X` green, `P` orange, `ZIP` amber, media icons), multi-select, and circular **`+` FAB** (Upload Files / Upload Folder / New Folder).
  - **Shared**: Pill filters (**All Shared / Shared with Me / Shared by Me**), permission badges (`Editor` / `View Only`), and working 3-dot menus.
  - **Recent**: Date-grouped activity (**TODAY / YESTERDAY / THIS WEEK**), mode filter, and working 3-dot menus.
  - **Profile**: Initials avatar & role header, **Quota Allocation** card, expandable **Change Password** (redesigned eye-icon pill toggle) & **Active Sessions**, **Sync & Offline Storage**, **Transfer Queue**, minimal **3-icon Theme Switcher (`Default / Light / Dark`)**, and **Sign Out**.
- **Custom Dropdown Action Cards (`PocketDropdownCard`)**: Every 3-dot button across Home, Files, Shared, and Recent opens a crisp white popup card with colored icon badges for **Open**, **Download**, **Star/Unstar**, **Rename**, **Duplicate**, **Share**, **Move to Trash**, and **Revoke Access**.
- **Consistent UI & Feedback**: Pure white dialogs & alert snackbars with crisp black text, uniform `6dp` buttons, and redesigned `PasswordEyeToggle` pills across every password field.

## 3. PocketNode Movies (Android app & web/desktop)

- **Standalone Movies app (Android, v0.1.0)**: no-login LAN library from `PocketNode/Movies/` on the server phone — hero banner, Continue Watching, poster grid, messy-filename parsing (clean title, year, language, badges like `1080P`/`DD 5.1`/`x264`), resume points, ExoPlayer Range streaming, and "Open in VLC" for MKV/AC3.
- **Jellyfin-compatible API (in Agent)**: the embedded server also serves a minimal Jellyfin API on the same port `8443`, so official Jellyfin Android/TV/Web clients can browse and play `PocketNode/Movies/` directly.
- **Movies web page (`/movies`)**: LAN-only, no-login page served by Agent with the same library and Range streaming.

## 4. PocketNode Desktop (Windows & Linux, v0.2.27)

- **Client + Movies in one Electron app**: sign in with the same server URL/credentials (or QR pairing payload), then Dashboard / Files / **Movies** / Shared / Transfers / Profile.
- **Files**: drag-and-drop chunked uploads, search/sort/filter, star/rename/duplicate/share, trash/restore, image/video/audio/PDF/text previews via HTTP Range.
- **Movies**: featured film, Continue Watching with local resume points, poster grid, search by title/language/badge; MKV/AC3 falls back to "Open in VLC".
- Separate releases: Windows `windows-v0.2.27`, Linux `linux-v0.2.27`. See [Desktop App Guide](desktop-app.md).

## 5. PocketNode Web App (Browser & Embedded)

- **Bundled Inside Agent**: Built web assets (`web/dist/`) are synced directly into `android/agent/src/main/assets/webapp/` and served by the embedded NAS server.
- **Client-Matched Design**: Royal blue `#2557d6` theme, custom `.card-menu` dropdown cards, multi-color storage legend bar, `.ftype-badge` colors, and centered `.pwd-eye-btn` password toggles.
- **Mobile Responsive**: Sticky top bar, zero horizontal overflow, true 2-column mobile file grid, unclipped floating dropdown menus, bottom-sheet modals, and bottom navigation bar with active top indicator bar.
- **Icon-Based Theme Switcher**: `Monitor` (**Default**) / `Sun` (**Light**) / `Moon` (**Dark**) persisted in `localStorage`.

## 6. Shared Security & Storage Guarantees

- Real filesystem storage under `PocketNode/{Images,Videos,Audio,Documents,Others}/`; SQLite holds metadata only.
- JWT access tokens + rotating refresh tokens + device revocation.
- Path traversal protection, rate limiting, password hashing, and role enforcement (`owner`, `admin`, `user`).
- Chunked uploads with pause/resume/cancel & SHA-256 verification.
