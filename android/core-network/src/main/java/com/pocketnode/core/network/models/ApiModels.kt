package com.pocketnode.core.network.models

import com.google.gson.annotations.SerializedName

data class SetupStatusDto(
    @SerializedName("needs_bootstrap") val needsBootstrap: Boolean,
    @SerializedName("app_name") val appName: String,
)

data class BootstrapRequestDto(
    val username: String,
    val password: String,
    @SerializedName("display_name") val displayName: String = "Owner",
    val email: String? = null,
    @SerializedName("device_name") val deviceName: String,
    @SerializedName("device_type") val deviceType: String = "agent",
    @SerializedName("device_identifier") val deviceIdentifier: String,
)

data class LoginRequestDto(
    val username: String,
    val password: String,
    @SerializedName("device_name") val deviceName: String,
    @SerializedName("device_type") val deviceType: String = "android_client",
    @SerializedName("device_identifier") val deviceIdentifier: String,
)

data class RefreshRequestDto(
    @SerializedName("refresh_token") val refreshToken: String,
)

data class PasswordChangeRequestDto(
    @SerializedName("current_password") val currentPassword: String,
    @SerializedName("new_password") val newPassword: String,
)

data class UserSummaryDto(
    val id: String,
    val username: String,
    @SerializedName("display_name") val displayName: String,
    val email: String?,
    val role: String,
    @SerializedName("is_active") val isActive: Boolean,
    @SerializedName("quota_bytes") val quotaBytes: Long,
    @SerializedName("used_bytes") val usedBytes: Long,
    @SerializedName("trash_bytes") val trashBytes: Long = 0L,
)

data class TokenResponseDto(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("refresh_token") val refreshToken: String,
    @SerializedName("token_type") val tokenType: String,
    @SerializedName("expires_in") val expiresIn: Int,
    @SerializedName("device_id") val deviceId: String,
    @SerializedName("session_id") val sessionId: String,
    val user: UserSummaryDto,
)

data class QRCreateRequestDto(
    @SerializedName("target_user_id") val targetUserId: String? = null,
    @SerializedName("server_url") val serverUrl: String,
)

data class QRCreateResponseDto(
    @SerializedName("pairing_code") val pairingCode: String,
    @SerializedName("server_url") val serverUrl: String,
    @SerializedName("expires_at") val expiresAt: String,
    @SerializedName("target_username") val targetUsername: String,
)

data class QRExchangeRequestDto(
    @SerializedName("pairing_code") val pairingCode: String,
    @SerializedName("device_name") val deviceName: String,
    @SerializedName("device_type") val deviceType: String = "android_client",
    @SerializedName("device_identifier") val deviceIdentifier: String,
)

data class DeviceDto(
    val id: String,
    @SerializedName("user_id") val userId: String,
    val name: String,
    @SerializedName("device_type") val deviceType: String,
    @SerializedName("device_identifier") val deviceIdentifier: String,
    @SerializedName("tailscale_ip") val tailscaleIp: String?,
    @SerializedName("is_authorized") val isAuthorized: Boolean,
    @SerializedName("last_seen_at") val lastSeenAt: String?,
    @SerializedName("created_at") val createdAt: String,
    @SerializedName("revoked_at") val revokedAt: String?,
)

data class SessionDto(
    val id: String,
    @SerializedName("user_id") val userId: String,
    @SerializedName("device_id") val deviceId: String,
    @SerializedName("ip_address") val ipAddress: String?,
    @SerializedName("user_agent") val userAgent: String?,
    @SerializedName("created_at") val createdAt: String,
    @SerializedName("expires_at") val expiresAt: String,
    @SerializedName("revoked_at") val revokedAt: String?,
)

data class UserDto(
    val id: String,
    val username: String,
    val email: String?,
    @SerializedName("display_name") val displayName: String,
    val role: String,
    @SerializedName("is_active") val isActive: Boolean,
    @SerializedName("quota_bytes") val quotaBytes: Long,
    @SerializedName("used_bytes") val usedBytes: Long,
    @SerializedName("trash_bytes") val trashBytes: Long = 0L,
    @SerializedName("created_at") val createdAt: String,
    @SerializedName("updated_at") val updatedAt: String,
    @SerializedName("last_login_at") val lastLoginAt: String?,
)

data class UserCreateDto(
    val username: String,
    val password: String,
    @SerializedName("display_name") val displayName: String = "",
    val email: String? = null,
    val role: String = "user",
    @SerializedName("quota_bytes") val quotaBytes: Long = 10L * 1024L * 1024L * 1024L,
)

data class UserUpdateDto(
    val username: String? = null,
    @SerializedName("display_name") val displayName: String? = null,
    val role: String? = null,
    @SerializedName("is_active") val isActive: Boolean? = null,
    @SerializedName("quota_bytes") val quotaBytes: Long? = null,
    val password: String? = null,
)

data class PermissionGrantDto(
    @SerializedName("user_id") val userId: String,
    @SerializedName("target_type") val targetType: String,
    @SerializedName("target_id") val targetId: String,
    @SerializedName("permission_level") val permissionLevel: String,
)

data class FolderDto(
    val id: String,
    @SerializedName("owner_id") val ownerId: String,
    @SerializedName("parent_id") val parentId: String?,
    val name: String,
    @SerializedName("storage_root") val storageRoot: String,
    @SerializedName("is_shared_root") val isSharedRoot: Boolean,
    @SerializedName("is_trashed") val isTrashed: Boolean,
    @SerializedName("created_at") val createdAt: String,
    @SerializedName("updated_at") val updatedAt: String,
)

data class FolderCreateDto(
    val name: String,
    @SerializedName("parent_id") val parentId: String? = null,
    @SerializedName("storage_root") val storageRoot: String = "internal",
)

data class FolderUpdateDto(
    val name: String? = null,
    @SerializedName("parent_id") val parentId: String? = null,
)

data class FileDto(
    val id: String,
    @SerializedName("owner_id") val ownerId: String,
    @SerializedName("folder_id") val folderId: String?,
    val name: String,
    @SerializedName("storage_root") val storageRoot: String,
    @SerializedName("size_bytes") val sizeBytes: Long,
    @SerializedName("mime_type") val mimeType: String,
    val sha256: String,
    @SerializedName("is_starred") val isStarred: Boolean,
    @SerializedName("is_trashed") val isTrashed: Boolean,
    @SerializedName("created_at") val createdAt: String,
    @SerializedName("updated_at") val updatedAt: String,
    @SerializedName("last_accessed_at") val lastAccessedAt: String?,
)

data class FileUpdateDto(
    val name: String? = null,
    @SerializedName("folder_id") val folderId: String? = null,
    @SerializedName("is_starred") val isStarred: Boolean? = null,
)

data class FileCopyDto(
    @SerializedName("target_folder_id") val targetFolderId: String? = null,
    @SerializedName("new_name") val newName: String? = null,
)

data class BreadcrumbDto(
    val id: String?,
    val name: String,
)

data class DirectoryListingDto(
    val folder: FolderDto?,
    val breadcrumbs: List<BreadcrumbDto>,
    val folders: List<FolderDto>,
    val files: List<FileDto>,
)

data class SearchResponseDto(
    val query: String,
    val folders: List<FolderDto>,
    val files: List<FileDto>,
)

data class ShareCreateDto(
    @SerializedName("item_type") val itemType: String,
    @SerializedName("item_id") val itemId: String,
    @SerializedName("shared_with_user_id") val sharedWithUserId: String,
    val permission: String = "read",
)

data class ShareDto(
    val id: String,
    @SerializedName("item_type") val itemType: String,
    @SerializedName("item_id") val itemId: String,
    @SerializedName("item_name") val itemName: String,
    @SerializedName("owner_id") val ownerId: String,
    @SerializedName("owner_username") val ownerUsername: String,
    @SerializedName("shared_with_user_id") val sharedWithUserId: String?,
    @SerializedName("shared_with_username") val sharedWithUsername: String,
    val permission: String,
    @SerializedName("expires_at") val expiresAt: String?,
    @SerializedName("created_at") val createdAt: String,
)

data class TransferInitDto(
    val filename: String,
    @SerializedName("total_bytes") val totalBytes: Long,
    @SerializedName("folder_id") val folderId: String? = null,
    @SerializedName("storage_root") val storageRoot: String = "internal",
    @SerializedName("mime_type") val mimeType: String = "application/octet-stream",
    @SerializedName("sha256_expected") val sha256Expected: String? = null,
    @SerializedName("chunk_size") val chunkSize: Int = 1048576,
)

data class TransferDto(
    val id: String,
    @SerializedName("folder_id") val folderId: String?,
    @SerializedName("file_id") val fileId: String?,
    val direction: String,
    val filename: String,
    @SerializedName("total_bytes") val totalBytes: Long,
    @SerializedName("transferred_bytes") val transferredBytes: Long,
    @SerializedName("chunk_size") val chunkSize: Int,
    val status: String,
    @SerializedName("error_message") val errorMessage: String?,
    @SerializedName("updated_at") val updatedAt: String,
)

data class TransferChunkAckDto(
    @SerializedName("transfer_id") val transferId: String,
    val offset: Long,
    @SerializedName("transferred_bytes") val transferredBytes: Long,
    @SerializedName("total_bytes") val totalBytes: Long,
    val status: String,
)

/** One real server notification (from the server audit activity feed). */
data class NotificationDto(
    val id: String,
    val action: String,
    val title: String,
    val message: String,
    @SerializedName("target_type") val targetType: String? = null,
    @SerializedName("target_id") val targetId: String? = null,
    @SerializedName("actor_id") val actorId: String? = null,
    @SerializedName("created_at") val createdAt: String,
)

data class HealthDto(
    val status: String,
    @SerializedName("app_name") val appName: String,
    val version: String,
    @SerializedName("uptime_seconds") val uptimeSeconds: Double,
    @SerializedName("database_ok") val databaseOk: Boolean,
    @SerializedName("internal_storage_ok") val internalStorageOk: Boolean,
    @SerializedName("sd_card_mounted") val sdCardMounted: Boolean,
    @SerializedName("server_id") val serverId: String? = null,
)

data class VolumeStatusDto(
    val id: String,
    val label: String,
    val path: String?,
    val configured: Boolean,
    val mounted: Boolean,
    val writable: Boolean,
    @SerializedName("total_bytes") val totalBytes: Long,
    @SerializedName("used_bytes") val usedBytes: Long,
    @SerializedName("free_bytes") val freeBytes: Long,
    @SerializedName("used_percent") val usedPercent: Double,
    @SerializedName("low_storage") val lowStorage: Boolean,
    @SerializedName("pocketnode_bytes") val pocketnodeBytes: Long = 0L,
    val error: String? = null,
)

data class UserStorageUsageDto(
    @SerializedName("user_id") val userId: String,
    val username: String,
    @SerializedName("display_name") val displayName: String,
    val role: String,
    @SerializedName("quota_bytes") val quotaBytes: Long,
    @SerializedName("used_bytes") val usedBytes: Long,
    @SerializedName("file_count") val fileCount: Int,
    @SerializedName("trash_bytes") val trashBytes: Long = 0L,
    @SerializedName("trash_file_count") val trashFileCount: Int = 0,
)

data class StorageStatsDto(
    val volumes: List<VolumeStatusDto>,
    val users: List<UserStorageUsageDto>,
    @SerializedName("active_bytes") val activeBytes: Long = 0L,
    @SerializedName("total_tracked_bytes") val totalTrackedBytes: Long,
    @SerializedName("trash_bytes") val trashBytes: Long,
)

data class SystemMetricsDto(
    @SerializedName("uptime_seconds") val uptimeSeconds: Double,
    @SerializedName("cpu_load_percent") val cpuLoadPercent: Double?,
    @SerializedName("ram_total_bytes") val ramTotalBytes: Long?,
    @SerializedName("ram_used_bytes") val ramUsedBytes: Long?,
    @SerializedName("ram_used_percent") val ramUsedPercent: Double?,
    val platform: String,
    @SerializedName("python_version") val pythonVersion: String,
)

data class AuditLogDto(
    val id: String,
    @SerializedName("user_id") val userId: String?,
    @SerializedName("device_id") val deviceId: String?,
    val action: String,
    @SerializedName("target_type") val targetType: String?,
    @SerializedName("target_id") val targetId: String?,
    val status: String,
    val detail: String?,
    @SerializedName("ip_address") val ipAddress: String?,
    @SerializedName("created_at") val createdAt: String,
)

data class AdminMonitorDto(
    @SerializedName("server_status") val serverStatus: String,
    val metrics: SystemMetricsDto,
    val volumes: List<VolumeStatusDto>,
    @SerializedName("active_users_count") val activeUsersCount: Int,
    @SerializedName("total_users_count") val totalUsersCount: Int,
    @SerializedName("authorized_devices_count") val authorizedDevicesCount: Int,
    @SerializedName("active_transfers_count") val activeTransfersCount: Int,
    @SerializedName("recent_warnings") val recentWarnings: List<String>,
    @SerializedName("recent_activity") val recentActivity: List<AuditLogDto>,
)

data class BackendLogsDto(
    val lines: List<String>,
)

data class SettingDto(
    val key: String,
    val value: String,
    @SerializedName("updated_at") val updatedAt: String,
)

data class SettingUpdateDto(
    val value: String,
)

data class BackupDto(
    val filename: String,
    val path: String,
    @SerializedName("size_bytes") val sizeBytes: Long,
    val sha256: String,
    @SerializedName("created_at") val createdAt: String,
)

// ---- Agent-only root filesystem browsing (owner/admin; never for User app roles) ----

data class RootEntryDto(
    val name: String,
    val path: String,
    @SerializedName("is_dir") val isDir: Boolean,
    @SerializedName("size_bytes") val sizeBytes: Long,
    @SerializedName("modified_at") val modifiedAt: String?,
    @SerializedName("mime_type") val mimeType: String?,
)

data class RootBrowseDto(
    val path: String,
    @SerializedName("parent_path") val parentPath: String?,
    val entries: List<RootEntryDto>,
)

data class RootMkdirRequestDto(
    @SerializedName("parent_path") val parentPath: String,
    val name: String,
)

data class RootRenameRequestDto(
    val path: String,
    @SerializedName("new_name") val newName: String,
)

data class RootDeleteRequestDto(
    val path: String,
    val recursive: Boolean = false,
)
