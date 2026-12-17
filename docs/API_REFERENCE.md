# PocketNode REST & WebSocket API Reference

Base URL: `http://<tailscale-ip-or-magicdns>:8443/api/v1`

## Authentication & Sessions

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| GET | `/auth/setup-status` | Public | Check whether initial owner bootstrap is required |
| POST | `/auth/bootstrap` | Public (first run only) | Create initial `owner` account and Agent session |
| POST | `/auth/login` | Public (rate-limited + lockout) | Authenticate with username/password + device identifier |
| POST | `/auth/refresh` | Public | Rotate refresh token (reuse revokes session family) |
| POST | `/auth/logout` | Bearer | Revoke current session |
| GET | `/auth/me` | Bearer | Current user summary and storage quota |
| POST | `/auth/password` | Bearer | Change password and revoke all other sessions |
| GET | `/auth/sessions` | Bearer | List user sessions |
| DELETE | `/auth/sessions/{session_id}` | Bearer | Revoke a session |
| POST | `/auth/qr-pairing` | Bearer | Generate 120s single-use QR pairing code (no password) |
| POST | `/auth/qr-exchange` | Public (rate-limited) | Exchange short-lived pairing code for device session |

## Users, Permissions & Devices

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| GET / POST | `/users` | Owner / Admin | List or create user accounts |
| PATCH | `/users/{user_id}` | Owner / Admin | Edit user role, quota, active status, or password |
| DELETE | `/users/{user_id}` | Owner | Delete user account |
| GET / POST | `/users/permissions` | Owner / Admin | List or grant explicit folder/file permissions |
| DELETE | `/users/permissions/{perm_id}` | Owner / Admin | Revoke explicit permission |
| GET | `/devices` | Bearer (`?all=true` Admin) | List user or all registered devices |
| POST | `/devices/{device_id}/revoke` | Owner / Admin / Self | Revoke device authorization and active sessions |
| POST | `/devices/{device_id}/authorize` | Owner / Admin | Re-authorize a revoked device |

## Files, Folders, Transfers & Sharing

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| GET / POST | `/folders` | Bearer | Browse folder (`folder_id`, `sort_by`, `sort_order`) or create folder |
| PATCH / DELETE | `/folders/{folder_id}` | Bearer | Rename/move folder or move folder tree to trash |
| POST | `/files/upload` | Bearer | Streaming multipart upload to temp file then atomic finalize |
| GET | `/files/search?q=...` | Bearer | Search owned folders and files |
| GET | `/files/recent?mode=...` | Bearer | Recently opened, uploaded, or modified files |
| GET | `/files/starred` | Bearer | Starred files |
| GET | `/files/trash` | Bearer | Recycled files |
| GET | `/files/{file_id}/download` | Bearer | Stream download with HTTP `Range` (206) & ETag support |
| PATCH / DELETE | `/files/{file_id}` | Bearer | Rename, move, star, trash, or permanently delete (`?permanent=true`) |
| POST | `/files/{file_id}/copy` | Bearer | Copy file with quota verification |
| POST | `/files/{file_id}/restore` | Bearer | Restore file from recycle bin |
| GET | `/transfers` | Bearer | List user transfer history |
| POST | `/transfers/upload/init` | Bearer | Start resumable chunked upload |
| PUT | `/transfers/{id}/chunk?offset=` | Bearer | Upload byte chunk at offset |
| POST | `/transfers/{id}/pause` | Bearer | Pause active transfer |
| POST | `/transfers/{id}/cancel` | Bearer | Cancel transfer and delete temp `.part` file |
| POST | `/transfers/{id}/complete` | Bearer | Verify size & SHA-256 and atomically publish file |
| GET | `/shares/with-me` / `/shares/by-me` | Bearer | List incoming and outgoing shares |
| POST / DELETE | `/shares` / `/shares/{id}` | Bearer | Share file/folder (`read`/`write`) or revoke share |

## Health, Monitoring, Backups & Events

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| GET | `/health` | Public | Database, internal storage, and SD card health check |
| GET | `/admin/monitor` | Owner / Admin | CPU, RAM, uptime, volumes, active counts, warnings, activity |
| GET | `/admin/storage` | Owner / Admin | Volume mount/free stats and per-user storage usage |
| GET | `/admin/audit-logs` | Owner / Admin | Filterable security & file activity audit log |
| GET | `/admin/logs` | Owner | Tail backend rotating log file |
| GET / PUT | `/admin/settings` | Owner / Admin (PUT Owner) | Read or update NAS settings |
| POST / GET | `/admin/backups` | Owner (GET Admin) | Create or list SQLite/snapshot backup archives |
| GET | `/admin/backups/{filename}/download` | Owner | Download backup archive |
| WS | `/ws/events?token=...` | Bearer JWT query | Authenticated WebSocket event channel |
