export type DriveFilter =
  | 'all'
  | 'movies'
  | 'audio'
  | 'docs'
  | 'starred'
  | 'shared'
  | 'offline'
  | 'trash';

export type DriveSortBy = 'name' | 'updated_at' | 'size';

export interface BreadcrumbItem {
  id: string | null;
  name: string;
}

export interface DriveFolder {
  id: string;
  ownerId?: string;
  parentId?: string | null;
  name: string;
  updatedAt: string;
}

export interface DriveFile {
  id: string;
  folderId?: string | null;
  name: string;
  mimeType: string;
  sizeBytes: number;
  sha256?: string;
  isStarred: boolean;
  isTrashed?: boolean;
  createdAt?: string;
  updatedAt: string;
  localPath?: string | null;
  isPinnedOffline?: boolean;
}

export interface ShareRecord {
  id: string;
  itemType: 'file' | 'folder';
  itemId: string;
  itemName: string;
  ownerUsername: string;
  sharedWithUsername?: string | null;
  permission: string;
  createdAt: string;
}

export interface MovieItem {
  name: string;
  rawTitle: string;
  ext: string;
  sizeBytes: number;
  mtimeMs: number;
  cleanTitle: string;
  year?: number | null;
  language?: string | null;
  badges: string[];
  streamUrl: string;
  thumbUrl: string;
  progress?: {
    positionMs: number;
    durationMs: number;
    updatedAtMs: number;
  };
}

export interface UserProfile {
  id: string;
  username: string;
  displayName?: string;
  email?: string;
  role: string;
  usedBytes: number;
  quotaBytes: number;
}

export interface SessionRecord {
  id: string;
  ipAddress?: string | null;
  createdAt: string;
  revokedAt?: string | null;
}

export interface QuickMsgEntry {
  i: string;
  t: string;
  ts: number;
}

export interface TransferEntry {
  id: string;
  filename: string;
  direction: 'upload' | 'download';
  totalBytes: number;
  transferredBytes: number;
  status: 'queued' | 'in_progress' | 'completed' | 'failed' | 'cancelled';
  error?: string | null;
  updatedAtMs: number;
}

export interface PairedServer {
  endpoint: string;
  serverName: string;
  fingerprint?: string;
  username?: string;
}
