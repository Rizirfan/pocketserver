package com.pocketnode.core.network.api

import com.pocketnode.core.network.models.*
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.*

interface PocketNodeApi {
    @GET("api/v1/health")
    suspend fun health(): HealthDto

    @GET("api/v1/auth/setup-status")
    suspend fun setupStatus(): SetupStatusDto

    @POST("api/v1/auth/bootstrap")
    suspend fun bootstrap(@Body req: BootstrapRequestDto): TokenResponseDto

    @POST("api/v1/auth/login")
    suspend fun login(@Body req: LoginRequestDto): TokenResponseDto

    @POST("api/v1/auth/refresh")
    suspend fun refresh(@Body req: RefreshRequestDto): TokenResponseDto

    @POST("api/v1/auth/logout")
    suspend fun logout(): Response<Unit>

    @GET("api/v1/auth/me")
    suspend fun me(): UserSummaryDto

    @POST("api/v1/auth/password")
    suspend fun changePassword(@Body req: PasswordChangeRequestDto): Response<Unit>

    @GET("api/v1/auth/sessions")
    suspend fun sessions(): List<SessionDto>

    @DELETE("api/v1/auth/sessions/{sessionId}")
    suspend fun revokeSession(@Path("sessionId") sessionId: String): Response<Unit>

    @POST("api/v1/auth/qr-pairing")
    suspend fun createQrPairing(@Body req: QRCreateRequestDto): QRCreateResponseDto

    @POST("api/v1/auth/qr-exchange")
    suspend fun exchangeQrPairing(@Body req: QRExchangeRequestDto): TokenResponseDto

    @GET("api/v1/users")
    suspend fun listUsers(): List<UserDto>

    @POST("api/v1/users")
    suspend fun createUser(@Body req: UserCreateDto): UserDto

    @PATCH("api/v1/users/{userId}")
    suspend fun updateUser(@Path("userId") userId: String, @Body req: UserUpdateDto): UserDto

    @DELETE("api/v1/users/{userId}")
    suspend fun deleteUser(@Path("userId") userId: String): Response<Unit>

    @POST("api/v1/users/permissions")
    suspend fun grantPermission(@Body req: PermissionGrantDto): Response<Unit>

    @GET("api/v1/devices")
    suspend fun listDevices(@Query("all") all: Boolean = false): List<DeviceDto>

    @POST("api/v1/devices/{deviceId}/revoke")
    suspend fun revokeDevice(@Path("deviceId") deviceId: String): DeviceDto

    @POST("api/v1/devices/{deviceId}/authorize")
    suspend fun authorizeDevice(@Path("deviceId") deviceId: String): DeviceDto

    @GET("api/v1/folders")
    suspend fun listDirectory(
        @Query("folder_id") folderId: String? = null,
        @Query("sort_by") sortBy: String = "name",
        @Query("sort_order") sortOrder: String = "asc",
    ): DirectoryListingDto

    @POST("api/v1/folders")
    suspend fun createFolder(@Body req: FolderCreateDto): FolderDto

    @PATCH("api/v1/folders/{folderId}")
    suspend fun updateFolder(@Path("folderId") folderId: String, @Body req: FolderUpdateDto): FolderDto

    @DELETE("api/v1/folders/{folderId}")
    suspend fun deleteFolder(@Path("folderId") folderId: String): Response<Unit>

    @Multipart
    @POST("api/v1/files/upload")
    suspend fun uploadFile(
        @Part file: MultipartBody.Part,
        @Part("folder_id") folderId: RequestBody? = null,
        @Part("storage_root") storageRoot: RequestBody? = null,
    ): FileDto

    @GET("api/v1/files/search")
    suspend fun search(@Query("q") query: String): SearchResponseDto

    @GET("api/v1/files/recent")
    suspend fun recent(@Query("mode") mode: String = "all"): List<FileDto>

    @GET("api/v1/files/starred")
    suspend fun starred(): List<FileDto>

    @GET("api/v1/files/trash")
    suspend fun trash(): List<FileDto>

    @GET("api/v1/files/{fileId}")
    suspend fun fileInfo(@Path("fileId") fileId: String): FileDto

    @Streaming
    @GET("api/v1/files/{fileId}/download")
    suspend fun downloadFile(
        @Path("fileId") fileId: String,
        @Query("inline") inline: Boolean = false,
        @Header("Range") range: String? = null,
    ): Response<ResponseBody>

    @PATCH("api/v1/files/{fileId}")
    suspend fun updateFile(@Path("fileId") fileId: String, @Body req: FileUpdateDto): FileDto

    @POST("api/v1/files/{fileId}/copy")
    suspend fun copyFile(@Path("fileId") fileId: String, @Body req: FileCopyDto): FileDto

    @DELETE("api/v1/files/{fileId}")
    suspend fun deleteFile(
        @Path("fileId") fileId: String,
        @Query("permanent") permanent: Boolean = false,
    ): Response<Unit>

    @POST("api/v1/files/{fileId}/restore")
    suspend fun restoreFile(@Path("fileId") fileId: String): FileDto

    @GET("api/v1/transfers")
    suspend fun listTransfers(): List<TransferDto>

    @POST("api/v1/transfers/upload/init")
    suspend fun initChunkedUpload(@Body req: TransferInitDto): TransferDto

    @PUT("api/v1/transfers/{transferId}/chunk")
    suspend fun uploadChunk(
        @Path("transferId") transferId: String,
        @Query("offset") offset: Long,
        @Body chunk: RequestBody,
    ): TransferChunkAckDto

    @POST("api/v1/transfers/{transferId}/pause")
    suspend fun pauseTransfer(@Path("transferId") transferId: String): TransferDto

    @POST("api/v1/transfers/{transferId}/cancel")
    suspend fun cancelTransfer(@Path("transferId") transferId: String): TransferDto

    @POST("api/v1/transfers/{transferId}/complete")
    suspend fun completeUpload(@Path("transferId") transferId: String): FileDto

    @GET("api/v1/shares/with-me")
    suspend fun sharedWithMe(): List<ShareDto>

    @GET("api/v1/shares/by-me")
    suspend fun sharedByMe(): List<ShareDto>

    @POST("api/v1/shares")
    suspend fun createShare(@Body req: ShareCreateDto): ShareDto

    @DELETE("api/v1/shares/{shareId}")
    suspend fun revokeShare(@Path("shareId") shareId: String): Response<Unit>

    @GET("api/v1/notifications")
    suspend fun notifications(@Query("limit") limit: Int = 30): List<NotificationDto>

    @GET("api/v1/admin/monitor")
    suspend fun adminMonitor(): AdminMonitorDto

    @GET("api/v1/admin/storage")
    suspend fun adminStorage(): StorageStatsDto

    @GET("api/v1/admin/audit-logs")
    suspend fun adminAuditLogs(@Query("limit") limit: Int = 100): List<AuditLogDto>

    @GET("api/v1/admin/logs")
    suspend fun adminLogs(@Query("lines") lines: Int = 150): BackendLogsDto

    @GET("api/v1/admin/settings")
    suspend fun adminSettings(): List<SettingDto>

    @PUT("api/v1/admin/settings/{key}")
    suspend fun updateSetting(@Path("key") key: String, @Body req: SettingUpdateDto): SettingDto

    @POST("api/v1/admin/backups")
    suspend fun createBackup(@Query("include_files") includeFiles: Boolean = false): BackupDto

    @GET("api/v1/admin/backups")
    suspend fun listBackups(): List<BackupDto>

    // ---- Agent-only: full phone-storage root browsing (owner/admin role required server-side) ----

    @GET("api/v1/admin/root/browse")
    suspend fun browseRoot(@Query("path") path: String? = null): RootBrowseDto

    @Streaming
    @GET("api/v1/admin/root/download")
    suspend fun downloadRootFile(
        @Query("path") path: String,
        @Query("inline") inline: Boolean = false,
        @Header("Range") range: String? = null,
    ): Response<ResponseBody>

    @POST("api/v1/admin/root/mkdir")
    suspend fun mkdirRoot(@Body req: RootMkdirRequestDto): RootEntryDto

    @POST("api/v1/admin/root/rename")
    suspend fun renameRoot(@Body req: RootRenameRequestDto): RootEntryDto

    @POST("api/v1/admin/root/delete")
    suspend fun deleteRoot(@Body req: RootDeleteRequestDto): Response<Unit>
}
