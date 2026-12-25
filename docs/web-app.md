# Web App Guide

This guide explains how to run the PocketNode web app, including from a mobile device.

The web app is a React + TypeScript + Vite single-page app (no build step required for development). It contains:

- `web/index.html` — the file manager (browse, upload, download, share, etc. via the PocketNode backend API) **plus a Movies tab** (`/api/v1/movies` library, Continue Watching) added in web v0.2.0. The same UI ships as the Windows/Linux desktop app — see [Desktop App Guide](desktop-app.md).
- `web/landing.html` — the static landing page.

Both are built together by Vite (`rollupOptions.input` includes both).

## 1. Prerequisites

- Node.js 18+ and npm (or any npm-compatible package manager).
- The PocketNode backend (Python FastAPI) running and reachable from the device that opens the web app.
  - Desktop backend: `cd backend && python -m uvicorn app.main:app --host 0.0.0.0 --port 8443`
  - Or the embedded NAS server in the Agent Android app (same API, port 8443).

## 2. Run in development mode

```bash
cd web
npm install
npm run dev
```

Vite starts a dev server on port **5173** by default:

- Landing page: <http://localhost:5173/landing.html>
- File manager: <http://localhost:5173/>

Open the file manager URL in a browser to use the app.

## 3. Build for production

```bash
cd web
npm run build
```

This runs `tsc -b && vite build` and outputs static files into `web/dist/`:

- `dist/index.html` (file manager)
- `dist/landing.html` (landing page)

Serve `web/dist/` with any static file server (for example `npx serve`, `python -m http.server`, or the backend if you add static hosting).

## 4. Open the web app on a mobile (phone/tablet)

1. Start the web dev server on a machine reachable from the phone (same Wi‑Fi), e.g.:
   ```bash
   cd web
   npm run dev
   ```
   The phone can then open <http://<that-machine-ip>:5173/> in its browser (Chrome, Firefox, etc.).
2. Start the PocketNode backend on the server phone (or use the embedded NAS server), listening on port 8443:
   ```bash
   # backend example
   python -m uvicorn app.main:app --host 0.0.0.0 --port 8443
   ```
3. On the web app's login form, set the **Server URL** to the backend's LAN IP, for example:
   ```
   http://192.168.1.50:8443
   ```
   (Do not use `http://127.0.0.1:8443` from another device — it points at the phone itself.)
4. Sign in with the owner credentials created on the server phone, then use the file manager as usual.

Notes:

- The web app remembers the server URL in `localStorage`; change it anytime via the login form.
- If the backend is the embedded NAS server in the Agent app, the server phone's LAN IP works the same way.
- Tailscale: if both devices are on a Tailscale network, use the server's Tailscale IP (e.g., `http100.x.x.x:8443`).

## 5. Troubleshooting

- **Login fails / network error**: confirm the server URL is the backend's IP (not `localhost`), the backend is running, and both devices are on the same Wi‑Fi.
- **Web app not found on the phone**: open the browser and navigate to the dev server host and port (5173), not `localhost`.
- **CORS**: the backend must allow cross-origin requests from the web app's origin (the bundled backend does).
