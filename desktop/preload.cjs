const { contextBridge, ipcRenderer } = require("electron");

const bridge = {
  isDesktop: true,
  openExternalPlayer: (url) => ipcRenderer.invoke("pocketnode:open-external-player", url),
};

// POCK bridge name; the legacy `pocketnodeDesktop` alias stays for older web builds.
contextBridge.exposeInMainWorld("pockDesktop", bridge);
contextBridge.exposeInMainWorld("pocketnodeDesktop", bridge);
