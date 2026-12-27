import React, { useMemo, useState } from 'react';
import {
  ActivityIndicator,
  FlatList,
  Image,
  Modal,
  Pressable,
  RefreshControl,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { router } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { showAppAlert } from '@/components/AppAlert';
import { BrandLogo } from '@/components/BrandLogo';
import { ConnectModal } from '@/components/ConnectModal';
import {
  CheckCircleIcon,
  CloseIcon,
  FileDocIcon,
  FilmIcon,
  FolderIcon,
  GridIcon,
  ImageIcon,
  ListIcon,
  MoreIcon,
  MusicIcon,
  PlayIcon,
  PlusIcon,
  SearchIcon,
  StarIcon,
  TransferIcon,
  ZipIcon,
} from '@/components/Icons';
import { ServerAccountModal } from '@/components/ServerAccountModal';
import { TransfersModal } from '@/components/TransfersModal';
import { getClipboardText, openExternalApp } from '@/native/pocketDriveNative';
import { buildFileDownloadUrl } from '@/services/driveApi';
import { useDrive } from '@/store/driveStore';
import { useAppTheme } from '@/theme/ThemeProvider';
import type { DriveFile, DriveFilter, DriveFolder, MovieItem } from '@/types/drive';
import { classifyFile, formatBytes, formatDurationMs, formatShortDate } from '@/utils/format';

const FILTER_PILLS: { key: DriveFilter; label: string }[] = [
  { key: 'all', label: 'All' },
  { key: 'movies', label: 'Movies' },
  { key: 'audio', label: 'Audio' },
  { key: 'docs', label: 'Docs' },
  { key: 'starred', label: 'Starred' },
  { key: 'shared', label: 'Shared' },
  { key: 'offline', label: 'Offline' },
  { key: 'trash', label: 'Trash' },
];

function FileCategoryBadge({ name, mimeType }: { name: string; mimeType: string }) {
  const { theme } = useAppTheme();
  const cat = classifyFile(name, mimeType);
  if (cat === 'video') {
    return (
      <View style={[styles.fileIconBox, { backgroundColor: 'rgba(139, 92, 246, 0.14)' }]}>
        <FilmIcon color="#8B5CF6" size={20} />
      </View>
    );
  }
  if (cat === 'audio') {
    return (
      <View style={[styles.fileIconBox, { backgroundColor: 'rgba(236, 72, 153, 0.14)' }]}>
        <MusicIcon color="#EC4899" size={20} />
      </View>
    );
  }
  if (cat === 'image') {
    return (
      <View style={[styles.fileIconBox, { backgroundColor: 'rgba(16, 185, 129, 0.14)' }]}>
        <ImageIcon color="#10B981" size={20} />
      </View>
    );
  }
  if (cat === 'zip') {
    return (
      <View style={[styles.fileIconBox, { backgroundColor: 'rgba(245, 158, 11, 0.14)' }]}>
        <ZipIcon color="#F59E0B" size={20} />
      </View>
    );
  }
  return (
    <View style={[styles.fileIconBox, { backgroundColor: theme.colors.accentSubtle }]}>
      <FileDocIcon color={theme.colors.accent} size={20} />
    </View>
  );
}

export default function AppleDriveScreen() {
  const { theme } = useAppTheme();
  const insets = useSafeAreaInsets();
  const {
    ready,
    server,
    token,
    serverOnline,
    user,
    filter,
    gridMode,
    searchQuery,
    breadcrumbs,
    folders,
    files,
    movies,
    sharesWithMe,
    sharesByMe,
    transfers,
    refreshing,
    audioState,
    pendingShare,
    setFilter,
    toggleGridMode,
    setSearchQuery,
    openFolder,
    manualRefresh,
    createNewFolder,
    createTextNote,
    uploadPickedFiles,
    uploadPickedFolder,
    uploadExplicitItems,
    clearPendingShare,
    toggleStar,
    renameFile,
    trashOrDeleteFile,
    restoreTrashedFile,
    removeFolder,
    shareItem,
    revokeShareItem,
    pinOfflineFile,
    unpinOfflineFile,
    playAudioFile,
  } = useDrive();

  const [connectOpen, setConnectOpen] = useState(false);
  const [accountOpen, setAccountOpen] = useState(false);
  const [transfersOpen, setTransfersOpen] = useState(false);
  const [createMenuOpen, setCreateMenuOpen] = useState(false);

  // Dialog modals
  const [noteModalOpen, setNoteModalOpen] = useState(false);
  const [noteTitle, setNoteTitle] = useState('');
  const [noteBody, setNoteBody] = useState('');
  const [folderModalOpen, setFolderModalOpen] = useState(false);
  const [folderNameDraft, setFolderNameDraft] = useState('');

  const [actionFile, setActionFile] = useState<DriveFile | null>(null);
  const [renameTarget, setRenameTarget] = useState<DriveFile | null>(null);
  const [renameDraft, setRenameDraft] = useState('');
  const [shareTarget, setShareTarget] = useState<{ type: 'file' | 'folder'; id: string; name: string } | null>(null);
  const [shareRecipient, setShareRecipient] = useState('');
  const [sharePerm, setSharePerm] = useState<'read' | 'write'>('read');
  const [selectedMovie, setSelectedMovie] = useState<MovieItem | null>(null);

  const visibleFiles = useMemo(() => {
    if (filter === 'audio') {
      return files.filter((f) => classifyFile(f.name, f.mimeType) === 'audio');
    }
    if (filter === 'docs') {
      return files.filter((f) => {
        const c = classifyFile(f.name, f.mimeType);
        return c === 'pdf' || c === 'text' || c === 'json' || c === 'csv' || c === 'zip' || c === 'other';
      });
    }
    if (filter === 'movies') {
      return files.filter((f) => classifyFile(f.name, f.mimeType) === 'video');
    }
    return files;
  }, [files, filter]);

  const filteredMovies = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    if (!q) return movies;
    return movies.filter(
      (m) =>
        m.cleanTitle.toLowerCase().includes(q) ||
        m.name.toLowerCase().includes(q) ||
        (m.language?.toLowerCase().includes(q) ?? false) ||
        m.badges.some((b) => b.toLowerCase().includes(q))
    );
  }, [movies, searchQuery]);

  const continueWatching = useMemo(
    () =>
      filteredMovies
        .filter((m) => (m.progress?.positionMs ?? 0) >= 5000)
        .sort((a, b) => (b.progress?.updatedAtMs ?? 0) - (a.progress?.updatedAtMs ?? 0)),
    [filteredMovies]
  );

  const activeTransfersCount = transfers.filter(
    (t) => t.status === 'queued' || t.status === 'in_progress'
  ).length;

  const openFileItem = (file: DriveFile) => {
    const cat = classifyFile(file.name, file.mimeType);
    if (cat === 'audio') {
      playAudioFile(file).catch(() => {});
      return;
    }
    if (cat === 'video') {
      const url = file.localPath
        ? `file://${file.localPath}`
        : server
          ? buildFileDownloadUrl(server.endpoint, file.id, true)
          : '';
      router.push({
        pathname: '/player',
        params: {
          url,
          title: file.name,
          ext: file.name.split('.').pop() ?? 'mp4',
          useAuth: file.localPath ? '0' : '1',
        },
      });
      return;
    }
    router.push({
      pathname: '/viewer',
      params: {
        fileId: file.id,
        name: file.name,
        mimeType: file.mimeType,
        sizeBytes: String(file.sizeBytes),
        folderId: file.folderId ?? '',
        localPath: file.localPath ?? '',
      },
    });
  };

  const openMoviePlayer = (movie: MovieItem, restart = false) => {
    setSelectedMovie(null);
    router.push({
      pathname: '/player',
      params: {
        url: movie.streamUrl,
        title: movie.cleanTitle,
        movieName: movie.name,
        ext: movie.ext || 'mp4',
        startMs: String(restart ? 0 : movie.progress?.positionMs ?? 0),
        useAuth: '0',
      },
    });
  };

  const handlePasteClipboardNote = async () => {
    setCreateMenuOpen(false);
    const clip = (await getClipboardText()).trim();
    if (!clip) {
      showAppAlert('Clipboard Empty', 'Copy some text or a link first, then paste to Drive.');
      return;
    }
    const stamp = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
    const ok = await createTextNote(`Clip-${stamp}.txt`, clip);
    showAppAlert(
      ok ? 'Saved Clipboard' : 'Save Failed',
      ok ? `Saved Clip-${stamp}.txt to your Drive.` : 'Sign in to Drive to upload notes.'
    );
  };

  const handleConfirmPendingShare = async () => {
    if (!pendingShare) return;
    const shareData = pendingShare;
    clearPendingShare();
    if (shareData.items.length > 0) {
      const res = await uploadExplicitItems(shareData.items);
      showAppAlert('Uploaded Shared Items', `Uploaded ${res.uploaded}, failed ${res.failed}.`);
    } else if (shareData.text?.trim()) {
      const stamp = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
      const ok = await createTextNote(`Shared-${stamp}.txt`, shareData.text.trim());
      showAppAlert(ok ? 'Saved Shared Text' : 'Failed', ok ? 'Saved to Drive.' : 'Sign in to save.');
    }
  };

  if (!ready) {
    return (
      <View style={[styles.centerScreen, { backgroundColor: theme.colors.background }]}>
        <ActivityIndicator size="large" color={theme.colors.accent} />
      </View>
    );
  }

  const pageTitle =
    filter === 'all'
      ? breadcrumbs[breadcrumbs.length - 1]?.name ?? 'Drive'
      : FILTER_PILLS.find((p) => p.key === filter)?.label ?? 'Drive';

  return (
    <View
      style={[
        styles.root,
        {
          backgroundColor: theme.colors.background,
          paddingTop: insets.top,
        },
      ]}
    >
      {/* Apple Files Top Chrome */}
      <View style={styles.topBar}>
        <View style={styles.topActions}>
          <Pressable
            onPress={() => setTransfersOpen(true)}
            style={[styles.iconCircle, { backgroundColor: theme.colors.surface }]}
          >
            <TransferIcon color={theme.colors.textPrimary} size={19} />
            {activeTransfersCount > 0 ? (
              <View style={[styles.badgeDot, { backgroundColor: theme.colors.accent }]} />
            ) : null}
          </Pressable>

          <Pressable
            onPress={toggleGridMode}
            style={[styles.iconCircle, { backgroundColor: theme.colors.surface }]}
          >
            {gridMode ? (
              <ListIcon color={theme.colors.textPrimary} size={19} />
            ) : (
              <GridIcon color={theme.colors.textPrimary} size={19} />
            )}
          </Pressable>

          {token ? (
            <Pressable
              onPress={() => setCreateMenuOpen(true)}
              style={[styles.plusCircle, { backgroundColor: theme.colors.accent }]}
            >
              <PlusIcon color="#FFFFFF" size={20} />
            </Pressable>
          ) : null}
        </View>

        {/* Top-right User Profile + Connected dot symbol (no logo) */}
        <Pressable
          onPress={() => (server ? setAccountOpen(true) : setConnectOpen(true))}
          style={[
            styles.profilePill,
            { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
          ]}
        >
          <View style={[styles.avatarCircle, { backgroundColor: theme.colors.accentSubtle }]}>
            <Text style={[styles.avatarText, { color: theme.colors.accent }]}>
              {(user?.displayName || user?.username || server?.username || 'U')
                .slice(0, 1)
                .toUpperCase()}
            </Text>
          </View>
          <Text style={[styles.serverPillText, { color: theme.colors.textPrimary }]} numberOfLines={1}>
            {user?.username || server?.username || (server ? 'LAN' : 'Sign In')}
          </Text>
          <View
            style={[
              styles.dot,
              {
                backgroundColor: server
                  ? serverOnline
                    ? theme.colors.success
                    : theme.colors.danger
                  : theme.colors.warning,
              },
            ]}
          />
        </Pressable>
      </View>

      <ScrollView
        style={{ flex: 1 }}
        contentContainerStyle={[
          styles.scrollBody,
          { paddingBottom: (audioState.active ? 92 : 24) + insets.bottom },
        ]}
        refreshControl={
          <RefreshControl
            refreshing={refreshing}
            onRefresh={() => manualRefresh().catch(() => {})}
            tintColor={theme.colors.accent}
          />
        }
      >
        {/* Large Apple Title */}
        <Text style={[styles.largeTitle, { color: theme.colors.textPrimary }]}>{pageTitle}</Text>

        {/* Search Input */}
        <View
          style={[
            styles.searchBox,
            { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
          ]}
        >
          <SearchIcon color={theme.colors.textTertiary} size={18} />
          <TextInput
            value={searchQuery}
            onChangeText={setSearchQuery}
            placeholder={filter === 'movies' ? 'Search movies…' : 'Search Drive…'}
            placeholderTextColor={theme.colors.textTertiary}
            style={[styles.searchInput, { color: theme.colors.textPrimary }]}
          />
          {searchQuery ? (
            <Pressable onPress={() => setSearchQuery('')} hitSlop={8}>
              <CloseIcon color={theme.colors.textTertiary} size={16} />
            </Pressable>
          ) : null}
        </View>

        {/* Filter Pills (No bottom tabs!) */}
        <ScrollView
          horizontal
          showsHorizontalScrollIndicator={false}
          contentContainerStyle={styles.filterStrip}
        >
          {FILTER_PILLS.map((pill) => {
            const active = filter === pill.key;
            return (
              <Pressable
                key={pill.key}
                onPress={() => setFilter(pill.key)}
                style={[
                  styles.filterPill,
                  {
                    backgroundColor: active ? theme.colors.accent : theme.colors.surface,
                    borderColor: active ? theme.colors.accent : theme.colors.border,
                  },
                ]}
              >
                <Text
                  style={{
                    color: active ? '#FFFFFF' : theme.colors.textSecondary,
                    fontSize: 13,
                    fontWeight: active ? '700' : '600',
                  }}
                >
                  {pill.label}
                </Text>
              </Pressable>
            );
          })}
        </ScrollView>

        {/* Pending Android Share Prompt */}
        {pendingShare && token ? (
          <View
            style={[
              styles.sharePrompt,
              { backgroundColor: theme.colors.accentSubtle, borderColor: theme.colors.accent },
            ]}
          >
            <Text style={{ color: theme.colors.textPrimary, fontWeight: '600', flex: 1, fontSize: 13 }}>
              {pendingShare.items.length > 0
                ? `Save ${pendingShare.items.length} shared file(s) to Drive?`
                : 'Save shared text to Drive?'}
            </Text>
            <Pressable onPress={handleConfirmPendingShare}>
              <Text style={{ color: theme.colors.accent, fontWeight: '700', fontSize: 13 }}>Save</Text>
            </Pressable>
            <Pressable onPress={clearPendingShare}>
              <Text style={{ color: theme.colors.textSecondary, fontWeight: '600', fontSize: 13 }}>
                Dismiss
              </Text>
            </Pressable>
          </View>
        ) : null}

        {/* Breadcrumbs */}
        {filter === 'all' && breadcrumbs.length > 1 ? (
          <ScrollView
            horizontal
            showsHorizontalScrollIndicator={false}
            contentContainerStyle={styles.crumbsRow}
          >
            {breadcrumbs.map((crumb, idx) => {
              const last = idx === breadcrumbs.length - 1;
              return (
                <Pressable
                  key={`${crumb.id ?? 'root'}-${idx}`}
                  onPress={() => openFolder(crumb.id).catch(() => {})}
                  style={styles.crumbItem}
                >
                  {idx > 0 ? (
                    <Text style={{ color: theme.colors.textTertiary, marginRight: 6 }}>/</Text>
                  ) : null}
                  <Text
                    style={{
                      color: last ? theme.colors.textPrimary : theme.colors.accent,
                      fontWeight: last ? '700' : '600',
                      fontSize: 13,
                    }}
                  >
                    {crumb.name}
                  </Text>
                </Pressable>
              );
            })}
          </ScrollView>
        ) : null}

        {/* Empty / Disconnected State */}
        {!server ? (
          <View
            style={[
              styles.emptyCard,
              { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
            ]}
          >
            <BrandLogo size={52} />
            <Text style={[styles.emptyTitle, { color: theme.colors.textPrimary }]}>
              Your Private Cloud Drive
            </Text>
            <Text style={[styles.emptySub, { color: theme.colors.textSecondary }]}>
              Connect to Pock Agent to browse files, edit documents, listen to audio, and stream
              cinema movies.
            </Text>
            <Pressable
              onPress={() => setConnectOpen(true)}
              style={[styles.connectCta, { backgroundColor: theme.colors.accent }]}
            >
              <Text style={{ color: '#FFFFFF', fontWeight: '700', fontSize: 15 }}>
                Connect to Pock Agent
              </Text>
            </Pressable>
          </View>
        ) : null}

        {/* MOVIES SECTION (inside Drive when Movies filter active) */}
        {server && filter === 'movies' ? (
          <View style={styles.sectionBlock}>
            {continueWatching.length > 0 ? (
              <>
                <Text style={[styles.sectionLabel, { color: theme.colors.textSecondary }]}>
                  Continue Watching
                </Text>
                <FlatList
                  horizontal
                  showsHorizontalScrollIndicator={false}
                  data={continueWatching}
                  keyExtractor={(m) => `cw_${m.name}`}
                  contentContainerStyle={{ gap: 12 }}
                  renderItem={({ item }) => {
                    const pct =
                      item.progress && item.progress.durationMs > 0
                        ? Math.min(1, item.progress.positionMs / item.progress.durationMs)
                        : 0;
                    return (
                      <Pressable
                        onPress={() => openMoviePlayer(item, false)}
                        style={[
                          styles.cwCard,
                          { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                        ]}
                      >
                        <Image source={{ uri: item.thumbUrl }} style={styles.cwThumb} />
                        <View style={styles.cwBody}>
                          <Text
                            style={[styles.movieTitle, { color: theme.colors.textPrimary }]}
                            numberOfLines={1}
                          >
                            {item.cleanTitle}
                          </Text>
                          <View
                            style={[
                              styles.cwBarBg,
                              { backgroundColor: theme.colors.surfaceSubtle },
                            ]}
                          >
                            <View
                              style={[
                                styles.cwBarFill,
                                { width: `${pct * 100}%`, backgroundColor: theme.colors.accent },
                              ]}
                            />
                          </View>
                          <Text style={{ color: theme.colors.textSecondary, fontSize: 11 }}>
                            Resume {formatDurationMs(item.progress?.positionMs ?? 0)}
                          </Text>
                        </View>
                      </Pressable>
                    );
                  }}
                />
              </>
            ) : null}

            <Text style={[styles.sectionLabel, { color: theme.colors.textSecondary }]}>
              Movies Library ({filteredMovies.length})
            </Text>
            {filteredMovies.length === 0 ? (
              <View
                style={[
                  styles.emptyCard,
                  { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                ]}
              >
                <FilmIcon color={theme.colors.textTertiary} size={34} />
                <Text style={[styles.emptyTitle, { color: theme.colors.textPrimary }]}>
                  No movies found
                </Text>
                <Text style={[styles.emptySub, { color: theme.colors.textSecondary }]}>
                  Place movies in PocketNode/Movies on your Agent phone to stream them here.
                </Text>
              </View>
            ) : (
              filteredMovies.map((m) => (
                <Pressable
                  key={m.name}
                  onPress={() => openMoviePlayer(m, false)}
                  onLongPress={() => setSelectedMovie(m)}
                  style={[
                    styles.movieRow,
                    { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                  ]}
                >
                  <Image source={{ uri: m.thumbUrl }} style={styles.moviePoster} />
                  <View style={{ flex: 1, gap: 4 }}>
                    <Text
                      style={[styles.movieTitle, { color: theme.colors.textPrimary }]}
                      numberOfLines={2}
                    >
                      {m.cleanTitle}
                    </Text>
                    <Text style={{ color: theme.colors.textSecondary, fontSize: 12 }}>
                      {[m.year ? String(m.year) : null, m.language, formatBytes(m.sizeBytes)]
                        .filter(Boolean)
                        .join(' · ')}
                    </Text>
                    <View style={styles.badgeWrap}>
                      {m.badges.slice(0, 4).map((b) => (
                        <View
                          key={b}
                          style={[styles.codecBadge, { backgroundColor: theme.colors.surfaceSubtle }]}
                        >
                          <Text style={{ color: theme.colors.textSecondary, fontSize: 10, fontWeight: '700' }}>
                            {b}
                          </Text>
                        </View>
                      ))}
                    </View>
                  </View>
                  <Pressable
                    onPress={() => setSelectedMovie(m)}
                    style={[styles.playCircle, { backgroundColor: theme.colors.accentSubtle }]}
                  >
                    <PlayIcon color={theme.colors.accent} size={18} />
                  </Pressable>
                </Pressable>
              ))
            )}
          </View>
        ) : null}

        {/* SHARED SECTION */}
        {server && filter === 'shared' ? (
          <View style={styles.sectionBlock}>
            <Text style={[styles.sectionLabel, { color: theme.colors.textSecondary }]}>
              Shared with Me ({sharesWithMe.length})
            </Text>
            {sharesWithMe.map((sh) => (
              <Pressable
                key={sh.id}
                onPress={() => {
                  if (sh.itemType === 'folder') openFolder(sh.itemId).catch(() => {});
                  else
                    router.push({
                      pathname: '/viewer',
                      params: { fileId: sh.itemId, name: sh.itemName },
                    });
                }}
                style={[
                  styles.fileRow,
                  { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                ]}
              >
                {sh.itemType === 'folder' ? (
                  <FolderIcon color={theme.colors.accent} size={26} />
                ) : (
                  <FileCategoryBadge name={sh.itemName} mimeType="" />
                )}
                <View style={{ flex: 1 }}>
                  <Text style={[styles.fileName, { color: theme.colors.textPrimary }]} numberOfLines={1}>
                    {sh.itemName}
                  </Text>
                  <Text style={{ color: theme.colors.textSecondary, fontSize: 12 }}>
                    From @{sh.ownerUsername} · {sh.permission}
                  </Text>
                </View>
              </Pressable>
            ))}

            <Text style={[styles.sectionLabel, { color: theme.colors.textSecondary, marginTop: 8 }]}>
              Shared by Me ({sharesByMe.length})
            </Text>
            {sharesByMe.map((sh) => (
              <View
                key={sh.id}
                style={[
                  styles.fileRow,
                  { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                ]}
              >
                {sh.itemType === 'folder' ? (
                  <FolderIcon color={theme.colors.accent} size={26} />
                ) : (
                  <FileCategoryBadge name={sh.itemName} mimeType="" />
                )}
                <View style={{ flex: 1 }}>
                  <Text style={[styles.fileName, { color: theme.colors.textPrimary }]} numberOfLines={1}>
                    {sh.itemName}
                  </Text>
                  <Text style={{ color: theme.colors.textSecondary, fontSize: 12 }}>
                    With @{sh.sharedWithUsername ?? 'user'} · {sh.permission}
                  </Text>
                </View>
                <Pressable onPress={() => revokeShareItem(sh.id).catch(() => {})}>
                  <Text style={{ color: theme.colors.danger, fontWeight: '600', fontSize: 12 }}>
                    Revoke
                  </Text>
                </Pressable>
              </View>
            ))}
          </View>
        ) : null}

        {/* FOLDERS & FILES (All / Audio / Docs / Starred / Offline / Trash / Videos in Drive) */}
        {server && filter !== 'shared' ? (
          <View style={styles.sectionBlock}>
            {folders.length > 0 && filter === 'all' ? (
              <View style={styles.folderGrid}>
                {folders.map((folder) => (
                  <Pressable
                    key={folder.id}
                    onPress={() => openFolder(folder.id).catch(() => {})}
                    onLongPress={() => {
                      showAppAlert(folder.name, 'Folder actions', [
                        {
                          text: 'Share',
                          onPress: () =>
                            setShareTarget({ type: 'folder', id: folder.id, name: folder.name }),
                        },
                        {
                          text: 'Delete',
                          style: 'destructive',
                          onPress: () => {
                            removeFolder(folder).catch(() => {});
                          },
                        },
                        { text: 'Cancel', style: 'cancel' },
                      ]);
                    }}
                    style={[
                      styles.folderCard,
                      { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                    ]}
                  >
                    <FolderIcon color={theme.colors.accent} size={32} />
                    <Text
                      style={[styles.folderName, { color: theme.colors.textPrimary }]}
                      numberOfLines={1}
                    >
                      {folder.name}
                    </Text>
                    <Text style={{ color: theme.colors.textTertiary, fontSize: 11 }}>
                      {formatShortDate(folder.updatedAt)}
                    </Text>
                  </Pressable>
                ))}
              </View>
            ) : null}

            {visibleFiles.length === 0 && folders.length === 0 && filter !== 'movies' ? (
              <View
                style={[
                  styles.emptyCard,
                  { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                ]}
              >
                <FileDocIcon color={theme.colors.textTertiary} size={34} />
                <Text style={[styles.emptyTitle, { color: theme.colors.textPrimary }]}>
                  {token ? 'No items here yet' : 'Sign in to access Drive files'}
                </Text>
                <Text style={[styles.emptySub, { color: theme.colors.textSecondary }]}>
                  {token
                    ? 'Tap + to create a note, paste clipboard, or upload files.'
                    : 'Tap Connect at the top left to sign in to your Drive.'}
                </Text>
              </View>
            ) : gridMode ? (
              <View style={styles.folderGrid}>
                {visibleFiles.map((file) => (
                  <Pressable
                    key={file.id}
                    onPress={() => openFileItem(file)}
                    onLongPress={() => setActionFile(file)}
                    style={[
                      styles.folderCard,
                      { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                    ]}
                  >
                    <View style={styles.rowBetween}>
                      <FileCategoryBadge name={file.name} mimeType={file.mimeType} />
                      <Pressable onPress={() => setActionFile(file)} hitSlop={8}>
                        <MoreIcon color={theme.colors.textTertiary} size={18} />
                      </Pressable>
                    </View>
                    <Text
                      style={[styles.folderName, { color: theme.colors.textPrimary }]}
                      numberOfLines={1}
                    >
                      {file.name}
                    </Text>
                    <Text style={{ color: theme.colors.textTertiary, fontSize: 11 }}>
                      {formatBytes(file.sizeBytes)}
                    </Text>
                  </Pressable>
                ))}
              </View>
            ) : (
              visibleFiles.map((file) => (
                <Pressable
                  key={file.id}
                  onPress={() => openFileItem(file)}
                  onLongPress={() => setActionFile(file)}
                  style={[
                    styles.fileRow,
                    { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                  ]}
                >
                  <FileCategoryBadge name={file.name} mimeType={file.mimeType} />
                  <View style={{ flex: 1, gap: 2 }}>
                    <Text
                      style={[styles.fileName, { color: theme.colors.textPrimary }]}
                      numberOfLines={1}
                    >
                      {file.name}
                    </Text>
                    <Text style={{ color: theme.colors.textSecondary, fontSize: 12 }}>
                      {formatBytes(file.sizeBytes)}
                      {file.isPinnedOffline ? ' · Offline' : ''}
                      {file.updatedAt ? ` · ${formatShortDate(file.updatedAt)}` : ''}
                    </Text>
                  </View>
                  {file.isPinnedOffline ? (
                    <CheckCircleIcon color={theme.colors.success} size={16} filled />
                  ) : null}
                  {filter !== 'trash' ? (
                    <Pressable onPress={() => toggleStar(file).catch(() => {})} hitSlop={8}>
                      <StarIcon
                        color={file.isStarred ? '#F59E0B' : theme.colors.textTertiary}
                        size={18}
                        filled={file.isStarred}
                      />
                    </Pressable>
                  ) : null}
                  <Pressable onPress={() => setActionFile(file)} hitSlop={8}>
                    <MoreIcon color={theme.colors.textTertiary} size={18} />
                  </Pressable>
                </Pressable>
              ))
            )}
          </View>
        ) : null}
      </ScrollView>

      {/* Create / Upload Action Sheet */}
      <Modal
        visible={createMenuOpen}
        transparent
        animationType="fade"
        onRequestClose={() => setCreateMenuOpen(false)}
      >
        <Pressable
          style={[styles.sheetBackdrop, { backgroundColor: theme.colors.scrim }]}
          onPress={() => setCreateMenuOpen(false)}
        >
          <Pressable
            onPress={() => {}}
            style={[
              styles.actionSheet,
              {
                backgroundColor: theme.colors.surface,
                paddingBottom: Math.max(insets.bottom, 20),
              },
            ]}
          >
            <View style={styles.sheetHeaderRow}>
              <Text style={[styles.sheetTitle, { color: theme.colors.textPrimary, marginBottom: 0 }]}>
                Add to Drive
              </Text>
              <Pressable onPress={() => setCreateMenuOpen(false)} hitSlop={10} style={styles.modalCloseBtn}>
                <CloseIcon color={theme.colors.textSecondary} size={18} />
              </Pressable>
            </View>
            {[
              {
                label: 'New Note / Markdown Doc',
                onPress: () => {
                  setCreateMenuOpen(false);
                  setNoteTitle('');
                  setNoteBody('');
                  setNoteModalOpen(true);
                },
              },
              { label: 'Paste Clipboard to Drive', onPress: handlePasteClipboardNote },
              {
                label: 'Upload Files',
                onPress: () => {
                  setCreateMenuOpen(false);
                  uploadPickedFiles().catch(() => {});
                },
              },
              {
                label: 'Upload Folder',
                onPress: () => {
                  setCreateMenuOpen(false);
                  uploadPickedFolder().catch(() => {});
                },
              },
              {
                label: 'New Folder',
                onPress: () => {
                  setCreateMenuOpen(false);
                  setFolderNameDraft('');
                  setFolderModalOpen(true);
                },
              },
            ].map((item) => (
              <Pressable
                key={item.label}
                onPress={item.onPress}
                style={[styles.sheetItem, { borderTopColor: theme.colors.separator }]}
              >
                <Text style={{ color: theme.colors.textPrimary, fontSize: 16, fontWeight: '500' }}>
                  {item.label}
                </Text>
              </Pressable>
            ))}
          </Pressable>
        </Pressable>
      </Modal>

      {/* File Actions Sheet */}
      <Modal
        visible={Boolean(actionFile)}
        transparent
        animationType="fade"
        onRequestClose={() => setActionFile(null)}
      >
        <Pressable
          style={[styles.sheetBackdrop, { backgroundColor: theme.colors.scrim }]}
          onPress={() => setActionFile(null)}
        >
          {actionFile ? (
            <Pressable
              onPress={() => {}}
              style={[
                styles.actionSheet,
                {
                  backgroundColor: theme.colors.surface,
                  paddingBottom: Math.max(insets.bottom, 20),
                },
              ]}
            >
              <View style={styles.sheetHeaderRow}>
                <Text
                  style={[styles.sheetTitle, { color: theme.colors.textPrimary, flex: 1, marginBottom: 0 }]}
                  numberOfLines={1}
                >
                  {actionFile.name}
                </Text>
                <Pressable onPress={() => setActionFile(null)} hitSlop={10} style={styles.modalCloseBtn}>
                  <CloseIcon color={theme.colors.textSecondary} size={18} />
                </Pressable>
              </View>
              {filter === 'trash' ? (
                <>
                  <Pressable
                    onPress={() => {
                      const f = actionFile;
                      setActionFile(null);
                      restoreTrashedFile(f).catch(() => {});
                    }}
                    style={[styles.sheetItem, { borderTopColor: theme.colors.separator }]}
                  >
                    <Text style={{ color: theme.colors.accent, fontSize: 16, fontWeight: '600' }}>
                      Restore
                    </Text>
                  </Pressable>
                  <Pressable
                    onPress={() => {
                      const f = actionFile;
                      setActionFile(null);
                      trashOrDeleteFile(f, true).catch(() => {});
                    }}
                    style={[styles.sheetItem, { borderTopColor: theme.colors.separator }]}
                  >
                    <Text style={{ color: theme.colors.danger, fontSize: 16, fontWeight: '600' }}>
                      Delete Forever
                    </Text>
                  </Pressable>
                </>
              ) : (
                <>
                  <Pressable
                    onPress={() => {
                      const f = actionFile;
                      setActionFile(null);
                      openFileItem(f);
                    }}
                    style={[styles.sheetItem, { borderTopColor: theme.colors.separator }]}
                  >
                    <Text style={{ color: theme.colors.textPrimary, fontSize: 16 }}>Open</Text>
                  </Pressable>
                  <Pressable
                    onPress={() => {
                      const f = actionFile;
                      setActionFile(null);
                      if (f.isPinnedOffline) unpinOfflineFile(f).catch(() => {});
                      else pinOfflineFile(f).catch(() => {});
                    }}
                    style={[styles.sheetItem, { borderTopColor: theme.colors.separator }]}
                  >
                    <Text style={{ color: theme.colors.textPrimary, fontSize: 16 }}>
                      {actionFile.isPinnedOffline ? 'Remove Offline Copy' : 'Keep Offline'}
                    </Text>
                  </Pressable>
                  <Pressable
                    onPress={() => {
                      const f = actionFile;
                      setActionFile(null);
                      setRenameTarget(f);
                      setRenameDraft(f.name);
                    }}
                    style={[styles.sheetItem, { borderTopColor: theme.colors.separator }]}
                  >
                    <Text style={{ color: theme.colors.textPrimary, fontSize: 16 }}>Rename</Text>
                  </Pressable>
                  <Pressable
                    onPress={() => {
                      const f = actionFile;
                      setActionFile(null);
                      setShareTarget({ type: 'file', id: f.id, name: f.name });
                    }}
                    style={[styles.sheetItem, { borderTopColor: theme.colors.separator }]}
                  >
                    <Text style={{ color: theme.colors.textPrimary, fontSize: 16 }}>Share</Text>
                  </Pressable>
                  <Pressable
                    onPress={() => {
                      const f = actionFile;
                      setActionFile(null);
                      trashOrDeleteFile(f, false).catch(() => {});
                    }}
                    style={[styles.sheetItem, { borderTopColor: theme.colors.separator }]}
                  >
                    <Text style={{ color: theme.colors.danger, fontSize: 16, fontWeight: '600' }}>
                      Move to Trash
                    </Text>
                  </Pressable>
                </>
              )}
            </Pressable>
          ) : null}
        </Pressable>
      </Modal>

      {/* Movie Detail Sheet */}
      <Modal
        visible={Boolean(selectedMovie)}
        transparent
        animationType="fade"
        onRequestClose={() => setSelectedMovie(null)}
      >
        <Pressable
          style={[styles.sheetBackdrop, { backgroundColor: theme.colors.scrim }]}
          onPress={() => setSelectedMovie(null)}
        >
          {selectedMovie ? (
            <Pressable
              onPress={() => {}}
              style={[
                styles.actionSheet,
                {
                  backgroundColor: theme.colors.surface,
                  paddingBottom: Math.max(insets.bottom, 20),
                },
              ]}
            >
              <View style={styles.sheetHeaderRow}>
                <Text
                  style={[styles.sheetTitle, { color: theme.colors.textPrimary, flex: 1, marginBottom: 0 }]}
                  numberOfLines={1}
                >
                  {selectedMovie.cleanTitle}
                </Text>
                <Pressable onPress={() => setSelectedMovie(null)} hitSlop={10} style={styles.modalCloseBtn}>
                  <CloseIcon color={theme.colors.textSecondary} size={18} />
                </Pressable>
              </View>
              <Pressable
                onPress={() => openMoviePlayer(selectedMovie, false)}
                style={[styles.sheetItem, { borderTopColor: theme.colors.separator }]}
              >
                <Text style={{ color: theme.colors.accent, fontSize: 16, fontWeight: '700' }}>
                  {(selectedMovie.progress?.positionMs ?? 0) >= 5000
                    ? `Resume (${formatDurationMs(selectedMovie.progress?.positionMs ?? 0)})`
                    : 'Play Movie'}
                </Text>
              </Pressable>
              {(selectedMovie.progress?.positionMs ?? 0) >= 5000 ? (
                <Pressable
                  onPress={() => openMoviePlayer(selectedMovie, true)}
                  style={[styles.sheetItem, { borderTopColor: theme.colors.separator }]}
                >
                  <Text style={{ color: theme.colors.textPrimary, fontSize: 16 }}>
                    Play from Start
                  </Text>
                </Pressable>
              ) : null}
              <Pressable
                onPress={() => {
                  const m = selectedMovie;
                  setSelectedMovie(null);
                  openExternalApp(m.streamUrl, m.cleanTitle, `video/${m.ext || 'mp4'}`).catch(
                    () => {}
                  );
                }}
                style={[styles.sheetItem, { borderTopColor: theme.colors.separator }]}
              >
                <Text style={{ color: theme.colors.textPrimary, fontSize: 16 }}>
                  Open in VLC / External Player
                </Text>
              </Pressable>
            </Pressable>
          ) : null}
        </Pressable>
      </Modal>

      {/* New Note Modal */}
      <Modal
        visible={noteModalOpen}
        transparent
        animationType="slide"
        onRequestClose={() => setNoteModalOpen(false)}
      >
        <View style={[styles.sheetBackdrop, { backgroundColor: theme.colors.scrim }]}>
          <View
            style={[
              styles.dialogCard,
              { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
            ]}
          >
            <View style={styles.sheetHeaderRow}>
              <Text style={[styles.sheetTitle, { color: theme.colors.textPrimary, marginBottom: 0 }]}>New Note</Text>
              <Pressable onPress={() => setNoteModalOpen(false)} hitSlop={10} style={styles.modalCloseBtn}>
                <CloseIcon color={theme.colors.textSecondary} size={18} />
              </Pressable>
            </View>
            <TextInput
              value={noteTitle}
              onChangeText={setNoteTitle}
              placeholder="Filename (e.g. ideas.md)"
              placeholderTextColor={theme.colors.textTertiary}
              style={[
                styles.dialogInput,
                {
                  color: theme.colors.textPrimary,
                  backgroundColor: theme.colors.background,
                  borderColor: theme.colors.border,
                },
              ]}
            />
            <TextInput
              value={noteBody}
              onChangeText={setNoteBody}
              placeholder="Write your note..."
              placeholderTextColor={theme.colors.textTertiary}
              multiline
              textAlignVertical="top"
              style={[
                styles.dialogInput,
                {
                  height: 150,
                  paddingTop: 10,
                  color: theme.colors.textPrimary,
                  backgroundColor: theme.colors.background,
                  borderColor: theme.colors.border,
                },
              ]}
            />
            <View style={styles.dialogBtns}>
              <Pressable onPress={() => setNoteModalOpen(false)} style={styles.dialogBtn}>
                <Text style={{ color: theme.colors.textSecondary, fontWeight: '600' }}>Cancel</Text>
              </Pressable>
              <Pressable
                onPress={() => {
                  const title = noteTitle.trim() || `Note-${Date.now()}.md`;
                  setNoteModalOpen(false);
                  createTextNote(title, noteBody).catch(() => {});
                }}
                style={[styles.dialogPrimary, { backgroundColor: theme.colors.accent }]}
              >
                <Text style={{ color: '#FFFFFF', fontWeight: '700' }}>Save to Drive</Text>
              </Pressable>
            </View>
          </View>
        </View>
      </Modal>

      {/* New Folder Modal */}
      <Modal
        visible={folderModalOpen}
        transparent
        animationType="fade"
        onRequestClose={() => setFolderModalOpen(false)}
      >
        <View style={[styles.sheetBackdrop, { backgroundColor: theme.colors.scrim }]}>
          <View
            style={[
              styles.dialogCard,
              { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
            ]}
          >
            <View style={styles.sheetHeaderRow}>
              <Text style={[styles.sheetTitle, { color: theme.colors.textPrimary, marginBottom: 0 }]}>New Folder</Text>
              <Pressable onPress={() => setFolderModalOpen(false)} hitSlop={10} style={styles.modalCloseBtn}>
                <CloseIcon color={theme.colors.textSecondary} size={18} />
              </Pressable>
            </View>
            <TextInput
              value={folderNameDraft}
              onChangeText={setFolderNameDraft}
              placeholder="Folder name"
              placeholderTextColor={theme.colors.textTertiary}
              style={[
                styles.dialogInput,
                {
                  color: theme.colors.textPrimary,
                  backgroundColor: theme.colors.background,
                  borderColor: theme.colors.border,
                },
              ]}
            />
            <View style={styles.dialogBtns}>
              <Pressable onPress={() => setFolderModalOpen(false)} style={styles.dialogBtn}>
                <Text style={{ color: theme.colors.textSecondary, fontWeight: '600' }}>Cancel</Text>
              </Pressable>
              <Pressable
                onPress={() => {
                  const name = folderNameDraft.trim();
                  setFolderModalOpen(false);
                  if (name) createNewFolder(name).catch(() => {});
                }}
                style={[styles.dialogPrimary, { backgroundColor: theme.colors.accent }]}
              >
                <Text style={{ color: '#FFFFFF', fontWeight: '700' }}>Create</Text>
              </Pressable>
            </View>
          </View>
        </View>
      </Modal>

      {/* Rename Modal */}
      <Modal
        visible={Boolean(renameTarget)}
        transparent
        animationType="fade"
        onRequestClose={() => setRenameTarget(null)}
      >
        <View style={[styles.sheetBackdrop, { backgroundColor: theme.colors.scrim }]}>
          <View
            style={[
              styles.dialogCard,
              { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
            ]}
          >
            <View style={styles.sheetHeaderRow}>
              <Text style={[styles.sheetTitle, { color: theme.colors.textPrimary, marginBottom: 0 }]}>Rename File</Text>
              <Pressable onPress={() => setRenameTarget(null)} hitSlop={10} style={styles.modalCloseBtn}>
                <CloseIcon color={theme.colors.textSecondary} size={18} />
              </Pressable>
            </View>
            <TextInput
              value={renameDraft}
              onChangeText={setRenameDraft}
              style={[
                styles.dialogInput,
                {
                  color: theme.colors.textPrimary,
                  backgroundColor: theme.colors.background,
                  borderColor: theme.colors.border,
                },
              ]}
            />
            <View style={styles.dialogBtns}>
              <Pressable onPress={() => setRenameTarget(null)} style={styles.dialogBtn}>
                <Text style={{ color: theme.colors.textSecondary, fontWeight: '600' }}>Cancel</Text>
              </Pressable>
              <Pressable
                onPress={() => {
                  const target = renameTarget;
                  const next = renameDraft.trim();
                  setRenameTarget(null);
                  if (target && next) renameFile(target, next).catch(() => {});
                }}
                style={[styles.dialogPrimary, { backgroundColor: theme.colors.accent }]}
              >
                <Text style={{ color: '#FFFFFF', fontWeight: '700' }}>Rename</Text>
              </Pressable>
            </View>
          </View>
        </View>
      </Modal>

      {/* Share Modal */}
      <Modal
        visible={Boolean(shareTarget)}
        transparent
        animationType="fade"
        onRequestClose={() => setShareTarget(null)}
      >
        <View style={[styles.sheetBackdrop, { backgroundColor: theme.colors.scrim }]}>
          <View
            style={[
              styles.dialogCard,
              { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
            ]}
          >
            <View style={styles.sheetHeaderRow}>
              <Text style={[styles.sheetTitle, { color: theme.colors.textPrimary, flex: 1, marginBottom: 0 }]} numberOfLines={1}>
                Share {shareTarget?.name}
              </Text>
              <Pressable onPress={() => setShareTarget(null)} hitSlop={10} style={styles.modalCloseBtn}>
                <CloseIcon color={theme.colors.textSecondary} size={18} />
              </Pressable>
            </View>
            <TextInput
              value={shareRecipient}
              onChangeText={setShareRecipient}
              placeholder="Recipient username"
              placeholderTextColor={theme.colors.textTertiary}
              autoCapitalize="none"
              style={[
                styles.dialogInput,
                {
                  color: theme.colors.textPrimary,
                  backgroundColor: theme.colors.background,
                  borderColor: theme.colors.border,
                },
              ]}
            />
            <View style={{ flexDirection: 'row', gap: 8 }}>
              {(['read', 'write'] as const).map((p) => (
                <Pressable
                  key={p}
                  onPress={() => setSharePerm(p)}
                  style={[
                    styles.filterPill,
                    {
                      backgroundColor:
                        sharePerm === p ? theme.colors.accent : theme.colors.surfaceSubtle,
                      borderColor: 'transparent',
                    },
                  ]}
                >
                  <Text
                    style={{
                      color: sharePerm === p ? '#FFFFFF' : theme.colors.textPrimary,
                      fontWeight: '600',
                      fontSize: 12,
                    }}
                  >
                    {p === 'read' ? 'Read Only' : 'Editor'}
                  </Text>
                </Pressable>
              ))}
            </View>
            <View style={styles.dialogBtns}>
              <Pressable onPress={() => setShareTarget(null)} style={styles.dialogBtn}>
                <Text style={{ color: theme.colors.textSecondary, fontWeight: '600' }}>Cancel</Text>
              </Pressable>
              <Pressable
                onPress={() => {
                  const target = shareTarget;
                  const rec = shareRecipient.trim();
                  setShareTarget(null);
                  setShareRecipient('');
                  if (target && rec) {
                    shareItem(target.type, target.id, rec, sharePerm).then((r) => {
                      if (!r.ok) showAppAlert('Share Failed', r.error ?? 'Unable to share');
                    });
                  }
                }}
                style={[styles.dialogPrimary, { backgroundColor: theme.colors.accent }]}
              >
                <Text style={{ color: '#FFFFFF', fontWeight: '700' }}>Share</Text>
              </Pressable>
            </View>
          </View>
        </View>
      </Modal>

      <ConnectModal visible={connectOpen} onClose={() => setConnectOpen(false)} />
      <ServerAccountModal
        visible={accountOpen}
        onClose={() => setAccountOpen(false)}
        onOpenConnect={() => setConnectOpen(true)}
      />
      <TransfersModal visible={transfersOpen} onClose={() => setTransfersOpen(false)} />
    </View>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1 },
  centerScreen: { flex: 1, justifyContent: 'center', alignItems: 'center' },
  topBar: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
    paddingHorizontal: 16,
    paddingVertical: 10,
  },
  profilePill: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 7,
    paddingHorizontal: 10,
    paddingVertical: 5,
    borderRadius: 999,
    borderWidth: 1,
    maxWidth: 185,
  },
  avatarCircle: {
    width: 24,
    height: 24,
    borderRadius: 12,
    justifyContent: 'center',
    alignItems: 'center',
  },
  avatarText: { fontSize: 12, fontWeight: '700' },
  dot: { width: 8, height: 8, borderRadius: 4 },
  serverPillText: { fontSize: 13, fontWeight: '600', maxWidth: 110 },
  topActions: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  iconCircle: {
    width: 38,
    height: 38,
    borderRadius: 19,
    justifyContent: 'center',
    alignItems: 'center',
    position: 'relative',
  },
  badgeDot: {
    position: 'absolute',
    top: 7,
    right: 7,
    width: 7,
    height: 7,
    borderRadius: 4,
  },
  plusCircle: {
    width: 38,
    height: 38,
    borderRadius: 19,
    justifyContent: 'center',
    alignItems: 'center',
  },
  scrollBody: { paddingHorizontal: 16, gap: 12 },
  largeTitle: {
    fontSize: 32,
    fontWeight: '700',
    letterSpacing: -0.6,
    marginTop: 2,
  },
  searchBox: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 14,
    borderWidth: 1,
    paddingHorizontal: 12,
    height: 44,
    gap: 8,
  },
  searchInput: { flex: 1, fontSize: 15 },
  filterStrip: { gap: 8, paddingVertical: 2 },
  filterPill: {
    paddingHorizontal: 14,
    paddingVertical: 7,
    borderRadius: 999,
    borderWidth: 1,
  },
  sharePrompt: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    padding: 12,
    borderRadius: 14,
    borderWidth: 1,
  },
  crumbsRow: { flexDirection: 'row', alignItems: 'center', paddingVertical: 2 },
  crumbItem: { flexDirection: 'row', alignItems: 'center', marginRight: 6 },
  sectionBlock: { gap: 10 },
  sectionLabel: {
    fontSize: 12,
    fontWeight: '700',
    textTransform: 'uppercase',
    letterSpacing: 0.6,
  },
  folderGrid: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: 10,
  },
  folderCard: {
    width: '48.5%',
    borderRadius: 16,
    borderWidth: 1,
    padding: 14,
    gap: 6,
  },
  folderName: { fontSize: 14, fontWeight: '600' },
  fileRow: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 16,
    borderWidth: 1,
    padding: 12,
    gap: 12,
  },
  fileIconBox: {
    width: 40,
    height: 40,
    borderRadius: 11,
    justifyContent: 'center',
    alignItems: 'center',
  },
  fileName: { fontSize: 14, fontWeight: '600' },
  rowBetween: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center' },
  cwCard: {
    width: 210,
    borderRadius: 16,
    borderWidth: 1,
    overflow: 'hidden',
  },
  cwThumb: { width: '100%', height: 112, backgroundColor: '#1E293B' },
  cwBody: { padding: 10, gap: 6 },
  cwBarBg: { height: 4, borderRadius: 2, overflow: 'hidden' },
  cwBarFill: { height: '100%' },
  movieRow: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 16,
    borderWidth: 1,
    padding: 10,
    gap: 12,
  },
  moviePoster: {
    width: 66,
    height: 92,
    borderRadius: 10,
    backgroundColor: '#1E293B',
  },
  movieTitle: { fontSize: 15, fontWeight: '700' },
  badgeWrap: { flexDirection: 'row', flexWrap: 'wrap', gap: 5, marginTop: 2 },
  codecBadge: { paddingHorizontal: 7, paddingVertical: 2, borderRadius: 6 },
  playCircle: {
    width: 38,
    height: 38,
    borderRadius: 19,
    justifyContent: 'center',
    alignItems: 'center',
  },
  emptyCard: {
    borderRadius: 22,
    borderWidth: 1,
    padding: 28,
    alignItems: 'center',
    gap: 10,
    marginTop: 8,
  },
  emptyTitle: { fontSize: 17, fontWeight: '700', textAlign: 'center' },
  emptySub: { fontSize: 13, textAlign: 'center', lineHeight: 19 },
  connectCta: {
    marginTop: 6,
    paddingHorizontal: 22,
    paddingVertical: 12,
    borderRadius: 999,
  },
  sheetBackdrop: { flex: 1, justifyContent: 'flex-end' },
  actionSheet: {
    borderTopLeftRadius: 24,
    borderTopRightRadius: 24,
    paddingHorizontal: 20,
    paddingTop: 18,
  },
  sheetHeaderRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    marginBottom: 12,
    gap: 8,
  },
  modalCloseBtn: {
    width: 30,
    height: 30,
    borderRadius: 15,
    justifyContent: 'center',
    alignItems: 'center',
  },
  sheetTitle: { fontSize: 17, fontWeight: '700', marginBottom: 12 },
  sheetItem: {
    paddingVertical: 15,
    borderTopWidth: 1,
  },
  dialogCard: {
    margin: 20,
    marginBottom: 'auto',
    marginTop: 'auto',
    borderRadius: 22,
    borderWidth: 1,
    padding: 18,
    gap: 12,
  },
  dialogInput: {
    minHeight: 44,
    borderRadius: 12,
    borderWidth: 1,
    paddingHorizontal: 12,
    fontSize: 14,
  },
  dialogBtns: { flexDirection: 'row', justifyContent: 'flex-end', gap: 10, marginTop: 4 },
  dialogBtn: { paddingHorizontal: 14, paddingVertical: 10 },
  dialogPrimary: { paddingHorizontal: 18, paddingVertical: 10, borderRadius: 999 },
});
