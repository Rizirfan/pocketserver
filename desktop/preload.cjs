const { contextBridge, ipcRenderer } = require("electron");
contextBridge.exposeInMainWorld("pocketnodeDesktop", {
  isDesktop: true,
  openExternalPlayer: (url) => ipcRenderer.invoke("pocketnode:open-external-player", url),
});
