# PocketNode without Termux: embedded NAS server (two-app flow)

Since v0.2.0 the server runs **inside the PocketNode Agent app** on the old
phone. No Termux and no Tailscale account is required: both phones just join
the same Wi-Fi network.

## How it works

```text
Old phone (server)                      Your phone (user)
──────────────────                      ─────────────────
PocketNode Agent app                    PocketNode (User) app
 ├─ Embedded NAS server (:8443)   Wi-Fi  ├─ Scan QR  ─┐
 │   ├─ SQLite metadata DB       ◄──────┤  or paste URL │
 │   └─ Files on storage                ├─ Sign in (username/password or QR)
 └─ Start / Stop / Restart (no Termux)  └─ Browse · photos · videos · docs
                                            upload / download / share
```

- Agent: `android/agent/.../server/EmbeddedNasServer.kt` + `NasStore.kt`
  (pure Kotlin/JDK `ServerSocket`, SQLite metadata, user files stored by
  type in the visible **`PocketNode/`** folder described below — never in
  the app cache).
  It implements the same `/api/v1/...` contract as the Python backend in
  `backend/`, so the Agent, User and Web apps work against either server.
- The Agent's foreground supervisor service
  (`AgentSupervisorService`) hosts the embedded server, shows the LAN URL in
  its notification, and auto-recovers it in-process if it becomes unreachable
  (unless you pressed Stop).
- The old Termux→Python flow still works for desktop/Termux deployments and
  is API-compatible, but it is no longer needed on the server phone.

## First-run steps

1. Install **PocketNode Agent** on the old/server phone and **PocketNode**
   (User) on your phone (same Wi-Fi).
2. On the server phone: connect to Wi-Fi → open Agent → **Start Server** →
   create the owner account (first run) and sign in.
3. Agent → **Network** tab: copy the *connect URL*
   (e.g. `http://192.168.1.50:8443`) or tap **Generate Pairing QR Code**.
4. On your phone: open the User app → **QR / URL** →
   **Scan QR Code** (camera), or paste the connect URL and tap **Connect** →
   sign in with username/password. With a pairing QR you are signed in
   directly (the code is single-use, ~120 seconds, and contains no password).
5. Browse/upload/download photos, videos and documents from the User app.
   Use the Agent's **Server** tab anytime to Start/Stop/Restart the server —
   no Termux needed.

Outside your home Wi-Fi the server phone is only reachable via the optional
Tailscale/MagicDNS URL shown in the same Network tab. PocketNode does not
expose itself to the public internet by itself.

## Where files are stored on the server phone

Uploads are placed by file type in the phone's visible storage:

```text
/storage/emulated/0/PocketNode/
├─ Images/       photos (image/*)
├─ Videos/       videos (video/*)
├─ Audio/        music & audio (audio/*, mp3/flac/…)
├─ Documents/    pdf, office documents, text files
├─ Others/       archives, everything else
└─ .pocketnode/  internal only (tmp uploads, backups, trash)
```

- To write there on Android 11+, grant **Allow PocketNode Files Access**
  in Agent → Server (All-files-access / `MANAGE_EXTERNAL_STORAGE`), then
  Restart the server. Granted access is remembered; existing files are
  moved automatically when the location switches.
- Without that permission the identical layout is used inside
  `Android/data/com.pocketnode.agent/files/PocketNode/` as a fallback.
- App-virtual folders in the User app are metadata (SQLite); the physical
  file always lives in its category folder above. Trashed files move to
  `PocketNode/.pocketnode/trash/` until restored or permanently deleted.
- User files are **never** written to the app cache directory.

## Notes & limits

- Access tokens expire after 15 minutes and are refreshed automatically;
  refresh tokens are rotated and last 30 days (same policy as the Python
  backend).
- Large uploads from the User app use the resumable chunked-transfer API.
  The direct multipart upload endpoint caps request bodies at 512 MB.
- PDF/video preview uses HTTP Range requests (206) on the embedded server.
- Backups created from the Agent contain a metadata manifest (+ the SQLite
  DB, + file bytes for a full snapshot) as a `.zip` under
  `PocketNode/backups/`. They are snapshots for recovery, not a migration
  into the Python backend's database schema.
- An SD-card volume can be configured in Agent → Storage (`sd_card_path`
  setting); user file storage defaults to the app's internal files area,
  which is the reliable writable location on modern Android.
- Android may kill long-running foreground services under aggressive battery
  savers; allow PocketNode Agent to run in the background / exempt it from
  battery optimization on the server phone.
