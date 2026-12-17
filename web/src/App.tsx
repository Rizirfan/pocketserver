import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  ArrowUpDown,
  Copy,
  Download,
  Folder,
  FolderPlus,
  Users,
  Grid,
  Home,
  LayoutList,
  LogOut,
  RotateCcw,
  Search,
  Share2,
  Star,
  Trash2,
  Upload,
  User,
  ArrowLeftRight,
  File as FileIcon,
} from "lucide-react";
import {
  PocketNodeClient,
  defaultServerUrl,
  loadSession,
  type StoredSession,
} from "./api";
import { FilePreviewModal, formatBytes } from "./components/FilePreviewModal";
import type {
  BreadcrumbItem,
  FileItem,
  FolderItem,
  HealthResponse,
  LocalTransfer,
  SessionItem,
  ShareItem,
} from "./types";

type NavTab = "dashboard" | "files" | "shared" | "transfers" | "profile";

export function App() {
  const [session, setSession] = useState<StoredSession | null>(() => loadSession());
  const client = useMemo(
    () =>
      new PocketNodeClient(() => {
        setSession(null);
      }),
    [],
  );

  const [tab, setTab] = useState<NavTab>("dashboard");
  const [serverUrl, setServerUrl] = useState<string>(() => session?.serverUrl || defaultServerUrl());
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [qrPayload, setQrPayload] = useState("");
  const [qrMode, setQrMode] = useState(false);
  const [authError, setAuthError] = useState<string | null>(null);
  const [authBusy, setAuthBusy] = useState(false);

  const [health, setHealth] = useState<HealthResponse | null>(null);
  const [folderId, setFolderId] = useState<string | null>(null);
  const [breadcrumbs, setBreadcrumbs] = useState<BreadcrumbItem[]>([{ id: null, name: "Home" }]);
  const [folders, setFolders] = useState<FolderItem[]>([]);
  const [files, setFiles] = useState<FileItem[]>([]);
  const [recentFiles, setRecentFiles] = useState<FileItem[]>([]);
  const [sharedWithMe, setSharedWithMe] = useState<ShareItem[]>([]);
  const [sharedByMe, setSharedByMe] = useState<ShareItem[]>([]);
  const [sessions, setSessions] = useState<SessionItem[]>([]);
  const [transfers, setTransfers] = useState<LocalTransfer[]>([]);

  const [viewMode, setViewMode] = useState<"all" | "starred" | "trash">("all");
  const [gridView, setGridView] = useState(false);
  const [sortBy, setSortBy] = useState<"name" | "updated_at" | "size">("name");
  const [sortOrder, setSortOrder] = useState<"asc" | "desc">("asc");
  const [searchQuery, setSearchQuery] = useState("");
  const [previewFile, setPreviewFile] = useState<FileItem | null>(null);
  const [dragOver, setDragOver] = useState(false);
  const [bannerError, setBannerError] = useState<string | null>(null);

  const [currentPwd, setCurrentPwd] = useState("");
  const [newPwd, setNewPwd] = useState("");
  const [pwdMessage, setPwdMessage] = useState<string | null>(null);

  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const refreshDirectory = useCallback(
    async (targetFolderId = folderId, mode = viewMode) => {
      if (!loadSession()) return;
      try {
        setBannerError(null);
        if (mode === "starred") {
          const rows = await client.starred();
          setFolders([]);
          setFiles(rows);
        } else if (mode === "trash") {
          const rows = await client.trash();
          setFolders([]);
          setFiles(rows);
        } else {
          const res = await client.listDirectory(targetFolderId, sortBy, sortOrder);
          setBreadcrumbs(res.breadcrumbs);
          setFolders(res.folders);
          setFiles(res.files);
        }
      } catch (err) {
        setBannerError(err instanceof Error ? err.message : "Failed to load files");
      }
    },
    [client, folderId, sortBy, sortOrder, viewMode],
  );

  const refreshAll = useCallback(async () => {
    if (!loadSession()) return;
    try {
      const [h, me, rec, swm, sbm, sessList] = await Promise.all([
        client.health().catch(() => null),
        client.me(),
        client.recent("all"),
        client.sharedWithMe(),
        client.sharedByMe(),
        client.sessions(),
      ]);
      setHealth(h);
      setSession((prev) => (prev ? { ...prev, user: me } : prev));
      setRecentFiles(rec);
      setSharedWithMe(swm);
      setSharedByMe(sbm);
      setSessions(sessList);
    } catch {
      // handled gracefully
    }
    await refreshDirectory();
  }, [client, refreshDirectory]);

  useEffect(() => {
    if (session) {
      void refreshAll();
    }
  }, [session?.accessToken]); // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    if (session) {
      void refreshDirectory(folderId, viewMode);
    }
  }, [folderId, viewMode, sortBy, sortOrder]); // eslint-disable-line react-hooks/exhaustive-deps

  async function handleLogin(e: React.FormEvent) {
    e.preventDefault();
    setAuthBusy(true);
    setAuthError(null);
    try {
      const s = qrMode
        ? await client.exchangeQrPairing(qrPayload)
        : await client.login(serverUrl, username, password);
      setSession(s);
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : "Authentication failed");
    } finally {
      setAuthBusy(false);
    }
  }

  async function handleUploadFiles(fileList: FileList | File[]) {
    const items = Array.from(fileList);
    if (items.length === 0) return;

    for (const file of items) {
      const localId = crypto.randomUUID();
      setTransfers((prev) => [
        {
          id: localId,
          filename: file.name,
          direction: "upload",
          totalBytes: file.size,
          transferredBytes: 0,
          status: "in_progress",
        },
        ...prev,
      ]);
      try {
        await client.uploadFileChunked(file, folderId, (uploaded, total) => {
          setTransfers((prev) =>
            prev.map((t) => (t.id === localId ? { ...t, transferredBytes: uploaded, totalBytes: total } : t)),
          );
        });
        setTransfers((prev) =>
          prev.map((t) =>
            t.id === localId ? { ...t, transferredBytes: t.totalBytes, status: "completed" } : t,
          ),
        );
      } catch (err) {
        setTransfers((prev) =>
          prev.map((t) =>
            t.id === localId
              ? { ...t, status: "failed", error: err instanceof Error ? err.message : "Upload failed" }
              : t,
          ),
        );
      }
    }
    await refreshAll();
  }

  async function handleDownload(file: FileItem) {
    const localId = crypto.randomUUID();
    setTransfers((prev) => [
      {
        id: localId,
        filename: file.name,
        direction: "download",
        totalBytes: file.size_bytes,
        transferredBytes: 0,
        status: "in_progress",
      },
      ...prev,
    ]);
    try {
      const blob = await client.fetchFileBlob(file.id, false);
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = file.name;
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(url);
      setTransfers((prev) =>
        prev.map((t) =>
          t.id === localId ? { ...t, transferredBytes: file.size_bytes, status: "completed" } : t,
        ),
      );
    } catch (err) {
      setTransfers((prev) =>
        prev.map((t) =>
          t.id === localId
            ? { ...t, status: "failed", error: err instanceof Error ? err.message : "Download failed" }
            : t,
        ),
      );
    }
  }

  async function handleSearch(q: string) {
    setSearchQuery(q);
    if (!q.trim()) {
      await refreshDirectory(folderId, viewMode);
      return;
    }
    try {
      const res = await client.search(q);
      setFolders(res.folders);
      setFiles(res.files);
    } catch (err) {
      setBannerError(err instanceof Error ? err.message : "Search failed");
    }
  }

  async function handleCreateFolder() {
    const name = window.prompt("New folder name");
    if (!name || !name.trim()) return;
    try {
      await client.createFolder(name.trim(), folderId);
      await refreshDirectory();
    } catch (err) {
      setBannerError(err instanceof Error ? err.message : "Failed to create folder");
    }
  }

  async function handleRename(file: FileItem) {
    const next = window.prompt("Rename file", file.name);
    if (!next || !next.trim() || next.trim() === file.name) return;
    try {
      await client.updateFile(file.id, { name: next.trim() });
      await refreshDirectory();
    } catch (err) {
      setBannerError(err instanceof Error ? err.message : "Rename failed");
    }
  }

  async function handleSharePrompt(itemType: "file" | "folder", itemId: string) {
    const userId = window.prompt("Recipient User ID");
    if (!userId || !userId.trim()) return;
    const perm = window.confirm("Grant write access? (OK = write, Cancel = read-only)") ? "write" : "read";
    try {
      await client.createShare(itemType, itemId, userId.trim(), perm);
      await refreshAll();
    } catch (err) {
      setBannerError(err instanceof Error ? err.message : "Share failed");
    }
  }

  if (!session) {
    return (
      <div className="auth-wrap">
        <div className="panel auth-box">
          <h1 style={{ margin: "0 0 4px", fontSize: 20 }}>PocketNode</h1>
          <p className="muted" style={{ margin: "0 0 16px" }}>
            Private Cloud Storage over Tailscale
          </p>
          <div style={{ display: "flex", gap: 8, marginBottom: 14 }}>
            <button type="button" className={`btn ${!qrMode ? "btn-primary" : ""}`} onClick={() => setQrMode(false)}>
              Password
            </button>
            <button type="button" className={`btn ${qrMode ? "btn-primary" : ""}`} onClick={() => setQrMode(true)}>
              QR Pairing Code
            </button>
          </div>
          {authError && (
            <div className="badge badge-err" style={{ marginBottom: 12, width: "100%" }}>
              {authError}
            </div>
          )}
          <form onSubmit={handleLogin} style={{ display: "flex", flexDirection: "column", gap: 10 }}>
            {!qrMode ? (
              <>
                <input
                  className="input"
                  value={serverUrl}
                  onChange={(e) => setServerUrl(e.target.value)}
                  placeholder="http://100.x.x.x:8443"
                  required
                />
                <input
                  className="input"
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  placeholder="Username"
                  required
                />
                <input
                  className="input"
                  type="password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  placeholder="Password"
                  required
                />
              </>
            ) : (
              <textarea
                className="input"
                rows={4}
                value={qrPayload}
                onChange={(e) => setQrPayload(e.target.value)}
                placeholder='{"server_url": "...", "pairing_code": "..."}'
                required
              />
            )}
            <button className="btn btn-primary" type="submit" disabled={authBusy}>
              {authBusy ? "Connecting..." : qrMode ? "Pair Device" : "Sign In"}
            </button>
          </form>
        </div>
      </div>
    );
  }

  const quotaPct =
    session.user.quota_bytes > 0
      ? Math.min(100, (session.user.used_bytes / session.user.quota_bytes) * 100)
      : 0;

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <span className="brand-title">PocketNode</span>
          <span className={`badge ${health?.status === "healthy" ? "badge-ok" : "badge-warn"}`}>
            {health?.status === "healthy" ? "Online" : "Checking"}
          </span>
        </div>

        <nav className="nav-list">
          <button className={`nav-btn ${tab === "dashboard" ? "active" : ""}`} onClick={() => setTab("dashboard")}>
            <Home size={16} /> Dashboard
          </button>
          <button className={`nav-btn ${tab === "files" ? "active" : ""}`} onClick={() => setTab("files")}>
            <Folder size={16} /> Files
          </button>
          <button className={`nav-btn ${tab === "shared" ? "active" : ""}`} onClick={() => setTab("shared")}>
            <Users size={16} /> Shared
          </button>
          <button className={`nav-btn ${tab === "transfers" ? "active" : ""}`} onClick={() => setTab("transfers")}>
            <ArrowLeftRight size={16} /> Transfers ({transfers.filter((t) => t.status === "in_progress").length})
          </button>
          <button className={`nav-btn ${tab === "profile" ? "active" : ""}`} onClick={() => setTab("profile")}>
            <User size={16} /> Profile
          </button>
        </nav>

        <div style={{ marginTop: "auto", padding: "8px 6px", borderTop: "1px solid var(--border)" }}>
          <div style={{ fontSize: 12, fontWeight: 500, marginBottom: 6 }}>
            {session.user.username} ({session.user.role})
          </div>
          <div className="progress-track">
            <div className="progress-fill" style={{ width: `${quotaPct}%` }} />
          </div>
          <div className="muted" style={{ fontSize: 11, marginTop: 4 }}>
            {formatBytes(session.user.used_bytes)}
            {session.user.quota_bytes > 0 ? ` / ${formatBytes(session.user.quota_bytes)}` : " used"}
          </div>
        </div>
      </aside>

      <div className="main-area">
        <header className="topbar">
          <div style={{ display: "flex", alignItems: "center", gap: 8, flex: 1, maxWidth: 420 }}>
            <Search size={16} color="var(--muted)" />
            <input
              className="input"
              value={searchQuery}
              onChange={(e) => {
                setTab("files");
                void handleSearch(e.target.value);
              }}
              placeholder="Search files and folders..."
            />
          </div>
          <div style={{ display: "flex", gap: 8 }}>
            <input
              ref={fileInputRef}
              type="file"
              multiple
              style={{ display: "none" }}
              onChange={(e) => {
                if (e.target.files) void handleUploadFiles(e.target.files);
                e.target.value = "";
              }}
            />
            <button
              className="btn btn-primary"
              onClick={() => {
                setTab("files");
                fileInputRef.current?.click();
              }}
            >
              <Upload size={15} /> Upload
            </button>
            <button
              className="btn"
              onClick={async () => {
                await client.logout();
                setSession(null);
              }}
            >
              <LogOut size={15} /> Sign Out
            </button>
          </div>
        </header>

        <main className="content">
          {bannerError && (
            <div className="badge badge-err" style={{ justifyContent: "space-between", width: "100%", padding: "8px 12px" }}>
              <span>{bannerError}</span>
              <button className="btn" onClick={() => setBannerError(null)}>
                Dismiss
              </button>
            </div>
          )}

          {tab === "dashboard" && (
            <>
              <div className="panel">
                <div className="panel-header">
                  <h2 className="panel-title">Storage & Connection</h2>
                  <span className="muted">{session.serverUrl}</span>
                </div>
                <div className="progress-track" style={{ marginBottom: 8 }}>
                  <div className="progress-fill" style={{ width: `${quotaPct}%` }} />
                </div>
                <div className="muted">
                  Used {formatBytes(session.user.used_bytes)}
                  {session.user.quota_bytes > 0 ? ` of ${formatBytes(session.user.quota_bytes)}` : " (unlimited quota)"}
                  {health ? ` • SD Card: ${health.sd_card_mounted ? "Mounted" : "Offline"}` : ""}
                </div>
              </div>

              <div className="panel">
                <div className="panel-header">
                  <h2 className="panel-title">Quick Folders</h2>
                  <button className="btn" onClick={() => setTab("files")}>
                    Open File Manager
                  </button>
                </div>
                {folders.length === 0 ? (
                  <p className="muted">No folders in root yet.</p>
                ) : (
                  <div className="grid-files">
                    {folders.slice(0, 6).map((fd) => (
                      <div
                        key={fd.id}
                        className="file-tile"
                        onClick={() => {
                          setViewMode("all");
                          setFolderId(fd.id);
                          setTab("files");
                        }}
                      >
                        <Folder size={18} color="var(--blue)" />
                        <strong>{fd.name}</strong>
                      </div>
                    ))}
                  </div>
                )}
              </div>

              <div className="panel">
                <div className="panel-header">
                  <h2 className="panel-title">Recent Files</h2>
                </div>
                {recentFiles.length === 0 ? (
                  <p className="muted">No files uploaded yet.</p>
                ) : (
                  <table className="table">
                    <thead>
                      <tr>
                        <th>Name</th>
                        <th>Size</th>
                        <th>Updated</th>
                        <th />
                      </tr>
                    </thead>
                    <tbody>
                      {recentFiles.slice(0, 8).map((f) => (
                        <tr key={f.id}>
                          <td>
                            <button className="crumb-btn" onClick={() => setPreviewFile(f)}>
                              {f.name}
                            </button>
                          </td>
                          <td>{formatBytes(f.size_bytes)}</td>
                          <td className="muted">{new Date(f.updated_at).toLocaleString()}</td>
                          <td style={{ textAlign: "right" }}>
                            <button className="btn" onClick={() => void handleDownload(f)}>
                              <Download size={14} />
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </div>
            </>
          )}

          {tab === "files" && (
            <div
              className="panel"
              onDragOver={(e) => {
                e.preventDefault();
                setDragOver(true);
              }}
              onDragLeave={() => setDragOver(false)}
              onDrop={(e) => {
                e.preventDefault();
                setDragOver(false);
                if (e.dataTransfer.files.length > 0) {
                  void handleUploadFiles(e.dataTransfer.files);
                }
              }}
            >
              <div className="panel-header" style={{ flexWrap: "wrap" }}>
                <div style={{ display: "flex", gap: 6, flexWrap: "wrap" }}>
                  <button
                    className={`btn ${viewMode === "all" ? "btn-primary" : ""}`}
                    onClick={() => {
                      setViewMode("all");
                      setFolderId(null);
                    }}
                  >
                    All Files
                  </button>
                  <button
                    className={`btn ${viewMode === "starred" ? "btn-primary" : ""}`}
                    onClick={() => setViewMode("starred")}
                  >
                    <Star size={14} /> Starred
                  </button>
                  <button
                    className={`btn ${viewMode === "trash" ? "btn-primary" : ""}`}
                    onClick={() => setViewMode("trash")}
                  >
                    <Trash2 size={14} /> Trash
                  </button>
                </div>
                <div style={{ display: "flex", gap: 6, flexWrap: "wrap" }}>
                  {viewMode === "all" && (
                    <button className="btn" onClick={() => void handleCreateFolder()}>
                      <FolderPlus size={14} /> New Folder
                    </button>
                  )}
                  <button
                    className="btn"
                    onClick={() => {
                      const next = sortBy === "name" ? "updated_at" : sortBy === "updated_at" ? "size" : "name";
                      setSortBy(next);
                    }}
                  >
                    <ArrowUpDown size={14} /> Sort: {sortBy}
                  </button>
                  <button className="btn" onClick={() => setSortOrder((o) => (o === "asc" ? "desc" : "asc"))}>
                    {sortOrder.toUpperCase()}
                  </button>
                  <button className="btn" onClick={() => setGridView((g) => !g)}>
                    {gridView ? <LayoutList size={14} /> : <Grid size={14} />}
                  </button>
                </div>
              </div>

              {viewMode === "all" && (
                <div className="breadcrumbs" style={{ marginBottom: 12 }}>
                  {breadcrumbs.map((c, idx) => (
                    <span key={c.id ?? "root"}>
                      {idx > 0 && <span className="muted">/</span>}
                      <button
                        className={`crumb-btn ${idx === breadcrumbs.length - 1 ? "current" : ""}`}
                        onClick={() => setFolderId(c.id)}
                      >
                        {c.name}
                      </button>
                    </span>
                  ))}
                </div>
              )}

              {viewMode === "all" && (
                <div className={`dropzone ${dragOver ? "active" : ""}`} style={{ marginBottom: 12 }}>
                  Drag and drop files here to upload directly to your Oppo NAS
                </div>
              )}

              {folders.length === 0 && files.length === 0 ? (
                <p className="muted">No items in this view.</p>
              ) : gridView ? (
                <div className="grid-files">
                  {folders.map((fd) => (
                    <div key={fd.id} className="file-tile" onClick={() => setFolderId(fd.id)}>
                      <Folder size={20} color="var(--blue)" />
                      <strong>{fd.name}</strong>
                    </div>
                  ))}
                  {files.map((f) => (
                    <div key={f.id} className="file-tile" onClick={() => setPreviewFile(f)}>
                      <FileIcon size={20} color="var(--text-2)" />
                      <strong style={{ wordBreak: "break-word" }}>{f.name}</strong>
                      <span className="muted">{formatBytes(f.size_bytes)}</span>
                    </div>
                  ))}
                </div>
              ) : (
                <table className="table">
                  <thead>
                    <tr>
                      <th>Name</th>
                      <th>Size</th>
                      <th>Updated</th>
                      <th style={{ textAlign: "right" }}>Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {folders.map((fd) => (
                      <tr key={fd.id}>
                        <td>
                          <button
                            className="crumb-btn"
                            style={{ display: "inline-flex", alignItems: "center", gap: 8 }}
                            onClick={() => setFolderId(fd.id)}
                          >
                            <Folder size={15} /> {fd.name}
                          </button>
                        </td>
                        <td className="muted">Folder</td>
                        <td className="muted">{new Date(fd.updated_at).toLocaleDateString()}</td>
                        <td style={{ textAlign: "right", display: "flex", justifyContent: "flex-end", gap: 6 }}>
                          <button className="btn" onClick={() => void handleSharePrompt("folder", fd.id)}>
                            <Share2 size={14} />
                          </button>
                          <button
                            className="btn btn-danger"
                            onClick={async () => {
                              await client.deleteFolder(fd.id);
                              await refreshDirectory();
                            }}
                          >
                            <Trash2 size={14} />
                          </button>
                        </td>
                      </tr>
                    ))}
                    {files.map((f) => (
                      <tr key={f.id}>
                        <td>
                          <button className="crumb-btn" onClick={() => setPreviewFile(f)}>
                            {f.name}
                          </button>
                        </td>
                        <td>{formatBytes(f.size_bytes)}</td>
                        <td className="muted">{new Date(f.updated_at).toLocaleString()}</td>
                        <td style={{ textAlign: "right", display: "flex", justifyContent: "flex-end", gap: 6 }}>
                          {viewMode === "trash" ? (
                            <>
                              <button
                                className="btn"
                                onClick={async () => {
                                  await client.restoreFile(f.id);
                                  await refreshDirectory();
                                }}
                              >
                                <RotateCcw size={14} /> Restore
                              </button>
                              <button
                                className="btn btn-danger"
                                onClick={async () => {
                                  await client.deleteFile(f.id, true);
                                  await refreshAll();
                                }}
                              >
                                Delete Forever
                              </button>
                            </>
                          ) : (
                            <>
                              <button
                                className="btn"
                                title="Star"
                                onClick={async () => {
                                  await client.updateFile(f.id, { is_starred: !f.is_starred });
                                  await refreshDirectory();
                                }}
                              >
                                <Star size={14} fill={f.is_starred ? "var(--blue)" : "none"} color="var(--blue)" />
                              </button>
                              <button className="btn" title="Download" onClick={() => void handleDownload(f)}>
                                <Download size={14} />
                              </button>
                              <button className="btn" title="Rename" onClick={() => void handleRename(f)}>
                                Rename
                              </button>
                              <button
                                className="btn"
                                title="Duplicate"
                                onClick={async () => {
                                  await client.copyFile(f.id, folderId);
                                  await refreshAll();
                                }}
                              >
                                <Copy size={14} />
                              </button>
                              <button className="btn" title="Share" onClick={() => void handleSharePrompt("file", f.id)}>
                                <Share2 size={14} />
                              </button>
                              <button
                                className="btn btn-danger"
                                title="Move to Trash"
                                onClick={async () => {
                                  await client.deleteFile(f.id, false);
                                  await refreshDirectory();
                                }}
                              >
                                <Trash2 size={14} />
                              </button>
                            </>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </div>
          )}

          {tab === "shared" && (
            <>
              <div className="panel">
                <div className="panel-header">
                  <h2 className="panel-title">Shared With Me ({sharedWithMe.length})</h2>
                </div>
                {sharedWithMe.length === 0 ? (
                  <p className="muted">No files or folders shared with you.</p>
                ) : (
                  <table className="table">
                    <thead>
                      <tr>
                        <th>Item</th>
                        <th>Type</th>
                        <th>Owner</th>
                        <th>Access</th>
                        <th />
                      </tr>
                    </thead>
                    <tbody>
                      {sharedWithMe.map((s) => (
                        <tr key={s.id}>
                          <td>
                            <button
                              className="crumb-btn"
                              onClick={() => {
                                if (s.item_type === "folder") {
                                  setViewMode("all");
                                  setFolderId(s.item_id);
                                  setTab("files");
                                } else {
                                  setPreviewFile({
                                    id: s.item_id,
                                    owner_id: s.owner_id,
                                    folder_id: null,
                                    name: s.item_name,
                                    storage_root: "internal",
                                    size_bytes: 0,
                                    mime_type: "application/octet-stream",
                                    sha256: "",
                                    is_starred: false,
                                    is_trashed: false,
                                    created_at: s.created_at,
                                    updated_at: s.created_at,
                                    last_accessed_at: null,
                                  });
                                }
                              }}
                            >
                              {s.item_name}
                            </button>
                          </td>
                          <td>{s.item_type}</td>
                          <td>{s.owner_username}</td>
                          <td>
                            <span className="badge badge-info">{s.permission}</span>
                          </td>
                          <td style={{ textAlign: "right" }}>
                            <button
                              className="btn btn-danger"
                              onClick={async () => {
                                await client.revokeShare(s.id);
                                await refreshAll();
                              }}
                            >
                              Remove
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </div>

              <div className="panel">
                <div className="panel-header">
                  <h2 className="panel-title">Shared By Me ({sharedByMe.length})</h2>
                </div>
                {sharedByMe.length === 0 ? (
                  <p className="muted">You have not shared any items.</p>
                ) : (
                  <table className="table">
                    <thead>
                      <tr>
                        <th>Item</th>
                        <th>Recipient</th>
                        <th>Access</th>
                        <th />
                      </tr>
                    </thead>
                    <tbody>
                      {sharedByMe.map((s) => (
                        <tr key={s.id}>
                          <td>{s.item_name}</td>
                          <td>{s.shared_with_username}</td>
                          <td>{s.permission}</td>
                          <td style={{ textAlign: "right" }}>
                            <button
                              className="btn btn-danger"
                              onClick={async () => {
                                await client.revokeShare(s.id);
                                await refreshAll();
                              }}
                            >
                              Revoke
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </div>
            </>
          )}

          {tab === "transfers" && (
            <div className="panel">
              <div className="panel-header">
                <h2 className="panel-title">Transfer Status</h2>
                <button
                  className="btn"
                  onClick={() => setTransfers((prev) => prev.filter((t) => t.status === "in_progress"))}
                >
                  Clear Finished
                </button>
              </div>
              {transfers.length === 0 ? (
                <p className="muted">No active or recent transfers in this browser session.</p>
              ) : (
                <div style={{ display: "flex", flexDirection: "column", gap: 10 }}>
                  {transfers.map((t) => {
                    const pct = t.totalBytes > 0 ? Math.min(100, (t.transferredBytes / t.totalBytes) * 100) : 0;
                    return (
                      <div key={t.id} style={{ border: "1px solid var(--border)", borderRadius: 6, padding: 12 }}>
                        <div style={{ display: "flex", justifyContent: "space-between", marginBottom: 6 }}>
                          <strong>{t.filename}</strong>
                          <span
                            className={`badge ${
                              t.status === "completed"
                                ? "badge-ok"
                                : t.status === "failed"
                                  ? "badge-err"
                                  : "badge-info"
                            }`}
                          >
                            {t.status}
                          </span>
                        </div>
                        <div className="progress-track" style={{ marginBottom: 4 }}>
                          <div className="progress-fill" style={{ width: `${pct}%` }} />
                        </div>
                        <div className="muted">
                          {t.direction.toUpperCase()} • {formatBytes(t.transferredBytes)} / {formatBytes(t.totalBytes)}
                          {t.error ? ` — ${t.error}` : ""}
                        </div>
                      </div>
                    );
                  })}
                </div>
              )}
            </div>
          )}

          {tab === "profile" && (
            <>
              <div className="panel">
                <h2 className="panel-title" style={{ marginBottom: 10 }}>
                  Account Details
                </h2>
                <div className="muted">Username: {session.user.username}</div>
                <div className="muted">Role: {session.user.role}</div>
                <div className="muted">Server: {session.serverUrl}</div>
              </div>

              <div className="panel">
                <h2 className="panel-title" style={{ marginBottom: 10 }}>
                  Change Password
                </h2>
                {pwdMessage && <div className="badge badge-info" style={{ marginBottom: 10 }}>{pwdMessage}</div>}
                <form
                  style={{ display: "flex", flexDirection: "column", gap: 8, maxWidth: 360 }}
                  onSubmit={async (e) => {
                    e.preventDefault();
                    try {
                      await client.changePassword(currentPwd, newPwd);
                      setPwdMessage("Password updated.");
                      setCurrentPwd("");
                      setNewPwd("");
                    } catch (err) {
                      setPwdMessage(err instanceof Error ? err.message : "Failed to update password");
                    }
                  }}
                >
                  <input
                    className="input"
                    type="password"
                    value={currentPwd}
                    onChange={(e) => setCurrentPwd(e.target.value)}
                    placeholder="Current password"
                    required
                  />
                  <input
                    className="input"
                    type="password"
                    minLength={8}
                    value={newPwd}
                    onChange={(e) => setNewPwd(e.target.value)}
                    placeholder="New password (min 8 chars)"
                    required
                  />
                  <button className="btn btn-primary" type="submit">
                    Update Password
                  </button>
                </form>
              </div>

              <div className="panel">
                <h2 className="panel-title" style={{ marginBottom: 10 }}>
                  Connected Sessions ({sessions.length})
                </h2>
                <table className="table">
                  <thead>
                    <tr>
                      <th>IP</th>
                      <th>Created</th>
                      <th>Status</th>
                      <th />
                    </tr>
                  </thead>
                  <tbody>
                    {sessions.map((s) => (
                      <tr key={s.id}>
                        <td>{s.ip_address || "Private"}</td>
                        <td className="muted">{new Date(s.created_at).toLocaleString()}</td>
                        <td>{s.revoked_at ? "Revoked" : "Active"}</td>
                        <td style={{ textAlign: "right" }}>
                          {!s.revoked_at && (
                            <button
                              className="btn btn-danger"
                              onClick={async () => {
                                await client.revokeSession(s.id);
                                await refreshAll();
                              }}
                            >
                              Revoke
                            </button>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </>
          )}
        </main>
      </div>

      {previewFile && (
        <FilePreviewModal
          client={client}
          file={previewFile}
          onDownload={(f) => void handleDownload(f)}
          onClose={() => setPreviewFile(null)}
        />
      )}
    </div>
  );
}
