# PocketNode on Oppo A73 5G (Android 11) — Termux & Tailscale Deployment Guide

## 1. Architecture & Constraints on Non-Rooted Android 11

- **No Root Assumed:** PocketNode runs the Python + FastAPI backend inside **Termux** as an unprivileged user process, while **PocketNode Agent** runs as a separate Android application with an independent `ForegroundService` (`AgentSupervisorService`).
- **Physical Storage Paths:**
  - Internal shared storage: `/storage/emulated/0/PocketNode` (accessible to Termux after running `termux-setup-storage`).
  - Optional SD Card: On Android 11 without root, Termux can only write to its app-specific directory on the removable SD card (e.g., `/storage/<SD-UUID>/Android/data/com.termux/files/PocketNode`). Configure `POCKETNODE_SD_ROOT` to that writable path or via Agent Storage settings.
  - **SD Card Removal Safety:** If the SD card is unmounted/ejected, `/api/v1/admin/storage` reports `mounted: false` and blocks writes to `sd_card` with HTTP `503 STORAGE_OFFLINE` without affecting internal storage or SQLite metadata.
- **Background & Doze Limitations (Oppo ColorOS 11 / Android 11):**
  - Android 11 / ColorOS aggressively kills background processes and throttles CPU/network unless exempted.
  - **Required manual steps on the Oppo A73 5G:**
    1. Disable battery optimization ("Don't optimize" / "Allow background activity") for **Termux**, **Tailscale**, and **PocketNode Agent**.
    2. Lock Termux and PocketNode Agent in Recent Apps if ColorOS requires it.
    3. Run `termux-wake-lock` (handled automatically by `start_backend.sh`).
    4. Keep the device plugged into reliable power when operating as a 24/7 NAS.
  - **Availability Honesty:** Uninterrupted 24/7 uptime cannot be guaranteed on stock ColorOS if the OS kills Termux under extreme memory pressure; `AgentSupervisorService` monitors `/api/v1/health` every 15 seconds and triggers `start_backend.sh` via the restricted Termux bridge when auto-recovery is enabled.

## 2. Restricted Agent-to-Termux Bridge

- PocketNode Agent uses `com.termux.RUN_COMMAND` solely to execute four allowlisted scripts in `/data/data/com.termux/files/home/.pocketnode/bin/`:
  - `start_backend.sh`
  - `stop_backend.sh`
  - `restart_backend.sh`
  - `status_backend.sh`
- No arbitrary shell commands or remote terminal endpoints exist in either the Agent or the FastAPI backend.

## 3. Tailscale Private Network & HTTPS

1. Install **Tailscale** on the Oppo A73 5G and sign in to your tailnet.
2. Enable **Tailscale Serve** (recommended for HTTPS over your tailnet):
   - Forward local HTTP backend (`127.0.0.1:8443`) over Tailscale HTTPS (`https://<oppo-hostname>.<tailnet>.ts.net`).
   - Or connect directly via the Tailscale CGNAT IP (`100.x.x.x:8443`) on your private tailnet.
3. Never expose port `8443` to public router port-forwarding.
4. QR Pairing: Agent generates a 120-second, single-use pairing code (`POST /api/v1/auth/qr-pairing`). No passwords or permanent secrets are embedded in the QR code, and clients must still be on the authorized Tailscale network to reach the server.

## 4. Installation Steps inside Termux

```bash
cd ~/pocketnode
bash termux/install_pocketnode_termux.sh
~/.pocketnode/bin/start_backend.sh 8443
```
