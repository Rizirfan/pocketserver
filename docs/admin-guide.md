# PocketNode Administrator Guide

This guide is for owners/admins managing a PocketNode server.

## Roles

- **Owner** — full control: server config, users, devices, storage, backups, settings.
- **Admin** — manage users, quotas, shares/permissions, and view status/logs (per server policy).
- **User** — personal files and permitted shared items only.

All permissions are enforced by the backend.

## Dashboard

The Agent dashboard shows real backend/system data:
- Server health and uptime.
- CPU/RAM (when available on the host).
- Storage usage (internal / SD card).
- Active users/devices.
- Transfer activity and warnings.

If a metric is unavailable on the platform, the UI should show it as unavailable rather than a fake value.

## Server control

- Start/stop/restart are performed through a restricted, authenticated Termux integration.
- The Agent should remain available even when the backend is stopped.
- Use logs to diagnose startup failures.

Recommended Termux practice:
- run the backend under a dedicated script/service.
- keep a PID file and a log file.
- never expose a generic shell-command endpoint.

## Network

- **Local URL:** `http://<phone-lan-ip>:8443` (default port).
- **Tailscale:** optional private remote access. Confirm the tailnet IP and that devices are authorized.
- **QR pairing:** generate a short-lived pairing code for onboarding a device.

## Storage

- Configure `POCKETNODE_ROOT` for internal storage.
- Configure `POCKETNODE_SD_ROOT` for SD card (device-specific path).
- Monitor free space and low-storage warnings.
- Review per-user usage and quotas.

### Backups

The backend supports creating backup archives (config/DB; optionally files depending on configuration). Store backups off-device when possible.

Use the admin backups endpoints/UI to create and download backups.

## Users

- Create users with least privilege (default role: user).
- Set quotas based on available storage.
- Disable accounts to revoke access (sessions are revoked).
- Reset passwords when needed.

## Devices and sessions

- Review registered devices and active sessions.
- Revoke sessions/devices that are lost or no longer trusted.

## Shares and permissions

- Shares grant access to a specific file/folder for a specific user.
- Permission levels: read/write (and admin-level management where applicable).
- Revoke shares when no longer needed.

## Audit logs

Review activity logs for:
- logins / failed auth
- file operations
- share/permission changes
- admin actions
- backup events

## Security checklist

- Use a strong owner password.
- Keep the secret key private.
- Do not expose the server to the public internet.
- Prefer Tailscale for remote access.
- Keep Termux and packages updated.
- Test backup/restore periodically.
- Monitor low-storage and failed-login events.

## Updates

Before updating:
1. Create a backup.
2. Stop the backend.
3. Update code/dependencies.
4. Restart and verify health + a test upload/download.
