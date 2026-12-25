# Getting Started

This guide walks through a first-time PocketNode setup on an old Android phone (Termux) and connecting from another device.

## What you need

- An old Android phone (the server) with storage space available.
- A second device (phone/laptop) on the same Wi‑Fi network for the first connection.
- Termux installed on the server phone (F-Droid recommended).
- Optional: Tailscale for private remote access.

## 1. Prepare the server phone (Termux)

1. Install Termux and open it.
2. Update packages:
   ```sh
   pkg update && pkg upgrade -y
   pkg install -y python git openssl
   ```
3. (Optional, for Tailscale) install Tailscale in Termux following the official Termux/Tailscale instructions for your device.

> Android note: background execution may be limited by battery optimization. Disable battery optimization for Termux and use a wake lock / foreground strategy if you need longer uptime. Do not expect uninterrupted uptime on every device without testing.

## 2. Get the PocketNode backend

Copy this repository to the phone (git clone, or transfer the `backend/` and `termux/` folders).

Example:
```sh
cd ~
git clone <your-repo-url> pocketnode
cd pocketnode/backend
```

## 3. Configure environment

```sh
cp .env.example .env
```

Edit `.env` (use `nano .env`) and set at least:

- `POCKETNODE_ROOT` — where files will be stored (default `./PocketNode_Storage`). On Android you may want a path under shared storage you have granted Termux access to.
- `POCKETNODE_HOST=0.0.0.0`
- `POCKETNODE_PORT=8443` (or another free port)
- `POCKETNODE_SECRET_KEY` — leave empty to auto-generate on first run, or set a long random value.
- `POCKETNODE_SD_ROOT` — optional SD card path.

Grant Termux storage access if you use shared storage:
```sh
termux-setup-storage
```

## 4. Install backend dependencies

```sh
python -m venv .venv
. .venv/bin/activate
pip install --upgrade pip
pip install -r requirements.txt
```

## 5. Start the server

```sh
. .venv/bin/activate
python -m uvicorn app.main:app --host 0.0.0.0 --port 8443
```

On first start the server creates the storage directories and the SQLite database.

Find the phone's local IP (Wi‑Fi settings, or `ip addr` in Termux). Your server URL will look like:
```
http://<phone-ip>:8443
```

## 6. Create the owner account (first-time bootstrap)

From another device on the same network, open the web UI (if hosted) or use the Agent/Client app to connect to the server URL. The first run requires creating the owner account.

You can also bootstrap via API:
```sh
curl -X POST http://<phone-ip>:8443/api/v1/auth/bootstrap \
  -H "Content-Type: application/json" \
  -d '{"username":"owner","display_name":"Owner","password":"ChangeMeNow123!","device_name":"My Phone","device_type":"web"}'
```

Save the returned tokens securely.

## 7. Connect the Agent

- Install the PocketNode Agent app (Android) or use the web admin view.
- Enter the server URL.
- Log in with the owner account.
- Confirm the dashboard shows real storage/status from the phone.

## 8. Connect a Client

- Install the PocketNode Client app (Android) or PocketNode Desktop (Windows/Linux, v0.2.27 — see [Desktop App Guide](desktop-app.md)), or use the web UI.
- Enter the server URL and log in.
- Upload a test file, then download it back to confirm end-to-end storage.

## 9. Optional: Tailscale for remote access

1. Install and log in to Tailscale on the server phone and on your client devices.
2. Use the phone's Tailscale IP (100.x.y.z) as the server address.
3. Keep the backend bound to the interface you need; for private tailnet-only use, prefer Tailscale access over public exposure.

Do not expose PocketNode directly to the public internet by default.

## 10. Verify

- Upload a file from Client -> confirm it appears in the server storage directory on the phone.
- Restart the backend -> confirm files and accounts persist (SQLite + filesystem).
- Create a second user with a quota -> confirm quota enforcement.

## Troubleshooting

See [troubleshooting.md](troubleshooting.md) for common issues (permissions, port in use, battery kills, SD card access, login lockout).
