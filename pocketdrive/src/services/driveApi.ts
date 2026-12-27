import {
  downloadFileVerifiedRust,
  getSecureSecret,
  listMovieProgressRust,
  parseMovieMetadataRust,
  removeSecureSecret,
  setSecureSecret,
  uploadFileNative,
  uploadTextContentNative,
} from '@/native/pocketDriveNative';
import type {
  BreadcrumbItem,
  DriveFile,
  DriveFolder,
  DriveSortBy,
  MovieItem,
  PairedServer,
  QuickMsgEntry,
  SessionRecord,
  ShareRecord,
  UserProfile,
} from '@/types/drive';

const KEY_SERVER = 'pd_server_v1';
const KEY_TOKEN = 'pd_token_v1';
const KEY_REFRESH = 'pd_refresh_v1';

export async function loadSessionCredentials(): Promise<{
  server: PairedServer | null;
  token: string | null;
  refreshToken: string | null;
}> {
  const [rawServer, token, refreshToken] = await Promise.all([
    getSecureSecret(KEY_SERVER),
    getSecureSecret(KEY_TOKEN),
    getSecureSecret(KEY_REFRESH),
  ]);
  let server: PairedServer | null = null;
  if (rawServer) {
    try {
      server = JSON.parse(rawServer) as PairedServer;
    } catch {
      server = null;
    }
  }
  return { server, token, refreshToken };
}

export async function saveSessionCredentials(
  server: PairedServer,
  token?: string | null,
  refreshToken?: string | null
): Promise<void> {
  await setSecureSecret(KEY_SERVER, JSON.stringify(server));
  if (token !== undefined) {
    if (token) await setSecureSecret(KEY_TOKEN, token);
    else await removeSecureSecret(KEY_TOKEN);
  }
  if (refreshToken !== undefined) {
    if (refreshToken) await setSecureSecret(KEY_REFRESH, refreshToken);
    else await removeSecureSecret(KEY_REFRESH);
  }
}

export async function clearSessionCredentials(): Promise<void> {
  await Promise.all([
    removeSecureSecret(KEY_SERVER),
    removeSecureSecret(KEY_TOKEN),
    removeSecureSecret(KEY_REFRESH),
  ]);
}

async function apiFetch(
  endpoint: string,
  path: string,
  token: string | null,
  init: RequestInit = {},
  timeoutMs = 5000
): Promise<Response> {
  const base = endpoint.replace(/\/+$/, '');
  const headers: Record<string, string> = {
    Accept: 'application/json',
    ...((init.headers as Record<string, string>) ?? {}),
  };
  if (token) headers.Authorization = `Bearer ${token}`;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(`${base}${path}`, {
      ...init,
      headers,
      signal: init.signal ?? controller.signal,
    });
  } finally {
    clearTimeout(timer);
  }
}

export async function checkServerHealth(endpoint: string): Promise<{ ok: boolean; serverId?: string }> {
  try {
    const resp = await apiFetch(endpoint, '/api/v1/health', null, {}, 2500);
    if (!resp.ok) return { ok: false };
    const data = (await resp.json().catch(() => ({}))) as { server_id?: string };
    return { ok: true, serverId: data.server_id };
  } catch {
    return { ok: false };
  }
}

export async function loginWithPassword(
  endpoint: string,
  username: string,
  password: string
): Promise<{
  ok: boolean;
  token?: string;
  refreshToken?: string;
  user?: UserProfile;
  error?: string;
}> {
  try {
    const resp = await apiFetch(endpoint, '/api/v1/auth/login', null, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        username: username.trim(),
        password,
        device_name: 'Pock Drive',
        device_type: 'android_client',
        device_identifier: 'pock-drive-android',
      }),
    });
    const data = (await resp.json().catch(() => ({}))) as Record<string, unknown>;
    if (!resp.ok) {
      const errObj = data.error as { message?: string } | string | undefined;
      const msg =
        typeof errObj === 'string'
          ? errObj
          : errObj?.message ?? (data.message as string | undefined) ?? `HTTP ${resp.status}`;
      return { ok: false, error: msg };
    }
    const token = (data.access_token ?? data.token) as string | undefined;
    const refreshToken = data.refresh_token as string | undefined;
    const rawUser = (data.user ?? {}) as Record<string, unknown>;
    const user: UserProfile = {
      id: String(rawUser.id ?? ''),
      username: String(rawUser.username ?? username.trim()),
      displayName: rawUser.display_name ? String(rawUser.display_name) : undefined,
      email: rawUser.email ? String(rawUser.email) : undefined,
      role: String(rawUser.role ?? 'user'),
      usedBytes: Number(rawUser.used_bytes ?? 0),
      quotaBytes: Number(rawUser.quota_bytes ?? 0),
    };
    return { ok: true, token, refreshToken, user };
  } catch (e) {
    return { ok: false, error: e instanceof Error ? e.message : 'Unable to reach server' };
  }
}

export async function exchangeQrPairingToken(
  endpoint: string,
  pairToken: string
): Promise<{ ok: boolean; token?: string; refreshToken?: string; user?: UserProfile; error?: string }> {
  try {
    const resp = await apiFetch(endpoint, '/api/v1/auth/qr-exchange', null, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        pair_token: pairToken,
        device_name: 'Pock Drive',
        device_type: 'android_client',
        device_identifier: 'pock-drive-android',
      }),
    });
    const data = (await resp.json().catch(() => ({}))) as Record<string, unknown>;
    if (!resp.ok) {
      return { ok: false, error: `QR pairing failed (HTTP ${resp.status})` };
    }
    const token = (data.access_token ?? data.token) as string | undefined;
    const refreshToken = data.refresh_token as string | undefined;
    const rawUser = (data.user ?? {}) as Record<string, unknown>;
    const user: UserProfile = {
      id: String(rawUser.id ?? ''),
      username: String(rawUser.username ?? 'user'),
      displayName: rawUser.display_name ? String(rawUser.display_name) : undefined,
      role: String(rawUser.role ?? 'user'),
      usedBytes: Number(rawUser.used_bytes ?? 0),
      quotaBytes: Number(rawUser.quota_bytes ?? 0),
    };
    return { ok: true, token, refreshToken, user };
  } catch (e) {
    return { ok: false, error: e instanceof Error ? e.message : 'QR pairing failed' };
  }
}

export async function tryRefreshToken(endpoint: string, refreshToken: string): Promise<string | null> {
  try {
    const resp = await apiFetch(endpoint, '/api/v1/auth/refresh', null, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refresh_token: refreshToken }),
    });
    if (!resp.ok) return null;
    const data = (await resp.json().catch(() => ({}))) as Record<string, unknown>;
    const nextTok = (data.access_token ?? data.token) as string | undefined;
    const nextRef = data.refresh_token as string | undefined;
    if (!nextTok) return null;
    await setSecureSecret(KEY_TOKEN, nextTok);
    if (nextRef) await setSecureSecret(KEY_REFRESH, nextRef);
    return nextTok;
  } catch {
    return null;
  }
}

function mapFolder(raw: Record<string, unknown>): DriveFolder {
  return {
    id: String(raw.id ?? ''),
    ownerId: raw.owner_id ? String(raw.owner_id) : undefined,
    parentId: raw.parent_id ? String(raw.parent_id) : null,
    name: String(raw.name ?? 'Folder'),
    updatedAt: String(raw.updated_at ?? ''),
  };
}

function mapFile(raw: Record<string, unknown>): DriveFile {
  return {
    id: String(raw.id ?? ''),
    folderId: raw.folder_id ? String(raw.folder_id) : null,
    name: String(raw.name ?? 'File'),
    mimeType: String(raw.mime_type ?? 'application/octet-stream'),
    sizeBytes: Number(raw.size_bytes ?? 0),
    sha256: raw.sha256 ? String(raw.sha256) : undefined,
    isStarred: Boolean(raw.is_starred),
    isTrashed: Boolean(raw.is_trashed),
    createdAt: raw.created_at ? String(raw.created_at) : undefined,
    updatedAt: String(raw.updated_at ?? ''),
  };
}

export async function fetchMe(endpoint: string, token: string): Promise<UserProfile | null> {
  const resp = await apiFetch(endpoint, '/api/v1/auth/me', token);
  if (!resp.ok) return null;
  const raw = (await resp.json().catch(() => null)) as Record<string, unknown> | null;
  if (!raw) return null;
  return {
    id: String(raw.id ?? ''),
    username: String(raw.username ?? 'user'),
    displayName: raw.display_name ? String(raw.display_name) : undefined,
    email: raw.email ? String(raw.email) : undefined,
    role: String(raw.role ?? 'user'),
    usedBytes: Number(raw.used_bytes ?? 0),
    quotaBytes: Number(raw.quota_bytes ?? 0),
  };
}

export async function fetchFolderContents(
  endpoint: string,
  token: string,
  folderId: string | null,
  sortBy: DriveSortBy = 'name',
  sortOrder: 'asc' | 'desc' = 'asc'
): Promise<{
  ok: boolean;
  status?: number;
  breadcrumbs: BreadcrumbItem[];
  folders: DriveFolder[];
  files: DriveFile[];
  error?: string;
}> {
  const params = new URLSearchParams({ sort_by: sortBy, sort_order: sortOrder });
  if (folderId) params.set('folder_id', folderId);
  try {
    const resp = await apiFetch(endpoint, `/api/v1/folders?${params.toString()}`, token);
    if (!resp.ok) {
      return { ok: false, status: resp.status, breadcrumbs: [{ id: null, name: 'Drive' }], folders: [], files: [], error: `HTTP ${resp.status}` };
    }
    const data = (await resp.json()) as {
      breadcrumbs?: { id?: string | null; name?: string }[];
      folders?: Record<string, unknown>[];
      files?: Record<string, unknown>[];
    };
    return {
      ok: true,
      breadcrumbs: (data.breadcrumbs ?? [{ id: null, name: 'Drive' }]).map((b) => ({
        id: b.id ?? null,
        name: b.name === 'Home' ? 'Drive' : String(b.name ?? 'Folder'),
      })),
      folders: (data.folders ?? []).map(mapFolder),
      files: (data.files ?? []).map(mapFile),
    };
  } catch (e) {
    return {
      ok: false,
      breadcrumbs: [{ id: null, name: 'Drive' }],
      folders: [],
      files: [],
      error: e instanceof Error ? e.message : 'Network error',
    };
  }
}

export async function fetchFileCollection(
  endpoint: string,
  token: string,
  kind: 'starred' | 'trash' | 'search',
  query = ''
): Promise<DriveFile[]> {
  const path =
    kind === 'search'
      ? `/api/v1/files/search?q=${encodeURIComponent(query)}`
      : `/api/v1/files/${kind}`;
  const resp = await apiFetch(endpoint, path, token);
  if (!resp.ok) return [];
  const data = (await resp.json().catch(() => ({}))) as { files?: Record<string, unknown>[] } | Record<string, unknown>[];
  const arr = Array.isArray(data) ? data : data.files ?? [];
  return arr.map(mapFile);
}

export async function createFolder(
  endpoint: string,
  token: string,
  name: string,
  parentId: string | null
): Promise<boolean> {
  const resp = await apiFetch(endpoint, '/api/v1/folders', token, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ name, parent_id: parentId }),
  });
  return resp.ok;
}

export async function updateFileMetadata(
  endpoint: string,
  token: string,
  fileId: string,
  patch: { name?: string; is_starred?: boolean; folder_id?: string | null }
): Promise<boolean> {
  const resp = await apiFetch(endpoint, `/api/v1/files/${encodeURIComponent(fileId)}`, token, {
    method: 'PATCH',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(patch),
  });
  return resp.ok;
}

export async function deleteFile(
  endpoint: string,
  token: string,
  fileId: string,
  permanent = false
): Promise<boolean> {
  const q = permanent ? '?permanent=true' : '';
  const resp = await apiFetch(endpoint, `/api/v1/files/${encodeURIComponent(fileId)}${q}`, token, {
    method: 'DELETE',
  });
  return resp.ok;
}

export async function restoreFile(endpoint: string, token: string, fileId: string): Promise<boolean> {
  const resp = await apiFetch(endpoint, `/api/v1/files/${encodeURIComponent(fileId)}/restore`, token, {
    method: 'POST',
  });
  return resp.ok;
}

export async function deleteFolder(endpoint: string, token: string, folderId: string): Promise<boolean> {
  const resp = await apiFetch(endpoint, `/api/v1/folders/${encodeURIComponent(folderId)}`, token, {
    method: 'DELETE',
  });
  return resp.ok;
}

export async function fetchShares(
  endpoint: string,
  token: string
): Promise<{ withMe: ShareRecord[]; byMe: ShareRecord[] }> {
  const [r1, r2] = await Promise.all([
    apiFetch(endpoint, '/api/v1/shares/with-me', token),
    apiFetch(endpoint, '/api/v1/shares/by-me', token),
  ]);
  const mapShare = (raw: Record<string, unknown>): ShareRecord => ({
    id: String(raw.id ?? ''),
    itemType: raw.item_type === 'folder' ? 'folder' : 'file',
    itemId: String(raw.item_id ?? ''),
    itemName: String(raw.item_name ?? 'Item'),
    ownerUsername: String(raw.owner_username ?? ''),
    sharedWithUsername: raw.shared_with_username ? String(raw.shared_with_username) : null,
    permission: String(raw.permission ?? 'read'),
    createdAt: String(raw.created_at ?? ''),
  });
  const d1 = r1.ok ? ((await r1.json().catch(() => [])) as Record<string, unknown>[]) : [];
  const d2 = r2.ok ? ((await r2.json().catch(() => [])) as Record<string, unknown>[]) : [];
  return { withMe: d1.map(mapShare), byMe: d2.map(mapShare) };
}

export async function createShare(
  endpoint: string,
  token: string,
  itemType: 'file' | 'folder',
  itemId: string,
  recipient: string,
  permission: 'read' | 'write'
): Promise<{ ok: boolean; error?: string }> {
  const resp = await apiFetch(endpoint, '/api/v1/shares', token, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      item_type: itemType,
      item_id: itemId,
      shared_with_user_id: recipient,
      permission,
    }),
  });
  if (resp.ok) return { ok: true };
  const body = (await resp.json().catch(() => ({}))) as { error?: { message?: string } };
  return { ok: false, error: body.error?.message ?? `HTTP ${resp.status}` };
}

export async function revokeShare(endpoint: string, token: string, shareId: string): Promise<boolean> {
  const resp = await apiFetch(endpoint, `/api/v1/shares/${encodeURIComponent(shareId)}`, token, {
    method: 'DELETE',
  });
  return resp.ok;
}

export async function fetchSessions(endpoint: string, token: string): Promise<SessionRecord[]> {
  const resp = await apiFetch(endpoint, '/api/v1/auth/sessions', token);
  if (!resp.ok) return [];
  const list = (await resp.json().catch(() => [])) as Record<string, unknown>[];
  return list.map((s) => ({
    id: String(s.id ?? ''),
    ipAddress: s.ip_address ? String(s.ip_address) : null,
    createdAt: String(s.created_at ?? ''),
    revokedAt: s.revoked_at ? String(s.revoked_at) : null,
  }));
}

export async function revokeSession(endpoint: string, token: string, sessionId: string): Promise<boolean> {
  const resp = await apiFetch(endpoint, `/api/v1/auth/sessions/${encodeURIComponent(sessionId)}`, token, {
    method: 'DELETE',
  });
  return resp.ok;
}

export async function fetchQuickMsgs(endpoint: string): Promise<QuickMsgEntry[]> {
  try {
    const resp = await apiFetch(endpoint, '/api/v1/msg', null);
    if (!resp.ok) return [];
    const data = (await resp.json().catch(() => [])) as QuickMsgEntry[];
    return Array.isArray(data) ? data : [];
  } catch {
    return [];
  }
}

export async function postQuickMsg(endpoint: string, text: string): Promise<boolean> {
  try {
    const resp = await apiFetch(endpoint, '/api/v1/msg', null, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ t: text }),
    });
    return resp.ok;
  } catch {
    return false;
  }
}

export async function deleteQuickMsg(endpoint: string, id: string): Promise<boolean> {
  try {
    const resp = await apiFetch(endpoint, `/api/v1/msg/${encodeURIComponent(id)}`, null, {
      method: 'DELETE',
    });
    return resp.ok;
  } catch {
    return false;
  }
}

export async function fetchMovies(endpoint: string): Promise<MovieItem[]> {
  const base = endpoint.replace(/\/+$/, '');
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 5000);
  const resp = await fetch(`${base}/api/v1/movies`, {
    headers: { 'Cache-Control': 'no-store' },
    signal: controller.signal,
  }).finally(() => clearTimeout(timer));
  if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
  const rawList = (await resp.json()) as {
    name?: string;
    title?: string;
    ext?: string;
    size?: number;
    mtime?: number;
  }[];
  const valid = rawList.filter((m): m is { name: string; title?: string; ext?: string; size?: number; mtime?: number } => Boolean(m.name));
  const [parsedMeta, progressRows] = await Promise.all([
    parseMovieMetadataRust(
      valid.map((m) => ({
        name: m.name,
        title: m.title ?? '',
        ext: m.ext ?? m.name.split('.').pop() ?? '',
      }))
    ),
    listMovieProgressRust(),
  ]);

  const metaMap = new Map(parsedMeta.map((p) => [p.name, p]));
  const progMap = new Map(progressRows.map((p) => [p.movieName, p]));

  return valid.map((m) => {
    const meta = metaMap.get(m.name);
    const enc = encodeURIComponent(m.name);
    const ext = (m.ext ?? m.name.split('.').pop() ?? '').toLowerCase();
    return {
      name: m.name,
      rawTitle: m.title ?? m.name,
      ext,
      sizeBytes: Number(m.size ?? 0),
      mtimeMs: Number(m.mtime ?? 0),
      cleanTitle: meta?.cleanTitle ?? (m.title || m.name),
      year: meta?.year ?? null,
      language: meta?.language ?? null,
      badges: meta?.badges ?? (ext ? [ext.toUpperCase()] : []),
      streamUrl: `${base}/api/v1/movies/stream?name=${enc}`,
      thumbUrl: `${base}/api/v1/movies/thumb?name=${enc}`,
      progress: progMap.get(m.name),
    };
  });
}

export function buildFileDownloadUrl(endpoint: string, fileId: string, inline = true): string {
  return `${endpoint.replace(/\/+$/, '')}/api/v1/files/${encodeURIComponent(fileId)}/download?inline=${inline ? '1' : '0'}`;
}

export async function downloadDriveFileToLocal(
  server: PairedServer,
  token: string | null,
  file: DriveFile,
  isOfflinePin = false
) {
  const url = buildFileDownloadUrl(server.endpoint, file.id, false);
  return downloadFileVerifiedRust(
    url,
    token ?? '',
    server.fingerprint ?? '',
    file.name,
    file.sha256 ?? '',
    isOfflinePin
  );
}

export async function uploadUriToDrive(
  endpoint: string,
  token: string,
  contentUri: string,
  filename: string,
  mimeType: string,
  folderId: string | null
) {
  const url = `${endpoint.replace(/\/+$/, '')}/api/v1/files/upload`;
  return uploadFileNative(url, token, contentUri, filename, mimeType, folderId ?? '');
}

export async function uploadTextToDrive(
  endpoint: string,
  token: string,
  filename: string,
  mimeType: string,
  textContent: string,
  folderId: string | null
) {
  const url = `${endpoint.replace(/\/+$/, '')}/api/v1/files/upload`;
  return uploadTextContentNative(url, token, filename, mimeType, textContent, folderId ?? '');
}
