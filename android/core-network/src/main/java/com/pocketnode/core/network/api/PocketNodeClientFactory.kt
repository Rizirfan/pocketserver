package com.pocketnode.core.network.api

import com.pocketnode.core.network.auth.SecureSessionStore
import com.pocketnode.core.network.models.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

class PocketNodeClientFactory(
    private val sessionStore: SecureSessionStore,
    private val onAuthExpired: (() -> Unit)? = null,
) {
    fun createApi(): PocketNodeApi = RustPocketNodeApi(sessionStore, onAuthExpired)
}

private class RustPocketNodeApi(
    private val store: SecureSessionStore,
    private val onAuthExpired: (() -> Unit)?,
) : PocketNodeApi {

    private fun call(
        method: String,
        path: String,
        query: String = "",
        bodyJson: String? = null,
        auth: Boolean = true,
    ): String {
        val dispatcher = RustBridgeHooks.apiDispatcher
            ?: throw IllegalStateException("Rust engine is not initialized")

        val token = if (auth) store.accessToken else null
        var (status, raw) = dispatcher(method, path, query, token, bodyJson)

        if (status == 401 && auth) {
            val refresh = store.refreshToken
            if (!refresh.isNullOrBlank()) {
                val refreshBody = JSONObject().put("refresh_token", refresh).toString()
                val (rStatus, rRaw) = dispatcher("POST", "/api/v1/auth/refresh", "", null, refreshBody)
                if (rStatus in 200..299) {
                    val tokens = parseTokenResponse(JSONObject(rRaw))
                    store.saveSession(tokens)
                    val retry = dispatcher(method, path, query, tokens.accessToken, bodyJson)
                    status = retry.first
                    raw = retry.second
                } else if (rStatus == 401 || rStatus == 403) {
                    store.clearSession()
                    onAuthExpired?.invoke()
                }
            } else {
                store.clearSession()
                onAuthExpired?.invoke()
            }
        }

        if (status !in 200..299) {
            throw ApiHttpException(status, raw)
        }
        return raw
    }

    override suspend fun setupStatus(): SetupStatusDto {
        val obj = JSONObject(call("GET", "/api/v1/auth/setup-status", auth = false))
        return SetupStatusDto(
            needsBootstrap = obj.optBoolean("needs_bootstrap", false),
            appName = obj.optString("app_name", "POCK"),
        )
    }

    override suspend fun bootstrap(body: BootstrapRequestDto): TokenResponseDto {
        val req = JSONObject().apply {
            put("username", body.username)
            put("password", body.password)
            put("display_name", body.displayName)
            body.email?.let { put("email", it) }
            put("device_name", body.deviceName)
            put("device_type", body.deviceType)
            put("device_identifier", body.deviceIdentifier)
        }.toString()
        return parseTokenResponse(JSONObject(call("POST", "/api/v1/auth/bootstrap", bodyJson = req, auth = false)))
    }

    override suspend fun login(body: LoginRequestDto): TokenResponseDto {
        val req = JSONObject().apply {
            put("username", body.username)
            put("password", body.password)
            put("device_name", body.deviceName)
            put("device_type", body.deviceType)
            put("device_identifier", body.deviceIdentifier)
        }.toString()
        return parseTokenResponse(JSONObject(call("POST", "/api/v1/auth/login", bodyJson = req, auth = false)))
    }

    override suspend fun logout() {
        call("POST", "/api/v1/auth/logout")
    }

    override suspend fun createQrPairing(body: QRCreateRequestDto): QRCreateResponseDto {
        val req = JSONObject().apply {
            body.targetUserId?.let { put("target_user_id", it) }
            put("server_url", body.serverUrl)
        }.toString()
        val obj = JSONObject(call("POST", "/api/v1/auth/qr-pairing", bodyJson = req))
        return QRCreateResponseDto(
            pairingCode = obj.optString("pairing_code"),
            serverUrl = obj.optString("server_url"),
            expiresAt = obj.optString("expires_at"),
            targetUsername = obj.optString("target_username"),
        )
    }

    override suspend fun listDevices(all: Boolean): List<DeviceDto> {
        val arr = JSONArray(call("GET", "/api/v1/devices", query = "all=$all"))
        return (0 until arr.length()).map { parseDevice(arr.getJSONObject(it)) }
    }

    override suspend fun revokeDevice(deviceId: String): DeviceDto =
        parseDevice(JSONObject(call("POST", "/api/v1/devices/$deviceId/revoke")))

    override suspend fun authorizeDevice(deviceId: String): DeviceDto =
        parseDevice(JSONObject(call("POST", "/api/v1/devices/$deviceId/authorize")))

    override suspend fun listUsers(): List<UserDto> {
        val arr = JSONArray(call("GET", "/api/v1/users"))
        return (0 until arr.length()).map { parseUser(arr.getJSONObject(it)) }
    }

    override suspend fun createUser(body: UserCreateDto): UserDto {
        val req = JSONObject().apply {
            put("username", body.username)
            put("password", body.password)
            put("display_name", body.displayName)
            body.email?.let { put("email", it) }
            put("role", body.role)
            put("quota_bytes", body.quotaBytes)
        }.toString()
        return parseUser(JSONObject(call("POST", "/api/v1/users", bodyJson = req)))
    }

    override suspend fun updateUser(userId: String, body: UserUpdateDto): UserDto {
        val req = JSONObject().apply {
            body.username?.let { put("username", it) }
            body.displayName?.let { put("display_name", it) }
            body.role?.let { put("role", it) }
            body.isActive?.let { put("is_active", it) }
            body.quotaBytes?.let { put("quota_bytes", it) }
            body.password?.let { put("password", it) }
        }.toString()
        return parseUser(JSONObject(call("PATCH", "/api/v1/users/$userId", bodyJson = req)))
    }

    override suspend fun deleteUser(userId: String) {
        call("DELETE", "/api/v1/users/$userId")
    }

    override suspend fun health(): HealthDto {
        val obj = JSONObject(call("GET", "/api/v1/health", auth = false))
        return HealthDto(
            status = obj.optString("status"),
            appName = obj.optString("app_name"),
            version = obj.optString("version"),
            uptimeSeconds = obj.optDouble("uptime_seconds", 0.0),
            databaseOk = obj.optBoolean("database_ok", true),
            internalStorageOk = obj.optBoolean("internal_storage_ok", true),
            sdCardMounted = obj.optBoolean("sd_card_mounted", false),
            serverId = obj.optStringOrNull("server_id"),
        )
    }

    override suspend fun adminMonitor(): AdminMonitorDto {
        val obj = JSONObject(call("GET", "/api/v1/admin/monitor"))
        val m = obj.getJSONObject("metrics")
        val metrics = SystemMetricsDto(
            uptimeSeconds = m.optDouble("uptime_seconds", 0.0),
            cpuLoadPercent = if (m.isNull("cpu_load_percent")) null else m.optDouble("cpu_load_percent"),
            ramTotalBytes = if (m.isNull("ram_total_bytes")) null else m.optLong("ram_total_bytes"),
            ramUsedBytes = if (m.isNull("ram_used_bytes")) null else m.optLong("ram_used_bytes"),
            ramUsedPercent = if (m.isNull("ram_used_percent")) null else m.optDouble("ram_used_percent"),
            platform = m.optString("platform"),
            pythonVersion = m.optString("python_version"),
        )
        val vols = obj.getJSONArray("volumes")
        val warnings = obj.getJSONArray("recent_warnings")
        val act = obj.getJSONArray("recent_activity")
        return AdminMonitorDto(
            serverStatus = obj.optString("server_status"),
            metrics = metrics,
            volumes = (0 until vols.length()).map { parseVolume(vols.getJSONObject(it)) },
            activeUsersCount = obj.optInt("active_users_count", 0),
            totalUsersCount = obj.optInt("total_users_count", 0),
            authorizedDevicesCount = obj.optInt("authorized_devices_count", 0),
            activeTransfersCount = obj.optInt("active_transfers_count", 0),
            recentWarnings = (0 until warnings.length()).map { warnings.getString(it) },
            recentActivity = (0 until act.length()).map { parseAudit(act.getJSONObject(it)) },
        )
    }

    override suspend fun adminStorage(): StorageStatsDto {
        val obj = JSONObject(call("GET", "/api/v1/admin/storage"))
        val vols = obj.getJSONArray("volumes")
        val users = obj.getJSONArray("users")
        return StorageStatsDto(
            volumes = (0 until vols.length()).map { parseVolume(vols.getJSONObject(it)) },
            users = (0 until users.length()).map {
                val u = users.getJSONObject(it)
                UserStorageUsageDto(
                    userId = u.optString("user_id"),
                    username = u.optString("username"),
                    displayName = u.optString("display_name"),
                    role = u.optString("role"),
                    quotaBytes = u.optLong("quota_bytes", 0L),
                    usedBytes = u.optLong("used_bytes", 0L),
                    fileCount = u.optInt("file_count", 0),
                    trashBytes = u.optLong("trash_bytes", 0L),
                    trashFileCount = u.optInt("trash_file_count", 0),
                )
            },
            activeBytes = obj.optLong("active_bytes", 0L),
            totalTrackedBytes = obj.optLong("total_tracked_bytes", 0L),
            trashBytes = obj.optLong("trash_bytes", 0L),
        )
    }

    override suspend fun adminAuditLogs(limit: Int): List<AuditLogDto> {
        val arr = JSONArray(call("GET", "/api/v1/admin/audit-logs", query = "limit=$limit"))
        return (0 until arr.length()).map { parseAudit(arr.getJSONObject(it)) }
    }

    override suspend fun adminLogs(lines: Int): BackendLogsDto {
        val obj = JSONObject(call("GET", "/api/v1/admin/logs", query = "lines=$lines"))
        val arr = obj.getJSONArray("lines")
        return BackendLogsDto((0 until arr.length()).map { arr.getString(it) })
    }

    override suspend fun adminSettings(): List<SettingDto> {
        val arr = JSONArray(call("GET", "/api/v1/admin/settings"))
        return (0 until arr.length()).map {
            val s = arr.getJSONObject(it)
            SettingDto(s.optString("key"), s.optString("value"), s.optString("updated_at"))
        }
    }

    override suspend fun updateSetting(key: String, body: SettingUpdateDto): SettingDto {
        val req = JSONObject().put("value", body.value).toString()
        val s = JSONObject(call("PUT", "/api/v1/admin/settings/$key", bodyJson = req))
        return SettingDto(s.optString("key"), s.optString("value"), s.optString("updated_at"))
    }

    override suspend fun listBackups(): List<BackupDto> {
        val arr = JSONArray(call("GET", "/api/v1/admin/backups"))
        return (0 until arr.length()).map { parseBackup(arr.getJSONObject(it)) }
    }

    override suspend fun createBackup(includeFiles: Boolean): BackupDto {
        val obj = JSONObject(call("POST", "/api/v1/admin/backups", query = "include_files=$includeFiles"))
        return parseBackup(obj)
    }

    override suspend fun browseRoot(path: String?): RootBrowseDto {
        val q = if (path.isNullOrBlank()) "" else "path=${URLEncoder.encode(path, "UTF-8")}"
        val obj = JSONObject(call("GET", "/api/v1/admin/root/browse", query = q))
        val entries = obj.getJSONArray("entries")
        return RootBrowseDto(
            path = obj.optString("path"),
            parentPath = obj.optStringOrNull("parent_path"),
            entries = (0 until entries.length()).map { parseRootEntry(entries.getJSONObject(it)) },
        )
    }

    override suspend fun mkdirRoot(body: RootMkdirRequestDto): RootEntryDto {
        val req = JSONObject().apply {
            put("parent_path", body.parentPath)
            put("name", body.name)
        }.toString()
        return parseRootEntry(JSONObject(call("POST", "/api/v1/admin/root/mkdir", bodyJson = req)))
    }

    override suspend fun renameRoot(body: RootRenameRequestDto): RootEntryDto {
        val req = JSONObject().apply {
            put("path", body.path)
            put("new_name", body.newName)
        }.toString()
        return parseRootEntry(JSONObject(call("POST", "/api/v1/admin/root/rename", bodyJson = req)))
    }

    override suspend fun deleteRoot(body: RootDeleteRequestDto) {
        val req = JSONObject().apply {
            put("path", body.path)
            put("recursive", body.recursive)
        }.toString()
        call("POST", "/api/v1/admin/root/delete", bodyJson = req)
    }

    private fun parseTokenResponse(obj: JSONObject): TokenResponseDto {
        val u = obj.getJSONObject("user")
        return TokenResponseDto(
            accessToken = obj.optString("access_token"),
            refreshToken = obj.optString("refresh_token"),
            tokenType = obj.optString("token_type"),
            expiresIn = obj.optInt("expires_in", 900),
            deviceId = obj.optString("device_id"),
            sessionId = obj.optString("session_id"),
            user = UserSummaryDto(
                id = u.optString("id"),
                username = u.optString("username"),
                displayName = u.optString("display_name"),
                email = u.optStringOrNull("email"),
                role = u.optString("role"),
                isActive = u.optBoolean("is_active", true),
                quotaBytes = u.optLong("quota_bytes", 0L),
                usedBytes = u.optLong("used_bytes", 0L),
                trashBytes = u.optLong("trash_bytes", 0L),
            ),
        )
    }

    private fun parseUser(u: JSONObject) = UserDto(
        id = u.optString("id"),
        username = u.optString("username"),
        email = u.optStringOrNull("email"),
        displayName = u.optString("display_name"),
        role = u.optString("role"),
        isActive = u.optBoolean("is_active", true),
        quotaBytes = u.optLong("quota_bytes", 0L),
        usedBytes = u.optLong("used_bytes", 0L),
        trashBytes = u.optLong("trash_bytes", 0L),
        createdAt = u.optString("created_at"),
        updatedAt = u.optString("updated_at"),
        lastLoginAt = u.optStringOrNull("last_login_at"),
    )

    private fun parseDevice(d: JSONObject) = DeviceDto(
        id = d.optString("id"),
        userId = d.optString("user_id"),
        name = d.optString("name"),
        deviceType = d.optString("device_type"),
        deviceIdentifier = d.optString("device_identifier"),
        tailscaleIp = d.optStringOrNull("tailscale_ip"),
        isAuthorized = d.optBoolean("is_authorized", true),
        lastSeenAt = d.optStringOrNull("last_seen_at"),
        createdAt = d.optString("created_at"),
        revokedAt = d.optStringOrNull("revoked_at"),
    )

    private fun parseVolume(v: JSONObject) = VolumeStatusDto(
        id = v.optString("id"),
        label = v.optString("label"),
        path = v.optStringOrNull("path"),
        configured = v.optBoolean("configured", false),
        mounted = v.optBoolean("mounted", false),
        writable = v.optBoolean("writable", false),
        totalBytes = v.optLong("total_bytes", 0L),
        usedBytes = v.optLong("used_bytes", 0L),
        freeBytes = v.optLong("free_bytes", 0L),
        usedPercent = v.optDouble("used_percent", 0.0),
        lowStorage = v.optBoolean("low_storage", false),
        pocketnodeBytes = v.optLong("pocketnode_bytes", 0L),
        error = v.optStringOrNull("error"),
    )

    private fun parseAudit(a: JSONObject) = AuditLogDto(
        id = a.optString("id"),
        userId = a.optStringOrNull("user_id"),
        deviceId = a.optStringOrNull("device_id"),
        action = a.optString("action"),
        targetType = a.optStringOrNull("target_type"),
        targetId = a.optStringOrNull("target_id"),
        status = a.optString("status"),
        detail = a.optStringOrNull("detail"),
        ipAddress = a.optStringOrNull("ip_address"),
        createdAt = a.optString("created_at"),
    )

    private fun parseBackup(b: JSONObject) = BackupDto(
        filename = b.optString("filename"),
        path = b.optString("path"),
        sizeBytes = b.optLong("size_bytes", 0L),
        sha256 = b.optString("sha256"),
        createdAt = b.optString("created_at"),
    )

    private fun parseRootEntry(e: JSONObject) = RootEntryDto(
        name = e.optString("name"),
        path = e.optString("path"),
        isDir = e.optBoolean("is_dir", false),
        sizeBytes = e.optLong("size_bytes", 0L),
        modifiedAt = e.optStringOrNull("modified_at"),
        mimeType = e.optStringOrNull("mime_type"),
    )
}

private fun JSONObject.optStringOrNull(key: String): String? =
    if (isNull(key) || !has(key)) null else optString(key).takeIf { it.isNotEmpty() }
