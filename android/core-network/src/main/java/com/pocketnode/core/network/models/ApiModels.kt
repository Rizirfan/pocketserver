package com.pocketnode.core.network.models

data class SetupStatusDto(
    val needsBootstrap: Boolean,
    val appName: String,
)

data class BootstrapRequestDto(
    val username: String,
    val password: String,
    val displayName: String = "Owner",
    val email: String? = null,
    val deviceName: String,
    val deviceType: String = "agent",
    val deviceIdentifier: String,
)

data class LoginRequestDto(
    val username: String,
    val password: String,
    val deviceName: String,
    val deviceType: String = "android_client",
    val deviceIdentifier: String,
)

data class UserSummaryDto(
    val id: String,
    val username: String,
    val displayName: String,
    val email: String?,
    val role: String,
    val isActive: Boolean,
    val quotaBytes: Long,
    val usedBytes: Long,
    val trashBytes: Long = 0L,
)

data class TokenResponseDto(
    val accessToken: String,
    val refreshToken: String,
    val tokenType: String,
    val expiresIn: Int,
    val deviceId: String,
    val sessionId: String,
    val user: UserSummaryDto,
)

data class QRCreateRequestDto(
    val targetUserId: String? = null,
    val serverUrl: String,
)

data class QRCreateResponseDto(
    val pairingCode: String,
    val serverUrl: String,
    val expiresAt: String,
    val targetUsername: String,
)

data class DeviceDto(
    val id: String,
    val userId: String,
    val name: String,
    val deviceType: String,
    val deviceIdentifier: String,
    val tailscaleIp: String?,
    val isAuthorized: Boolean,
    val lastSeenAt: String?,
    val createdAt: String,
    val revokedAt: String?,
)

data class UserDto(
    val id: String,
    val username: String,
    val email: String?,
    val displayName: String,
    val role: String,
    val isActive: Boolean,
    val quotaBytes: Long,
    val usedBytes: Long,
    val trashBytes: Long = 0L,
    val createdAt: String,
    val updatedAt: String,
    val lastLoginAt: String?,
)

data class UserCreateDto(
    val username: String,
    val password: String,
    val displayName: String = "",
    val email: String? = null,
    val role: String = "user",
    val quotaBytes: Long = 10L * 1024L * 1024L * 1024L,
)

data class UserUpdateDto(
    val username: String? = null,
    val displayName: String? = null,
    val role: String? = null,
    val isActive: Boolean? = null,
    val quotaBytes: Long? = null,
    val password: String? = null,
)

data class HealthDto(
    val status: String,
    val appName: String,
    val version: String,
    val uptimeSeconds: Double,
    val databaseOk: Boolean,
    val internalStorageOk: Boolean,
    val sdCardMounted: Boolean,
    val serverId: String? = null,
)

data class VolumeStatusDto(
    val id: String,
    val label: String,
    val path: String?,
    val configured: Boolean,
    val mounted: Boolean,
    val writable: Boolean,
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long,
    val usedPercent: Double,
    val lowStorage: Boolean,
    val pocketnodeBytes: Long = 0L,
    val error: String? = null,
)

data class UserStorageUsageDto(
    val userId: String,
    val username: String,
    val displayName: String,
    val role: String,
    val quotaBytes: Long,
    val usedBytes: Long,
    val fileCount: Int,
    val trashBytes: Long = 0L,
    val trashFileCount: Int = 0,
)

data class StorageStatsDto(
    val volumes: List<VolumeStatusDto>,
    val users: List<UserStorageUsageDto>,
    val activeBytes: Long = 0L,
    val totalTrackedBytes: Long,
    val trashBytes: Long,
)

data class SystemMetricsDto(
    val uptimeSeconds: Double,
    val cpuLoadPercent: Double?,
    val ramTotalBytes: Long?,
    val ramUsedBytes: Long?,
    val ramUsedPercent: Double?,
    val platform: String,
    val pythonVersion: String,
)

data class AuditLogDto(
    val id: String,
    val userId: String?,
    val deviceId: String?,
    val action: String,
    val targetType: String?,
    val targetId: String?,
    val status: String,
    val detail: String?,
    val ipAddress: String?,
    val createdAt: String,
)

data class AdminMonitorDto(
    val serverStatus: String,
    val metrics: SystemMetricsDto,
    val volumes: List<VolumeStatusDto>,
    val activeUsersCount: Int,
    val totalUsersCount: Int,
    val authorizedDevicesCount: Int,
    val activeTransfersCount: Int,
    val recentWarnings: List<String>,
    val recentActivity: List<AuditLogDto>,
)

data class BackendLogsDto(
    val lines: List<String>,
)

data class SettingDto(
    val key: String,
    val value: String,
    val updatedAt: String,
)

data class SettingUpdateDto(
    val value: String,
)

data class BackupDto(
    val filename: String,
    val path: String,
    val sizeBytes: Long,
    val sha256: String,
    val createdAt: String,
)

data class RootEntryDto(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val sizeBytes: Long,
    val modifiedAt: String?,
    val mimeType: String?,
)

data class RootBrowseDto(
    val path: String,
    val parentPath: String?,
    val entries: List<RootEntryDto>,
)

data class RootMkdirRequestDto(
    val parentPath: String,
    val name: String,
)

data class RootRenameRequestDto(
    val path: String,
    val newName: String,
)

data class RootDeleteRequestDto(
    val path: String,
    val recursive: Boolean = false,
)
