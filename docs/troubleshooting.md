# Troubleshooting & Error Reference

Complete guide to common errors across **PocketNode Agent**, **PocketNode Client**, **PocketNode Web**, and **builds**.

## Server & Network Errors

| Error / Symptom | Likely Cause | Fix |
| --- | --- | --- |
| **NAS server offline / won't start** | Port `8443` already used by another app | Change the port in **Agent → Server → Runtime Policy** (e.g. `8444`), save, and tap **Start NAS**. |
| **Embedded server did not respond yet** | Slow startup or blocked socket | Check **Agent → Server → Live Console (Agent/Backend logs)** and tap **Health Check**. |
| **Client can't connect from another phone** | Using `127.0.0.1` or different Wi-Fi | Connect both phones to the **same Wi-Fi**. Use the server phone's LAN IP (e.g. `http://192.168.1.50:8443`) shown in **Agent → Network**. |
| **No pairing QR yet** | Server phone is not connected to Wi-Fi | Connect the server phone to Wi-Fi first; loopback addresses only work on the server phone itself. |
| **Router/AP isolation blocks access** | Guest Wi-Fi blocks peer-to-peer traffic | Disable client/AP isolation on your router or switch to a private home network / Tailscale. |
| **Tailscale connected but unreachable** | Wrong IP or tailnet mismatch | Use the `100.x.y.z` Tailscale IP, confirm both devices are in the same tailnet, and check `http://<ip>:8443/health`. |
| **Server stops when phone sleeps** | Aggressive OEM battery killing | Open **Agent → More → NAS Settings**, disable battery optimization for PocketNode Agent, and enable **Start on device boot**. |

## Auth, Session & Permission Errors

| Error / Symptom | Likely Cause | Fix |
| --- | --- | --- |
| **Session expired or device revoked** | Refresh token expired or admin revoked device | Sign in again or scan a fresh pairing QR from **Agent → Network**. |
| **Invalid username or password** | Typo or wrong account | Use the **eye-icon toggle** to verify your password; check username casing. |
| **Account locked out** | Repeated failed login attempts | Wait for `POCKETNODE_LOCKOUT_MINUTES` to expire or reset via Owner/Admin. |
| **Requires Owner or Admin role** | Signing into Agent with a `user` role | Use the owner/admin account in Agent; regular users must use **PocketNode Client**. |
| **Setup already completed** | Calling bootstrap when an owner already exists | Sign in with the existing owner account. |
| **403 Forbidden on Root Files** | Client/user trying to access admin endpoints | Root filesystem browsing is restricted strictly to **PocketNode Agent** (`owner`/`admin`). |

## File, Upload & Download Errors

| Error / Symptom | Likely Cause | Fix |
| --- | --- | --- |
| **Quota exceeded** | User reached assigned storage quota | Delete unused files/empty Trash or increase quota in **Agent → More → Users & Quotas**. |
| **413 PAYLOAD_TOO_LARGE** | Single multipart upload over 512 MB | Use chunked transfer upload (automatic in the Client app). |
| **SHA-256 mismatch** | File corrupted during transit | Retry upload on a stable Wi-Fi connection. |
| **Stored file missing on disk** | File moved/deleted externally | Refresh metadata or restore from the latest backup in **Agent → Storage**. |
| **SD card not detected** | Wrong mount path or unmounted card | Verify the device-specific SD path in **Agent → Storage → External SD Path**. |

## Widget & Theme Issues

| Symptom | Fix |
| --- | --- |
| **Widget not pinning on Home Screen** | Some launchers block programmatic pinning. Long-press your Home Screen → **Widgets** → **PocketNode Agent** → drag 2×2 or 4×2 widget. |
| **Widget shows stale numbers** | Tap **Refresh** on the 4×2 widget or **Refresh All Placed Widgets** inside **Agent → More → Home Screen Widgets**. |
| **Theme stays light/dark after changing** | Update to **v0.5.3+**, which syncs `ThemeManager` directly with `PocketThemeState` and tracks system dark mode for **Default**. |

## Build & Developer Errors

| Error | Fix |
| --- | --- |
| **Gradle `JAVA_HOME` invalid** | Point `JAVA_HOME` to a valid JDK 17 installation (e.g. Eclipse Adoptium `jdk-17`). |
| **AGP 9.0.1 plugin not found** | Use **Gradle 9.4.1+** rather than Gradle 8.x. |
| **`git dubious ownership`** | Run `git config --global --add safe.directory "<repo-path>"` (or pass `-c safe.directory="*"`). |

## Where to Check Logs

- **Agent App**: **Server → Live Console** (switch between **Backend** and **Agent** logs)
- **Live Health Endpoint**: `http://<server-ip>:8443/health`
- **Audit Logs**: **Agent → More → Devices & Audit Logs**
- **Python Backend Logs**: `<POCKETNODE_ROOT>/logs/pocketnode.log`
