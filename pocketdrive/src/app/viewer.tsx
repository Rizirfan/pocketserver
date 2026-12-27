import React, { useEffect, useMemo, useState } from 'react';
import {
  ActivityIndicator,
  Image,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { router, useLocalSearchParams } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { showAppAlert } from '@/components/AppAlert';
import {
  BackIcon,
  DownloadIcon,
  EditIcon,
  ShareIcon,
} from '@/components/Icons';
import {
  extractZipEntryText,
  getPdfInfo,
  openExternalApp,
  PocketDriveZoomImageView,
  readLocalTextFile,
  readZipEntries,
  renderPdfPage,
  saveToDownloads,
  shareLocalFile,
  type ZipEntryInfo,
} from '@/native/pocketDriveNative';
import { buildFileDownloadUrl, downloadDriveFileToLocal } from '@/services/driveApi';
import { useDrive } from '@/store/driveStore';
import { useAppTheme } from '@/theme/ThemeProvider';
import type { DriveFile } from '@/types/drive';
import {
  classifyFile,
  formatBytes,
  isEditableText,
  parseCsvRows,
} from '@/utils/format';

export default function UniversalViewerScreen() {
  const params = useLocalSearchParams<{
    fileId?: string;
    name?: string;
    mimeType?: string;
    sizeBytes?: string;
    folderId?: string;
    localPath?: string;
  }>();
  const { theme } = useAppTheme();
  const insets = useSafeAreaInsets();
  const { files, server, token, saveEditedTextFile } = useDrive();

  const file: DriveFile | undefined = useMemo(() => {
    const matched = files.find((f) => f.id === params.fileId);
    if (matched) return matched;
    if (params.fileId && params.name) {
      return {
        id: params.fileId,
        name: params.name,
        mimeType: params.mimeType ?? 'application/octet-stream',
        sizeBytes: Number(params.sizeBytes ?? 0) || 0,
        folderId: params.folderId ?? null,
        localPath: params.localPath ?? null,
        isStarred: false,
        updatedAt: '',
      };
    }
    return undefined;
  }, [files, params.fileId, params.folderId, params.localPath, params.mimeType, params.name, params.sizeBytes]);

  const category = file ? classifyFile(file.name, file.mimeType) : 'other';
  const editable = file ? isEditableText(file.name, file.mimeType) : false;

  const [localPath, setLocalPath] = useState<string | null>(file?.localPath ?? null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Text / JSON / CSV state
  const [textContent, setTextContent] = useState('');
  const [editing, setEditing] = useState(false);
  const [draftText, setDraftText] = useState('');
  const [saving, setSaving] = useState(false);
  const [prettyJson, setPrettyJson] = useState(true);

  // PDF state
  const [pdfPageCount, setPdfPageCount] = useState(0);
  const [pdfPage, setPdfPage] = useState(0);
  const [pdfImageUri, setPdfImageUri] = useState<string | null>(null);

  // ZIP state
  const [zipEntries, setZipEntries] = useState<ZipEntryInfo[]>([]);
  const [zipPreview, setZipPreview] = useState<{ name: string; text: string } | null>(null);

  useEffect(() => {
    if (!file) return;
    if (category === 'image') return; // Image streams directly in PocketDriveZoomImageView
    if (file.localPath) {
      setLocalPath(file.localPath);
      return;
    }
    if (!server) return;

    let cancelled = false;
    setLoading(true);
    setError(null);
    downloadDriveFileToLocal(server, token, file, false)
      .then((res) => {
        if (cancelled) return;
        if (res.ok && res.outputPath) {
          setLocalPath(res.outputPath);
        } else {
          setError(res.error ?? 'Unable to load file');
        }
      })
      .catch((e) => {
        if (!cancelled) setError(e instanceof Error ? e.message : 'Unable to load file');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [category, file, server, token]);

  useEffect(() => {
    if (!localPath || !file) return;
    if (category === 'text' || category === 'json' || category === 'csv') {
      readLocalTextFile(localPath)
        .then((res) => {
          if (res.ok && res.text !== undefined) {
            setTextContent(res.text);
            setDraftText(res.text);
          } else {
            setError(res.error ?? 'Unable to read text');
          }
        })
        .catch(() => setError('Unable to read text'));
    } else if (category === 'pdf') {
      getPdfInfo(localPath)
        .then((info) => {
          if (info.ok && info.pageCount) {
            setPdfPageCount(info.pageCount);
            setPdfPage(0);
          } else {
            setError(info.error ?? 'Invalid PDF');
          }
        })
        .catch(() => setError('Invalid PDF'));
    } else if (category === 'zip') {
      readZipEntries(localPath)
        .then((res) => {
          if (res.ok && res.entries) setZipEntries(res.entries);
          else setError(res.error ?? 'Unable to inspect archive');
        })
        .catch(() => setError('Unable to inspect archive'));
    }
  }, [category, file, localPath]);

  useEffect(() => {
    if (category !== 'pdf' || !localPath || pdfPageCount <= 0) return;
    let active = true;
    renderPdfPage(localPath, pdfPage, 1400)
      .then((uri) => {
        if (active) setPdfImageUri(uri);
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, [category, localPath, pdfPage, pdfPageCount]);

  const formattedJson = useMemo(() => {
    if (category !== 'json' || !prettyJson) return textContent;
    try {
      return JSON.stringify(JSON.parse(textContent), null, 2);
    } catch {
      return textContent;
    }
  }, [category, prettyJson, textContent]);

  const csvRows = useMemo(() => {
    if (category !== 'csv') return [];
    return parseCsvRows(textContent);
  }, [category, textContent]);

  if (!file) {
    return (
      <View style={[styles.center, { backgroundColor: theme.colors.background }]}>
        <Text style={{ color: theme.colors.textSecondary }}>File not found</Text>
        <Pressable onPress={() => router.back()} style={{ marginTop: 12 }}>
          <Text style={{ color: theme.colors.accent, fontWeight: '600' }}>Go Back</Text>
        </Pressable>
      </View>
    );
  }

  const handleSaveEdit = async () => {
    setSaving(true);
    const ok = await saveEditedTextFile(file, draftText);
    setSaving(false);
    if (ok) {
      setTextContent(draftText);
      setEditing(false);
      showAppAlert('Saved', `"${file.name}" uploaded to your Drive.`);
    } else {
      showAppAlert('Save Failed', 'Could not upload changes to the server.');
    }
  };

  const handleExportDownloads = async () => {
    if (!localPath) return;
    const ok = await saveToDownloads(localPath, file.name, file.mimeType);
    showAppAlert(
      ok ? 'Saved to Downloads' : 'Save Failed',
      ok ? `Saved to Downloads/PockDrive/${file.name}` : 'Unable to save file.'
    );
  };

  const imageUri =
    category === 'image'
      ? file.localPath
        ? `file://${file.localPath}`
        : server
          ? buildFileDownloadUrl(server.endpoint, file.id, true)
          : ''
      : '';

  return (
    <View
      style={[
        styles.root,
        {
          backgroundColor: category === 'image' ? '#000000' : theme.colors.background,
          paddingTop: insets.top,
          paddingBottom: insets.bottom,
        },
      ]}
    >
      {/* Apple-style Viewer Header */}
      <View
        style={[
          styles.header,
          {
            backgroundColor: category === 'image' ? 'rgba(0,0,0,0.72)' : theme.colors.surface,
            borderBottomColor: category === 'image' ? 'transparent' : theme.colors.separator,
          },
        ]}
      >
        <Pressable onPress={() => router.back()} style={styles.iconBtn} hitSlop={10}>
          <BackIcon
            color={category === 'image' ? '#FFFFFF' : theme.colors.textPrimary}
            size={22}
          />
        </Pressable>
        <View style={styles.headerMeta}>
          <Text
            style={[
              styles.headerTitle,
              { color: category === 'image' ? '#FFFFFF' : theme.colors.textPrimary },
            ]}
            numberOfLines={1}
          >
            {file.name}
          </Text>
          <Text
            style={{
              fontSize: 11,
              color: category === 'image' ? '#CBD5E1' : theme.colors.textSecondary,
            }}
          >
            {formatBytes(file.sizeBytes)} · {category.toUpperCase()}
          </Text>
        </View>

        {editable && !loading && !error ? (
          editing ? (
            <Pressable
              onPress={handleSaveEdit}
              disabled={saving}
              style={[styles.savePill, { backgroundColor: theme.colors.accent }]}
            >
              <Text style={{ color: '#FFFFFF', fontWeight: '700', fontSize: 12 }}>
                {saving ? 'Saving…' : 'Save'}
              </Text>
            </Pressable>
          ) : (
            <Pressable onPress={() => setEditing(true)} style={styles.iconBtn} hitSlop={10}>
              <EditIcon color={theme.colors.accent} size={20} />
            </Pressable>
          )
        ) : null}

        {localPath ? (
          <>
            <Pressable onPress={handleExportDownloads} style={styles.iconBtn} hitSlop={10}>
              <DownloadIcon
                color={category === 'image' ? '#FFFFFF' : theme.colors.textPrimary}
                size={20}
              />
            </Pressable>
            <Pressable
              onPress={() => shareLocalFile(localPath, file.mimeType).catch(() => {})}
              style={styles.iconBtn}
              hitSlop={10}
            >
              <ShareIcon
                color={category === 'image' ? '#FFFFFF' : theme.colors.textPrimary}
                size={20}
              />
            </Pressable>
          </>
        ) : null}
      </View>

      {/* Content Body */}
      {category === 'image' ? (
        <PocketDriveZoomImageView
          uri={imageUri}
          authToken={token ?? ''}
          style={{ flex: 1 }}
        />
      ) : loading ? (
        <View style={styles.center}>
          <ActivityIndicator size="large" color={theme.colors.accent} />
          <Text style={{ color: theme.colors.textSecondary, marginTop: 12 }}>
            Loading preview…
          </Text>
        </View>
      ) : error ? (
        <View style={styles.center}>
          <Text style={{ color: theme.colors.danger, fontSize: 14, textAlign: 'center' }}>
            {error}
          </Text>
        </View>
      ) : editing ? (
        <TextInput
          value={draftText}
          onChangeText={setDraftText}
          multiline
          textAlignVertical="top"
          style={[
            styles.editorInput,
            { color: theme.colors.textPrimary, backgroundColor: theme.colors.surface },
          ]}
        />
      ) : category === 'csv' ? (
        <ScrollView horizontal style={{ flex: 1 }}>
          <ScrollView contentContainerStyle={styles.tableWrap}>
            {csvRows.map((row, rIdx) => (
              <View
                key={rIdx}
                style={[
                  styles.tableRow,
                  {
                    backgroundColor:
                      rIdx === 0 ? theme.colors.surfaceSubtle : theme.colors.surface,
                    borderBottomColor: theme.colors.separator,
                  },
                ]}
              >
                {row.map((cell, cIdx) => (
                  <Text
                    key={cIdx}
                    style={[
                      styles.tableCell,
                      {
                        color: theme.colors.textPrimary,
                        fontWeight: rIdx === 0 ? '700' : '400',
                      },
                    ]}
                    numberOfLines={2}
                  >
                    {cell}
                  </Text>
                ))}
              </View>
            ))}
          </ScrollView>
        </ScrollView>
      ) : category === 'text' || category === 'json' ? (
        <View style={{ flex: 1 }}>
          {category === 'json' ? (
            <View style={[styles.subBar, { borderBottomColor: theme.colors.separator }]}>
              <Pressable
                onPress={() => setPrettyJson((v) => !v)}
                style={[styles.subPill, { backgroundColor: theme.colors.accentSubtle }]}
              >
                <Text style={{ color: theme.colors.accent, fontSize: 12, fontWeight: '600' }}>
                  {prettyJson ? 'Pretty JSON' : 'Raw Text'}
                </Text>
              </Pressable>
            </View>
          ) : null}
          <ScrollView contentContainerStyle={styles.textScroll}>
            <Text selectable style={[styles.monoText, { color: theme.colors.textPrimary }]}>
              {formattedJson || '(Empty file)'}
            </Text>
          </ScrollView>
        </View>
      ) : category === 'pdf' ? (
        <View style={{ flex: 1 }}>
          {pdfImageUri ? (
            <PocketDriveZoomImageView uri={pdfImageUri} style={{ flex: 1 }} />
          ) : (
            <View style={styles.center}>
              <ActivityIndicator color={theme.colors.accent} />
            </View>
          )}
          <View
            style={[
              styles.pdfBar,
              { backgroundColor: theme.colors.surface, borderTopColor: theme.colors.separator },
            ]}
          >
            <Pressable
              disabled={pdfPage <= 0}
              onPress={() => setPdfPage((p) => Math.max(0, p - 1))}
              style={[styles.pdfBtn, { opacity: pdfPage <= 0 ? 0.4 : 1 }]}
            >
              <Text style={{ color: theme.colors.accent, fontWeight: '700' }}>Prev</Text>
            </Pressable>
            <Text style={{ color: theme.colors.textPrimary, fontWeight: '600' }}>
              Page {pdfPage + 1} / {Math.max(1, pdfPageCount)}
            </Text>
            <Pressable
              disabled={pdfPage >= pdfPageCount - 1}
              onPress={() => setPdfPage((p) => Math.min(pdfPageCount - 1, p + 1))}
              style={[styles.pdfBtn, { opacity: pdfPage >= pdfPageCount - 1 ? 0.4 : 1 }]}
            >
              <Text style={{ color: theme.colors.accent, fontWeight: '700' }}>Next</Text>
            </Pressable>
          </View>
        </View>
      ) : category === 'zip' ? (
        <View style={{ flex: 1 }}>
          {zipPreview ? (
            <View style={{ flex: 1 }}>
              <View style={[styles.subBar, { borderBottomColor: theme.colors.separator }]}>
                <Pressable onPress={() => setZipPreview(null)}>
                  <Text style={{ color: theme.colors.accent, fontWeight: '700', fontSize: 13 }}>
                    ← Back to Archive
                  </Text>
                </Pressable>
                <Text
                  style={{ color: theme.colors.textPrimary, fontWeight: '600', flex: 1 }}
                  numberOfLines={1}
                >
                  {zipPreview.name}
                </Text>
              </View>
              <ScrollView contentContainerStyle={styles.textScroll}>
                <Text selectable style={[styles.monoText, { color: theme.colors.textPrimary }]}>
                  {zipPreview.text}
                </Text>
              </ScrollView>
            </View>
          ) : (
            <ScrollView contentContainerStyle={styles.zipList}>
              {zipEntries.map((entry) => (
                <Pressable
                  key={entry.name}
                  onPress={() => {
                    if (entry.isDirectory || !localPath) return;
                    extractZipEntryText(localPath, entry.name)
                      .then((res) => {
                        if (res.ok && res.text !== undefined) {
                          setZipPreview({ name: entry.name, text: res.text });
                        }
                      })
                      .catch(() => {});
                  }}
                  style={[
                    styles.zipRow,
                    { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                  ]}
                >
                  <Text
                    style={{ color: theme.colors.textPrimary, fontWeight: '600', fontSize: 13 }}
                    numberOfLines={1}
                  >
                    {entry.isDirectory ? `📁 ${entry.name}` : entry.name}
                  </Text>
                  {!entry.isDirectory ? (
                    <Text style={{ color: theme.colors.textSecondary, fontSize: 11 }}>
                      {formatBytes(entry.size)}
                    </Text>
                  ) : null}
                </Pressable>
              ))}
            </ScrollView>
          )}
        </View>
      ) : (
        <View style={styles.center}>
          <Text style={[styles.otherTitle, { color: theme.colors.textPrimary }]}>
            {file.name}
          </Text>
          <Text style={{ color: theme.colors.textSecondary, fontSize: 13, marginBottom: 16 }}>
            {file.mimeType} · {formatBytes(file.sizeBytes)}
          </Text>
          {localPath ? (
            <Pressable
              onPress={() => openExternalApp(localPath, file.name, file.mimeType).catch(() => {})}
              style={[styles.openExtBtn, { backgroundColor: theme.colors.accent }]}
            >
              <Text style={{ color: '#FFFFFF', fontWeight: '700', fontSize: 14 }}>
                Open with External App
              </Text>
            </Pressable>
          ) : null}
        </View>
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1 },
  center: { flex: 1, justifyContent: 'center', alignItems: 'center', padding: 24 },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 10,
    paddingVertical: 10,
    borderBottomWidth: 1,
    gap: 6,
  },
  iconBtn: {
    width: 40,
    height: 40,
    borderRadius: 20,
    justifyContent: 'center',
    alignItems: 'center',
  },
  headerMeta: { flex: 1 },
  headerTitle: { fontSize: 15, fontWeight: '700' },
  savePill: {
    paddingHorizontal: 14,
    paddingVertical: 7,
    borderRadius: 999,
  },
  editorInput: {
    flex: 1,
    padding: 16,
    fontSize: 14,
    lineHeight: 21,
    fontFamily: 'monospace',
  },
  subBar: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 16,
    paddingVertical: 10,
    borderBottomWidth: 1,
    gap: 12,
  },
  subPill: {
    paddingHorizontal: 12,
    paddingVertical: 6,
    borderRadius: 999,
  },
  textScroll: { padding: 16, paddingBottom: 90 },
  monoText: { fontSize: 13, lineHeight: 20, fontFamily: 'monospace' },
  tableWrap: { padding: 12, paddingBottom: 90 },
  tableRow: { flexDirection: 'row', borderBottomWidth: 1 },
  tableCell: { width: 140, padding: 10, fontSize: 12 },
  pdfBar: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
    paddingHorizontal: 20,
    paddingVertical: 12,
    borderTopWidth: 1,
  },
  pdfBtn: { paddingHorizontal: 12, paddingVertical: 6 },
  zipList: { padding: 16, gap: 8, paddingBottom: 90 },
  zipRow: {
    borderRadius: 12,
    borderWidth: 1,
    padding: 12,
    gap: 3,
  },
  otherTitle: { fontSize: 17, fontWeight: '700', marginBottom: 6, textAlign: 'center' },
  openExtBtn: {
    paddingHorizontal: 20,
    paddingVertical: 12,
    borderRadius: 999,
  },
});
