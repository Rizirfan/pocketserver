# PocketNode Security Notes

PocketNode is designed for private, self-hosted use. This document describes the security controls implemented and the operator responsibilities.

## Implemented controls

### Authentication
- Passwords are hashed (not stored in plaintext).
- JWT access tokens with short expiry.
- Refresh tokens are rotated and stored hashed server-side.
- Sessions can be revoked; password change revokes other sessions.

### Authorization
- Roles: `owner`, `admin`, `user`.
- Backend enforces permissions on every API operation.
- Shared access is scoped by explicit share/permission records.

### Input and file safety
- Filenames are sanitized.
- Storage paths are resolved and checked to prevent path traversal.
- Uploads are written to temp files and finalized atomically.
- Quotas are enforced server-side.

### Abuse protection
- Rate limiting on login/bootstrap/refresh/pairing endpoints.
- Account lockout after repeated failed logins (configurable).

### Auditing
- Activity log records security-relevant and file events (who/what/when/IP where available).

### Network
- CORS is configurable.
- Default recommendation is LAN or Tailscale (private network).
- No public-internet exposure by default.

## Operator responsibilities

- Choose a strong owner password and keep it secret.
- Protect the server phone physically.
- Keep `POCKETNODE_SECRET_KEY` / config private.
- Use Tailscale or trusted LAN only; add TLS when accessing over untrusted networks.
- Disable battery optimizations carefully but be aware of device security tradeoffs.
- Keep backups offline/off-device.

## Not guaranteed / be honest

- **No guaranteed 24/7 uptime** on an Android phone; OS may kill background processes.
- **End-to-end encryption is not claimed** unless explicitly implemented and verified end-to-end.
- HTTP on LAN is not encrypted; use TLS for sensitive networks.

## Reporting issues

If you find a security issue, do not publish secrets or tokens. Record reproduction steps and affected versions, and rotate credentials/keys if exposure is suspected.
