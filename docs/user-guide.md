# PocketNode User Guide

This guide is for regular users accessing files through the PocketNode Client app or web UI.

## Connecting

1. Get the server address from your administrator (for example `http://192.168.1.50:8443` or a Tailscale address).
2. Open the PocketNode Client (or web UI) and enter the server URL.
3. Log in with the username and password provided by your administrator.

If QR pairing is enabled, your admin can generate a pairing code/QR from the Agent.

## Home

The home view shows:
- Your storage usage and quota.
- Recent files.
- Starred files.
- Connection status.

## Managing files

### Browse
- Open **Files** to browse folders.
- Use breadcrumbs to move up the folder tree.
- Switch between list/grid views (where supported).

### Upload
- Tap **Upload** and select a file.
- Upload progress is shown; if a transfer is interrupted, retry the upload.

### Folders
- Create folders to organize files.
- Rename, move, or delete folders as needed.

### File actions
- **Download** — saves a copy to your device.
- **Rename** — change the file name.
- **Move / Copy** — organize files across folders.
- **Star** — mark important files for quick access.
- **Delete** — moves the file to trash (or removes it, depending on policy). Confirm destructive actions.

### Search and sort
- Use search to find files/folders by name.
- Sort by name, date, or size.

## Shared files

- **Shared with me** shows items other users shared with you.
- **Shared by me** shows items you shared.
- Permissions (read/write) are set by the owner/admin or the sharer depending on policy.

## Recent

Shows recently opened, uploaded, or modified files for quick access.

## Profile and sessions

- View your account name, role, and quota.
- Change your password (this revokes other active sessions for safety).
- Review active sessions and log out.

## Tips

- Keep large uploads on stable Wi‑Fi.
- If the server is unreachable, confirm you are on the same network/Tailscale and the server phone is awake and running PocketNode.
- If you see "quota exceeded", delete unneeded files or ask an admin to increase your quota.
