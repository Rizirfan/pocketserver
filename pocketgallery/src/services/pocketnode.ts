import {
  downloadDirectRemoteUrl,
  getSecureSecret,
  removeSecureSecret,
  remoteDownloadMedia,
  remoteFetchAlbums,
  remoteFetchMediaPage,
  remoteFetchStorage,
  saveServerConnectionRust,
  setSecureSecret,
  uploadLocalMediaChunkedV1,
  uploadLocalMediaToServer,
} from '@/native/pocketGalleryNative';
import {
  buildStreamUrl,
  buildThumbnailUrl,
  extractAuthProfile,
  isTailscaleEndpoint,
  mapV1DriveFilesToRemoteItems,
  normalizeServerEndpoint,
  parsePairingPayload,
  type PairedServerConfig,
  type RawV1DriveFile,
  type ServerAuthProfile,
} from '@/services/pocketnodeHelpers';

export {
  buildStreamUrl,
  buildThumbnailUrl,
  isTailscaleEndpoint,
  normalizeServerEndpoint,
  parsePairingPayload,
  type PairedServerConfig,
  type ServerAuthProfile,
};

const SECURE_KEY_CONFIG = 'pg_pocketnode_config_v1';
const SECURE_KEY_TOKEN = 'pg_pocketnode_token_v1';
const SECURE_KEY_REFRESH = 'pg_pocketnode_refresh_v1';
const SECURE_KEY_REMOTE_CACHE = 'pg_remote_cache_v1';

async function fetchWithTimeout(
  url: string,
  init: RequestInit = {},
  timeoutMs = 5000
): Promise<Response> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, {
      ...init,
      signal: init.signal ?? controller.signal,
    });
  } finally {
    clearTimeout(timer);
  }
}

export interface RemoteMediaItem {
  id: string;
  filename: string;
  mediaType: 'photo' | 'video';
  mimeType: string;
  sizeBytes: number;
  width: number;
  height: number;
  durationMs: number;
  dateModified: number;
  albumId?: string | null;
  sha256?: string | null;
  thumbUrl?: string;
  streamUrl?: string;
  downloadUrl?: string;
  isFavorite?: boolean;
}

export interface RemoteAlbumItem {
  id: string;
  name: string;
  mediaCount: number;
  coverMediaId?: string | null;
}

export interface RemoteStorageSummary {
  totalBytes: number;
  usedBytes: number;
  availableBytes: number;
  photoBytes: number;
  videoBytes: number;
}

function encodePathSegments(relPath: string): string {
  return relPath
    .split('/')
    .map((seg) => encodeURIComponent(seg))
    .join('/');
}

function extractSessionFromSetCookie(setCookie: string | null): string | null {
  if (!setCookie) return null;
  const match =
    setCookie.match(/(?:^|,\s*)(?:pn_session|session|token)=([^;\s]+)/i) ??
    setCookie.match(/([^=\s,;]+)=([^;\s]+)/);
  return match ? (match[2] ?? match[1] ?? null) : null;
}

export async function loginPOCKWithPassword(
  endpoint: string,
  username: string,
  password: string
): Promise<{
  ok: boolean;
  token?: string;
  refreshToken?: string;
  profile?: ServerAuthProfile;
  error?: string;
}> {
  const clean = normalizeServerEndpoint(endpoint) ?? endpoint.trim().replace(/\/+$/, '');
  const cleanUser = username.trim();
  if (!cleanUser || !password) {
    return { ok: false, error: 'Enter both username and password.' };
  }

  const loginPaths = ['/api/v1/auth/login', '/api/auth/login', '/api/login'];
  let lastError = 'Login failed';

  for (const loginPath of loginPaths) {
    try {
      const resp = await fetchWithTimeout(
        `${clean}${loginPath}`,
        {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Accept: 'application/json',
          },
          credentials: 'include',
          body: JSON.stringify({ username: cleanUser, password }),
        },
        5500
      );

      if (resp.status === 404) {
        lastError = `Endpoint not found (${loginPath})`;
        continue;
      }

      const data = (await resp.json().catch(() => ({}))) as {
        ok?: boolean;
        token?: string;
        access_token?: string;
        session_token?: string;
        refresh_token?: string;
        user?: unknown;
        error?: string | { message?: string };
        message?: string;
      };

      if (!resp.ok) {
        const errMsg =
          typeof data.error === 'string'
            ? data.error
            : data.error && typeof data.error === 'object' && typeof data.error.message === 'string'
              ? data.error.message
              : data.message ?? `Login failed (HTTP ${resp.status})`;
        return {
          ok: false,
          error: errMsg,
        };
      }

      const cookieToken = extractSessionFromSetCookie(resp.headers.get('set-cookie'));
      const resolvedToken =
        data.token ?? data.access_token ?? data.session_token ?? cookieToken ?? '';
      const profile = extractAuthProfile(data, cleanUser) ?? { username: cleanUser };

      return {
        ok: true,
        token: resolvedToken,
        refreshToken: typeof data.refresh_token === 'string' ? data.refresh_token : undefined,
        profile,
      };
    } catch (e) {
      lastError = e instanceof Error ? e.message : 'Unable to reach server';
    }
  }

  return { ok: false, error: lastError };
}

export async function savePairedServer(
  config: PairedServerConfig,
  token: string,
  refreshToken?: string
): Promise<void> {
  await setSecureSecret(SECURE_KEY_CONFIG, JSON.stringify(config));
  if (token.trim()) {
    await setSecureSecret(SECURE_KEY_TOKEN, token.trim());
  } else {
    await removeSecureSecret(SECURE_KEY_TOKEN);
  }
  if (refreshToken && refreshToken.trim()) {
    await setSecureSecret(SECURE_KEY_REFRESH, refreshToken.trim());
  } else if (refreshToken !== undefined) {
    await removeSecureSecret(SECURE_KEY_REFRESH);
  }
  await saveServerConnectionRust(
    JSON.stringify({
      id: config.id,
      serverName: config.serverName,
      endpoint: config.endpoint,
      certificateFingerprint: config.certificateFingerprint,
      connectionMetadata: JSON.stringify({ viaTailscale: config.viaTailscale }),
    })
  );
}

export async function loadPairedServer(): Promise<{
  config: PairedServerConfig | null;
  token: string | null;
}> {
  const [rawConfig, token] = await Promise.all([
    getSecureSecret(SECURE_KEY_CONFIG),
    getSecureSecret(SECURE_KEY_TOKEN),
  ]);
  if (!rawConfig) return { config: null, token: null };
  try {
    return { config: JSON.parse(rawConfig) as PairedServerConfig, token };
  } catch {
    return { config: null, token: null };
  }
}

export async function clearPairedServer(): Promise<void> {
  await Promise.all([
    removeSecureSecret(SECURE_KEY_CONFIG),
    removeSecureSecret(SECURE_KEY_TOKEN),
    removeSecureSecret(SECURE_KEY_REFRESH),
    removeSecureSecret(SECURE_KEY_REMOTE_CACHE),
  ]);
}

export interface CachedRemoteLibrary {
  endpoint: string;
  items: RemoteMediaItem[];
  albums: RemoteAlbumItem[];
  storage: RemoteStorageSummary | null;
  savedAtMs: number;
}

export async function saveRemoteLibraryCache(
  endpoint: string,
  items: RemoteMediaItem[],
  albums: RemoteAlbumItem[],
  storage: RemoteStorageSummary | null
): Promise<void> {
  try {
    const payload: CachedRemoteLibrary = {
      endpoint,
      items: items.slice(0, 90),
      albums: albums.slice(0, 40),
      storage,
      savedAtMs: Date.now(),
    };
    await setSecureSecret(SECURE_KEY_REMOTE_CACHE, JSON.stringify(payload));
  } catch {
    // Non-fatal cache write
  }
}

export async function loadRemoteLibraryCache(
  endpoint: string
): Promise<CachedRemoteLibrary | null> {
  try {
    const raw = await getSecureSecret(SECURE_KEY_REMOTE_CACHE);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as CachedRemoteLibrary;
    if (!parsed || parsed.endpoint !== endpoint || !Array.isArray(parsed.items)) {
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

async function tryRefreshAccessToken(base: string): Promise<string | null> {
  const refresh = await getSecureSecret(SECURE_KEY_REFRESH);
  if (!refresh || !refresh.trim()) return null;
  try {
    const resp = await fetchWithTimeout(
      `${base}/api/v1/auth/refresh`,
      {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify({ refresh_token: refresh.trim() }),
      },
      4500
    );
    if (!resp.ok) return null;
    const data = (await resp.json().catch(() => ({}))) as {
      access_token?: string;
      token?: string;
      refresh_token?: string;
    };
    const nextToken = data.access_token ?? data.token;
    if (!nextToken) return null;
    await setSecureSecret(SECURE_KEY_TOKEN, nextToken);
    if (typeof data.refresh_token === 'string' && data.refresh_token.trim()) {
      await setSecureSecret(SECURE_KEY_REFRESH, data.refresh_token.trim());
    }
    return nextToken;
  } catch {
    return null;
  }
}

interface RawV1Folder {
  id?: string;
  name?: string;
}

async function syncViaPOCKV1FoldersApi(
  config: PairedServerConfig,
  token: string | null
): Promise<{
  notSupported?: boolean;
  ok: boolean;
  items: RemoteMediaItem[];
  albums: RemoteAlbumItem[];
  storage: RemoteStorageSummary | null;
  hasMore: boolean;
  refreshedToken?: string;
  profile?: ServerAuthProfile;
  error?: string;
}> {
  const base = config.endpoint.replace(/\/+$/, '');
  let activeToken = token?.trim() ?? '';
  let refreshedToken: string | undefined;

  const buildHeaders = (tok: string): Record<string, string> => {
    const h: Record<string, string> = { Accept: 'application/json' };
    if (tok) h.Authorization = `Bearer ${tok}`;
    return h;
  };

  try {
    const rootUrl = `${base}/api/v1/folders?sort_by=updated_at&sort_order=desc`;
    let resp = await fetchWithTimeout(rootUrl, { headers: buildHeaders(activeToken) }, 4500);

    if (resp.status === 401) {
      const nextTok = await tryRefreshAccessToken(base);
      if (nextTok) {
        activeToken = nextTok;
        refreshedToken = nextTok;
        resp = await fetchWithTimeout(rootUrl, { headers: buildHeaders(activeToken) }, 4500);
      }
    }

    if (resp.status === 404 || resp.status === 405) {
      return {
        notSupported: true,
        ok: false,
        items: [],
        albums: [],
        storage: null,
        hasMore: false,
      };
    }

    if (resp.status === 401) {
      return {
        ok: false,
        items: [],
        albums: [],
        storage: null,
        hasMore: false,
        error: 'Session expired — sign in again',
      };
    }

    if (!resp.ok) {
      return {
        ok: false,
        items: [],
        albums: [],
        storage: null,
        hasMore: false,
        error: `Server returned HTTP ${resp.status} on /api/v1/folders`,
      };
    }

    const authHeaders = buildHeaders(activeToken);
    const rootData = (await resp.json()) as {
      folders?: RawV1Folder[];
      files?: RawV1DriveFile[];
    };

    const collectedFiles = new Map<string, RawV1DriveFile>();
    for (const f of rootData.files ?? []) {
      const id = typeof f.id === 'string' ? f.id : String(f.id ?? '');
      if (id) collectedFiles.set(id, f);
    }

    const rootFolders = Array.isArray(rootData.folders) ? rootData.folders : [];
    const folderQueue = rootFolders.slice(0, 8);
    const [recentResp, meResp, adminResp, subResults] = await Promise.all([
      fetchWithTimeout(`${base}/api/v1/files/recent?mode=all`, { headers: authHeaders }, 4500).catch(() => null),
      fetchWithTimeout(`${base}/api/v1/auth/me`, { headers: authHeaders }, 4500).catch(() => null),
      fetchWithTimeout(`${base}/api/v1/admin/storage`, { headers: authHeaders }, 4500).catch(() => null),
      folderQueue.length === 0
        ? Promise.resolve([])
        : Promise.all(
            folderQueue.map(async (folder) => {
              const folderId = typeof folder.id === 'string' ? folder.id : '';
              const folderName = typeof folder.name === 'string' ? folder.name : 'Folder';
              if (!folderId) return null;
              const fResp = await fetchWithTimeout(
                `${base}/api/v1/folders?folder_id=${encodeURIComponent(folderId)}&sort_by=updated_at&sort_order=desc`,
                { headers: authHeaders },
                4500
              ).catch(() => null);
              if (!fResp || !fResp.ok) {
                return { id: folderId, name: folderName, files: [] as RawV1DriveFile[] };
              }
              const fData = (await fResp.json().catch(() => ({}))) as {
                files?: RawV1DriveFile[];
              };
              return {
                id: folderId,
                name: folderName,
                files: fData.files ?? [],
              };
            })
          ),
    ]);

    if (recentResp && recentResp.ok) {
      const rData = (await recentResp.json().catch(() => null)) as
        | RawV1DriveFile[]
        | { files?: RawV1DriveFile[]; items?: RawV1DriveFile[] }
        | null;
      const recentList = Array.isArray(rData)
        ? rData
        : Array.isArray(rData?.files)
          ? rData.files
          : Array.isArray(rData?.items)
            ? rData.items
            : [];
      for (const f of recentList) {
        const id = typeof f.id === 'string' ? f.id : String(f.id ?? '');
        if (id) collectedFiles.set(id, f);
      }
    }

    const albums: RemoteAlbumItem[] = [];
    if (subResults.length > 0) {

      for (const sr of subResults) {
        if (!sr) continue;
        for (const f of sr.files) {
          const id = typeof f.id === 'string' ? f.id : String(f.id ?? '');
          if (id) collectedFiles.set(id, f);
        }
        const folderMedia = mapV1DriveFilesToRemoteItems(
          base,
          sr.files,
          'folders-download'
        );
        albums.push({
          id: sr.id,
          name: sr.name,
          mediaCount: folderMedia.length,
          coverMediaId: folderMedia[0]?.id ?? null,
        });
      }
    }

    const items = mapV1DriveFilesToRemoteItems(
      base,
      Array.from(collectedFiles.values()),
      'folders-download'
    );
    let photoBytes = 0;
    let videoBytes = 0;
    for (const item of items) {
      if (item.mediaType === 'video') {
        videoBytes += item.sizeBytes;
      } else {
        photoBytes += item.sizeBytes;
      }
    }

    let storage: RemoteStorageSummary | null = null;
    let userQuotaBytes = 0;
    let userUsedBytes = photoBytes + videoBytes;
    let isAdmin = false;
    let profile: ServerAuthProfile | undefined;
    if (meResp && meResp.ok) {
      const meData = (await meResp.json().catch(() => ({}))) as {
        username?: string;
        display_name?: string;
        name?: string;
        role?: string;
        quota_bytes?: number | null;
        used_bytes?: number | null;
        storage_used_bytes?: number | null;
      };
      profile = extractAuthProfile(meData, config.username) ?? undefined;
      isAdmin = meData.role === 'admin' || meData.role === 'owner';
      userQuotaBytes = Number(meData.quota_bytes ?? 0);
      userUsedBytes = Number(
        meData.used_bytes ?? meData.storage_used_bytes ?? userUsedBytes
      );
      if (userQuotaBytes > 0 || userUsedBytes > 0) {
        storage = {
          totalBytes: userQuotaBytes,
          usedBytes: userUsedBytes,
          availableBytes:
            userQuotaBytes > userUsedBytes ? userQuotaBytes - userUsedBytes : 0,
          photoBytes,
          videoBytes,
        };
      }
    }

    if (isAdmin && adminResp && adminResp.ok) {
      const aData = (await adminResp.json().catch(() => ({}))) as {
        total_bytes?: number;
        used_bytes?: number;
        free_bytes?: number;
        available_bytes?: number;
      };
      const total = Number(aData.total_bytes ?? userQuotaBytes);
      const used = Number(aData.used_bytes ?? userUsedBytes);
      const avail = Number(
        aData.available_bytes ??
          aData.free_bytes ??
          (total > used ? total - used : 0)
      );
      storage = {
        totalBytes: total,
        usedBytes: used,
        availableBytes: avail,
        photoBytes,
        videoBytes,
      };
    }

    if (profile) {
      const changed =
        profile.username !== config.username ||
        profile.displayName !== config.displayName ||
        profile.role !== config.userRole;
      if (changed) {
        await setSecureSecret(
          SECURE_KEY_CONFIG,
          JSON.stringify({
            ...config,
            username: profile.username,
            displayName: profile.displayName,
            userRole: profile.role,
          })
        ).catch(() => {});
      }
    }

    return {
      ok: true,
      items,
      albums,
      storage,
      hasMore: false,
      refreshedToken,
      profile,
    };
  } catch (e) {
    return {
      ok: false,
      items: [],
      albums: [],
      storage: null,
      hasMore: false,
      error: e instanceof Error ? e.message : 'Unable to reach POCK server',
    };
  }
}

async function syncViaPOCKV1DriveApi(
  config: PairedServerConfig,
  token: string | null,
  limit: number
): Promise<{
  notSupported?: boolean;
  ok: boolean;
  items: RemoteMediaItem[];
  albums: RemoteAlbumItem[];
  storage: RemoteStorageSummary | null;
  hasMore: boolean;
  refreshedToken?: string;
  error?: string;
}> {
  const base = config.endpoint.replace(/\/+$/, '');
  let activeToken = token?.trim() ?? '';
  let refreshedToken: string | undefined;

  const buildHeaders = (tok: string): Record<string, string> => {
    const h: Record<string, string> = { Accept: 'application/json' };
    if (tok) h.Authorization = `Bearer ${tok}`;
    return h;
  };

  try {
    const pageSize = Math.min(200, Math.max(50, limit));
    let listingUrl = `${base}/api/v1/drive/listing?sort=updated_at&order=desc&page=1&page_size=${pageSize}`;
    let resp = await fetch(listingUrl, { headers: buildHeaders(activeToken) });

    if (resp.status === 401) {
      const nextTok = await tryRefreshAccessToken(base);
      if (nextTok) {
        activeToken = nextTok;
        refreshedToken = nextTok;
        resp = await fetch(listingUrl, { headers: buildHeaders(activeToken) });
      }
    }

    if (resp.status === 404 || resp.status === 405) {
      listingUrl = `${base}/api/v1/files?sort=updated_at&order=desc&page=1&page_size=${pageSize}`;
      resp = await fetch(listingUrl, { headers: buildHeaders(activeToken) });
      if (resp.status === 401) {
        const nextTok = await tryRefreshAccessToken(base);
        if (nextTok) {
          activeToken = nextTok;
          refreshedToken = nextTok;
          resp = await fetch(listingUrl, { headers: buildHeaders(activeToken) });
        }
      }
    }

    if (resp.status === 404 || resp.status === 405) {
      return {
        notSupported: true,
        ok: false,
        items: [],
        albums: [],
        storage: null,
        hasMore: false,
      };
    }

    if (resp.status === 401) {
      return {
        ok: false,
        items: [],
        albums: [],
        storage: null,
        hasMore: false,
        error: 'Session expired — sign in again',
      };
    }

    if (!resp.ok) {
      return {
        ok: false,
        items: [],
        albums: [],
        storage: null,
        hasMore: false,
        error: `Server returned HTTP ${resp.status} on /api/v1/files`,
      };
    }

    const authHeaders = buildHeaders(activeToken);
    const data = (await resp.json()) as {
      files?: RawV1DriveFile[];
      items?: RawV1DriveFile[];
      folders?: RawV1Folder[];
      total_files?: number;
    };

    const collectedFiles = new Map<string, RawV1DriveFile>();
    for (const f of data.files ?? data.items ?? []) {
      const id = typeof f.id === 'string' ? f.id : String(f.id ?? '');
      if (id) collectedFiles.set(id, f);
    }

    let foldersList: RawV1Folder[] = Array.isArray(data.folders) ? data.folders : [];
    const [allFoldersResp, usageResp, statusResp] = await Promise.all([
      foldersList.length === 0
        ? fetch(`${base}/api/v1/folders`, { headers: authHeaders }).catch(() => null)
        : Promise.resolve(null),
      fetch(`${base}/api/v1/storage/usage`, { headers: authHeaders }).catch(() => null),
      fetch(`${base}/api/v1/storage/status`, { headers: authHeaders }).catch(() => null),
    ]);

    if (allFoldersResp && allFoldersResp.ok) {
      const fJson = (await allFoldersResp.json().catch(() => ({}))) as {
        folders?: RawV1Folder[];
      };
      if (Array.isArray(fJson.folders)) {
        foldersList = fJson.folders;
      }
    }

    const albums: RemoteAlbumItem[] = [];
    const folderBatches = foldersList.slice(0, 16);
    if (folderBatches.length > 0) {
      const folderResults = await Promise.all(
        folderBatches.map(async (folder) => {
          const folderId = typeof folder.id === 'string' ? folder.id : '';
          const folderName = typeof folder.name === 'string' ? folder.name : 'Folder';
          if (!folderId) return null;
          const fResp = await fetch(
            `${base}/api/v1/files?folder_id=${encodeURIComponent(folderId)}&sort=updated_at&order=desc&page=1&page_size=100`,
            { headers: authHeaders }
          ).catch(() => null);
          if (!fResp || !fResp.ok) {
            return { id: folderId, name: folderName, files: [] as RawV1DriveFile[] };
          }
          const fData = (await fResp.json().catch(() => ({}))) as {
            items?: RawV1DriveFile[];
            files?: RawV1DriveFile[];
          };
          return {
            id: folderId,
            name: folderName,
            files: fData.items ?? fData.files ?? [],
          };
        })
      );

      for (const fr of folderResults) {
        if (!fr) continue;
        let mediaCount = 0;
        for (const f of fr.files) {
          const id = typeof f.id === 'string' ? f.id : String(f.id ?? '');
          if (id) collectedFiles.set(id, f);
        }
        const mappedFolderMedia = mapV1DriveFilesToRemoteItems(base, fr.files);
        mediaCount = mappedFolderMedia.length;
        albums.push({
          id: fr.id,
          name: fr.name,
          mediaCount,
          coverMediaId: mappedFolderMedia[0]?.id ?? null,
        });
      }
    }

    const items = mapV1DriveFilesToRemoteItems(base, Array.from(collectedFiles.values()));
    let photoBytes = 0;
    let videoBytes = 0;
    for (const item of items) {
      if (item.mediaType === 'video') {
        videoBytes += item.sizeBytes;
      } else {
        photoBytes += item.sizeBytes;
      }
    }

    let storage: RemoteStorageSummary | null = null;
    let usedBytes = photoBytes + videoBytes;
    let quotaBytes = 0;
    if (usageResp && usageResp.ok) {
      const uData = (await usageResp.json().catch(() => ({}))) as {
        used_bytes?: number;
        quota_bytes?: number | null;
      };
      usedBytes = Number(uData.used_bytes ?? usedBytes);
      quotaBytes = Number(uData.quota_bytes ?? 0);
      storage = {
        totalBytes: quotaBytes,
        usedBytes,
        availableBytes: quotaBytes > usedBytes ? quotaBytes - usedBytes : 0,
        photoBytes,
        videoBytes,
      };
    }

    if (statusResp && statusResp.ok) {
      const sData = (await statusResp.json().catch(() => ({}))) as {
        devices?: Array<{
          total_bytes?: number;
          used_bytes?: number;
          available_bytes?: number;
          free_bytes?: number;
        }>;
      };
      const dev = sData.devices?.[0];
      if (dev) {
        const total = quotaBytes > 0 ? quotaBytes : Number(dev.total_bytes ?? 0);
        const avail = Number(
          dev.available_bytes ?? dev.free_bytes ?? (total > usedBytes ? total - usedBytes : 0)
        );
        storage = {
          totalBytes: total,
          usedBytes,
          availableBytes: avail,
          photoBytes,
          videoBytes,
        };
      }
    }

    const totalFiles = Number(data.total_files ?? items.length);
    return {
      ok: true,
      items,
      albums,
      storage,
      hasMore: totalFiles > collectedFiles.size,
      refreshedToken,
    };
  } catch (e) {
    return {
      ok: false,
      items: [],
      albums: [],
      storage: null,
      hasMore: false,
      error: e instanceof Error ? e.message : 'Unable to reach POCK server',
    };
  }
}

async function syncViaPOCKLanApi(
  config: PairedServerConfig,
  token: string | null,
  limit: number
): Promise<{
  ok: boolean;
  items: RemoteMediaItem[];
  albums: RemoteAlbumItem[];
  storage: RemoteStorageSummary | null;
  hasMore: boolean;
  error?: string;
}> {
  const base = config.endpoint.replace(/\/+$/, '');
  const headers: Record<string, string> = {};
  if (token?.trim()) {
    headers.Authorization = `Bearer ${token.trim()}`;
  }

  try {
    const timelineResp = await fetch(
      `${base}/api/photos/timeline?kind=all&limit=${limit}`,
      { headers, credentials: 'include' }
    );

    if (timelineResp.status === 401) {
      return {
        ok: false,
        items: [],
        albums: [],
        storage: null,
        hasMore: false,
        error: 'Authentication required — sign in with username & password or token',
      };
    }

    if (timelineResp.ok) {
      const data = (await timelineResp.json()) as {
        items?: Array<Record<string, unknown>>;
        next?: unknown;
      };
      const rawItems = data.items ?? [];
      const items: RemoteMediaItem[] = rawItems
        .filter((r) => r.kind === 'image' || r.kind === 'video')
        .map((r) => {
          const relPath = String(r.path ?? r.name ?? '');
          const encodedPath = encodePathSegments(relPath);
          const isVideo = r.kind === 'video';
          const thumbRel = typeof r.thumb_url === 'string' && r.thumb_url ? r.thumb_url : `/thumb/${encodedPath}?w=480`;
          const mediaRel = typeof r.url === 'string' && r.url ? r.url : `/media/${encodedPath}`;
          const streamRel = typeof r.stream_url === 'string' && r.stream_url ? r.stream_url : mediaRel;
          // Saving must always fetch the full-size original file, never the
          // server's display/preview `url` (which may be a resized copy).
          // Prefer an explicit original/download URL when the server sends
          // one; otherwise build the canonical original endpoint from the
          // media path.
          const explicitOriginalRel =
            (typeof r.download_url === 'string' && r.download_url) ||
            (typeof r.original_url === 'string' && r.original_url) ||
            (typeof r.downloadUrl === 'string' && r.downloadUrl) ||
            null;
          const originalRel = explicitOriginalRel ?? `/media/${encodedPath}`;
          const originalDownloadUrl = originalRel.startsWith('http')
            ? originalRel
            : `${base}${originalRel}${originalRel.includes('?') ? '&' : '?'}download=1`;
          return {
            id: relPath,
            filename: String(r.name ?? relPath.split('/').pop() ?? 'media'),
            mediaType: isVideo ? 'video' : 'photo',
            mimeType: String(r.mime_type ?? (isVideo ? 'video/mp4' : 'image/jpeg')),
            sizeBytes: Number(r.size ?? 0),
            width: Number(r.width ?? 0),
            height: Number(r.height ?? 0),
            durationMs: Math.round(Number(r.duration ?? 0) * 1000),
            dateModified: Number(r.modified ?? 0),
            thumbUrl: thumbRel.startsWith('http') ? thumbRel : `${base}${thumbRel}`,
            streamUrl: streamRel.startsWith('http') ? streamRel : `${base}${streamRel}`,
            downloadUrl: originalDownloadUrl,
            isFavorite: Boolean(r.is_favorite ?? r.isFavorite ?? r.favorite ?? r.is_starred ?? false),
          };
        });

      const [albumsResp, mediaRootResp] = await Promise.all([
        fetch(`${base}/api/photos/albums`, { headers, credentials: 'include' }).catch(() => null),
        fetch(`${base}/api/media`, { headers, credentials: 'include' }).catch(() => null),
      ]);

      let albums: RemoteAlbumItem[] = [];
      if (albumsResp && albumsResp.ok) {
        const aData = (await albumsResp.json()) as {
          albums?: Array<{ id: string | number; name: string; count?: number; media_count?: number }>;
        };
        albums = (aData.albums ?? []).map((a) => ({
          id: String(a.id),
          name: a.name,
          mediaCount: Number(a.count ?? a.media_count ?? 0),
        }));
      }

      let storage: RemoteStorageSummary | null = null;
      if (mediaRootResp && mediaRootResp.ok) {
        const mData = (await mediaRootResp.json()) as {
          storage?: { total_bytes?: number; used_bytes?: number; free_bytes?: number };
        };
        if (mData.storage) {
          storage = {
            totalBytes: Number(mData.storage.total_bytes ?? 0),
            usedBytes: Number(mData.storage.used_bytes ?? 0),
            availableBytes: Number(mData.storage.free_bytes ?? 0),
            photoBytes: 0,
            videoBytes: 0,
          };
        }
      }

      return {
        ok: true,
        items,
        albums,
        storage,
        hasMore: Boolean(data.next),
      };
    }

    // Fallback to /api/media file listing if timeline is unavailable.
    const mediaResp = await fetch(`${base}/api/media`, {
      headers,
      credentials: 'include',
    });
    if (!mediaResp.ok) {
      return {
        ok: false,
        items: [],
        albums: [],
        storage: null,
        hasMore: false,
        error: `Server returned HTTP ${mediaResp.status} on /api/media`,
      };
    }
    const mData = (await mediaResp.json()) as {
      files?: Array<Record<string, unknown>>;
      storage?: { total_bytes?: number; used_bytes?: number; free_bytes?: number };
    };
    const items: RemoteMediaItem[] = (mData.files ?? [])
      .filter((f) => f.kind === 'image' || f.kind === 'video')
      .map((f) => {
        const relPath = String(f.path ?? f.name ?? '');
        const encoded = encodePathSegments(relPath);
        const isVideo = f.kind === 'video';
        return {
          id: relPath,
          filename: String(f.name ?? relPath),
          mediaType: isVideo ? 'video' : 'photo',
          mimeType: isVideo ? 'video/mp4' : 'image/jpeg',
          sizeBytes: Number(f.size ?? 0),
          width: 0,
          height: 0,
          durationMs: 0,
          dateModified: Number(f.modified ?? 0),
          thumbUrl: `${base}/thumb/${encoded}?w=480`,
          streamUrl: `${base}/media/${encoded}`,
          downloadUrl: `${base}/media/${encoded}?download=1`,
          isFavorite: Boolean(f.is_favorite ?? f.isFavorite ?? f.favorite ?? f.is_starred ?? false),
        };
      });

    return {
      ok: true,
      items,
      albums: [],
      storage: mData.storage
        ? {
            totalBytes: Number(mData.storage.total_bytes ?? 0),
            usedBytes: Number(mData.storage.used_bytes ?? 0),
            availableBytes: Number(mData.storage.free_bytes ?? 0),
            photoBytes: 0,
            videoBytes: 0,
          }
        : null,
      hasMore: false,
    };
  } catch (e) {
    return {
      ok: false,
      items: [],
      albums: [],
      storage: null,
      hasMore: false,
      error: e instanceof Error ? e.message : 'Unable to connect to local POCK server',
    };
  }
}

export async function syncRemoteLibrary(
  config: PairedServerConfig,
  token: string | null,
  limit = 60,
  offset = 0
): Promise<{
  ok: boolean;
  items: RemoteMediaItem[];
  albums: RemoteAlbumItem[];
  storage: RemoteStorageSummary | null;
  hasMore: boolean;
  refreshedToken?: string;
  profile?: ServerAuthProfile;
  error?: string;
}> {
  const v1Folders = await syncViaPOCKV1FoldersApi(config, token);
  if (!v1Folders.notSupported) {
    return v1Folders;
  }

  const v1Drive = await syncViaPOCKV1DriveApi(config, token, limit);
  if (!v1Drive.notSupported) {
    return v1Drive;
  }

  const fp = config.certificateFingerprint || null;
  const mediaRes = await remoteFetchMediaPage(
    config.endpoint,
    token,
    fp,
    limit,
    offset
  );

  if (mediaRes.ok && mediaRes.data) {
    const [albumsRes, storageRes] = await Promise.all([
      remoteFetchAlbums(config.endpoint, token, fp),
      remoteFetchStorage(config.endpoint, token, fp),
    ]);

    return {
      ok: true,
      items: mediaRes.data.items.map((item) => ({
        ...item,
        thumbUrl: buildThumbnailUrl(config.endpoint, item.id),
        streamUrl: buildStreamUrl(config.endpoint, item.id),
      })),
      albums: albumsRes.ok && albumsRes.data ? albumsRes.data : [],
      storage: storageRes.ok && storageRes.data ? storageRes.data : null,
      hasMore: mediaRes.data.hasMore,
    };
  }

  // Fallback seamlessly to POCK LAN HTTP server (/api/photos/timeline, /api/media).
  return syncViaPOCKLanApi(config, token, limit);
}

type RemoteDownloadResult = Awaited<ReturnType<typeof downloadDirectRemoteUrl>>;

/** True when a URL points at a thumbnail/preview (resized) copy, not the original file. */
function looksLikePreviewUrl(url: string): boolean {
  try {
    const parsed = new URL(url);
    const path = parsed.pathname.toLowerCase();
    if (
      path.includes('/thumb/') ||
      path.includes('/thumbnail') ||
      path.endsWith('/preview')
    ) {
      return true;
    }
    return ['w', 'width', 'maxwidth', 'max_width', 'resize'].some((key) =>
      parsed.searchParams.has(key)
    );
  } catch {
    return /\/thumb\/|\/thumbnail|\/preview|[?&](w|width|maxwidth|max_width|resize)=/i.test(url);
  }
}

/** Canonical full-size original endpoint for classic LAN (path-style) media ids. */
function buildLanOriginalDownloadUrl(config: PairedServerConfig, item: RemoteMediaItem): string {
  const base = config.endpoint.replace(/\/+$/, '');
  return `${base}/media/${encodePathSegments(item.id)}?download=1`;
}

export async function downloadRemoteOriginal(
  config: PairedServerConfig,
  token: string | null,
  item: RemoteMediaItem
): Promise<RemoteDownloadResult> {
  const expectedBytes = Number(item.sizeBytes ?? 0);
  const expectedSha256 = (item.sha256 ?? '').trim().toLowerCase();
  const hasExpected = expectedBytes > 0 || expectedSha256.length > 0;
  const matchesOriginal = (res: RemoteDownloadResult): boolean => {
    if (!res.ok || !res.data) return false;
    if (!hasExpected) return true;
    if (expectedBytes > 0 && res.data.bytesWritten !== expectedBytes) return false;
    if (
      expectedSha256 &&
      res.data.sha256Hex &&
      res.data.sha256Hex.toLowerCase() !== expectedSha256
    ) {
      return false;
    }
    return true;
  };

  const endpoint = config.endpoint.replace(/\/+$/, '');
  const isPathStyleId = item.id.includes('/') || /\.[a-z0-9]+$/i.test(item.id);
  const downloadViaRust = () =>
    remoteDownloadMedia(
      config.endpoint,
      token,
      config.certificateFingerprint || null,
      item.id,
      item.filename,
      item.sha256 ?? null
    );
  const downloadViaMediaEndpoint = () =>
    downloadDirectRemoteUrl(
      `${endpoint}/api/v1/media/${encodeURIComponent(item.id)}/download`,
      token,
      item.filename
    );

  // Primary route: explicit original download URL when it is not a
  // thumbnail/preview, otherwise the canonical original endpoint for the
  // server family this item came from. Thumbnails/previews are display-only
  // and must never be saved as the photo.
  let primary: () => Promise<RemoteDownloadResult>;
  let alternate: () => Promise<RemoteDownloadResult>;
  if (item.downloadUrl && !looksLikePreviewUrl(item.downloadUrl)) {
    const url = item.downloadUrl;
    primary = () => downloadDirectRemoteUrl(url, token, item.filename);
    alternate = downloadViaRust;
  } else if (isPathStyleId) {
    primary = () => downloadDirectRemoteUrl(buildLanOriginalDownloadUrl(config, item), token, item.filename);
    alternate = downloadViaRust;
  } else {
    primary = downloadViaRust;
    alternate = downloadViaMediaEndpoint;
  }

  const first = await primary();
  if (matchesOriginal(first)) {
    return first;
  }

  // The primary route failed or saved a file that does not match the
  // server-listed original size/hash (i.e. a compressed preview) — retry
  // once via the other original-file route before giving up.
  const second = await alternate().catch(() => null);
  if (second && matchesOriginal(second)) {
    return second;
  }

  if (first.ok && first.data && hasExpected) {
    const actual = second?.ok && second.data ? second.data.bytesWritten : first.data.bytesWritten;
    const largest = Math.max(first.data.bytesWritten, actual);
    if (expectedBytes > 0 && largest !== expectedBytes) {
      return {
        ok: false,
        error: `Saved file does not match the original size (expected ${expectedBytes} bytes, got ${largest} bytes). The server sent a compressed preview instead of the full-size original.`,
      };
    }
    if (expectedSha256) {
      return {
        ok: false,
        error: 'Downloaded file failed SHA-256 verification against the original.',
      };
    }
  }

  return second?.ok ? second : first;
}

export interface UploadableMediaInput {
  contentUri: string;
  filename: string;
  mimeType: string;
}

export async function shareLocalItemsToPOCK(
  items: UploadableMediaInput[],
  onProgress?: (completed: number, total: number) => void
): Promise<{ uploaded: number; failed: number; error?: string }> {
  const { config, token } = await loadPairedServer();
  if (!config) {
    return { uploaded: 0, failed: items.length, error: 'No POCK server paired' };
  }

  const base = config.endpoint.replace(/\/+$/, '');
  let uploaded = 0;
  let failed = 0;
  let lastError: string | undefined;

  for (let i = 0; i < items.length; i += 1) {
    const item = items[i];
    onProgress?.(i, items.length);
    let activeToken = token;
    let res = await uploadLocalMediaChunkedV1(
      base,
      activeToken,
      item.contentUri,
      item.filename,
      item.mimeType
    );

    if (res.status === 401) {
      const nextTok = await tryRefreshAccessToken(base);
      if (nextTok) {
        activeToken = nextTok;
        res = await uploadLocalMediaChunkedV1(
          base,
          activeToken,
          item.contentUri,
          item.filename,
          item.mimeType
        );
      }
    }

    if (!res.ok && (res.status === 404 || res.status === 405)) {
      const uploadUrl = `${base}/api/media/upload?name=${encodeURIComponent(item.filename)}`;
      res = await uploadLocalMediaToServer(
        uploadUrl,
        activeToken,
        item.contentUri,
        item.mimeType
      );
    }

    if (res.ok) {
      uploaded += 1;
    } else {
      failed += 1;
      lastError = res.error;
    }
  }
  onProgress?.(items.length, items.length);

  return { uploaded, failed, error: lastError };
}
