import type {
  DirectoryListing,
  FileItem,
  FolderItem,
  HealthResponse,
  SessionItem,
  ShareItem,
  StorageStats,
  TokenResponse,
  UserSummary,
} from "./types";

const STORAGE_KEY = "pocketnode_web_session";

function makeId(): string {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID();
  }
  if (typeof crypto !== "undefined" && crypto.getRandomValues) {
    const bytes = new Uint8Array(16);
    crypto.getRandomValues(bytes);
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
    return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
  }
  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    const v = c === "x" ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

export interface StoredSession {
  serverUrl: string;
  accessToken: string;
  refreshToken: string;
  deviceIdentifier: string;
  user: UserSummary;
}

export function getOrCreateDeviceId(): string {
  const existing = localStorage.getItem("pocketnode_web_device_id");
  if (existing) return existing;
  const generated = `web-${makeId()}`;
  localStorage.setItem("pocketnode_web_device_id", generated);
  return generated;
}

export function loadSession(): StoredSession | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    return raw ? (JSON.parse(raw) as StoredSession) : null;
  } catch {
    return null;
  }
}

export function saveSession(session: StoredSession | null): void {
  if (!session) {
    localStorage.removeItem(STORAGE_KEY);
  } else {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(session));
  }
}

export function defaultServerUrl(): string {
  const saved = localStorage.getItem("pocketnode_server_url");
  if (saved) return saved;
  if (typeof window !== "undefined" && window.location?.origin && window.location.origin.startsWith("http")) {
    const origin = window.location.origin;
    // When served by the Agent embedded web UI, same-origin is the NAS server.
    if (!origin.includes("localhost:5173") && !origin.includes("127.0.0.1:5173")) {
      return origin;
    }
  }
  return "http://127.0.0.1:8443";
}

export function setDefaultServerUrl(url: string): string {
  const clean = url.trim().replace(/\/+$/, "");
  localStorage.setItem("pocketnode_server_url", clean);
  return clean;
}

async function computeSha256Hex(blob: Blob): Promise<string | undefined> {
  try {
    if (typeof crypto === "undefined" || !crypto.subtle?.digest) return undefined;
    const buffer = await blob.arrayBuffer();
    const digest = await crypto.subtle.digest("SHA-256", buffer);
    return Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, "0"))
      .join("");
  } catch {
    return undefined;
  }
}

export class PocketNodeClient {
  private refreshPromise: Promise<boolean> | null = null;
  private onAuthLost?: () => void;

  constructor(onAuthLost?: () => void) {
    this.onAuthLost = onAuthLost;
  }

  private getSession(): StoredSession {
    const s = loadSession();
    if (!s) throw new Error("Not signed in");
    return s;
  }

  private async request<T>(path: string, init: RequestInit = {}, retry = true): Promise<T> {
    const sess = this.getSession();
    const headers = new Headers(init.headers);
    headers.set("Authorization", `Bearer ${sess.accessToken}`);
    if (!(init.body instanceof FormData) && !(init.body instanceof Blob) && !(init.body instanceof ArrayBuffer) && init.body && !headers.has("Content-Type")) {
      headers.set("Content-Type", "application/json");
    }

    // Never serve listings/usage from a stale HTTP cache after an upload.
    const res = await fetch(`${sess.serverUrl}${path}`, { ...init, headers, cache: "no-store" });
    if (res.status === 401 && retry) {
      const ok = await this.refreshAccessToken();
      if (ok) {
        return this.request<T>(path, init, false);
      }
      saveSession(null);
      this.onAuthLost?.();
      throw new Error("Session expired");
    }
    if (!res.ok) {
      let msg = `HTTP ${res.status}`;
      try {
        const err = await res.json();
        msg = err?.detail?.message || err?.detail || msg;
      } catch {
        // ignore
      }
      throw new Error(msg);
    }
    if (res.status === 204) return undefined as T;
    return (await res.json()) as T;
  }

  private async refreshAccessToken(): Promise<boolean> {
    if (this.refreshPromise) return this.refreshPromise;
    this.refreshPromise = (async () => {
      const sess = loadSession();
      if (!sess) return false;
      try {
        const res = await fetch(`${sess.serverUrl}/api/v1/auth/refresh`, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ refresh_token: sess.refreshToken }),
        });
        if (!res.ok) return false;
        const data = (await res.json()) as TokenResponse;
        saveSession({
          ...sess,
          accessToken: data.access_token,
          refreshToken: data.refresh_token,
          user: data.user,
        });
        return true;
      } catch {
        return false;
      } finally {
        this.refreshPromise = null;
      }
    })();
    return this.refreshPromise;
  }

  async login(serverUrl: string, username: string, password: string): Promise<StoredSession> {
    const cleanUrl = setDefaultServerUrl(serverUrl);
    const deviceIdentifier = getOrCreateDeviceId();
    const res = await fetch(`${cleanUrl}/api/v1/auth/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        username: username.trim(),
        password,
        device_name: navigator.userAgent.slice(0, 60) || "Web Browser",
        device_type: "web",
        device_identifier: deviceIdentifier,
      }),
    });
    if (!res.ok) {
      const err = await res.json().catch(() => ({}));
      throw new Error(err?.detail?.message || `Sign in failed (${res.status})`);
    }
    const tokens = (await res.json()) as TokenResponse;
    const stored: StoredSession = {
      serverUrl: cleanUrl,
      accessToken: tokens.access_token,
      refreshToken: tokens.refresh_token,
      deviceIdentifier,
      user: tokens.user,
    };
    saveSession(stored);
    return stored;
  }

  async exchangeQrPairing(rawPayload: string): Promise<StoredSession> {
    const parsed = JSON.parse(rawPayload) as { server_url: string; pairing_code: string };
    const cleanUrl = setDefaultServerUrl(parsed.server_url);
    const deviceIdentifier = getOrCreateDeviceId();
    const res = await fetch(`${cleanUrl}/api/v1/auth/qr-exchange`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        pairing_code: parsed.pairing_code,
        device_name: "Pock Web Browser",
        device_type: "web",
        device_identifier: deviceIdentifier,
      }),
    });
    if (!res.ok) {
      const err = await res.json().catch(() => ({}));
      throw new Error(err?.detail?.message || `QR pairing failed (${res.status})`);
    }
    const tokens = (await res.json()) as TokenResponse;
    const stored: StoredSession = {
      serverUrl: cleanUrl,
      accessToken: tokens.access_token,
      refreshToken: tokens.refresh_token,
      deviceIdentifier,
      user: tokens.user,
    };
    saveSession(stored);
    return stored;
  }

  async logout(): Promise<void> {
    try {
      await this.request<void>("/api/v1/auth/logout", { method: "POST" });
    } catch {
      // ignore
    }
    saveSession(null);
  }

  health(): Promise<HealthResponse> {
    return this.request<HealthResponse>("/api/v1/health");
  }

  me(): Promise<UserSummary> {
    return this.request<UserSummary>("/api/v1/auth/me");
  }

  adminStorage(): Promise<StorageStats> {
    return this.request<StorageStats>("/api/v1/admin/storage");
  }

  changePassword(currentPassword: string, newPassword: string): Promise<void> {
    return this.request<void>("/api/v1/auth/password", {
      method: "POST",
      body: JSON.stringify({ current_password: currentPassword, new_password: newPassword }),
    });
  }

  sessions(): Promise<SessionItem[]> {
    return this.request<SessionItem[]>("/api/v1/auth/sessions");
  }

  revokeSession(sessionId: string): Promise<void> {
    return this.request<void>(`/api/v1/auth/sessions/${sessionId}`, { method: "DELETE" });
  }

  listDirectory(folderId: string | null, sortBy = "name", sortOrder = "asc"): Promise<DirectoryListing> {
    const params = new URLSearchParams({ sort_by: sortBy, sort_order: sortOrder });
    if (folderId) params.set("folder_id", folderId);
    return this.request<DirectoryListing>(`/api/v1/folders?${params.toString()}`);
  }

  createFolder(name: string, parentId: string | null): Promise<FolderItem> {
    return this.request<FolderItem>("/api/v1/folders", {
      method: "POST",
      body: JSON.stringify({ name, parent_id: parentId }),
    });
  }

  deleteFolder(folderId: string): Promise<void> {
    return this.request<void>(`/api/v1/folders/${folderId}`, { method: "DELETE" });
  }

  search(q: string): Promise<{ query: string; folders: FolderItem[]; files: FileItem[] }> {
    return this.request(`/api/v1/files/search?q=${encodeURIComponent(q)}`);
  }

  recent(mode = "all"): Promise<FileItem[]> {
    return this.request<FileItem[]>(`/api/v1/files/recent?mode=${mode}`);
  }

  starred(): Promise<FileItem[]> {
    return this.request<FileItem[]>("/api/v1/files/starred");
  }

  trash(): Promise<FileItem[]> {
    return this.request<FileItem[]>("/api/v1/files/trash");
  }

  updateFile(fileId: string, patch: { name?: string; folder_id?: string | null; is_starred?: boolean }): Promise<FileItem> {
    return this.request<FileItem>(`/api/v1/files/${fileId}`, {
      method: "PATCH",
      body: JSON.stringify(patch),
    });
  }

  copyFile(fileId: string, targetFolderId: string | null): Promise<FileItem> {
    return this.request<FileItem>(`/api/v1/files/${fileId}/copy`, {
      method: "POST",
      body: JSON.stringify({ target_folder_id: targetFolderId }),
    });
  }

  deleteFile(fileId: string, permanent = false): Promise<void> {
    return this.request<void>(`/api/v1/files/${fileId}?permanent=${permanent}`, { method: "DELETE" });
  }

  restoreFile(fileId: string): Promise<FileItem> {
    return this.request<FileItem>(`/api/v1/files/${fileId}/restore`, { method: "POST" });
  }

  sharedWithMe(): Promise<ShareItem[]> {
    return this.request<ShareItem[]>("/api/v1/shares/with-me");
  }

  sharedByMe(): Promise<ShareItem[]> {
    return this.request<ShareItem[]>("/api/v1/shares/by-me");
  }

  createShare(itemType: "file" | "folder", itemId: string, sharedWithUserId: string, permission: "read" | "write"): Promise<ShareItem> {
    return this.request<ShareItem>("/api/v1/shares", {
      method: "POST",
      body: JSON.stringify({
        item_type: itemType,
        item_id: itemId,
        shared_with_user_id: sharedWithUserId,
        permission,
      }),
    });
  }

  revokeShare(shareId: string): Promise<void> {
    return this.request<void>(`/api/v1/shares/${shareId}`, { method: "DELETE" });
  }

  async uploadFileChunked(
    file: File,
    folderId: string | null,
    onProgress: (uploaded: number, total: number) => void,
    signal?: AbortSignal,
  ): Promise<FileItem> {
    const chunkSize = 1024 * 1024; // 1 MiB
    const sha256 = file.size <= 64 * 1024 * 1024 ? await computeSha256Hex(file) : undefined;
    const transfer = await this.request<{ id: string }>("/api/v1/transfers/upload/init", {
      method: "POST",
      body: JSON.stringify({
        filename: file.name,
        total_bytes: file.size,
        folder_id: folderId,
        mime_type: file.type || "application/octet-stream",
        sha256_expected: sha256,
        chunk_size: chunkSize,
      }),
    });

    let offset = 0;
    while (offset < file.size || (file.size === 0 && offset === 0)) {
      const slice = file.slice(offset, offset + chunkSize);
      const buf = await slice.arrayBuffer();
      await this.request(`/api/v1/transfers/${transfer.id}/chunk?offset=${offset}`, {
        method: "PUT",
        headers: { "Content-Type": "application/octet-stream" },
        body: buf,
        signal,
      });
      offset += buf.byteLength;
      onProgress(offset, file.size);
      if (file.size === 0) break;
    }

    return this.request<FileItem>(`/api/v1/transfers/${transfer.id}/complete`, { method: "POST" });
  }

  getStreamUrl(fileId: string, inline = true): string {
    const sess = this.getSession();
    return `${sess.serverUrl}/api/v1/files/${fileId}/download?inline=${inline}&token=${encodeURIComponent(sess.accessToken)}`;
  }

  async fetchFileBlob(fileId: string, inline = true): Promise<Blob> {
    const sess = this.getSession();
    let res = await fetch(`${sess.serverUrl}/api/v1/files/${fileId}/download?inline=${inline}`, {
      headers: { Authorization: `Bearer ${sess.accessToken}` },
    });
    if (res.status === 401 && (await this.refreshAccessToken())) {
      const updated = this.getSession();
      res = await fetch(`${updated.serverUrl}/api/v1/files/${fileId}/download?inline=${inline}`, {
        headers: { Authorization: `Bearer ${updated.accessToken}` },
      });
    }
    if (!res.ok) throw new Error(`Download failed (${res.status})`);
    return res.blob();
  }
}

/** Rebrand alias: the POCK web client (legacy name kept internally). */
export { PocketNodeClient as PockClient };
