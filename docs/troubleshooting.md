# Troubleshooting

## Backend won't start

- **Port already in use:** change `POCKETNODE_PORT` in `.env` or stop the conflicting process.
- **Missing deps:** re-run `pip install -r requirements.txt` inside the venv.
- **Bad .env:** check for invalid values (paths, integers).
- **Check logs:** `PocketNode_Storage/logs/pocketnode.log`.

## Can't connect from another device

- Confirm both devices are on the same Wi‑Fi/LAN.
- Use the server phone's LAN IP, not `127.0.0.1`.
- Make sure the server is bound to `0.0.0.0`.
- Check firewall/router isolation (some Wi‑Fi networks block client-to-client traffic).
- Verify the port: `http://<ip>:8443/health` should return JSON.

## Login fails / locked out

- After repeated failures the account may be temporarily locked (`POCKETNODE_LOCKOUT_MINUTES`).
- Wait for lockout to expire or reset via an owner/admin action (if available) / database recovery.

## "Setup already completed" / can't bootstrap

Bootstrap only works when no users exist. If you need to reset a test install, stop the server and remove the storage root (this deletes data) or use a fresh `POCKETNODE_ROOT`.

## Upload fails

- **Quota exceeded:** reduce usage or increase quota.
- **No space on device:** free storage on the phone/SD card.
- **Permission denied:** ensure Termux has storage permission and the configured root is writable.
- **Large file on unstable network:** retry on stable Wi‑Fi.

## SD card not detected

- Set `POCKETNODE_SD_ROOT` to the correct device-specific path.
- Confirm the SD card is mounted and writable.
- Android OEMs vary; test the exact path on the device.

## Server stops when phone sleeps

- Disable battery optimization for Termux.
- Use Termux wake lock where appropriate.
- Some OEMs aggressively kill background apps; test your device and configure auto-start if available.

## Tailscale connected but app can't reach server

- Confirm you're using the phone's Tailscale IP (100.x.y.z).
- Ensure Tailscale is active on both devices and the same tailnet.
- Confirm backend is running and listening on the expected port.

## Database/storage corruption after crash

- Restart the backend; SQLite WAL mode helps recovery.
- Restore from the latest backup if needed.
- Avoid force-killing the process during writes when possible.

## Where to look

- Backend logs: `<POCKETNODE_ROOT>/logs/pocketnode.log`
- Health endpoint: `/health` or `/api/v1/health`
- Admin audit logs: `/api/v1/admin/audit-logs` (owner/admin)
