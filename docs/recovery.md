# Recovery: forgotten username/password & factory reset

PocketNode stores passwords as **hashes**, so a forgotten password can
never be *shown* again — recovery always means **setting a new password**.
Usernames are not secret once you hold the server phone: the recovery
flows below list them.

## Security rule (read this first)

Credential reset and factory reset require **physical access to the
server device**. They are deliberately **never** available to a remote
phone/browser on the LAN — otherwise anyone on your Wi-Fi could hijack
the owner account or wipe the server. PocketNode enforces this three
ways:

| Path | Where it works |
| --- | --- |
| Agent app recovery panel | In-process on the server phone (embedded server) |
| Loopback HTTP `GET /api/v1/auth/recovery/accounts`, `POST /api/v1/auth/recovery/reset` | Only when the direct peer is `127.0.0.1`/`::1` and no `X-Forwarded-For` proxy header is present |
| Recovery CLI | Run on the server device, next to `PocketNode_Storage` |
| `POST /api/v1/admin/factory-reset` | Signed-in **owner** only, current password + type `RESET` |
| `POST /api/v1/admin/recovery/reset` | Signed-in owner/admin (admin cannot reset the owner's credentials) |

## 1. Forgotten username or password (owner, admin or client user)

Any account can be recovered — including a locked-out or disabled one.
Resetting **unlocks** the account, **re-activates** it, and **revokes all
its sessions**, so every device must sign in again with the new
credentials.

### Embedded server (default, no Termux)

1. On the **server phone**, open the **PocketNode Agent** app.
2. On the sign-in screen tap **“Forgot username or password? Recover on
   this phone”** (works even if the NAS server is stopped).
3. Tap **Show accounts on this phone** — this lists every username, role
   and lock state stored on the server. Pick the account (or type its
   current username).
4. Optionally give a **new username**, enter a **new password** (min 8
   chars) twice, and tap **Reset password**.
5. Sign in with the new credentials. Other phones sign in with the new
   username/password too (re-scan the QR if a client was signed out).

### Python backend (Termux/desktop)

On the server device, in the `backend/` folder:

```bash
python -m app.recovery_cli list
python -m app.recovery_cli reset --username alice --new-password 'NewPass123!'
# rename + reset in one go:
python -m app.recovery_cli reset --username alice --new-username alice2 --new-password 'NewPass123!'
```

(omit `--new-password` to be prompted interactively.) The same operation
is available from this device at
`POST http://127.0.0.1:8443/api/v1/auth/recovery/reset` with
`{"username": "...", "new_username": "...", "new_password": "..."}` —
remote/LAN calls get `403 RECOVERY_LOCAL_ONLY`.

For a **client (regular user)** who is locked out while an admin is
signed in, the admin can instead use
`POST /api/v1/admin/recovery/reset` (Agent app: More → Users & Quotas →
Edit sets a new password/username as before).

## 2. Factory reset — erase everything, create a new admin account

Deletes **all** users (owner, admins, clients), devices, sessions,
files/folders and their bytes on disk, shares, transfers, settings,
audit logs, trash, temp uploads and backups, then creates a **fresh
owner (admin) server account**. Irreversible — download a backup first
if you might want anything back.

**Agent app (embedded server):** sign-in screen → “Factory reset — erase
everything”, or More → NAS Settings (owner only). Enter the new admin
username/display name/password, type `RESET`, confirm. The server
restarts with an empty, fresh setup signed out; sign in with the new
admin account.

**Python backend:** stop the server, then on the server device:

```bash
python -m app.recovery_cli factory-reset --username boss --new-password 'NewPass123!' --confirm RESET
```

or, while signed in as owner, `POST /api/v1/admin/factory-reset` with
your current password, `confirmation: "RESET"` and the new owner's
credentials — it returns a ready-to-use login session for the new
owner. Add `"delete_backups": false` (or `--keep-backups` in the CLI)
only if you deliberately want old backups kept.

> Notes: the database file and the server secret key file stay in place
> (all rows are deleted; keeping the secret is harmless because every
> old session/account is gone). On the embedded server, only
> PocketNode-owned folders (`PocketNode/Images|Videos|Audio|Documents|
> Others`, `.pocketnode/trash|tmp|backups|users`) in the visible
> `/sdcard/PocketNode` and app-files roots are wiped — the rest of the
> phone's storage is never touched.
