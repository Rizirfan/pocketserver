import React from 'react';
import {
  Platform,
  type NativeSyntheticEvent,
  type StyleProp,
  type ViewStyle,
} from 'react-native';
import {
  EventEmitter,
  requireNativeViewManager,
  requireOptionalNativeModule,
} from 'expo-modules-core';

export interface PickedDocument {
  contentUri: string;
  filename: string;
  mimeType: string;
  sizeBytes: number;
  relativePath?: string;
}

export interface PickedFolderTree {
  treeUri: string;
  files: PickedDocument[];
}

export interface DiscoveredServer {
  url: string;
  host: string;
  port: number;
  serverId?: string | null;
}

export interface AudioStatusEvent {
  active: boolean;
  title?: string;
  uri?: string;
  isPlaying: boolean;
  positionMs: number;
  durationMs: number;
  isBuffering?: boolean;
  ended?: boolean;
  error?: string | null;
}

export interface VideoStatusEvent {
  isPlaying: boolean;
  positionMs: number;
  durationMs: number;
  isBuffering?: boolean;
  ended?: boolean;
  error?: string | null;
}

export interface ZipEntryInfo {
  name: string;
  isDirectory: boolean;
  size: number;
  compressedSize: number;
}

export interface MovieProgressRow {
  movieName: string;
  positionMs: number;
  durationMs: number;
  updatedAtMs: number;
}

export interface ParsedMovieMetadata {
  name: string;
  cleanTitle: string;
  year?: number | null;
  language?: string | null;
  badges: string[];
}

interface NativeModuleShape {
  initRustCoreAsync(): Promise<boolean>;
  saveMovieProgressAsync(movieName: string, posMs: number, durMs: number): Promise<string>;
  listMovieProgressAsync(): Promise<string>;
  parseMovieMetadataBatchAsync(itemsJson: string): Promise<string>;
  upsertFolderContentsAsync(payloadJson: string): Promise<string>;
  listCachedFilesAsync(folderId: string, offlineOnly: boolean): Promise<string>;
  setFileOfflineStateAsync(fileId: string, pinned: boolean, localPath: string): Promise<string>;
  upsertTransferAsync(transferJson: string): Promise<string>;
  listTransfersAsync(): Promise<string>;
  clearFinishedTransfersAsync(): Promise<string>;
  saveServerConnectionAsync(connJson: string): Promise<string>;
  downloadFileVerifiedAsync(
    downloadUrl: string,
    token: string,
    fingerprint: string,
    filename: string,
    expectedSha256: string,
    isOfflinePin: boolean
  ): Promise<string>;
  discoverServerAsync(timeoutMs: number): Promise<DiscoveredServer | null>;
  setSecureSecretAsync(key: string, value: string): Promise<boolean>;
  getSecureSecretAsync(key: string): Promise<string | null>;
  removeSecureSecretAsync(key: string): Promise<boolean>;
  playAudioAsync(uri: string, title: string, token: string): Promise<boolean>;
  setAudioPausedAsync(paused: boolean): Promise<boolean>;
  seekAudioAsync(posMs: number): Promise<boolean>;
  setAudioSpeedAsync(speed: number): Promise<boolean>;
  stopAudioAsync(): Promise<boolean>;
  pickDocumentsAsync(): Promise<PickedDocument[]>;
  pickFolderTreeAsync(): Promise<PickedFolderTree | null>;
  getPendingSharedIntentAsync(): Promise<{ text?: string | null; items: PickedDocument[] } | null>;
  uploadFileNativeAsync(
    uploadUrl: string,
    token: string,
    contentUri: string,
    filename: string,
    mimeType: string,
    folderId: string
  ): Promise<string>;
  uploadTextContentAsync(
    uploadUrl: string,
    token: string,
    filename: string,
    mimeType: string,
    textContent: string,
    folderId: string
  ): Promise<string>;
  readLocalTextAsync(localPath: string, maxBytes: number): Promise<string>;
  getPdfInfoAsync(localPath: string): Promise<string>;
  renderPdfPageAsync(localPath: string, pageIndex: number, targetWidth: number): Promise<string | null>;
  readZipEntriesAsync(localPath: string): Promise<string>;
  extractZipEntryTextAsync(localPath: string, entryName: string): Promise<string>;
  saveToDownloadsAsync(localPath: string, filename: string, mimeType: string): Promise<boolean>;
  openExternalAsync(urlOrPath: string, title: string, mimeType: string): Promise<boolean>;
  shareLocalFileAsync(localPath: string, mimeType: string): Promise<boolean>;
  getClipboardTextAsync(): Promise<string>;
  setClipboardTextAsync(text: string): Promise<boolean>;
  requestCameraPermissionAsync(): Promise<boolean>;
  setFullscreenLandscapeAsync(enabled: boolean): Promise<boolean>;
  setImmersiveBarsAsync(hide: boolean): Promise<boolean>;
}

let cachedModule: NativeModuleShape | null | undefined;
function getNative(): NativeModuleShape | null {
  if (Platform.OS !== 'android') return null;
  if (cachedModule !== undefined) return cachedModule;
  cachedModule = requireOptionalNativeModule<NativeModuleShape>('PocketDriveNative');
  return cachedModule;
}

const nativeEmitter = (() => {
  const mod = getNative();
  if (!mod) return null;
  try {
    return new EventEmitter(mod as never);
  } catch {
    return null;
  }
})();

export function subscribeAudioStatus(listener: (ev: AudioStatusEvent) => void): () => void {
  if (!nativeEmitter) return () => {};
  const sub = (nativeEmitter as unknown as { addListener: (e: string, cb: (d: AudioStatusEvent) => void) => { remove: () => void } })
    .addListener('onAudioStatus', listener);
  return () => sub.remove();
}

function parseRustEnvelope<T>(raw: string, fallback: T): T {
  try {
    const parsed = JSON.parse(raw) as { ok?: boolean; data?: T };
    return parsed.ok && parsed.data !== undefined ? parsed.data : fallback;
  } catch {
    return fallback;
  }
}

export async function initRustCore(): Promise<boolean> {
  const mod = getNative();
  return mod ? mod.initRustCoreAsync() : false;
}

export async function saveMovieProgressRust(
  movieName: string,
  posMs: number,
  durMs: number
): Promise<void> {
  const mod = getNative();
  if (!mod) return;
  await mod.saveMovieProgressAsync(movieName, Math.round(posMs), Math.round(durMs));
}

export async function listMovieProgressRust(): Promise<MovieProgressRow[]> {
  const mod = getNative();
  if (!mod) return [];
  const raw = await mod.listMovieProgressAsync();
  return parseRustEnvelope<MovieProgressRow[]>(raw, []);
}

export async function parseMovieMetadataRust(
  items: { name: string; title?: string; ext?: string }[]
): Promise<ParsedMovieMetadata[]> {
  const mod = getNative();
  if (!mod) return [];
  const raw = await mod.parseMovieMetadataBatchAsync(JSON.stringify(items));
  return parseRustEnvelope<ParsedMovieMetadata[]>(raw, []);
}

export async function upsertFolderContentsRust(payload: unknown): Promise<void> {
  const mod = getNative();
  if (!mod) return;
  await mod.upsertFolderContentsAsync(JSON.stringify(payload));
}

export async function listCachedFilesRust<T = unknown>(
  folderId: string | null,
  offlineOnly: boolean
): Promise<T[]> {
  const mod = getNative();
  if (!mod) return [];
  const raw = await mod.listCachedFilesAsync(folderId ?? '', offlineOnly);
  return parseRustEnvelope<T[]>(raw, []);
}

export async function setFileOfflineStateRust(
  fileId: string,
  pinned: boolean,
  localPath: string
): Promise<void> {
  const mod = getNative();
  if (!mod) return;
  await mod.setFileOfflineStateAsync(fileId, pinned, localPath);
}

export async function upsertTransferRust(transfer: unknown): Promise<void> {
  const mod = getNative();
  if (!mod) return;
  await mod.upsertTransferAsync(JSON.stringify(transfer));
}

export async function listTransfersRust<T = unknown>(): Promise<T[]> {
  const mod = getNative();
  if (!mod) return [];
  const raw = await mod.listTransfersAsync();
  return parseRustEnvelope<T[]>(raw, []);
}

export async function clearFinishedTransfersRust(): Promise<void> {
  const mod = getNative();
  if (!mod) return;
  await mod.clearFinishedTransfersAsync();
}

export async function saveServerConnectionRust(conn: unknown): Promise<void> {
  const mod = getNative();
  if (!mod) return;
  await mod.saveServerConnectionAsync(JSON.stringify(conn));
}

export async function downloadFileVerifiedRust(
  downloadUrl: string,
  token: string,
  fingerprint: string,
  filename: string,
  expectedSha256 = '',
  isOfflinePin = false
): Promise<{ ok: boolean; outputPath?: string; bytesWritten?: number; sha256Hex?: string; error?: string }> {
  const mod = getNative();
  if (!mod) return { ok: false, error: 'Native module unavailable' };
  const raw = await mod.downloadFileVerifiedAsync(
    downloadUrl,
    token,
    fingerprint,
    filename,
    expectedSha256,
    isOfflinePin
  );
  try {
    const parsed = JSON.parse(raw) as {
      ok?: boolean;
      data?: { outputPath: string; bytesWritten: number; sha256Hex: string };
      error?: string;
    };
    if (parsed.ok && parsed.data) {
      return { ok: true, ...parsed.data };
    }
    return { ok: false, error: parsed.error ?? 'Download failed' };
  } catch {
    return { ok: false, error: 'Invalid native download response' };
  }
}

export async function discoverServerOnLan(timeoutMs = 3500): Promise<DiscoveredServer | null> {
  const mod = getNative();
  return mod ? mod.discoverServerAsync(timeoutMs) : null;
}

export async function setSecureSecret(key: string, value: string): Promise<void> {
  const mod = getNative();
  if (mod) await mod.setSecureSecretAsync(key, value);
}

export async function getSecureSecret(key: string): Promise<string | null> {
  const mod = getNative();
  return mod ? mod.getSecureSecretAsync(key) : null;
}

export async function removeSecureSecret(key: string): Promise<void> {
  const mod = getNative();
  if (mod) await mod.removeSecureSecretAsync(key);
}

export async function playAudioNative(uri: string, title: string, token: string): Promise<boolean> {
  const mod = getNative();
  return mod ? mod.playAudioAsync(uri, title, token) : false;
}

export async function setAudioPausedNative(paused: boolean): Promise<void> {
  const mod = getNative();
  if (mod) await mod.setAudioPausedAsync(paused);
}

export async function seekAudioNative(posMs: number): Promise<void> {
  const mod = getNative();
  if (mod) await mod.seekAudioAsync(Math.round(posMs));
}

export async function setAudioSpeedNative(speed: number): Promise<void> {
  const mod = getNative();
  if (mod) await mod.setAudioSpeedAsync(speed);
}

export async function stopAudioNative(): Promise<void> {
  const mod = getNative();
  if (mod) await mod.stopAudioAsync();
}

export async function pickDocuments(): Promise<PickedDocument[]> {
  const mod = getNative();
  return mod ? mod.pickDocumentsAsync() : [];
}

export async function pickFolderTree(): Promise<PickedFolderTree | null> {
  const mod = getNative();
  return mod ? mod.pickFolderTreeAsync() : null;
}

export async function getPendingSharedIntent(): Promise<{ text?: string | null; items: PickedDocument[] } | null> {
  const mod = getNative();
  return mod ? mod.getPendingSharedIntentAsync() : null;
}

export async function uploadFileNative(
  uploadUrl: string,
  token: string,
  contentUri: string,
  filename: string,
  mimeType: string,
  folderId = ''
): Promise<{ ok: boolean; status?: number; error?: string; body?: string }> {
  const mod = getNative();
  if (!mod) return { ok: false, error: 'Native module unavailable' };
  const raw = await mod.uploadFileNativeAsync(uploadUrl, token, contentUri, filename, mimeType, folderId);
  try {
    return JSON.parse(raw);
  } catch {
    return { ok: false, error: 'Invalid upload response' };
  }
}

export async function uploadTextContentNative(
  uploadUrl: string,
  token: string,
  filename: string,
  mimeType: string,
  textContent: string,
  folderId = ''
): Promise<{ ok: boolean; status?: number; error?: string; body?: string }> {
  const mod = getNative();
  if (!mod) return { ok: false, error: 'Native module unavailable' };
  const raw = await mod.uploadTextContentAsync(uploadUrl, token, filename, mimeType, textContent, folderId);
  try {
    return JSON.parse(raw);
  } catch {
    return { ok: false, error: 'Invalid upload response' };
  }
}

export async function readLocalTextFile(
  localPath: string,
  maxBytes = 512 * 1024
): Promise<{ ok: boolean; text?: string; truncated?: boolean; totalBytes?: number; error?: string }> {
  const mod = getNative();
  if (!mod) return { ok: false, error: 'Native module unavailable' };
  const raw = await mod.readLocalTextAsync(localPath, maxBytes);
  try {
    return JSON.parse(raw);
  } catch {
    return { ok: false, error: 'Failed to decode text' };
  }
}

export async function getPdfInfo(localPath: string): Promise<{ ok: boolean; pageCount?: number; error?: string }> {
  const mod = getNative();
  if (!mod) return { ok: false, error: 'Native module unavailable' };
  const raw = await mod.getPdfInfoAsync(localPath);
  try {
    return JSON.parse(raw);
  } catch {
    return { ok: false, error: 'Failed to read PDF' };
  }
}

export async function renderPdfPage(
  localPath: string,
  pageIndex: number,
  targetWidth = 1200
): Promise<string | null> {
  const mod = getNative();
  return mod ? mod.renderPdfPageAsync(localPath, pageIndex, targetWidth) : null;
}

export async function readZipEntries(localPath: string): Promise<{ ok: boolean; entries?: ZipEntryInfo[]; error?: string }> {
  const mod = getNative();
  if (!mod) return { ok: false, error: 'Native module unavailable' };
  const raw = await mod.readZipEntriesAsync(localPath);
  try {
    return JSON.parse(raw);
  } catch {
    return { ok: false, error: 'Failed to inspect archive' };
  }
}

export async function extractZipEntryText(localPath: string, entryName: string): Promise<{ ok: boolean; text?: string; error?: string }> {
  const mod = getNative();
  if (!mod) return { ok: false, error: 'Native module unavailable' };
  const raw = await mod.extractZipEntryTextAsync(localPath, entryName);
  try {
    return JSON.parse(raw);
  } catch {
    return { ok: false, error: 'Failed to extract entry' };
  }
}

export async function saveToDownloads(localPath: string, filename: string, mimeType: string): Promise<boolean> {
  const mod = getNative();
  return mod ? mod.saveToDownloadsAsync(localPath, filename, mimeType) : false;
}

export async function openExternalApp(urlOrPath: string, title: string, mimeType: string): Promise<boolean> {
  const mod = getNative();
  return mod ? mod.openExternalAsync(urlOrPath, title, mimeType) : false;
}

export async function shareLocalFile(localPath: string, mimeType: string): Promise<boolean> {
  const mod = getNative();
  return mod ? mod.shareLocalFileAsync(localPath, mimeType) : false;
}

export async function getClipboardText(): Promise<string> {
  const mod = getNative();
  return mod ? mod.getClipboardTextAsync() : '';
}

export async function setClipboardText(text: string): Promise<void> {
  const mod = getNative();
  if (mod) await mod.setClipboardTextAsync(text);
}

export async function requestCameraPermission(): Promise<boolean> {
  const mod = getNative();
  return mod ? mod.requestCameraPermissionAsync() : false;
}

export async function setFullscreenLandscape(enabled: boolean): Promise<void> {
  const mod = getNative();
  if (mod) await mod.setFullscreenLandscapeAsync(enabled);
}

export async function setImmersiveBars(hide: boolean): Promise<void> {
  const mod = getNative();
  if (mod) await mod.setImmersiveBarsAsync(hide);
}

// ---- Native Views ----

export interface NativeVideoViewProps {
  uri?: string | null;
  paused?: boolean;
  seekToMs?: number;
  playbackSpeed?: number;
  fitCover?: boolean;
  headersJson?: string | null;
  style?: StyleProp<ViewStyle>;
  onStatus?: (event: NativeSyntheticEvent<VideoStatusEvent>) => void;
  onTap?: (event: NativeSyntheticEvent<{ x: number; y: number }>) => void;
}

const NativeVideoView =
  Platform.OS === 'android' && getNative()
    ? requireNativeViewManager<NativeVideoViewProps>('PocketDriveNative', 'PocketDriveVideoView')
    : null;

export function PocketDriveVideoView(props: NativeVideoViewProps) {
  if (!NativeVideoView) return null;
  return React.createElement(NativeVideoView, props);
}

export interface NativeZoomImageViewProps {
  uri?: string | null;
  authToken?: string | null;
  style?: StyleProp<ViewStyle>;
  onSingleTap?: () => void;
  onZoomChange?: (event: NativeSyntheticEvent<{ scale: number }>) => void;
}

const NativeZoomImageView =
  Platform.OS === 'android' && getNative()
    ? requireNativeViewManager<NativeZoomImageViewProps>('PocketDriveNative', 'PocketDriveZoomImageView')
    : null;

export function PocketDriveZoomImageView(props: NativeZoomImageViewProps) {
  if (!NativeZoomImageView) return null;
  return React.createElement(NativeZoomImageView, props);
}

export interface NativeQrScannerViewProps {
  active?: boolean;
  style?: StyleProp<ViewStyle>;
  onQrScanned?: (event: NativeSyntheticEvent<{ value: string }>) => void;
}

const NativeQrScannerView =
  Platform.OS === 'android' && getNative()
    ? requireNativeViewManager<NativeQrScannerViewProps>('PocketDriveNative', 'PocketDriveQrScannerView')
    : null;

export function PocketDriveQrScannerView(props: NativeQrScannerViewProps) {
  if (!NativeQrScannerView) return null;
  return React.createElement(NativeQrScannerView, props);
}
