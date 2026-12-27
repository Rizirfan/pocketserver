const { app, BrowserWindow, ipcMain, shell } = require("electron");
const path = require("node:path");
const { spawn } = require("node:child_process");
const fs = require("node:fs");

const isDev = !!process.env.POCKETNODE_DEV_URL;

function vlcCandidates() {
  if (process.platform === "win32") {
    return [
      "C:\\Program Files\\VideoLAN\\VLC\\vlc.exe",
      "C:\\Program Files (x86)\\VideoLAN\\VLC\\vlc.exe",
      path.join(process.env.LOCALAPPDATA || "", "Programs\\VideoLAN\\VLC\\vlc.exe"),
    ];
  }
  return ["/usr/bin/vlc", "/usr/local/bin/vlc"];
}

// "Open in VLC" (Movies): launch VLC with the LAN stream URL if installed,
// otherwise fall back to the OS default handler for the URL.
async function openExternalPlayer(url) {
  if (!/^https?:\/\//i.test(url)) return { ok: false, error: "Invalid URL" };
  const candidates = vlcCandidates().filter((p) => p && fs.existsSync(p));
  const vlc = candidates[0] || (process.platform === "linux" ? "vlc" : null);
  if (vlc) {
    try {
      const child = spawn(vlc, [url], { detached: true, stdio: "ignore" });
      child.on("error", () => shell.openExternal(url));
      child.unref();
      return { ok: true, via: "vlc" };
    } catch { /* fall through */ }
  }
  await shell.openExternal(url).catch(() => {});
  return { ok: true, via: "default" };
}

function createWindow() {
  const win = new BrowserWindow({
    width: 1280, height: 800, minWidth: 900, minHeight: 600,
    title: "Pock Client",
    icon: path.join(__dirname, "build", process.platform === "win32" ? "icon.ico" : "icon.png"),
    autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, "preload.cjs"),
      contextIsolation: true, nodeIntegration: false, sandbox: true,
    },
  });
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (/^https?:\/\//i.test(url)) {
      // Stream URLs (Movies "Open in VLC") go to VLC; everything else to the OS browser.
      if (url.includes("/api/v1/movies/stream")) void openExternalPlayer(url);
      else void shell.openExternal(url);
    }
    return { action: "deny" };
  });
  if (isDev) void win.loadURL(process.env.POCKETNODE_DEV_URL);
  else void win.loadFile(path.join(__dirname, "web-dist", "index.html"));
  return win;
}

app.setName("Pock Client");
app.whenReady().then(() => {
  ipcMain.handle("pocketnode:open-external-player", (_e, url) => openExternalPlayer(String(url)));
  createWindow();
  app.on("activate", () => { if (BrowserWindow.getAllWindows().length === 0) createWindow(); });
});
app.on("window-all-closed", () => { if (process.platform !== "darwin") app.quit(); });
