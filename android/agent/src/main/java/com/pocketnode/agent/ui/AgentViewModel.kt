package com.pocketnode.agent.ui

import android.app.Application
import android.graphics.Bitmap
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketnode.agent.service.AgentLogBuffer
import com.pocketnode.agent.service.AgentSupervisorService
import com.pocketnode.agent.service.DeviceTelemetry
import com.pocketnode.agent.service.LocalDeviceTelemetry
import com.pocketnode.agent.service.TermuxBridge
import com.pocketnode.core.network.api.PocketNodeClientFactory
import com.pocketnode.core.network.auth.SecureSessionStore
import com.pocketnode.core.network.diagnostics.NetworkInspector
import com.pocketnode.core.network.diagnostics.NetworkSnapshot
import com.pocketnode.core.network.models.*
import com.pocketnode.core.network.pairing.QrPairingCodec
import com.pocketnode.core.network.pairing.QrPairingPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import retrofit2.HttpException
import java.net.URI

data class DiagnosticReport(
    val tcpOk: Boolean,
    val tcpLatencyMs: Long,
    val healthOk: Boolean,
    val healthDetail: String,
)

data class AgentUiState(
    val isSignedIn: Boolean = false,
    val needsBootstrap: Boolean = false,
    val serverReachable: Boolean = false,
    val checkingServer: Boolean = false,
    val startingServer: Boolean = false,
    val busy: Boolean = false,
    val serverUrl: String = "http://127.0.0.1:8443",
    val configuredPort: Int = 8443,
    val magicDns: String = "",
    val autoRestartEnabled: Boolean = true,
    val autoStartOnBoot: Boolean = false,
    val currentUsername: String = "",
    val currentRole: String = "",
    val errorMessage: String? = null,
    val feedbackMessage: String? = null,

    val health: HealthDto? = null,
    val monitor: AdminMonitorDto? = null,
    val storageStats: StorageStatsDto? = null,
    val users: List<UserDto> = emptyList(),
    val devices: List<DeviceDto> = emptyList(),
    val auditLogs: List<AuditLogDto> = emptyList(),
    val backendLogs: List<String> = emptyList(),
    val agentLogs: List<String> = emptyList(),
    val backups: List<BackupDto> = emptyList(),
    val settingsList: List<SettingDto> = emptyList(),

    val localTelemetry: LocalDeviceTelemetry? = null,
    val networkSnapshot: NetworkSnapshot? = null,
    val termuxInstalled: Boolean = false,
    val termuxPermissionGranted: Boolean = false,
    val qrBitmap: Bitmap? = null,
    val qrResponse: QRCreateResponseDto? = null,
    val diagnostics: DiagnosticReport? = null,
)

class AgentViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SecureSessionStore(application, "pocketnode_agent_prefs")
    private val factory = PocketNodeClientFactory(store) {
        _ui.value = _ui.value.copy(
            isSignedIn = false,
            errorMessage = "Session expired or device revoked. Please sign in again.",
        )
    }

    private val _ui = MutableStateFlow(
        AgentUiState(
            isSignedIn = store.isSignedIn(),
            serverUrl = store.serverUrl,
            configuredPort = store.configuredPort,
            magicDns = store.magicDnsName,
            autoRestartEnabled = store.autoRestartEnabled,
            autoStartOnBoot = store.autoStartOnBoot,
            currentUsername = store.username.orEmpty(),
            currentRole = store.userRole.orEmpty(),
        )
    )
    val ui: StateFlow<AgentUiState> = _ui

    init {
        refreshLocalState()
        checkServerSetup()
        if (store.isSignedIn()) {
            AgentSupervisorService.start(application)
            refreshAll()
        }
    }

    private fun formatError(ex: Exception): String {
        if (ex is HttpException) {
            val raw = runCatching { ex.response()?.errorBody()?.string() }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val parsed = runCatching {
                    val obj = JSONObject(raw)
                    val detail = obj.opt("detail")
                    if (detail is JSONObject) detail.optString("message") else detail?.toString()
                }.getOrNull()
                if (!parsed.isNullOrBlank()) return "HTTP ${ex.code()}: $parsed"
            }
            return "HTTP ${ex.code()}: ${ex.message()}"
        }
        return ex.message ?: "Unknown error"
    }

    fun clearMessages() {
        _ui.value = _ui.value.copy(errorMessage = null, feedbackMessage = null)
    }

    fun refreshLocalState() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val telemetry = withContext(Dispatchers.IO) { DeviceTelemetry.collect(ctx) }
            val net = withContext(Dispatchers.IO) { NetworkInspector.inspect() }
            val termux = TermuxBridge.isTermuxInstalled(ctx)
            val termuxPerm = TermuxBridge.hasRunCommandPermission(ctx)
            _ui.value = _ui.value.copy(
                localTelemetry = telemetry,
                networkSnapshot = net,
                termuxInstalled = termux,
                termuxPermissionGranted = termuxPerm,
                agentLogs = AgentLogBuffer.snapshot(),
            )
        }
    }

    fun updateServerUrl(url: String) {
        store.serverUrl = url
        _ui.value = _ui.value.copy(serverUrl = store.serverUrl)
    }

    fun checkServerSetup() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(checkingServer = true, errorMessage = null)
            try {
                val status = withContext(Dispatchers.IO) { factory.createApi().setupStatus() }
                _ui.value = _ui.value.copy(
                    checkingServer = false,
                    serverReachable = true,
                    needsBootstrap = status.needsBootstrap,
                )
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(
                    checkingServer = false,
                    serverReachable = false,
                    errorMessage = "Backend unreachable at ${store.serverUrl}: ${ex.message}",
                )
            }
        }
    }

    fun controlServerBeforeLogin(action: TermuxBridge.AllowedAction) {
        val ctx = getApplication<Application>()
        refreshLocalState()
        val res = TermuxBridge.executeAllowedAction(ctx, action, store.configuredPort)
        if (!res.dispatched) {
            _ui.value = _ui.value.copy(
                startingServer = false,
                errorMessage = res.message,
                agentLogs = AgentLogBuffer.snapshot(),
            )
            return
        }

        if (action == TermuxBridge.AllowedAction.STOP) {
            _ui.value = _ui.value.copy(
                startingServer = false,
                serverReachable = false,
                feedbackMessage = res.message,
                agentLogs = AgentLogBuffer.snapshot(),
            )
            return
        }

        // Start or Restart: start supervisor and poll /setup-status until backend comes up
        AgentSupervisorService.start(ctx)
        viewModelScope.launch {
            _ui.value = _ui.value.copy(
                startingServer = true,
                errorMessage = null,
                feedbackMessage = "Starting PocketNode backend via Termux...",
                agentLogs = AgentLogBuffer.snapshot(),
            )
            repeat(12) {
                kotlinx.coroutines.delay(1500L)
                val status = runCatching {
                    withContext(Dispatchers.IO) { factory.createApi().setupStatus() }
                }.getOrNull()
                if (status != null) {
                    _ui.value = _ui.value.copy(
                        startingServer = false,
                        serverReachable = true,
                        needsBootstrap = status.needsBootstrap,
                        feedbackMessage = "NAS backend is online.",
                        errorMessage = null,
                    )
                    return@launch
                }
            }
            _ui.value = _ui.value.copy(
                startingServer = false,
                serverReachable = false,
                errorMessage = "Start signal sent to Termux, but backend did not respond yet. Ensure Termux setup is complete and 'allow-external-apps=true' is enabled.",
            )
        }
    }

    fun bootstrapOwner(username: String, password: String, displayName: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(busy = true, errorMessage = null)
            try {
                val tokens = withContext(Dispatchers.IO) {
                    factory.createApi().bootstrap(
                        BootstrapRequestDto(
                            username = username.trim(),
                            password = password,
                            displayName = displayName.trim().ifEmpty { "Owner" },
                            deviceName = "${Build.MANUFACTURER} ${Build.MODEL} (Agent)",
                            deviceType = "agent",
                            deviceIdentifier = store.getOrCreateDeviceIdentifier(),
                        )
                    )
                }
                store.saveSession(tokens)
                AgentSupervisorService.start(getApplication())
                _ui.value = _ui.value.copy(
                    busy = false,
                    isSignedIn = true,
                    needsBootstrap = false,
                    currentUsername = tokens.user.username,
                    currentRole = tokens.user.role,
                    feedbackMessage = "Owner account initialized.",
                )
                refreshAll()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(busy = false, errorMessage = "Bootstrap failed: ${formatError(ex)}")
            }
        }
    }

    fun signIn(username: String, password: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(busy = true, errorMessage = null)
            try {
                val tokens = withContext(Dispatchers.IO) {
                    factory.createApi().login(
                        LoginRequestDto(
                            username = username.trim(),
                            password = password,
                            deviceName = "${Build.MANUFACTURER} ${Build.MODEL} (Agent)",
                            deviceType = "agent",
                            deviceIdentifier = store.getOrCreateDeviceIdentifier(),
                        )
                    )
                }
                if (tokens.user.role !in listOf("owner", "admin")) {
                    _ui.value = _ui.value.copy(
                        busy = false,
                        errorMessage = "PocketNode Agent requires Owner or Admin role.",
                    )
                    return@launch
                }
                store.saveSession(tokens)
                AgentSupervisorService.start(getApplication())
                _ui.value = _ui.value.copy(
                    busy = false,
                    isSignedIn = true,
                    currentUsername = tokens.user.username,
                    currentRole = tokens.user.role,
                )
                refreshAll()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(busy = false, errorMessage = "Sign in failed: ${formatError(ex)}")
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { factory.createApi().logout() }
            } catch (_: Exception) {
            }
            store.clearSession()
            _ui.value = _ui.value.copy(isSignedIn = false, currentUsername = "", currentRole = "")
        }
    }

    fun refreshAll() {
        refreshLocalState()
        if (!store.isSignedIn()) return
        viewModelScope.launch {
            val api = factory.createApi()
            try {
                val health = withContext(Dispatchers.IO) { api.health() }
                val monitor = withContext(Dispatchers.IO) { api.adminMonitor() }
                val storage = withContext(Dispatchers.IO) { api.adminStorage() }
                val users = withContext(Dispatchers.IO) { api.listUsers() }
                val devices = withContext(Dispatchers.IO) { api.listDevices(all = true) }
                val logs = withContext(Dispatchers.IO) { api.adminAuditLogs(100) }
                val backups = withContext(Dispatchers.IO) { api.listBackups() }
                val settings = withContext(Dispatchers.IO) { api.adminSettings() }
                val backendLogs = runCatching {
                    withContext(Dispatchers.IO) { api.adminLogs(120).lines }
                }.getOrDefault(emptyList())

                _ui.value = _ui.value.copy(
                    health = health,
                    monitor = monitor,
                    storageStats = storage,
                    users = users,
                    devices = devices,
                    auditLogs = logs,
                    backups = backups,
                    settingsList = settings,
                    backendLogs = backendLogs,
                    agentLogs = AgentLogBuffer.snapshot(),
                )
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(
                    agentLogs = AgentLogBuffer.snapshot(),
                    errorMessage = "Refresh error: ${ex.message}",
                )
            }
        }
    }

    fun triggerTermuxAction(action: TermuxBridge.AllowedAction) {
        val res = TermuxBridge.executeAllowedAction(getApplication(), action, store.configuredPort)
        _ui.value = _ui.value.copy(
            feedbackMessage = if (res.dispatched) res.message else null,
            errorMessage = if (!res.dispatched) res.message else null,
            agentLogs = AgentLogBuffer.snapshot(),
        )
    }

    fun runDiagnostics() {
        viewModelScope.launch {
            val uri = runCatching { URI(store.serverUrl) }.getOrNull()
            val host = uri?.host ?: "127.0.0.1"
            val port = if ((uri?.port ?: -1) > 0) uri!!.port else store.configuredPort
            val (tcpOk, latency) = withContext(Dispatchers.IO) { NetworkInspector.tcpReachable(host, port) }
            val (healthOk, detail) = withContext(Dispatchers.IO) {
                try {
                    val h = factory.createApi().health()
                    true to "Status=${h.status}, DB=${h.databaseOk}, Internal=${h.internalStorageOk}, SD=${h.sdCardMounted}"
                } catch (ex: Exception) {
                    false to (ex.message ?: "Health request failed")
                }
            }
            _ui.value = _ui.value.copy(
                diagnostics = DiagnosticReport(tcpOk, latency, healthOk, detail),
            )
        }
    }

    fun generateQrPairing(targetUserId: String?) {
        val snap = _ui.value.networkSnapshot ?: NetworkInspector.inspect()
        val preferredUrl = when {
            !snap.tailscaleIp.isNullOrBlank() -> "http://${snap.tailscaleIp}:${store.configuredPort}"
            store.magicDnsName.isNotBlank() -> "http://${store.magicDnsName}:${store.configuredPort}"
            else -> store.serverUrl
        }

        viewModelScope.launch {
            _ui.value = _ui.value.copy(busy = true, errorMessage = null)
            try {
                val res = withContext(Dispatchers.IO) {
                    factory.createApi().createQrPairing(
                        QRCreateRequestDto(targetUserId = targetUserId, serverUrl = preferredUrl)
                    )
                }
                val payload = QrPairingPayload(
                    serverUrl = res.serverUrl,
                    pairingCode = res.pairingCode,
                    expiresAt = res.expiresAt,
                    username = res.targetUsername,
                )
                val bmp = withContext(Dispatchers.Default) {
                    QrPairingCodec.generateQrBitmap(QrPairingCodec.encode(payload), 520)
                }
                _ui.value = _ui.value.copy(
                    busy = false,
                    qrResponse = res,
                    qrBitmap = bmp,
                    feedbackMessage = "Short-lived QR token generated for ${res.targetUsername}.",
                )
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(busy = false, errorMessage = "QR generation failed: ${ex.message}")
            }
        }
    }

    fun createUser(username: String, password: String, displayName: String, role: String, quotaGb: Long) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    factory.createApi().createUser(
                        UserCreateDto(
                            username = username.trim(),
                            password = password,
                            displayName = displayName.trim(),
                            role = role,
                            quotaBytes = quotaGb * 1024L * 1024L * 1024L,
                        )
                    )
                }
                _ui.value = _ui.value.copy(feedbackMessage = "Created user $username")
                refreshAll()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Create user failed: ${ex.message}")
            }
        }
    }

    fun toggleUserActive(user: UserDto) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    factory.createApi().updateUser(user.id, UserUpdateDto(isActive = !user.isActive))
                }
                refreshAll()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Update user failed: ${ex.message}")
            }
        }
    }

    fun updateUserQuotaAndRole(userId: String, role: String, quotaGb: Long) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    factory.createApi().updateUser(
                        userId,
                        UserUpdateDto(role = role, quotaBytes = quotaGb * 1024L * 1024L * 1024L),
                    )
                }
                _ui.value = _ui.value.copy(feedbackMessage = "User updated.")
                refreshAll()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Update failed: ${ex.message}")
            }
        }
    }

    fun deleteUser(userId: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { factory.createApi().deleteUser(userId) }
                _ui.value = _ui.value.copy(feedbackMessage = "User deleted.")
                refreshAll()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Delete user failed: ${ex.message}")
            }
        }
    }

    fun revokeDevice(deviceId: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { factory.createApi().revokeDevice(deviceId) }
                _ui.value = _ui.value.copy(feedbackMessage = "Device access revoked.")
                refreshAll()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Revoke failed: ${ex.message}")
            }
        }
    }

    fun authorizeDevice(deviceId: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { factory.createApi().authorizeDevice(deviceId) }
                _ui.value = _ui.value.copy(feedbackMessage = "Device re-authorized.")
                refreshAll()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Authorize failed: ${ex.message}")
            }
        }
    }

    fun createBackup(includeFiles: Boolean) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(busy = true)
            try {
                val b = withContext(Dispatchers.IO) { factory.createApi().createBackup(includeFiles) }
                _ui.value = _ui.value.copy(
                    busy = false,
                    feedbackMessage = "Backup created: ${b.filename}",
                )
                refreshAll()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(busy = false, errorMessage = "Backup failed: ${ex.message}")
            }
        }
    }

    fun saveSetting(key: String, value: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    factory.createApi().updateSetting(key, SettingUpdateDto(value))
                }
                _ui.value = _ui.value.copy(feedbackMessage = "Saved setting '$key'.")
                refreshAll()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Save setting failed: ${ex.message}")
            }
        }
    }

    fun setAutoRestart(enabled: Boolean) {
        store.autoRestartEnabled = enabled
        _ui.value = _ui.value.copy(autoRestartEnabled = enabled)
    }

    fun setAutoStartOnBoot(enabled: Boolean) {
        store.autoStartOnBoot = enabled
        _ui.value = _ui.value.copy(autoStartOnBoot = enabled)
    }

    fun setPort(port: Int) {
        store.configuredPort = port
        _ui.value = _ui.value.copy(configuredPort = port)
    }

    fun setMagicDns(name: String) {
        store.magicDnsName = name
        _ui.value = _ui.value.copy(magicDns = store.magicDnsName)
    }
}
