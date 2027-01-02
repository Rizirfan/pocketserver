package com.pocketnode.agent.ui

import android.app.Application
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketnode.agent.service.AgentLogBuffer
import com.pocketnode.agent.service.AgentSupervisorService
import com.pocketnode.agent.service.DeviceTelemetry
import com.pocketnode.agent.service.LocalDeviceTelemetry
import com.pocketnode.agent.rust.NativeAgentBridge
import com.pocketnode.agent.server.EmbeddedNasServer
import com.pocketnode.agent.server.LiveTransferTracker
import com.pocketnode.agent.server.NasServerAction
import com.pocketnode.agent.server.NasStore
import com.pocketnode.core.network.api.ApiErrors
import com.pocketnode.core.network.api.PocketNodeClientFactory
import com.pocketnode.core.network.api.ServerUrls
import com.pocketnode.core.network.auth.SecureSessionStore
import com.pocketnode.core.network.diagnostics.NetworkInspector
import com.pocketnode.core.network.diagnostics.NetworkSnapshot
import com.pocketnode.core.network.models.*
import com.pocketnode.core.network.pairing.QrPairingCodec
import com.pocketnode.core.network.pairing.QrPairingPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URI

data class DiagnosticReport(
    val tcpOk: Boolean,
    val tcpLatencyMs: Long,
    val healthOk: Boolean,
    val healthDetail: String,
)

/** One account as shown by the on-device recovery flow (username recovery). */
data class LocalRecoveryAccount(
    val username: String,
    val displayName: String,
    val role: String,
    val isActive: Boolean,
    val isLocked: Boolean,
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
    /** Plain LAN URL other phones paste/scan into the User app, e.g. http://192.168.1.50:8443 */
    val connectUrl: String? = null,
    val embeddedRunning: Boolean = false,
    /** True when NAS files go to the visible PocketNode/ folder in phone storage. */
    val allFilesAccess: Boolean = false,
    val storageRootPath: String? = null,
    val qrBitmap: Bitmap? = null,
    val qrResponse: QRCreateResponseDto? = null,
    val diagnostics: DiagnosticReport? = null,

    // Agent-only root filesystem browser (full phone storage)
    val rootPath: String = "/storage/emulated/0",
    val rootParentPath: String? = null,
    val rootEntries: List<RootEntryDto> = emptyList(),
    val rootBusy: Boolean = false,
    val rootError: String? = null,
    val rootDownloadedFile: File? = null,

    // On-device recovery (forgotten username/password, factory reset).
    // Populated by reading the embedded store directly on this phone —
    // never fetched over the network, so LAN clients can't enumerate users.
    val recoveryAccounts: List<LocalRecoveryAccount> = emptyList(),
    val recoveryBusy: Boolean = false,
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
            // The Agent talks to its own embedded server over loopback by default.
            serverUrl = store.serverUrl.ifBlank { "http://127.0.0.1:8443" },
            configuredPort = store.configuredPort,
            magicDns = store.magicDnsName,
            autoRestartEnabled = store.autoRestartEnabled,
            autoStartOnBoot = store.autoStartOnBoot,
            currentUsername = store.username.orEmpty(),
            currentRole = store.userRole.orEmpty(),
            rootPath = runCatching { Environment.getExternalStorageDirectory().canonicalPath }
                .getOrDefault("/storage/emulated/0"),
        )
    )
    val ui: StateFlow<AgentUiState> = _ui

    private var pollJob: kotlinx.coroutines.Job? = null


    init {
        NativeAgentBridge.ensureInitialized(application)
        if (store.serverUrl.isBlank()) {
            store.serverUrl = "http://127.0.0.1:${store.configuredPort}"
        }
        refreshLocalState()
        checkServerSetup()
        if (store.isSignedIn()) {
            AgentSupervisorService.start(application)
            refreshAll()
            startPolling()
        }
    }

    private fun formatError(ex: Exception): String =
        ApiErrors.userMessage(ex, store.serverUrl)

    fun clearMessages() {
        _ui.value = _ui.value.copy(errorMessage = null, feedbackMessage = null)
    }

    fun refreshLocalState() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val telemetry = withContext(Dispatchers.IO) { DeviceTelemetry.collect(ctx) }
            val net = withContext(Dispatchers.IO) { NetworkInspector.inspect() }
            // Create PocketNode/{Images,Videos,Audio,Documents,Others} wherever
            // writable right now — e.g. immediately after the user grants
            // All-files access in Settings and returns to the app.
            NasStore.ensureCategoryDirs(ctx)
            EmbeddedNasServer.syncState()
            LiveTransferTracker.refreshFromRust()
            val connectUrl = NetworkInspector.preferredPairingUrl(net, store.configuredPort, store.serverUrl)
            _ui.value = _ui.value.copy(
                localTelemetry = telemetry,
                networkSnapshot = net,
                connectUrl = connectUrl,
                embeddedRunning = EmbeddedNasServer.state.value.running,
                allFilesAccess = NasStore.hasAllFilesAccess(ctx),
                storageRootPath = NasStore.primaryRoot(ctx).absolutePath,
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
                    errorMessage = formatError(ex),
                )
            }
        }
    }

    /**
     * Start/stop/restart the embedded NAS server that runs inside this Agent app.
     * No Termux (and no Tailscale) is required.
     */
    fun controlServerBeforeLogin(action: NasServerAction) {
        val ctx = getApplication<Application>()
        refreshLocalState()

        if (action == NasServerAction.STOP) {
            AgentSupervisorService.controlServer(ctx, NasServerAction.STOP)
            _ui.value = _ui.value.copy(
                startingServer = false,
                serverReachable = false,
                embeddedRunning = false,
                feedbackMessage = "NAS server stopped.",
                agentLogs = AgentLogBuffer.snapshot(),
            )
            return
        }

        // Start or Restart: supervisor boots the embedded server, then poll
        // /setup-status on loopback until it answers.
        AgentSupervisorService.controlServer(ctx, action)
        viewModelScope.launch {
            _ui.value = _ui.value.copy(
                startingServer = true,
                errorMessage = null,
                feedbackMessage = "Starting embedded NAS server (built into Pock Agent)…",
                agentLogs = AgentLogBuffer.snapshot(),
            )
            repeat(12) {
                kotlinx.coroutines.delay(1200L)
                val status = runCatching {
                    withContext(Dispatchers.IO) { factory.createApi().setupStatus() }
                }.getOrNull()
                if (status != null) {
                    val url = _ui.value.connectUrl
                    _ui.value = _ui.value.copy(
                        startingServer = false,
                        embeddedRunning = true,
                        serverReachable = true,
                        needsBootstrap = status.needsBootstrap,
                        feedbackMessage = "NAS server is online" + (url?.let { " at $it — scan the QR or paste this URL in the User app." } ?: "."),
                        errorMessage = null,
                        agentLogs = AgentLogBuffer.snapshot(),
                    )
                    refreshLocalState()
                    return@launch
                }
            }
            _ui.value = _ui.value.copy(
                startingServer = false,
                serverReachable = false,
                errorMessage = "Embedded server did not respond yet. Check the Server tab logs — another app may be using port ${store.configuredPort}.",
                agentLogs = AgentLogBuffer.snapshot(),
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
                startPolling()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(busy = false, errorMessage = "Bootstrap failed: ${formatError(ex)}")
            }
        }
    }

    // ---------- On-device recovery & factory reset ----------
    // This Agent app runs ON the server phone, so holding it unlocked is
    // the proof of physical access. Recovery therefore talks to the
    // embedded NasStore directly (server stopped first), never over the
    // LAN — a remote client can never reset a password or wipe the server.
    // Passwords are hashed, so recovery sets a NEW password; the account
    // list above is how a forgotten username is recovered.

    /** Load every account username/role stored on this phone. */
    fun loadRecoveryAccounts() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _ui.value = _ui.value.copy(recoveryBusy = true, errorMessage = null)
            try {
                val accounts = withContext(Dispatchers.IO) {
                    NativeAgentBridge.ensureInitialized(ctx)
                    val res = JSONObject(NativeAgentBridge.nativeGetRecoveryAccounts())
                    if (!res.optBoolean("ok", false)) {
                        throw IllegalStateException(res.optString("error", "Failed to load accounts"))
                    }
                    val arr = res.getJSONArray("accounts")
                    (0 until arr.length()).map { i ->
                        val u = arr.getJSONObject(i)
                        LocalRecoveryAccount(
                            username = u.optString("username"),
                            displayName = u.optString("display_name"),
                            role = u.optString("role"),
                            isActive = u.optBoolean("is_active", true),
                            isLocked = u.optBoolean("is_locked", false),
                        )
                    }
                }
                _ui.value = _ui.value.copy(
                    recoveryBusy = false,
                    recoveryAccounts = accounts,
                    feedbackMessage = if (accounts.isEmpty()) {
                        "No accounts on this server yet."
                    } else {
                        "Found ${accounts.size} account(s) on this phone. Pick one to reset its password."
                    },
                )
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(recoveryBusy = false, errorMessage = "Could not load accounts: ${formatError(ex)}")
            }
        }
    }

    /** Stop server (if running) -> mutate store locally -> restart server. */
    private suspend fun withServerStopped(block: () -> Unit) {
        val ctx = getApplication<Application>()
        val wasRunning = EmbeddedNasServer.state.value.running
        if (wasRunning) {
            AgentSupervisorService.controlServer(ctx, NasServerAction.STOP)
            repeat(10) {
                kotlinx.coroutines.delay(200L)
                EmbeddedNasServer.syncState()
                if (!EmbeddedNasServer.state.value.running) return@repeat
            }
        }
        try {
            withContext(Dispatchers.IO) { block() }
        } finally {
            if (wasRunning) {
                kotlinx.coroutines.delay(300L)
                AgentSupervisorService.controlServer(ctx, NasServerAction.RESTART)
                kotlinx.coroutines.delay(1200L)
            }
        }
    }

    fun localResetCredentials(currentUsername: String, newUsername: String?, newPassword: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(recoveryBusy = true, errorMessage = null)
            try {
                var updatedName: String? = null
                withServerStopped {
                    NativeAgentBridge.ensureInitialized(getApplication())
                    val res = JSONObject(
                        NativeAgentBridge.nativeLocalResetCredentials(
                            currentUsername.trim(),
                            newUsername?.trim().orEmpty(),
                            newPassword,
                        )
                    )
                    if (res.optBoolean("ok", false)) {
                        updatedName = res.optString("username")
                    } else if (!res.optBoolean("not_found", false)) {
                        throw IllegalArgumentException(res.optString("error", "Reset failed"))
                    }
                }
                val name = updatedName
                if (name == null) {
                    _ui.value = _ui.value.copy(
                        recoveryBusy = false,
                        errorMessage = "No account named '$currentUsername' on this server. Load the account list and pick one.",
                    )
                    return@launch
                }
                val wasSignedInAsResetUser = _ui.value.isSignedIn &&
                    (_ui.value.currentUsername.equals(currentUsername.trim(), true) ||
                        _ui.value.currentUsername.equals(name, true))
                if (wasSignedInAsResetUser) {
                    stopPolling()
                    store.clearSession()
                }
                _ui.value = _ui.value.copy(
                    recoveryBusy = false,
                    isSignedIn = if (wasSignedInAsResetUser) false else _ui.value.isSignedIn,
                    currentUsername = if (wasSignedInAsResetUser) "" else _ui.value.currentUsername,
                    currentRole = if (wasSignedInAsResetUser) "" else _ui.value.currentRole,
                    feedbackMessage = "Password reset for '$name'. Sign in with the new username/password — all old sessions were revoked.",
                )
                loadRecoveryAccounts()
                checkServerSetup()
                if (!wasSignedInAsResetUser && store.isSignedIn()) refreshAll()
            } catch (ex: IllegalArgumentException) {
                _ui.value = _ui.value.copy(recoveryBusy = false, errorMessage = ex.message ?: "Username already exists")
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(recoveryBusy = false, errorMessage = "Reset failed: ${formatError(ex)}")
            }
        }
    }

    /** Erase ALL data on this phone and create a fresh owner (admin) account. */
    fun localFactoryReset(newUsername: String, displayName: String, newPassword: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(recoveryBusy = true, errorMessage = null)
            try {
                var createdName = ""
                withServerStopped {
                    NativeAgentBridge.ensureInitialized(getApplication())
                    val res = JSONObject(
                        NativeAgentBridge.nativeLocalFactoryReset(
                            newUsername.trim(),
                            displayName.trim(),
                            newPassword,
                        )
                    )
                    if (!res.optBoolean("ok", false)) {
                        throw IllegalStateException(res.optString("error", "Factory reset failed"))
                    }
                    createdName = res.optString("username")
                }
                stopPolling()
                store.clearSession()
                _ui.value = _ui.value.copy(
                    recoveryBusy = false,
                    isSignedIn = false,
                    needsBootstrap = false,
                    currentUsername = "",
                    currentRole = "",
                    users = emptyList(),
                    recoveryAccounts = listOf(
                        LocalRecoveryAccount(createdName, displayName.ifBlank { createdName }, "owner", true, false)
                    ),
                    feedbackMessage = "Factory reset complete: all users, files and backups on this phone were erased. " +
                        "Sign in with the new admin account '$createdName'.",
                )
                checkServerSetup()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(recoveryBusy = false, errorMessage = "Factory reset failed: ${formatError(ex)}")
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
                        errorMessage = "Pock Agent requires Owner or Admin role.",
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
                startPolling()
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
            stopPolling()
            store.clearSession()
            _ui.value = _ui.value.copy(isSignedIn = false, currentUsername = "", currentRole = "")
        }
    }

    fun refreshAll() {
        refreshLocalState()
        if (!store.isSignedIn()) return
        viewModelScope.launch {
            val api = factory.createApi()
            // Fetch in parallel and publish each section as soon as it lands:
            // previously 9 sequential requests were applied all-or-nothing,
            // so one slow/failing endpoint froze the whole screen on stale
            // data and every refresh felt like a full app reload.
            suspend fun <T> fetch(block: suspend () -> T): T? = runCatching { block() }.getOrNull()

            val healthD = async(Dispatchers.IO) { fetch { api.health() } }
            val monitorD = async(Dispatchers.IO) { fetch { api.adminMonitor() } }
            val storageD = async(Dispatchers.IO) { fetch { api.adminStorage() } }
            val usersD = async(Dispatchers.IO) { fetch { api.listUsers() } }
            val devicesD = async(Dispatchers.IO) { fetch { api.listDevices(all = true) } }
            val logsD = async(Dispatchers.IO) { fetch { api.adminAuditLogs(100) } }
            val backupsD = async(Dispatchers.IO) { fetch { api.listBackups() } }
            val settingsD = async(Dispatchers.IO) { fetch { api.adminSettings() } }
            val backendLogsD = async(Dispatchers.IO) { fetch { api.adminLogs(120).lines } }

            healthD.await()?.let { _ui.value = _ui.value.copy(health = it) }
            monitorD.await()?.let { _ui.value = _ui.value.copy(monitor = it) }
            storageD.await()?.let { _ui.value = _ui.value.copy(storageStats = it) }
            usersD.await()?.let { _ui.value = _ui.value.copy(users = it) }
            devicesD.await()?.let { _ui.value = _ui.value.copy(devices = it) }
            logsD.await()?.let { _ui.value = _ui.value.copy(auditLogs = it) }
            backupsD.await()?.let { _ui.value = _ui.value.copy(backups = it) }
            settingsD.await()?.let { _ui.value = _ui.value.copy(settingsList = it) }
            backendLogsD.await()?.let { _ui.value = _ui.value.copy(backendLogs = it) }
            _ui.value = _ui.value.copy(agentLogs = AgentLogBuffer.snapshot())
            if (healthD.await() == null && monitorD.await() == null && storageD.await() == null) {
                _ui.value = _ui.value.copy(errorMessage = "Refresh error: server unreachable at ${store.serverUrl}")
            }
        }
    }

    /** Lightweight storage/monitor refresh used by the auto-refresh poll. */
    private fun refreshStorageLight() {
        if (!store.isSignedIn()) return
        viewModelScope.launch {
            val api = factory.createApi()
            runCatching { withContext(Dispatchers.IO) { api.adminStorage() } }.getOrNull()
                ?.let { _ui.value = _ui.value.copy(storageStats = it) }
            runCatching { withContext(Dispatchers.IO) { api.adminMonitor() } }.getOrNull()
                ?.let { _ui.value = _ui.value.copy(monitor = it) }
            runCatching { withContext(Dispatchers.IO) { api.listUsers() } }.getOrNull()
                ?.let { _ui.value = _ui.value.copy(users = it) }
            runCatching { withContext(Dispatchers.IO) { api.health() } }.getOrNull()
                ?.let { _ui.value = _ui.value.copy(health = it) }
        }
    }

    /**
     * Auto-refresh while signed in, so uploads made from the Client/Web apps
     * show up here (storage, users, transfers) without a manual reload.
     */
    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(15_000L)
                if (!store.isSignedIn()) break
                refreshStorageLight()
            }
        }
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    /** Post-login Start/Stop/Restart of the embedded server (no Termux). */
    fun controlServer(action: NasServerAction) {
        AgentSupervisorService.controlServer(getApplication(), action)
        _ui.value = _ui.value.copy(
            feedbackMessage = when (action) {
                NasServerAction.START -> "Starting embedded NAS server…"
                NasServerAction.STOP -> "Stopping embedded NAS server…"
                NasServerAction.RESTART -> "Restarting embedded NAS server…"
            },
            agentLogs = AgentLogBuffer.snapshot(),
        )
        viewModelScope.launch {
            kotlinx.coroutines.delay(1500L)
            refreshLocalState()
            refreshAll()
        }
    }

    fun runDiagnostics() {
        viewModelScope.launch {
            val uri = runCatching { URI(store.serverUrl) }.getOrNull()
            val host = uri?.host ?: "127.0.0.1"
            val port = if ((uri?.port ?: -1) > 0) uri!!.port else store.configuredPort
            val (tcpOk, latency) = withContext(Dispatchers.IO) {
                runCatching {
                    val res = JSONObject(NativeAgentBridge.nativeDiagnoseTcp(host, port, 2500))
                    res.optBoolean("ok", false) to res.optLong("latency_ms", 0L)
                }.getOrElse { false to 0L }
            }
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
        // LAN/Wi-Fi first: the User phone scans this QR while on the same Wi-Fi,
        // so no Tailscale account is needed. Fall back to Tailscale/MagicDNS only
        // when the server phone has no LAN address.
        val preferredUrl = when {
            !snap.lanIp.isNullOrBlank() -> "http://${snap.lanIp}:${store.configuredPort}"
            store.magicDnsName.isNotBlank() -> "http://${store.magicDnsName}:${store.configuredPort}"
            !snap.tailscaleIp.isNullOrBlank() -> "http://${snap.tailscaleIp}:${store.configuredPort}"
            else -> store.serverUrl
        }
        _ui.value = _ui.value.copy(connectUrl = preferredUrl)

        // A loopback URL in the QR would make the User app try to reach itself —
        // refuse and tell the user to get this phone onto Wi-Fi first.
        if (ServerUrls.isLoopback(preferredUrl)) {
            _ui.value = _ui.value.copy(
                errorMessage = "No pairing QR yet: connect this phone to Wi-Fi first so other phones can reach it. " +
                    "The server can run, but its address ($preferredUrl) only works on this phone.",
            )
            return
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
                _ui.value = _ui.value.copy(busy = false, errorMessage = "QR generation failed — ${formatError(ex)}")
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
        updateUserAccount(userId = userId, role = role, quotaGb = quotaGb)
    }

    fun updateUserAccount(userId: String, username: String? = null, password: String? = null, role: String? = null, quotaGb: Long? = null) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    factory.createApi().updateUser(
                        userId,
                        UserUpdateDto(
                            username = username?.trim()?.takeIf { it.isNotBlank() },
                            password = password?.takeIf { it.isNotBlank() },
                            role = role,
                            quotaBytes = quotaGb?.let { it * 1024L * 1024L * 1024L },
                        ),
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

    // ---------- Agent-only root filesystem browser ----------
    // Full phone-storage access for this owner/admin device. The User app
    // (regular roles) cannot call these endpoints — the server returns 403.

    fun browseRoot(path: String? = _ui.value.rootPath) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(rootBusy = true, rootError = null)
            try {
                val result = withContext(Dispatchers.IO) { factory.createApi().browseRoot(path) }
                _ui.value = _ui.value.copy(
                    rootBusy = false,
                    rootPath = result.path,
                    rootParentPath = result.parentPath,
                    rootEntries = result.entries,
                )
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(
                    rootBusy = false,
                    rootError = formatError(ex),
                )
            }
        }
    }

    fun rootGoUp() {
        _ui.value.rootParentPath?.let { browseRoot(it) }
    }

    fun rootMkdir(name: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    factory.createApi().mkdirRoot(RootMkdirRequestDto(_ui.value.rootPath, name.trim()))
                }
                _ui.value = _ui.value.copy(feedbackMessage = "Folder created.")
                browseRoot()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(rootError = formatError(ex))
            }
        }
    }

    fun rootRename(entry: RootEntryDto, newName: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    factory.createApi().renameRoot(RootRenameRequestDto(entry.path, newName.trim()))
                }
                _ui.value = _ui.value.copy(feedbackMessage = "Renamed.")
                browseRoot()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(rootError = formatError(ex))
            }
        }
    }

    fun rootDelete(entry: RootEntryDto, recursive: Boolean) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    factory.createApi().deleteRoot(RootDeleteRequestDto(entry.path, recursive))
                }
                _ui.value = _ui.value.copy(feedbackMessage = "Deleted ${entry.name}.")
                browseRoot()
                refreshStorageLight()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(rootError = formatError(ex))
            }
        }
    }

    fun rootOpenFile(entry: RootEntryDto) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(rootBusy = true, rootError = null)
            try {
                val ctx = getApplication<Application>()
                val dir = File(ctx.cacheDir, "root-files").apply { mkdirs() }
                val target = File(dir, entry.name)
                withContext(Dispatchers.IO) {
                    val res = JSONObject(NativeAgentBridge.nativeRootCopyFile(entry.path, target.absolutePath))
                    if (!res.optBoolean("ok", false)) {
                        throw IllegalStateException(res.optString("error", "Failed to read file"))
                    }
                }
                _ui.value = _ui.value.copy(rootBusy = false, rootDownloadedFile = target)
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(rootBusy = false, rootError = formatError(ex))
            }
        }
    }

    fun clearRootDownload() {
        _ui.value = _ui.value.copy(rootDownloadedFile = null)
    }
}
