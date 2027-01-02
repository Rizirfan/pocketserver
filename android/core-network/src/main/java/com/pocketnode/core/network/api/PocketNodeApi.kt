package com.pocketnode.core.network.api

import com.pocketnode.core.network.models.*

interface PocketNodeApi {
    suspend fun setupStatus(): SetupStatusDto
    suspend fun bootstrap(body: BootstrapRequestDto): TokenResponseDto
    suspend fun login(body: LoginRequestDto): TokenResponseDto
    suspend fun logout()
    suspend fun createQrPairing(body: QRCreateRequestDto): QRCreateResponseDto
    suspend fun listDevices(all: Boolean = true): List<DeviceDto>
    suspend fun revokeDevice(deviceId: String): DeviceDto
    suspend fun authorizeDevice(deviceId: String): DeviceDto
    suspend fun listUsers(): List<UserDto>
    suspend fun createUser(body: UserCreateDto): UserDto
    suspend fun updateUser(userId: String, body: UserUpdateDto): UserDto
    suspend fun deleteUser(userId: String)
    suspend fun health(): HealthDto
    suspend fun adminMonitor(): AdminMonitorDto
    suspend fun adminStorage(): StorageStatsDto
    suspend fun adminAuditLogs(limit: Int = 100): List<AuditLogDto>
    suspend fun adminLogs(lines: Int = 120): BackendLogsDto
    suspend fun adminSettings(): List<SettingDto>
    suspend fun updateSetting(key: String, body: SettingUpdateDto): SettingDto
    suspend fun listBackups(): List<BackupDto>
    suspend fun createBackup(includeFiles: Boolean = false): BackupDto
    suspend fun browseRoot(path: String? = null): RootBrowseDto
    suspend fun mkdirRoot(body: RootMkdirRequestDto): RootEntryDto
    suspend fun renameRoot(body: RootRenameRequestDto): RootEntryDto
    suspend fun deleteRoot(body: RootDeleteRequestDto)
}
