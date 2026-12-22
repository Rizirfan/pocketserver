export interface UserSummary {
  id: string;
  username: string;
  display_name: string;
  email: string | null;
  role: string;
  is_active: boolean;
  quota_bytes: number;
  used_bytes: number;
  /** Bytes in trash: on disk, not counted against quota. */
  trash_bytes?: number;
}

export interface VolumeStatus {
  id: string;
  label: string;
  total_bytes: number;
  used_bytes: number;
  free_bytes: number;
  used_percent: number;
  mounted: boolean;
  /** PocketNode-tracked bytes on this volume (active + trash). */
  pocketnode_bytes?: number;
}

export interface StorageStats {
  volumes: VolumeStatus[];
  active_bytes: number;
  total_tracked_bytes: number;
  trash_bytes: number;
}

export interface TokenResponse {
  access_token: string;
  refresh_token: string;
  token_type: string;
  expires_in: number;
  device_id: string;
  session_id: string;
  user: UserSummary;
}

export interface FolderItem {
  id: string;
  owner_id: string;
  parent_id: string | null;
  name: string;
  storage_root: string;
  is_trashed: boolean;
  created_at: string;
  updated_at: string;
}

export interface FileItem {
  id: string;
  owner_id: string;
  folder_id: string | null;
  name: string;
  storage_root: string;
  size_bytes: number;
  mime_type: string;
  sha256: string;
  is_starred: boolean;
  is_trashed: boolean;
  created_at: string;
  updated_at: string;
  last_accessed_at: string | null;
}

export interface BreadcrumbItem {
  id: string | null;
  name: string;
}

export interface DirectoryListing {
  folder: FolderItem | null;
  breadcrumbs: BreadcrumbItem[];
  folders: FolderItem[];
  files: FileItem[];
}

export interface ShareItem {
  id: string;
  item_type: "file" | "folder";
  item_id: string;
  item_name: string;
  owner_id: string;
  owner_username: string;
  shared_with_user_id: string | null;
  shared_with_username: string;
  permission: "read" | "write";
  expires_at: string | null;
  created_at: string;
}

export interface SessionItem {
  id: string;
  device_id: string;
  ip_address: string | null;
  user_agent: string | null;
  created_at: string;
  expires_at: string;
  revoked_at: string | null;
}

export interface HealthResponse {
  status: string;
  app_name: string;
  version: string;
  uptime_seconds: number;
  database_ok: boolean;
  internal_storage_ok: boolean;
  sd_card_mounted: boolean;
}

export interface LocalTransfer {
  id: string;
  filename: string;
  direction: "upload" | "download";
  totalBytes: number;
  transferredBytes: number;
  status: "queued" | "in_progress" | "completed" | "failed" | "cancelled";
  error?: string;
}
