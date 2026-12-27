import React, {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
} from 'react';
import { AppState } from 'react-native';
import {
  clearFinishedTransfersRust,
  discoverServerOnLan,
  getPendingSharedIntent,
  initRustCore,
  listCachedFilesRust,
  listTransfersRust,
  pickDocuments,
  pickFolderTree,
  playAudioNative,
  saveMovieProgressRust,
  saveServerConnectionRust,
  seekAudioNative,
  setAudioPausedNative,
  setAudioSpeedNative,
  setFileOfflineStateRust,
  stopAudioNative,
  subscribeAudioStatus,
  upsertFolderContentsRust,
  upsertTransferRust,
  type AudioStatusEvent,
  type PickedDocument,
} from '@/native/pocketDriveNative';
import {
  buildFileDownloadUrl,
  checkServerHealth,
  clearSessionCredentials,
  createFolder,
  createShare,
  deleteFile,
  deleteFolder,
  deleteQuickMsg,
  downloadDriveFileToLocal,
  exchangeQrPairingToken,
  fetchFileCollection,
  fetchFolderContents,
  fetchMe,
  fetchMovies,
  fetchQuickMsgs,
  fetchSessions,
  fetchShares,
  loadSessionCredentials,
  loginWithPassword,
  postQuickMsg,
  restoreFile,
  revokeSession,
  revokeShare,
  saveSessionCredentials,
  tryRefreshToken,
  updateFileMetadata,
  uploadTextToDrive,
  uploadUriToDrive,
} from '@/services/driveApi';
import type {
  BreadcrumbItem,
  DriveFile,
  DriveFilter,
  DriveFolder,
  DriveSortBy,
  MovieItem,
  PairedServer,
  QuickMsgEntry,
  SessionRecord,
  ShareRecord,
  TransferEntry,
  UserProfile,
} from '@/types/drive';
import { parsePairingInput } from '@/utils/format';

interface DriveContextValue {
  ready: boolean;
  server: PairedServer | null;
  token: string | null;
  serverOnline: boolean;
  discovering: boolean;
  user: UserProfile | null;
  filter: DriveFilter;
  sortBy: DriveSortBy;
  sortOrder: 'asc' | 'desc';
  gridMode: boolean;
  searchQuery: string;
  currentFolderId: string | null;
  breadcrumbs: BreadcrumbItem[];
  folders: DriveFolder[];
  files: DriveFile[];
  movies: MovieItem[];
  sharesWithMe: ShareRecord[];
  sharesByMe: ShareRecord[];
  sessions: SessionRecord[];
  quickMsgs: QuickMsgEntry[];
  transfers: TransferEntry[];
  loading: boolean;
  refreshing: boolean;
  audioState: AudioStatusEvent;
  pendingShare: { text?: string | null; items: PickedDocument[] } | null;

  setFilter: (f: DriveFilter) => void;
  setSortBy: (s: DriveSortBy) => void;
  toggleSortOrder: () => void;
  toggleGridMode: () => void;
  setSearchQuery: (q: string) => void;
  openFolder: (folderId: string | null) => Promise<void>;
  refreshCurrent: () => Promise<void>;
  manualRefresh: () => Promise<void>;
  discoverLanServer: () => Promise<PairedServer | null>;
  connectWithPassword: (endpoint: string, username: string, password: string) => Promise<{ ok: boolean; error?: string }>;
  connectWithQrPayload: (raw: string) => Promise<{ ok: boolean; error?: string; needsPassword?: boolean; endpoint?: string }>;
  connectMoviesOnlyLan: (endpoint: string) => Promise<boolean>;
  signOut: () => Promise<void>;

  createNewFolder: (name: string) => Promise<boolean>;
  createTextNote: (filename: string, content: string) => Promise<boolean>;
  saveEditedTextFile: (file: DriveFile, content: string) => Promise<boolean>;
  uploadPickedFiles: () => Promise<{ uploaded: number; failed: number }>;
  uploadPickedFolder: () => Promise<{ uploaded: number; failed: number }>;
  uploadExplicitItems: (items: PickedDocument[]) => Promise<{ uploaded: number; failed: number }>;
  clearPendingShare: () => void;

  toggleStar: (file: DriveFile) => Promise<void>;
  renameFile: (file: DriveFile, newName: string) => Promise<boolean>;
  trashOrDeleteFile: (file: DriveFile, permanent?: boolean) => Promise<boolean>;
  restoreTrashedFile: (file: DriveFile) => Promise<boolean>;
  removeFolder: (folder: DriveFolder) => Promise<boolean>;
  shareItem: (type: 'file' | 'folder', id: string, recipient: string, perm: 'read' | 'write') => Promise<{ ok: boolean; error?: string }>;
  revokeShareItem: (shareId: string) => Promise<void>;
  revokeUserSession: (sessionId: string) => Promise<void>;
  pinOfflineFile: (file: DriveFile) => Promise<boolean>;
  unpinOfflineFile: (file: DriveFile) => Promise<void>;

  sendQuickMsg: (text: string) => Promise<void>;
  removeQuickMsg: (id: string) => Promise<void>;
  clearTransfers: () => Promise<void>;

  playAudioFile: (file: DriveFile) => Promise<void>;
  toggleAudioPause: () => Promise<void>;
  seekAudio: (posMs: number) => Promise<void>;
  setAudioSpeed: (speed: number) => Promise<void>;
  stopAudio: () => Promise<void>;

  saveMovieProgress: (movieName: string, posMs: number, durMs: number) => Promise<void>;
  refreshMovies: () => Promise<void>;
}

const DriveContext = createContext<DriveContextValue | null>(null);

export function DriveProvider({ children }: { children: React.ReactNode }) {
  const [ready, setReady] = useState(false);
  const [server, setServer] = useState<PairedServer | null>(null);
  const [token, setToken] = useState<string | null>(null);
  const [refreshToken, setRefreshToken] = useState<string | null>(null);
  const [serverOnline, setServerOnline] = useState(false);
  const [discovering, setDiscovering] = useState(false);
  const [user, setUser] = useState<UserProfile | null>(null);

  const [filter, setFilterState] = useState<DriveFilter>('all');
  const [sortBy, setSortByState] = useState<DriveSortBy>('name');
  const [sortOrder, setSortOrder] = useState<'asc' | 'desc'>('asc');
  const [gridMode, setGridMode] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');

  const [currentFolderId, setCurrentFolderId] = useState<string | null>(null);
  const [breadcrumbs, setBreadcrumbs] = useState<BreadcrumbItem[]>([{ id: null, name: 'Drive' }]);
  const [folders, setFolders] = useState<DriveFolder[]>([]);
  const [files, setFiles] = useState<DriveFile[]>([]);
  const [movies, setMovies] = useState<MovieItem[]>([]);
  const [sharesWithMe, setSharesWithMe] = useState<ShareRecord[]>([]);
  const [sharesByMe, setSharesByMe] = useState<ShareRecord[]>([]);
  const [sessions, setSessions] = useState<SessionRecord[]>([]);
  const [quickMsgs, setQuickMsgs] = useState<QuickMsgEntry[]>([]);
  const [transfers, setTransfers] = useState<TransferEntry[]>([]);
  const [loading, setLoading] = useState(false);
  const [refreshing, setRefreshing] = useState(false);
  const [pendingShare, setPendingShare] = useState<{ text?: string | null; items: PickedDocument[] } | null>(null);

  const [audioState, setAudioState] = useState<AudioStatusEvent>({
    active: false,
    isPlaying: false,
    positionMs: 0,
    durationMs: 0,
  });

  useEffect(() => {
    const unsub = subscribeAudioStatus((ev) => setAudioState(ev));
    return unsub;
  }, []);

  const refreshTransfers = useCallback(async () => {
    const rows = await listTransfersRust<TransferEntry>();
    setTransfers(rows);
  }, []);

  const runWithAuth = useCallback(
    async <T,>(
      ep: string,
      tok: string | null,
      fn: (activeTok: string) => Promise<{ ok: boolean; status?: number; data: T }>
    ): Promise<{ ok: boolean; data?: T }> => {
      if (!tok) return { ok: false };
      let res = await fn(tok);
      if (!res.ok && res.status === 401 && refreshToken) {
        const nextTok = await tryRefreshToken(ep, refreshToken);
        if (nextTok) {
          setToken(nextTok);
          res = await fn(nextTok);
        }
      }
      return res.ok ? { ok: true, data: res.data } : { ok: false };
    },
    [refreshToken]
  );

  const loadFolder = useCallback(
    async (
      srv: PairedServer,
      tok: string | null,
      folderId: string | null,
      sort: DriveSortBy,
      order: 'asc' | 'desc'
    ) => {
      if (!tok) {
        const cached = await listCachedFilesRust<DriveFile>(folderId, false);
        setFiles(cached);
        setFolders([]);
        return;
      }
      const res = await fetchFolderContents(srv.endpoint, tok, folderId, sort, order);
      if (res.ok) {
        setServerOnline(true);
        setCurrentFolderId(folderId);
        setBreadcrumbs(res.breadcrumbs);
        setFolders(res.folders);
        setFiles(res.files);
        upsertFolderContentsRust({
          folderId,
          folders: res.folders.map((f) => ({
            id: f.id,
            parentId: f.parentId ?? null,
            name: f.name,
            updatedAt: f.updatedAt,
          })),
          files: res.files.map((f) => ({
            id: f.id,
            folderId: f.folderId ?? null,
            name: f.name,
            mimeType: f.mimeType,
            sizeBytes: f.sizeBytes,
            isStarred: f.isStarred,
            updatedAt: f.updatedAt,
            localPath: null,
            isPinnedOffline: false,
          })),
        }).catch(() => {});
      } else {
        const cached = await listCachedFilesRust<DriveFile>(folderId, false);
        if (cached.length > 0) setFiles(cached);
      }
    },
    []
  );

  const loadMoviesFromServer = useCallback(async (srv: PairedServer) => {
    try {
      const list = await fetchMovies(srv.endpoint);
      setMovies(list);
      setServerOnline(true);
    } catch {
      // Movies endpoint unreachable.
    }
  }, []);

  const refreshAllForFilter = useCallback(
    async (
      srv: PairedServer | null,
      tok: string | null,
      activeFilter: DriveFilter,
      folderId: string | null,
      sort: DriveSortBy,
      order: 'asc' | 'desc',
      query: string
    ) => {
      if (!srv) return;
      setLoading(true);
      try {
        if (activeFilter === 'offline') {
          const offlineFiles = await listCachedFilesRust<DriveFile>(null, true);
          setFolders([]);
          setFiles(offlineFiles);
          return;
        }
        if (activeFilter === 'movies') {
          await loadMoviesFromServer(srv);
          if (tok) {
            await loadFolder(srv, tok, folderId, sort, order);
          }
          return;
        }
        if (query.trim().length > 0 && tok) {
          const found = await fetchFileCollection(srv.endpoint, tok, 'search', query.trim());
          setFolders([]);
          setFiles(found);
          return;
        }
        if (activeFilter === 'starred' && tok) {
          const starred = await fetchFileCollection(srv.endpoint, tok, 'starred');
          setFolders([]);
          setFiles(starred);
          return;
        }
        if (activeFilter === 'trash' && tok) {
          const trashed = await fetchFileCollection(srv.endpoint, tok, 'trash');
          setFolders([]);
          setFiles(trashed);
          return;
        }
        if (activeFilter === 'shared' && tok) {
          const sh = await fetchShares(srv.endpoint, tok);
          setSharesWithMe(sh.withMe);
          setSharesByMe(sh.byMe);
          return;
        }
        await loadFolder(srv, tok, folderId, sort, order);
      } finally {
        setLoading(false);
      }
    },
    [loadFolder, loadMoviesFromServer]
  );

  // Initial boot: Rust core + stored credentials + instant cache render + parallel sync
  useEffect(() => {
    let mounted = true;
    (async () => {
      await initRustCore();
      const [creds, shared, trRows, cachedRoot] = await Promise.all([
        loadSessionCredentials(),
        getPendingSharedIntent(),
        listTransfersRust<TransferEntry>(),
        listCachedFilesRust<DriveFile>(null, false),
      ]);
      if (!mounted) return;
      setTransfers(trRows);
      if (cachedRoot.length > 0) setFiles(cachedRoot);
      if (shared && (shared.items.length > 0 || (shared.text && shared.text.trim().length > 0))) {
        setPendingShare(shared);
      }

      if (creds.server) {
        setServer(creds.server);
        setToken(creds.token);
        setRefreshToken(creds.refreshToken);
      }

      // Render UI immediately from local cache instead of blocking on network
      setReady(true);

      if (!creds.server) return;

      let activeServer = creds.server;
      let activeTok = creds.token;

      if (activeTok) {
        let me = await fetchMe(activeServer.endpoint, activeTok).catch(() => null);
        if (!me) {
          // Try LAN discovery fallback if saved IP is unreachable
          const health = await checkServerHealth(activeServer.endpoint);
          if (!health.ok) {
            const found = await discoverServerOnLan(2000);
            if (found && mounted) {
              activeServer = { ...activeServer, endpoint: found.url };
              setServer(activeServer);
              await saveSessionCredentials(activeServer, activeTok, creds.refreshToken);
            }
          }
          if (creds.refreshToken) {
            const refreshed = await tryRefreshToken(activeServer.endpoint, creds.refreshToken);
            if (refreshed) {
              activeTok = refreshed;
              if (mounted) setToken(refreshed);
              me = await fetchMe(activeServer.endpoint, refreshed).catch(() => null);
            }
          }
        }
        if (me && mounted) {
          setUser(me);
          setServerOnline(true);
        }
      }

      if (!mounted) return;
      await Promise.allSettled([
        refreshAllForFilter(activeServer, activeTok, 'all', null, 'name', 'asc', ''),
        loadMoviesFromServer(activeServer),
        activeTok
          ? fetchSessions(activeServer.endpoint, activeTok).then((s) => mounted && setSessions(s))
          : Promise.resolve(),
        fetchQuickMsgs(activeServer.endpoint).then((m) => mounted && setQuickMsgs(m)),
      ]);
    })();
    return () => {
      mounted = false;
    };
  }, [loadMoviesFromServer, refreshAllForFilter]);

  // Re-check pending share intent when returning from another app
  useEffect(() => {
    const sub = AppState.addEventListener('change', (nextState) => {
      if (nextState === 'active') {
        getPendingSharedIntent()
          .then((shared) => {
            if (shared && (shared.items.length > 0 || (shared.text && shared.text.trim().length > 0))) {
              setPendingShare(shared);
            }
          })
          .catch(() => {});
      }
    });
    return () => sub.remove();
  }, []);

  const refreshCurrent = useCallback(async () => {
    if (!server) return;
    const h = await checkServerHealth(server.endpoint);
    setServerOnline(h.ok);
    if (h.ok && token) {
      fetchMe(server.endpoint, token).then((u) => u && setUser(u)).catch(() => {});
      fetchQuickMsgs(server.endpoint).then(setQuickMsgs).catch(() => {});
    }
    await refreshAllForFilter(server, token, filter, currentFolderId, sortBy, sortOrder, searchQuery);
  }, [currentFolderId, filter, refreshAllForFilter, searchQuery, server, sortBy, sortOrder, token]);

  const manualRefresh = useCallback(async () => {
    setRefreshing(true);
    try {
      await refreshCurrent();
    } finally {
      setRefreshing(false);
    }
  }, [refreshCurrent]);

  const setFilter = useCallback(
    (f: DriveFilter) => {
      setFilterState(f);
      refreshAllForFilter(server, token, f, currentFolderId, sortBy, sortOrder, searchQuery).catch(() => {});
    },
    [currentFolderId, refreshAllForFilter, searchQuery, server, sortBy, sortOrder, token]
  );

  const setSortBy = useCallback(
    (s: DriveSortBy) => {
      setSortByState(s);
      refreshAllForFilter(server, token, filter, currentFolderId, s, sortOrder, searchQuery).catch(() => {});
    },
    [currentFolderId, filter, refreshAllForFilter, searchQuery, server, sortOrder, token]
  );

  const toggleSortOrder = useCallback(() => {
    const next = sortOrder === 'asc' ? 'desc' : 'asc';
    setSortOrder(next);
    refreshAllForFilter(server, token, filter, currentFolderId, sortBy, next, searchQuery).catch(() => {});
  }, [currentFolderId, filter, refreshAllForFilter, searchQuery, server, sortBy, sortOrder, token]);

  const toggleGridMode = useCallback(() => setGridMode((v) => !v), []);

  const openFolder = useCallback(
    async (folderId: string | null) => {
      setFilterState('all');
      setSearchQuery('');
      setCurrentFolderId(folderId);
      await refreshAllForFilter(server, token, 'all', folderId, sortBy, sortOrder, '');
    },
    [refreshAllForFilter, server, sortBy, sortOrder, token]
  );

  const discoverLanServer = useCallback(async (): Promise<PairedServer | null> => {
    setDiscovering(true);
    try {
      const found = await discoverServerOnLan(3500);
      if (!found) return null;
      return {
        endpoint: found.url,
        serverName: `Pock Agent (${found.host})`,
      };
    } finally {
      setDiscovering(false);
    }
  }, []);

  const connectWithPassword = useCallback(
    async (endpoint: string, username: string, password: string) => {
      const res = await loginWithPassword(endpoint, username, password);
      if (!res.ok || !res.token) {
        return { ok: false, error: res.error ?? 'Login failed' };
      }
      const nextServer: PairedServer = {
        endpoint: endpoint.replace(/\/+$/, ''),
        serverName: server?.serverName ?? 'Pock Agent',
        username: res.user?.username ?? username,
      };
      setServer(nextServer);
      setToken(res.token);
      setRefreshToken(res.refreshToken ?? null);
      setUser(res.user ?? null);
      setServerOnline(true);
      await saveSessionCredentials(nextServer, res.token, res.refreshToken ?? null);
      saveServerConnectionRust({
        id: nextServer.endpoint,
        serverName: nextServer.serverName,
        endpoint: nextServer.endpoint,
        certificateFingerprint: '',
        username: nextServer.username ?? '',
      }).catch(() => {});
      Promise.allSettled([
        refreshAllForFilter(nextServer, res.token, 'all', null, sortBy, sortOrder, ''),
        loadMoviesFromServer(nextServer),
        fetchQuickMsgs(nextServer.endpoint).then(setQuickMsgs),
      ]).catch(() => {});
      return { ok: true };
    },
    [loadMoviesFromServer, refreshAllForFilter, server?.serverName, sortBy, sortOrder]
  );

  const connectWithQrPayload = useCallback(
    async (raw: string) => {
      const parsed = parsePairingInput(raw);
      if (!parsed?.endpoint) {
        return { ok: false, error: 'Unrecognized server URL or QR payload' };
      }
      if (!parsed.pairToken) {
        return { ok: false, needsPassword: true, endpoint: parsed.endpoint };
      }
      const res = await exchangeQrPairingToken(parsed.endpoint, parsed.pairToken);
      if (!res.ok || !res.token) {
        return { ok: false, error: res.error ?? 'QR pairing failed' };
      }
      const nextServer: PairedServer = {
        endpoint: parsed.endpoint,
        serverName: parsed.serverName ?? 'Pock Agent',
        fingerprint: parsed.fingerprint,
        username: res.user?.username,
      };
      setServer(nextServer);
      setToken(res.token);
      setRefreshToken(res.refreshToken ?? null);
      setUser(res.user ?? null);
      setServerOnline(true);
      await saveSessionCredentials(nextServer, res.token, res.refreshToken ?? null);
      await refreshAllForFilter(nextServer, res.token, 'all', null, sortBy, sortOrder, '');
      loadMoviesFromServer(nextServer).catch(() => {});
      return { ok: true };
    },
    [loadMoviesFromServer, refreshAllForFilter, sortBy, sortOrder]
  );

  const connectMoviesOnlyLan = useCallback(
    async (endpoint: string) => {
      const clean = endpoint.replace(/\/+$/, '');
      const h = await checkServerHealth(clean);
      if (!h.ok) return false;
      const nextServer: PairedServer = { endpoint: clean, serverName: 'Pock Agent (LAN)' };
      setServer(nextServer);
      setServerOnline(true);
      setFilterState('movies');
      await saveSessionCredentials(nextServer, null, null);
      await loadMoviesFromServer(nextServer);
      return true;
    },
    [loadMoviesFromServer]
  );

  const signOut = useCallback(async () => {
    await stopAudioNative();
    await clearSessionCredentials();
    setServer(null);
    setToken(null);
    setRefreshToken(null);
    setUser(null);
    setServerOnline(false);
    setFolders([]);
    setFiles([]);
    setMovies([]);
  }, []);

  const recordTransfer = useCallback(
    async (entry: TransferEntry) => {
      await upsertTransferRust(entry);
      await refreshTransfers();
    },
    [refreshTransfers]
  );

  const createNewFolder = useCallback(
    async (name: string) => {
      if (!server || !token) return false;
      const ok = await createFolder(server.endpoint, token, name, currentFolderId);
      if (ok) await refreshCurrent();
      return ok;
    },
    [currentFolderId, refreshCurrent, server, token]
  );

  const createTextNote = useCallback(
    async (filename: string, content: string) => {
      if (!server || !token) return false;
      const cleanName = filename.includes('.') ? filename : `${filename}.md`;
      const id = `note_${Date.now()}`;
      const size = content.length;
      await recordTransfer({
        id,
        filename: cleanName,
        direction: 'upload',
        totalBytes: size,
        transferredBytes: 0,
        status: 'in_progress',
        updatedAtMs: Date.now(),
      });
      const res = await uploadTextToDrive(
        server.endpoint,
        token,
        cleanName,
        cleanName.endsWith('.md') ? 'text/markdown' : 'text/plain',
        content,
        currentFolderId
      );
      await recordTransfer({
        id,
        filename: cleanName,
        direction: 'upload',
        totalBytes: size,
        transferredBytes: res.ok ? size : 0,
        status: res.ok ? 'completed' : 'failed',
        error: res.error ?? null,
        updatedAtMs: Date.now(),
      });
      if (res.ok) await refreshCurrent();
      return res.ok;
    },
    [currentFolderId, recordTransfer, refreshCurrent, server, token]
  );

  const saveEditedTextFile = useCallback(
    async (file: DriveFile, content: string) => {
      if (!server || !token) return false;
      // Upload updated file to the same folder, then trash old revision if replaced cleanly
      const res = await uploadTextToDrive(
        server.endpoint,
        token,
        file.name,
        file.mimeType || 'text/plain',
        content,
        file.folderId ?? null
      );
      if (res.ok) {
        await refreshCurrent();
      }
      return res.ok;
    },
    [refreshCurrent, server, token]
  );

  const uploadExplicitItems = useCallback(
    async (items: PickedDocument[]) => {
      if (!server || !token || items.length === 0) return { uploaded: 0, failed: items.length };
      let uploaded = 0;
      let failed = 0;
      for (const item of items) {
        const id = `up_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`;
        await recordTransfer({
          id,
          filename: item.filename,
          direction: 'upload',
          totalBytes: item.sizeBytes,
          transferredBytes: 0,
          status: 'in_progress',
          updatedAtMs: Date.now(),
        });
        const res = await uploadUriToDrive(
          server.endpoint,
          token,
          item.contentUri,
          item.filename,
          item.mimeType,
          currentFolderId
        );
        if (res.ok) uploaded += 1;
        else failed += 1;
        await recordTransfer({
          id,
          filename: item.filename,
          direction: 'upload',
          totalBytes: item.sizeBytes,
          transferredBytes: res.ok ? item.sizeBytes : 0,
          status: res.ok ? 'completed' : 'failed',
          error: res.error ?? null,
          updatedAtMs: Date.now(),
        });
      }
      if (uploaded > 0) await refreshCurrent();
      return { uploaded, failed };
    },
    [currentFolderId, recordTransfer, refreshCurrent, server, token]
  );

  const uploadPickedFiles = useCallback(async () => {
    const docs = await pickDocuments();
    return uploadExplicitItems(docs);
  }, [uploadExplicitItems]);

  const uploadPickedFolder = useCallback(async () => {
    const tree = await pickFolderTree();
    if (!tree || tree.files.length === 0) return { uploaded: 0, failed: 0 };
    return uploadExplicitItems(tree.files);
  }, [uploadExplicitItems]);

  const toggleStar = useCallback(
    async (file: DriveFile) => {
      if (!server || !token) return;
      const ok = await updateFileMetadata(server.endpoint, token, file.id, {
        is_starred: !file.isStarred,
      });
      if (ok) await refreshCurrent();
    },
    [refreshCurrent, server, token]
  );

  const renameFile = useCallback(
    async (file: DriveFile, newName: string) => {
      if (!server || !token) return false;
      const ok = await updateFileMetadata(server.endpoint, token, file.id, { name: newName });
      if (ok) await refreshCurrent();
      return ok;
    },
    [refreshCurrent, server, token]
  );

  const trashOrDeleteFile = useCallback(
    async (file: DriveFile, permanent = false) => {
      if (!server || !token) return false;
      const ok = await deleteFile(server.endpoint, token, file.id, permanent);
      if (ok) await refreshCurrent();
      return ok;
    },
    [refreshCurrent, server, token]
  );

  const restoreTrashedFile = useCallback(
    async (file: DriveFile) => {
      if (!server || !token) return false;
      const ok = await restoreFile(server.endpoint, token, file.id);
      if (ok) await refreshCurrent();
      return ok;
    },
    [refreshCurrent, server, token]
  );

  const removeFolder = useCallback(
    async (folder: DriveFolder) => {
      if (!server || !token) return false;
      const ok = await deleteFolder(server.endpoint, token, folder.id);
      if (ok) await refreshCurrent();
      return ok;
    },
    [refreshCurrent, server, token]
  );

  const shareItem = useCallback(
    async (type: 'file' | 'folder', id: string, recipient: string, perm: 'read' | 'write') => {
      if (!server || !token) return { ok: false, error: 'Not signed in' };
      const res = await createShare(server.endpoint, token, type, id, recipient, perm);
      if (res.ok) await refreshCurrent();
      return res;
    },
    [refreshCurrent, server, token]
  );

  const revokeShareItem = useCallback(
    async (shareId: string) => {
      if (!server || !token) return;
      await revokeShare(server.endpoint, token, shareId);
      await refreshCurrent();
    },
    [refreshCurrent, server, token]
  );

  const revokeUserSession = useCallback(
    async (sessionId: string) => {
      if (!server || !token) return;
      await revokeSession(server.endpoint, token, sessionId);
      const next = await fetchSessions(server.endpoint, token);
      setSessions(next);
    },
    [server, token]
  );

  const pinOfflineFile = useCallback(
    async (file: DriveFile) => {
      if (!server) return false;
      const trId = `dl_${Date.now()}`;
      await recordTransfer({
        id: trId,
        filename: file.name,
        direction: 'download',
        totalBytes: file.sizeBytes,
        transferredBytes: 0,
        status: 'in_progress',
        updatedAtMs: Date.now(),
      });
      const res = await downloadDriveFileToLocal(server, token, file, true);
      if (res.ok && res.outputPath) {
        await setFileOfflineStateRust(file.id, true, res.outputPath);
        await recordTransfer({
          id: trId,
          filename: file.name,
          direction: 'download',
          totalBytes: file.sizeBytes,
          transferredBytes: res.bytesWritten ?? file.sizeBytes,
          status: 'completed',
          updatedAtMs: Date.now(),
        });
        await refreshCurrent();
        return true;
      }
      await recordTransfer({
        id: trId,
        filename: file.name,
        direction: 'download',
        totalBytes: file.sizeBytes,
        transferredBytes: 0,
        status: 'failed',
        error: res.error ?? 'Download failed',
        updatedAtMs: Date.now(),
      });
      return false;
    },
    [recordTransfer, refreshCurrent, server, token]
  );

  const unpinOfflineFile = useCallback(
    async (file: DriveFile) => {
      await setFileOfflineStateRust(file.id, false, '');
      await refreshCurrent();
    },
    [refreshCurrent]
  );

  const sendQuickMsg = useCallback(
    async (text: string) => {
      if (!server) return;
      const ok = await postQuickMsg(server.endpoint, text);
      if (ok) {
        const list = await fetchQuickMsgs(server.endpoint);
        setQuickMsgs(list);
      }
    },
    [server]
  );

  const removeQuickMsg = useCallback(
    async (id: string) => {
      if (!server) return;
      await deleteQuickMsg(server.endpoint, id);
      const list = await fetchQuickMsgs(server.endpoint);
      setQuickMsgs(list);
    },
    [server]
  );

  const clearTransfers = useCallback(async () => {
    await clearFinishedTransfersRust();
    await refreshTransfers();
  }, [refreshTransfers]);

  const playAudioFile = useCallback(
    async (file: DriveFile) => {
      if (file.localPath) {
        await playAudioNative(`file://${file.localPath}`, file.name, '');
        return;
      }
      if (!server) return;
      const url = buildFileDownloadUrl(server.endpoint, file.id, true);
      await playAudioNative(url, file.name, token ?? '');
    },
    [server, token]
  );

  const toggleAudioPause = useCallback(async () => {
    await setAudioPausedNative(audioState.isPlaying);
  }, [audioState.isPlaying]);

  const saveMovieProgress = useCallback(
    async (movieName: string, posMs: number, durMs: number) => {
      await saveMovieProgressRust(movieName, posMs, durMs);
      if (server) {
        loadMoviesFromServer(server).catch(() => {});
      }
    },
    [loadMoviesFromServer, server]
  );

  const refreshMovies = useCallback(async () => {
    if (server) await loadMoviesFromServer(server);
  }, [loadMoviesFromServer, server]);

  // Keep runWithAuth referenced cleanly
  void runWithAuth;

  const value = useMemo<DriveContextValue>(
    () => ({
      ready,
      server,
      token,
      serverOnline,
      discovering,
      user,
      filter,
      sortBy,
      sortOrder,
      gridMode,
      searchQuery,
      currentFolderId,
      breadcrumbs,
      folders,
      files,
      movies,
      sharesWithMe,
      sharesByMe,
      sessions,
      quickMsgs,
      transfers,
      loading,
      refreshing,
      audioState,
      pendingShare,
      setFilter,
      setSortBy,
      toggleSortOrder,
      toggleGridMode,
      setSearchQuery: (q) => {
        setSearchQuery(q);
        refreshAllForFilter(server, token, filter, currentFolderId, sortBy, sortOrder, q).catch(() => {});
      },
      openFolder,
      refreshCurrent,
      manualRefresh,
      discoverLanServer,
      connectWithPassword,
      connectWithQrPayload,
      connectMoviesOnlyLan,
      signOut,
      createNewFolder,
      createTextNote,
      saveEditedTextFile,
      uploadPickedFiles,
      uploadPickedFolder,
      uploadExplicitItems,
      clearPendingShare: () => setPendingShare(null),
      toggleStar,
      renameFile,
      trashOrDeleteFile,
      restoreTrashedFile,
      removeFolder,
      shareItem,
      revokeShareItem,
      revokeUserSession,
      pinOfflineFile,
      unpinOfflineFile,
      sendQuickMsg,
      removeQuickMsg,
      clearTransfers,
      playAudioFile,
      toggleAudioPause,
      seekAudio: seekAudioNative,
      setAudioSpeed: setAudioSpeedNative,
      stopAudio: stopAudioNative,
      saveMovieProgress,
      refreshMovies,
    }),
    [
      audioState,
      breadcrumbs,
      connectMoviesOnlyLan,
      connectWithPassword,
      connectWithQrPayload,
      createNewFolder,
      createTextNote,
      currentFolderId,
      discoverLanServer,
      discovering,
      files,
      filter,
      folders,
      gridMode,
      loading,
      refreshing,
      manualRefresh,
      movies,
      openFolder,
      pendingShare,
      pinOfflineFile,
      playAudioFile,
      quickMsgs,
      ready,
      refreshAllForFilter,
      refreshCurrent,
      refreshMovies,
      removeFolder,
      removeQuickMsg,
      renameFile,
      restoreTrashedFile,
      revokeShareItem,
      revokeUserSession,
      saveEditedTextFile,
      saveMovieProgress,
      searchQuery,
      sendQuickMsg,
      server,
      serverOnline,
      sessions,
      setFilter,
      setSortBy,
      shareItem,
      sharesByMe,
      sharesWithMe,
      signOut,
      sortBy,
      sortOrder,
      toggleAudioPause,
      toggleGridMode,
      toggleSortOrder,
      toggleStar,
      token,
      transfers,
      trashOrDeleteFile,
      unpinOfflineFile,
      uploadExplicitItems,
      uploadPickedFiles,
      uploadPickedFolder,
      user,
      clearTransfers,
    ]
  );

  return <DriveContext.Provider value={value}>{children}</DriveContext.Provider>;
}

export function useDrive(): DriveContextValue {
  const ctx = useContext(DriveContext);
  if (!ctx) throw new Error('useDrive must be used within DriveProvider');
  return ctx;
}
