import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  ArrowUpDown,
  Check,
  Download,
  Eye,
  EyeOff,
  Filter,
  Folder,
  FolderPlus,
  Users,
  Grid,
  Menu,
  Plus,
  Settings,
  X,
  MoreVertical,
  Home,
  LayoutList,
  LogOut,
  Search,
  Star,
  Trash2,
  Upload,
  User,
  ArrowLeftRight,
  Clapperboard,
  File as FileIcon,
  Monitor,
  Sun,
  Moon,
} from "lucide-react";
import {
  PocketNodeClient,
  defaultServerUrl,
  loadSession,
  type StoredSession,
} from "./api";
import { FilePreviewModal, formatBytes } from "./components/FilePreviewModal";
import { MoviesView } from "./components/MoviesView";
import { CopyBox } from "./components/CopyBox";
import { PockLogo } from "./components/PockLogo";
import type {
  BreadcrumbItem,
  FileItem,
  FolderItem,
  HealthResponse,
  LocalTransfer,
  SessionItem,
  ShareItem,
  StorageStats,
} from "./types";

type NavTab = "dashboard" | "files" | "movies" | "shared" | "transfers" | "profile";

function QrScanBox({ onResult, onError }: { onResult: (text: string) => void; onError: (msg: string) => void }) {
  const videoRef = useRef<HTMLVideoElement | null>(null);

  useEffect(() => {
    let stream: MediaStream | null = null;
    let timer: number | null = null;
    let stopped = false;

    async function start() {
      try {
        if (!navigator.mediaDevices?.getUserMedia) {
          onError("Camera not available in this browser.");
          return;
        }
        stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: "environment" } }, audio: false });
        if (stopped) return;
        const video = videoRef.current;
        if (!video) return;
        video.srcObject = stream;
        await video.play();

        const BD = (window as any).BarcodeDetector;
        if (!BD) {
          onError("QR scanning is not supported in this browser. Paste the pairing JSON instead.");
          return;
        }
        const detector = new BD({ formats: ["qr_code"] });
        const scan = async () => {
          if (stopped || !videoRef.current) return;
          try {
            const codes = await detector.detect(videoRef.current);
            if (codes && codes[0]?.rawValue) {
              onResult(String(codes[0].rawValue));
              return;
            }
          } catch {
            // ignore frame errors
          }
          timer = window.setTimeout(scan, 250);
        };
        void scan();
      } catch (err) {
        onError(err instanceof Error ? err.message : "Could not start camera.");
      }
    }

    void start();
    return () => {
      stopped = true;
      if (timer) window.clearTimeout(timer);
      if (stream) stream.getTracks().forEach((t) => t.stop());
    };
  }, [onError, onResult]);

  return (
    <div style={{ border: "1px solid var(--border)", borderRadius: 12, overflow: "hidden", background: "#000" }}>
      <video ref={videoRef} style={{ width: "100%", maxHeight: 280, display: "block" }} muted playsInline />
    </div>
  );
}

type FileTypeFilter = "all" | "image" | "video" | "audio" | "document" | "other";

function fileCategory(f: FileItem): Exclude<FileTypeFilter, "all"> {
  const m = f.mime_type.toLowerCase();
  const n = f.name.toLowerCase();
  if (m.startsWith("image/")) return "image";
  if (m.startsWith("video/")) return "video";
  if (m.startsWith("audio/")) return "audio";
  if (
    m.startsWith("text/") ||
    m.includes("pdf") ||
    m.includes("word") ||
    m.includes("officedocument") ||
    m.includes("spreadsheet") ||
    m.includes("presentation") ||
    m.includes("json") ||
    /\.(pdf|doc|docx|xls|xlsx|ppt|pptx|txt|md|csv|odt|ods|odp)$/.test(n)
  ) {
    return "document";
  }
  return "other";
}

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
  const [showPassword, setShowPassword] = useState(false);
  const [qrPayload, setQrPayload] = useState("");
  const [qrMode, setQrMode] = useState(false);
  const [qrScanning, setQrScanning] = useState(false);
  const [qrScanError, setQrScanError] = useState<string | null>(null);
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
  const [storageStats, setStorageStats] = useState<StorageStats | null>(null);
  const [transfers, setTransfers] = useState<LocalTransfer[]>([]);

  const [viewMode, setViewMode] = useState<"all" | "starred" | "trash">("all");
  const [gridView, setGridView] = useState(false);
  const [sortBy, setSortBy] = useState<"name" | "updated_at" | "size">("name");
  const [sortOrder, setSortOrder] = useState<"asc" | "desc">("asc");
  const [typeFilter, setTypeFilter] = useState<FileTypeFilter>("all");
  const [filterMenuOpen, setFilterMenuOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState("");
  const [previewFile, setPreviewFile] = useState<FileItem | null>(null);
  const [dragOver, setDragOver] = useState(false);
  const [bannerError, setBannerError] = useState<string | null>(null);
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);
  const [themeMode, setThemeMode] = useState<"default" | "light" | "dark">(() => {
    try {
      const saved = localStorage.getItem("pocketnode_theme_mode");
      return saved === "dark" || saved === "light" ? saved : "default";
    } catch {
      return "default";
    }
  });
  const [cardMenuId, setCardMenuId] = useState<string | null>(null);

  const [currentPwd, setCurrentPwd] = useState("");
  const [showCurrentPwd, setShowCurrentPwd] = useState(false);
  const [showNewPwd, setShowNewPwd] = useState(false);
  const [newPwd, setNewPwd] = useState("");
  const [pwdMessage, setPwdMessage] = useState<string | null>(null);

  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const uploadAbortRef = useRef<Record<string, AbortController>>({});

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
      if (me.role === "owner" || me.role === "admin") {
        const stats = await client.adminStorage().catch(() => null);
        if (stats) setStorageStats(stats);
      }
      setRecentFiles(rec);
      setSharedWithMe(swm);
      setSharedByMe(sbm);
      setSessions(sessList);
    } catch {
      // handled gracefully
    }
    await refreshDirectory();
  }, [client, refreshDirectory]);

  // Default = no data-theme attribute (shipped light palette, untouched);
  // light/dark set the attribute explicitly. Choice persists across reloads.
  useEffect(() => {
    const root = document.documentElement;
    if (themeMode === "default") root.removeAttribute("data-theme");
    else root.setAttribute("data-theme", themeMode);
    try {
      localStorage.setItem("pocketnode_theme_mode", themeMode);
    } catch {
      // storage unavailable: theme still applies for this session
    }
  }, [themeMode]);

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

  // Poll while signed in so uploads made from the Agent/Client apps (or a
  // second browser) appear here — files, quota and server storage alike —
  // without reloading the page. Skipped while searching or hidden.
  const pollRef = useRef<() => Promise<void>>(async () => {});
  useEffect(() => {
    pollRef.current = async () => {
      if (!loadSession() || document.visibilityState !== "visible") return;
      try {
        const me = await client.me();
        setSession((prev) => (prev ? { ...prev, user: me } : prev));
        if (me.role === "owner" || me.role === "admin") {
          const stats = await client.adminStorage().catch(() => null);
          if (stats) setStorageStats(stats);
        }
      } catch {
        return;
      }
      if (!searchQuery.trim()) {
        await refreshDirectory();
      }
    };
  });
  useEffect(() => {
    if (!session) return;
    const id = setInterval(() => {
      void pollRef.current();
    }, 15000);
    return () => clearInterval(id);
  }, [session?.accessToken]); // eslint-disable-line react-hooks/exhaustive-deps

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

  function cancelTransfer(localId: string) {
    const ctrl = uploadAbortRef.current[localId];
    if (ctrl) ctrl.abort();
    setTransfers((prev) => prev.map((t) => (t.id === localId ? { ...t, status: "failed", error: "Cancelled" } : t)));
  }

  async function handleUploadFiles(fileList: FileList | File[]) {
    const items = Array.from(fileList);
    if (items.length === 0) return;

    for (const file of items) {
      const localId = (typeof crypto !== 'undefined' && crypto.randomUUID) ? crypto.randomUUID() : `t-${Date.now()}-${Math.random().toString(16).slice(2)}`;
      const ctrl = new AbortController();
      uploadAbortRef.current[localId] = ctrl;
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
        }, ctrl.signal);
        setTransfers((prev) =>
          prev.map((t) =>
            t.id === localId ? { ...t, transferredBytes: t.totalBytes, status: "completed" } : t,
          ),
        );
        // Reflect this file (and the new usage) immediately instead of
        // waiting for every remaining file in the batch to finish.
        await refreshAll();
      } catch (err) {
        const cancelled = ctrl.signal.aborted;
        setTransfers((prev) =>
          prev.map((t) =>
            t.id === localId
              ? { ...t, status: "failed", error: cancelled ? "Cancelled" : (err instanceof Error ? err.message : "Upload failed") }
              : t,
          ),
        );
      } finally {
        delete uploadAbortRef.current[localId];
      }
    }
    await refreshAll();
  }

  async function handleDownload(file: FileItem) {
    const localId = (typeof crypto !== 'undefined' && crypto.randomUUID) ? crypto.randomUUID() : `t-${Date.now()}-${Math.random().toString(16).slice(2)}`;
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
          <div style={{ marginBottom: 18 }}>
            <PockLogo variant="client" size={48} />
            <div style={{ fontSize: 12, fontWeight: 600, color: "var(--blue)", letterSpacing: "0.04em", textTransform: "uppercase", margin: "12px 0 8px" }}>
              Pock Web
            </div>
            <h1 style={{ margin: "0 0 6px 0", fontSize: 28, fontWeight: 700, letterSpacing: "-0.02em" }}>Welcome back</h1>
            <p className="muted" style={{ margin: 0, fontSize: 14, lineHeight: 1.5 }}>
              Sign in to your private cloud to access files, photos, and documents from your server phone.
            </p>
          </div>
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
                <div style={{ position: "relative" }}>
                  <input
                    className="input"
                    type={showPassword ? "text" : "password"}
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="Password"
                    required
                    style={{ paddingRight: 42 }}
                  />
                  <button
                    type="button"
                    className="pwd-eye-btn"
                    onClick={() => setShowPassword((v) => !v)}
                    aria-pressed={showPassword}
                    aria-label={showPassword ? "Hide password" : "Show password"}
                    title={showPassword ? "Hide password" : "Show password"}
                  >
                    {showPassword ? <EyeOff size={15} /> : <Eye size={15} />}
                  </button>
                </div>
              </>
            ) : (
              <>
                <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
                  <button type="button" className="btn" onClick={() => { setQrScanError(null); setQrScanning((v) => !v); }}>
                    {qrScanning ? "Stop Scan" : "Scan QR"}
                  </button>
                  <span className="muted" style={{ alignSelf: "center" }}>Scan with camera or paste pairing JSON.</span>
                </div>
                {qrScanError && <div className="badge badge-err" style={{ width: "100%" }}>{qrScanError}</div>}
                {qrScanning && (
                  <QrScanBox
                    onResult={(text) => {
                      setQrPayload(text);
                      setQrScanning(false);
                      setQrScanError(null);
                    }}
                    onError={(msg) => {
                      setQrScanError(msg);
                      setQrScanning(false);
                    }}
                  />
                )}
                <textarea
                  className="input"
                  rows={4}
                  value={qrPayload}
                  onChange={(e) => setQrPayload(e.target.value)}
                  placeholder='{"server_url": "...", "pairing_code": "..."}'
                  required
                />
              </>
            )}
            <button className="btn btn-primary" type="submit" disabled={authBusy}>
              {authBusy ? "Connecting..." : qrMode ? "Pair Device" : "Sign In"}
            </button>
            {!qrMode && (
              <p className="muted" style={{ fontSize: 13 }}>
                Forgot your username or password? Passwords can&apos;t be shown (they&apos;re
                stored hashed) — recover them on the server phone itself: open the Pock Agent app there → &quot;Forgot username or password?&quot;, or run the recovery
                CLI on the server. For security this can never be done remotely.
              </p>
            )}
          </form>
        </div>
      </div>
    );
  }

  const quotaPct =
    session.user.quota_bytes > 0
      ? Math.min(100, (session.user.used_bytes / session.user.quota_bytes) * 100)
      : 0;

  const themeControl = (
    <div className="theme-switcher" role="group" aria-label="Theme">
      {(
        [
          ["default", "Default", Monitor],
          ["light", "Light", Sun],
          ["dark", "Dark", Moon],
        ] as const
      ).map(([m, label, Icon]) => (
        <button
          key={m}
          type="button"
          className={`theme-btn ${themeMode === m ? "active" : ""}`}
          onClick={() => setThemeMode(m)}
          aria-pressed={themeMode === m}
          title={label}
        >
          <Icon size={13} /> {label}
        </button>
      ))}
    </div>
  );

  const visibleFiles = typeFilter === "all" ? files : files.filter((f) => fileCategory(f) === typeFilter);
  const filterActive = typeFilter !== "all" || sortBy !== "name" || sortOrder !== "asc";
  const sortLabel = ({ name: "Name", updated_at: "Date", size: "Size" } as const)[sortBy];

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <span style={{ display: "inline-flex", alignItems: "center", gap: 8 }}><PockLogo variant="client" size={28} /><span className="brand-title">POCK</span></span>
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
          <button className={`nav-btn ${tab === "movies" ? "active" : ""}`} onClick={() => setTab("movies")}>
            <Clapperboard size={16} /> Movies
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
          {themeControl}
          <div style={{ fontSize: 12, fontWeight: 500, marginBottom: 6 }}>
            {session.user.username} ({session.user.role})
          </div>
          <div className="progress-track">
            <div className="progress-fill" style={{ width: `${quotaPct}%` }} />
          </div>
          <div className="storage-legend">
            <span><i className="storage-dot" style={{ background: "#2557d6" }} />Photos</span>
            <span><i className="storage-dot" style={{ background: "#3b82f6" }} />Docs</span>
            <span><i className="storage-dot" style={{ background: "#0e8a7e" }} />Media</span>
            <span><i className="storage-dot" style={{ background: "#f59e0b" }} />Archive</span>
          </div>
          <div className="muted" style={{ fontSize: 11, marginTop: 4 }}>
            {formatBytes(session.user.used_bytes)}
            {session.user.quota_bytes > 0 ? ` / ${formatBytes(session.user.quota_bytes)}` : " used"}
            {(session.user.trash_bytes ?? 0) > 0 ? ` • ${formatBytes(session.user.trash_bytes ?? 0)} trash` : ""}
          </div>
        </div>
      </aside>

      <div className="main-area">
        <header className="topbar">
          <button
            className="btn topbar-menu-btn mobile-menu-toggle"
            onClick={() => setMobileMenuOpen(true)}
            aria-label="Open menu"
          >
            <Menu size={18} />
          </button>
          <div className="topbar-search">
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
          <div className="topbar-actions">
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
              className="btn btn-primary topbar-upload"
              onClick={() => {
                setTab("files");
                fileInputRef.current?.click();
              }}
            >
              <Upload size={15} /> <span className="upload-label">Upload</span>
            </button>
            <button
              className="btn mobile-hide"
              onClick={async () => {
                await client.logout();
                setSession(null);
              }}
            >
              <LogOut size={15} /> Sign Out
            </button>
          </div>
        </header>

        {/* Left drawer menu (mobile): slides in from the left over a dimmed backdrop. */}
        {mobileMenuOpen && (
          <>
            <div className="drawer-backdrop" onClick={() => setMobileMenuOpen(false)} />
            <aside className="drawer" aria-label="Menu">
              <div className="brand">
                <span style={{ display: "inline-flex", alignItems: "center", gap: 8 }}><PockLogo variant="client" size={28} /><span className="brand-title">POCK</span></span>
                <span style={{ display: "flex", alignItems: "center", gap: 8 }}>
                  <span className={`badge ${health?.status === "healthy" ? "badge-ok" : "badge-warn"}`}>
                    {health?.status === "healthy" ? "Online" : "Checking"}
                  </span>
                  <button className="btn drawer-close" onClick={() => setMobileMenuOpen(false)} aria-label="Close menu">
                    <X size={16} />
                  </button>
                </span>
              </div>

              <nav className="nav-list">
                <button
                  className={`nav-btn ${tab === "dashboard" ? "active" : ""}`}
                  onClick={() => { setTab("dashboard"); setMobileMenuOpen(false); }}
                >
                  <Home size={16} /> Dashboard
                </button>
                <button
                  className={`nav-btn ${tab === "files" ? "active" : ""}`}
                  onClick={() => { setTab("files"); setMobileMenuOpen(false); }}
                >
                  <Folder size={16} /> Files
                </button>
                <button
                  className={`nav-btn ${tab === "movies" ? "active" : ""}`}
                  onClick={() => { setTab("movies"); setMobileMenuOpen(false); }}
                >
                  <Clapperboard size={16} /> Movies
                </button>
                <button
                  className={`nav-btn ${tab === "shared" ? "active" : ""}`}
                  onClick={() => { setTab("shared"); setMobileMenuOpen(false); }}
                >
                  <Users size={16} /> Shared
                </button>
                <button
                  className={`nav-btn ${tab === "transfers" ? "active" : ""}`}
                  onClick={() => { setTab("transfers"); setMobileMenuOpen(false); }}
                >
                  <ArrowLeftRight size={16} /> Transfers ({transfers.filter((t) => t.status === "in_progress").length})
                </button>
                <button
                  className={`nav-btn ${tab === "profile" ? "active" : ""}`}
                  onClick={() => { setTab("profile"); setMobileMenuOpen(false); }}
                >
                  <User size={16} /> Profile
                </button>
              </nav>

              <div className="drawer-footer">
                {themeControl}
                <div style={{ fontSize: 12, fontWeight: 500, marginBottom: 6 }}>
                  {session.user.username} ({session.user.role})
                </div>
                <div className="progress-track">
                  <div className="progress-fill" style={{ width: `${quotaPct}%` }} />
                </div>
                <div className="muted" style={{ fontSize: 11, marginTop: 4 }}>
                  {formatBytes(session.user.used_bytes)}
                  {session.user.quota_bytes > 0 ? ` / ${formatBytes(session.user.quota_bytes)}` : " used"}
                  {(session.user.trash_bytes ?? 0) > 0 ? ` • ${formatBytes(session.user.trash_bytes ?? 0)} trash` : ""}
                </div>
                <button
                  className="btn drawer-signout"
                  onClick={async () => {
                    setMobileMenuOpen(false);
                    await client.logout();
                    setSession(null);
                  }}
                >
                  <LogOut size={15} /> Sign Out
                </button>
              </div>
            </aside>
          </>
        )}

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
                  {(session.user.trash_bytes ?? 0) > 0
                    ? ` • ${formatBytes(session.user.trash_bytes ?? 0)} in trash (not counted against quota)`
                    : ""}
                  {health ? ` • SD Card: ${health.sd_card_mounted ? "Mounted" : "Offline"}` : ""}
                </div>
                {storageStats && (
                  <div style={{ marginTop: 10 }}>
                    <div className="muted" style={{ marginBottom: 4 }}>
                      POCK files on server: {formatBytes(storageStats.active_bytes)} active
                      {storageStats.trash_bytes > 0 ? ` • ${formatBytes(storageStats.trash_bytes)} trash` : ""}
                      {" "}• {formatBytes(storageStats.total_tracked_bytes)} total tracked
                    </div>
                    {storageStats.volumes
                      .filter((v) => v.mounted)
                      .map((v) => (
                        <div className="muted" key={v.id} style={{ fontSize: 12 }}>
                          {v.label} (device): {formatBytes(v.used_bytes)} / {formatBytes(v.total_bytes)} used
                          {" "}• {formatBytes(v.free_bytes)} free
                          {" "}• POCK files: {formatBytes(v.pocketnode_bytes ?? 0)}
                        </div>
                      ))}
                    <button
                      className="btn"
                      style={{ marginTop: 6 }}
                      onClick={async () => {
                        const stats = await client.adminStorage().catch(() => null);
                        if (stats) setStorageStats(stats);
                      }}
                    >
                      Refresh storage
                    </button>
                  </div>
                )}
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
              <div className="files-toolbar">
                <div className="segmented-pills" role="tablist" aria-label="File views">
                  <button
                    className={`segmented-pill ${viewMode === "all" ? "active" : ""}`}
                    role="tab"
                    aria-selected={viewMode === "all"}
                    onClick={() => {
                      setViewMode("all");
                      setFolderId(null);
                    }}
                  >
                    All Files <span className="pill-count">{folders.length + files.length}</span>
                  </button>
                  <button
                    className={`segmented-pill ${viewMode === "starred" ? "active" : ""}`}
                    role="tab"
                    aria-selected={viewMode === "starred"}
                    onClick={() => setViewMode("starred")}
                  >
                    <Star size={14} /> Starred
                  </button>
                  <button
                    className={`segmented-pill ${viewMode === "trash" ? "active" : ""}`}
                    role="tab"
                    aria-selected={viewMode === "trash"}
                    onClick={() => setViewMode("trash")}
                  >
                    <Trash2 size={14} /> Trash
                  </button>
                </div>

                {viewMode === "all" && (
                  <div className="breadcrumbs files-toolbar-breadcrumb">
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

              <div className="files-toolbar-secondary">
                  {viewMode === "all" && (
                    <button className="btn btn-primary mobile-hide" onClick={() => void handleCreateFolder()}>
                      <FolderPlus size={14} /> New Folder
                    </button>
                  )}
                  <div className="filter-menu-wrap">
                    <button
                      className={`btn filter-btn ${filterActive ? "active" : ""}`}
                      onClick={() => setFilterMenuOpen((v) => !v)}
                      aria-label="Filter and sort options"
                      aria-haspopup="menu"
                      aria-expanded={filterMenuOpen}
                    >
                      <Filter size={14} /> Filter
                      {filterActive && <span className="filter-dot" />}
                    </button>
                    {filterMenuOpen && (
                      <>
                        <div className="filter-backdrop" onClick={() => setFilterMenuOpen(false)} />
                        <div className="filter-menu" role="menu">
                          <div className="filter-menu-title">Sort</div>
                          {(
                            [
                              ["name", "Name"],
                              ["updated_at", "Date"],
                              ["size", "Size"],
                            ] as const
                          ).map(([value, label]) => (
                            <button
                              key={value}
                              className={`filter-menu-item ${sortBy === value ? "active" : ""}`}
                              onClick={() => { setSortBy(value); setFilterMenuOpen(false); }}
                            >
                              <span>{label}</span>
                              {sortBy === value && <Check size={14} />}
                            </button>
                          ))}

                          <div className="filter-menu-title">Order</div>
                          {(
                            [
                              ["asc", "↑ Asc"],
                              ["desc", "↓ Desc"],
                            ] as const
                          ).map(([value, label]) => (
                            <button
                              key={value}
                              className={`filter-menu-item ${sortOrder === value ? "active" : ""}`}
                              onClick={() => { setSortOrder(value); setFilterMenuOpen(false); }}
                            >
                              <span>{label}</span>
                              {sortOrder === value && <Check size={14} />}
                            </button>
                          ))}

                          <div className="filter-menu-title">Type</div>
                          {(
                            [
                              ["all", "All"],
                              ["image", "Images"],
                              ["video", "Videos"],
                              ["audio", "Audio"],
                              ["document", "Docs"],
                              ["other", "Other"],
                            ] as const
                          ).map(([value, label]) => (
                            <button
                              key={value}
                              className={`filter-menu-item ${typeFilter === value ? "active" : ""}`}
                              onClick={() => { setTypeFilter(value); setFilterMenuOpen(false); }}
                            >
                              <span>{label}</span>
                              {typeFilter === value && <Check size={14} />}
                            </button>
                          ))}

                          {filterActive && (
                            <button
                              className="filter-menu-item filter-reset"
                              onClick={() => {
                                setSortBy("name");
                                setSortOrder("asc");
                                setTypeFilter("all");
                                setFilterMenuOpen(false);
                              }}
                            >
                              <span>Reset filters</span>
                            </button>
                          )}
                        </div>
                      </>
                    )}
                  </div>
                  <button className="btn grid-toggle-btn" onClick={() => setGridView((g) => !g)} aria-label="Toggle grid/list view">
                    {gridView ? <LayoutList size={14} /> : <Grid size={14} />}
                  </button>
                  <button
                    className="btn sort-btn"
                    onClick={() => setSortOrder((o) => (o === "asc" ? "desc" : "asc"))}
                    aria-label={`Sort by ${sortLabel}, ${sortOrder === "asc" ? "ascending" : "descending"}. Click to toggle sort order.`}
                    title="Toggle sort order (field is in Filter)"
                  >
                    <ArrowUpDown size={14} /> <span className="sort-direction">{sortOrder === "asc" ? "↑" : "↓"}</span>
                  </button>
              </div>
              </div>

              {transfers.some((t) => t.direction === "upload" && (t.status === "in_progress" || t.status === "failed")) && (
                <div style={{ marginBottom: 12, display: "flex", flexDirection: "column", gap: 8 }}>
                  {transfers
                    .filter((t) => t.direction === "upload" && (t.status === "in_progress" || t.status === "failed"))
                    .slice(0, 3)
                    .map((t) => {
                      const pct = t.totalBytes > 0 ? Math.min(100, (t.transferredBytes / t.totalBytes) * 100) : 0;
                      return (
                        <div key={t.id} style={{ padding: "10px 0", margin: 0, borderBottom: "1px solid var(--border)" }}>
                          <div style={{ display: "flex", justifyContent: "space-between", gap: 8, alignItems: "center" }}>
                            <div style={{ minWidth: 0, flex: 1 }}>
                              <div style={{ fontSize: 13, fontWeight: 500, whiteSpace: "nowrap", overflow: "hidden", textOverflow: "ellipsis" }}>
                                {t.filename}
                              </div>
                              <div className="muted">
                                {t.status === "failed" ? (t.error || "Failed") : `${formatBytes(t.transferredBytes)} / ${formatBytes(t.totalBytes)} (${Math.round(pct)}%)`}
                              </div>
                            </div>
                            {t.status === "in_progress" && (
                              <button className="btn" onClick={() => cancelTransfer(t.id)}>Cancel</button>
                            )}
                          </div>
                          <div className="progress-track" style={{ marginTop: 8 }}>
                            <div className={`progress-fill ${t.status === "in_progress" ? "active" : ""}`} style={{ width: `${pct}%` }} />
                          </div>
                        </div>
                      );
                    })}
                </div>
              )}

              {viewMode === "all" && (
                <div className={`dropzone ${dragOver ? "active" : ""}`} style={{ marginBottom: 12 }}>
                  Drag and drop files here to upload directly to your Oppo NAS
                </div>
              )}

              {folders.length === 0 && visibleFiles.length === 0 ? (
                <p className="muted">{typeFilter !== "all" ? "No files match this filter." : "No items in this view."}</p>
              ) : gridView ? (
                <div className="grid-files">
                  {folders.map((fd) => (
                    <div key={fd.id} className="file-tile" onClick={() => setFolderId(fd.id)} style={{ position: "relative" }}>
                      <div style={{ display: "flex", justifyContent: "space-between", alignItems: "flex-start", gap: 8 }}>
                        <Folder size={20} color="var(--blue)" />
                        <button
                          className="icon-btn"
                          aria-label="Folder menu"
                          onClick={(e) => { e.stopPropagation(); setCardMenuId(cardMenuId === `folder-${fd.id}` ? null : `folder-${fd.id}`); }}
                        >
                          <MoreVertical size={16} />
                        </button>
                      </div>
                      <strong style={{ wordBreak: "break-word", paddingRight: 8 }}>{fd.name}</strong>
                      {cardMenuId === `folder-${fd.id}` && (
                        <div className="card-menu" onClick={(e) => e.stopPropagation()}>
                          <button className="card-menu-item danger" onClick={async () => { setCardMenuId(null); await client.deleteFolder(fd.id); await refreshDirectory(); }}>Delete</button>
                        </div>
                      )}
                    </div>
                  ))}
                  {visibleFiles.map((f) => (
                    <div key={f.id} className="file-tile" onClick={() => setPreviewFile(f)} style={{ position: "relative" }}>
                      <div style={{ display: "flex", justifyContent: "space-between", alignItems: "flex-start", gap: 8 }}>
                        <FileIcon size={20} color="var(--text-2)" />
                        <button
                          className="icon-btn"
                          aria-label="File menu"
                          onClick={(e) => { e.stopPropagation(); setCardMenuId(cardMenuId === `file-${f.id}` ? null : `file-${f.id}`); }}
                        >
                          <MoreVertical size={16} />
                        </button>
                      </div>
                      <strong style={{ wordBreak: "break-word", paddingRight: 8 }}>{f.name}</strong>
                      <span className="muted">{formatBytes(f.size_bytes)}</span>
                      {cardMenuId === `file-${f.id}` && (
                        <div className="card-menu" onClick={(e) => e.stopPropagation()}>
                          <button className="card-menu-item" onClick={async () => { setCardMenuId(null); await handleRename(f); }}>Edit</button>
                          <button className="card-menu-item danger" onClick={async () => { setCardMenuId(null); await client.deleteFile(f.id, false); await refreshAll(); }}>Delete</button>
                        </div>
                      )}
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
                        <td style={{ textAlign: "right", position: "relative" }}>
                          <button className="icon-btn" aria-label="Folder actions" onClick={(e) => { e.stopPropagation(); setCardMenuId(cardMenuId === `tfolder-${fd.id}` ? null : `tfolder-${fd.id}`); }}>
                            <MoreVertical size={16} />
                          </button>
                          {cardMenuId === `tfolder-${fd.id}` && (
                            <div className="card-menu" style={{ right: 0, top: 34 }} onClick={(e) => e.stopPropagation()}>
                              <button className="card-menu-item" onClick={() => { setCardMenuId(null); void handleSharePrompt("folder", fd.id); }}>Share</button>
                              <button className="card-menu-item danger" onClick={async () => { setCardMenuId(null); await client.deleteFolder(fd.id); await refreshDirectory(); }}>Delete</button>
                            </div>
                          )}
                        </td>
                      </tr>
                    ))}
                    {visibleFiles.map((f) => (
                      <tr key={f.id}>
                        <td>
                          <button className="crumb-btn" onClick={() => setPreviewFile(f)}>
                            {f.name}
                          </button>
                        </td>
                        <td>{formatBytes(f.size_bytes)}</td>
                        <td className="muted">{new Date(f.updated_at).toLocaleString()}</td>
                        <td style={{ textAlign: "right", position: "relative" }}>
                          <button className="icon-btn" aria-label="File actions" onClick={(e) => { e.stopPropagation(); setCardMenuId(cardMenuId === `tfile-${f.id}` ? null : `tfile-${f.id}`); }}>
                            <MoreVertical size={16} />
                          </button>
                          {cardMenuId === `tfile-${f.id}` && (
                            <div className="card-menu" style={{ right: 0, top: 34 }} onClick={(e) => e.stopPropagation()}>
                              {viewMode === "trash" ? (
                                <>
                                  <button className="card-menu-item" onClick={async () => { setCardMenuId(null); await client.restoreFile(f.id); await refreshDirectory(); }}>Restore</button>
                                  <button className="card-menu-item danger" onClick={async () => { setCardMenuId(null); await client.deleteFile(f.id, true); await refreshAll(); }}>Delete forever</button>
                                </>
                              ) : (
                                <>
                                  <button className="card-menu-item" onClick={() => { setCardMenuId(null); void handleDownload(f); }}>Download</button>
                                  <button className="card-menu-item" onClick={async () => { setCardMenuId(null); await handleRename(f); }}>Edit</button>
                                  <button className="card-menu-item" onClick={async () => { setCardMenuId(null); await client.copyFile(f.id, folderId); await refreshAll(); }}>Duplicate</button>
                                  <button className="card-menu-item" onClick={() => { setCardMenuId(null); void handleSharePrompt("file", f.id); }}>Share</button>
                                  <button className="card-menu-item" onClick={async () => { setCardMenuId(null); await client.updateFile(f.id, { is_starred: !f.is_starred }); await refreshDirectory(); }}>{f.is_starred ? "Unstar" : "Star"}</button>
                                  <button className="card-menu-item danger" onClick={async () => { setCardMenuId(null); await client.deleteFile(f.id, false); await refreshDirectory(); }}>Delete</button>
                                </>
                              )}
                            </div>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </div>
          )}

          {tab === "movies" && <MoviesView serverUrl={session.serverUrl} />}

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
                <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
                  <CopyBox label="Server URL" value={session.serverUrl} />
                  <CopyBox label="Username" value={session.user.username} />
                  <div className="muted" style={{ fontSize: 12, marginTop: 2 }}>
                    Role: {session.user.role}
                  </div>
                </div>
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
                  <div style={{ position: "relative" }}>
                    <input
                      className="input"
                      type={showCurrentPwd ? "text" : "password"}
                      value={currentPwd}
                      onChange={(e) => setCurrentPwd(e.target.value)}
                      placeholder="Current password"
                      required
                      style={{ paddingRight: 42 }}
                    />
                    <button
                      type="button"
                      className="pwd-eye-btn"
                      onClick={() => setShowCurrentPwd((v) => !v)}
                      aria-pressed={showCurrentPwd}
                      aria-label={showCurrentPwd ? "Hide password" : "Show password"}
                      title={showCurrentPwd ? "Hide password" : "Show password"}
                    >
                      {showCurrentPwd ? <EyeOff size={15} /> : <Eye size={15} />}
                    </button>
                  </div>
                  <div style={{ position: "relative" }}>
                    <input
                      className="input"
                      type={showNewPwd ? "text" : "password"}
                      minLength={8}
                      value={newPwd}
                      onChange={(e) => setNewPwd(e.target.value)}
                      placeholder="New password (min 8 chars)"
                      required
                      style={{ paddingRight: 42 }}
                    />
                    <button
                      type="button"
                      className="pwd-eye-btn"
                      onClick={() => setShowNewPwd((v) => !v)}
                      aria-pressed={showNewPwd}
                      aria-label={showNewPwd ? "Hide password" : "Show password"}
                      title={showNewPwd ? "Hide password" : "Show password"}
                    >
                      {showNewPwd ? <EyeOff size={15} /> : <Eye size={15} />}
                    </button>
                  </div>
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

      {/* Mobile FAB: thumb-accessible quick upload, bottom-right above the tab bar. */}
      {(tab === "dashboard" || (tab === "files" && viewMode !== "trash")) && (
        <button
          type="button"
          className="fab-upload"
          aria-label="Upload files"
          onClick={() => {
            setTab("files");
            if (viewMode !== "all") setViewMode("all");
            fileInputRef.current?.click();
          }}
        >
          <Plus size={24} />
        </button>
      )}

      <nav className="bottom-nav" aria-label="Main navigation">
        <button
          className={`bottom-nav-btn ${tab === "files" && viewMode === "all" ? "active" : ""}`}
          onClick={() => { setTab("files"); setViewMode("all"); setFolderId(null); }}
        >
          <Folder size={20} />
          <span>Files</span>
        </button>
        <button
          className={`bottom-nav-btn ${tab === "files" && viewMode === "starred" ? "active" : ""}`}
          onClick={() => { setTab("files"); setViewMode("starred"); }}
        >
          <Star size={20} />
          <span>Starred</span>
        </button>
        <button
          className={`bottom-nav-btn ${tab === "files" && viewMode === "trash" ? "active" : ""}`}
          onClick={() => { setTab("files"); setViewMode("trash"); }}
        >
          <Trash2 size={20} />
          <span>Trash</span>
        </button>
        <button
          className={`bottom-nav-btn ${tab === "profile" ? "active" : ""}`}
          onClick={() => setTab("profile")}
        >
          <Settings size={20} />
          <span>Settings</span>
        </button>
      </nav>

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
