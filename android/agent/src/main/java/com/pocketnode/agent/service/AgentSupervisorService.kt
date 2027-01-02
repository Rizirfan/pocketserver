package com.pocketnode.agent.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.pocketnode.agent.MainActivity
import com.pocketnode.agent.rust.NativeAgentBridge
import com.pocketnode.agent.server.EmbeddedNasServer
import com.pocketnode.agent.server.NasServerAction
import com.pocketnode.core.network.api.PocketNodeClientFactory
import com.pocketnode.core.network.auth.SecureSessionStore
import com.pocketnode.core.network.diagnostics.LanServerDiscovery
import com.pocketnode.core.network.diagnostics.NetworkInspector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class SupervisorState(
    val agentRunning: Boolean = false,
    val backendReachable: Boolean = false,
    val embeddedRunning: Boolean = false,
    val lanUrl: String? = null,
    val lastStatusMessage: String = "Idle",
    val lastCheckedMs: Long = 0L,
    val restartAttempts: Int = 0,
)

class AgentSupervisorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var sessionStore: SecureSessionStore
    private var embeddedServer: EmbeddedNasServer? = null

    /** True after the user taps Stop, until they tap Start again (blocks auto-recovery). */
    @Volatile private var stoppedManually: Boolean = false
    private var nsdManager: NsdManager? = null
    private var nsdRegistrationListener: NsdManager.RegistrationListener? = null
    @Volatile private var lastRegisteredPort: Int = -1
    @Volatile private var lastLanIp: String? = null
    @Volatile private var lastNotificationText: String? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private fun acquireServerLocks() {
        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "POCK:NasWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) wifiLock?.acquire()
        }
        runCatching {
            if (wakeLock == null) {
                val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "POCK:NasWakeLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) wakeLock?.acquire()
        }
    }

    private fun releaseServerLocks() {
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
    }

    override fun onCreate() {
        super.onCreate()
        NativeAgentBridge.ensureInitialized(this)
        sessionStore = SecureSessionStore(this, "pocketnode_agent_prefs")
        stoppedManually = sessionStore.serverStoppedManually
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Starting embedded NAS server…"))
        _state.value = _state.value.copy(agentRunning = true)
        AgentLogBuffer.log("INFO", "Agent supervisor service started (embedded NAS, no Termux required)")
        registerNetworkCallback()
        // Keep running until the admin explicitly taps Stop.
        if (!stoppedManually) {
            startEmbeddedServer(manual = false)
        } else {
            _state.value = _state.value.copy(
                embeddedRunning = false,
                lastStatusMessage = "NAS stopped by admin",
            )
            updateNotification("NAS stopped • open Pock Agent to start")
        }
        startMonitoringLoop()
    }

    private fun lanUrlFor(port: Int): String? {
        val snap = NetworkInspector.inspect()
        val ip = snap.lanIp ?: snap.tailscaleIp
        return ip?.let { "http://$it:$port" }
    }

    private fun getOrCreateServerId(): String {
        val existing = sessionStore.serverId
        if (existing.isNotBlank()) return existing
        val created = sessionStore.getOrCreateDeviceIdentifier()
        sessionStore.serverId = created
        return created
    }

    private fun registerNsdService(port: Int) {
        val nsd = nsdManager ?: (getSystemService(Context.NSD_SERVICE) as? NsdManager)?.also { nsdManager = it }
            ?: return
        val currentLanIp = NetworkInspector.inspect().lanIp ?: return
        if (nsdRegistrationListener != null && lastRegisteredPort == port && lastLanIp == currentLanIp) {
            return
        }
        unregisterNsdService()
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "${LanServerDiscovery.SERVICE_NAME_PREFIX}-${getOrCreateServerId().takeLast(6)}"
            serviceType = LanServerDiscovery.SERVICE_TYPE
            this.port = port
            setAttribute(LanServerDiscovery.TXT_SERVER_ID, getOrCreateServerId())
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                lastRegisteredPort = port
                lastLanIp = currentLanIp
                AgentLogBuffer.log("INFO", "mDNS advertised ${info.serviceName} at $currentLanIp:$port")
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                AgentLogBuffer.log("WARN", "mDNS registration failed (code $errorCode)")
                nsdRegistrationListener = null
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        nsdRegistrationListener = listener
        runCatching { nsd.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { nsdRegistrationListener = null }
    }

    private fun unregisterNsdService() {
        val listener = nsdRegistrationListener ?: return
        nsdRegistrationListener = null
        lastRegisteredPort = -1
        runCatching { nsdManager?.unregisterService(listener) }
    }

    private fun registerNetworkCallback() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val port = sessionStore.configuredPort
                val freshUrl = lanUrlFor(port)
                NativeAgentBridge.nativeSetLanIp(NetworkInspector.inspect().lanIp.orEmpty())
                if (_state.value.embeddedRunning) {
                    _state.value = _state.value.copy(lanUrl = freshUrl)
                    registerNsdService(port)
                    updateNotification("NAS running • ${freshUrl ?: "port $port"}")
                }
            }

            override fun onLost(network: Network) {
                val freshUrl = lanUrlFor(sessionStore.configuredPort)
                _state.value = _state.value.copy(lanUrl = freshUrl)
            }
        }
        networkCallback = callback
        runCatching { cm.registerNetworkCallback(request, callback) }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(callback) }
    }

    private fun startEmbeddedServer(manual: Boolean) {
        if (manual) {
            stoppedManually = false
            sessionStore.serverStoppedManually = false
        }
        val server = embeddedServer ?: EmbeddedNasServer(applicationContext) { sessionStore.configuredPort }
            .also { embeddedServer = it }
        val st = server.start()
        if (st.running) {
            acquireServerLocks()
            registerNsdService(st.port)
        } else {
            releaseServerLocks()
            unregisterNsdService()
        }
        _state.value = _state.value.copy(
            embeddedRunning = st.running,
            lanUrl = if (st.running) lanUrlFor(st.port) else null,
            lastStatusMessage = if (st.running) "Embedded NAS running on Wi-Fi" else "Failed to start: ${st.error}",
        )
        updateNotification(
            if (st.running) "NAS running • ${_state.value.lanUrl ?: "port ${st.port}"}"
            else "NAS failed to start (port busy?)"
        )
    }

    private fun stopEmbeddedServer() {
        stoppedManually = true
        sessionStore.serverStoppedManually = true
        cancelScheduledRestart()
        releaseServerLocks()
        unregisterNsdService()
        embeddedServer?.stop()
        _state.value = _state.value.copy(
            embeddedRunning = false, lanUrl = null, backendReachable = false,
            lastStatusMessage = "NAS server stopped",
        )
        updateNotification("NAS stopped • open Pock Agent to start")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SUPERVISOR -> {
                AgentLogBuffer.log("INFO", "Agent supervisor stop requested")
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_SERVER -> startEmbeddedServer(manual = true)
            ACTION_STOP_SERVER -> stopEmbeddedServer()
            ACTION_RESTART_SERVER -> {
                stoppedManually = false
                sessionStore.serverStoppedManually = false
                val server = embeddedServer ?: EmbeddedNasServer(applicationContext) { sessionStore.configuredPort }
                    .also { embeddedServer = it }
                val st = server.restart()
                if (st.running) {
                    acquireServerLocks()
                    registerNsdService(st.port)
                }
                _state.value = _state.value.copy(
                    embeddedRunning = st.running,
                    lanUrl = if (st.running) lanUrlFor(st.port) else null,
                    restartAttempts = _state.value.restartAttempts + 1,
                    lastStatusMessage = if (st.running) "NAS restarted" else "Restart failed: ${st.error}",
                )
                updateNotification("NAS running • ${_state.value.lanUrl ?: "port ${sessionStore.configuredPort}"}")
            }
        }
        return START_STICKY
    }

    private fun startMonitoringLoop() {
        scope.launch {
            val apiFactory = PocketNodeClientFactory(sessionStore)
            var consecutiveFailures = 0
            while (true) {
                val ok = try {
                    val health = apiFactory.createApi().health()
                    health.databaseOk && health.internalStorageOk
                } catch (_: Exception) {
                    false
                }

                val embedded = EmbeddedNasServer.state.value
                // Always re-read the live LAN IP so Wi-Fi reconnects / DHCP renewals update immediately.
                val lanUrl = lanUrlFor(sessionStore.configuredPort)
                if (ok && embedded.running) {
                    registerNsdService(sessionStore.configuredPort)
                    consecutiveFailures = 0
                    _state.value = _state.value.copy(
                        backendReachable = true,
                        embeddedRunning = embedded.running,
                        lanUrl = lanUrl,
                        lastStatusMessage = "Embedded NAS healthy",
                        lastCheckedMs = System.currentTimeMillis(),
                    )
                    updateNotification("NAS running • ${lanUrl ?: "port ${sessionStore.configuredPort}"}")
                } else {
                    consecutiveFailures++
                    _state.value = _state.value.copy(
                        backendReachable = false,
                        embeddedRunning = embedded.running,
                        lanUrl = lanUrl,
                        lastStatusMessage = if (stoppedManually) "NAS stopped by user"
                            else "NAS unreachable (check #$consecutiveFailures)",
                        lastCheckedMs = System.currentTimeMillis(),
                    )
                    updateNotification("NAS offline • Recovery=${if (sessionStore.autoRestartEnabled && !stoppedManually) "ON" else "OFF"}")

                    if (!stoppedManually && consecutiveFailures >= 2 && consecutiveFailures % 2 == 0) {
                        AgentLogBuffer.log("WARN", "Embedded NAS unreachable (check #$consecutiveFailures); auto-recovering in-process")
                        val server = embeddedServer ?: EmbeddedNasServer(applicationContext) { sessionStore.configuredPort }
                            .also { embeddedServer = it }
                        val st = server.restart()
                        if (st.running) {
                            acquireServerLocks()
                            registerNsdService(st.port)
                        }
                        _state.value = _state.value.copy(
                            restartAttempts = _state.value.restartAttempts + 1,
                            embeddedRunning = st.running,
                            lanUrl = if (st.running) lanUrlFor(st.port) else lanUrl,
                            lastStatusMessage = if (st.running) "Embedded NAS auto-recovered"
                                else "Auto-recovery failed: ${st.error}",
                        )
                    }
                }
                delay(15_000L)
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Pock Agent supervisor",
                NotificationManager.IMPORTANCE_LOW,
            )
            channel.description = "Keeps Pock Agent monitoring active independently of the backend."
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Pock Agent")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .setContentIntent(pendingOpen)
            .build()
    }

    private fun updateNotification(text: String) {
        if (text == lastNotificationText) return
        lastNotificationText = text
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun scheduleRestart(delayMs: Long = 2_000L) {
        if (stoppedManually) return
        runCatching {
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val restartIntent = Intent(applicationContext, AgentSupervisorService::class.java).apply {
                action = ACTION_START_SERVER
            }
            val pi = PendingIntent.getForegroundService(
                applicationContext,
                RESTART_REQUEST_CODE,
                restartIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            am.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + delayMs,
                pi,
            )
        }
    }

    private fun cancelScheduledRestart() {
        runCatching {
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val restartIntent = Intent(applicationContext, AgentSupervisorService::class.java).apply {
                action = ACTION_START_SERVER
            }
            val pi = PendingIntent.getForegroundService(
                applicationContext,
                RESTART_REQUEST_CODE,
                restartIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            ) ?: return
            am.cancel(pi)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping Pock Agent from Recents must NOT stop the server.
        // Only the admin's explicit Stop button sets stoppedManually = true.
        if (!stoppedManually) {
            AgentLogBuffer.log("INFO", "App task removed; keeping Agent NAS alive")
            scheduleRestart(1_500L)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        releaseServerLocks()
        unregisterNetworkCallback()
        unregisterNsdService()
        embeddedServer?.stop()
        embeddedServer = null
        _state.value = _state.value.copy(agentRunning = false, embeddedRunning = false, lanUrl = null)
        if (!stoppedManually) {
            AgentLogBuffer.log("WARN", "Agent supervisor destroyed unexpectedly; scheduling restart")
            scheduleRestart(2_000L)
        } else {
            AgentLogBuffer.log("INFO", "Agent supervisor service stopped by admin")
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "pocketnode_agent_supervisor"
        private const val NOTIFICATION_ID = 4001
        private const val RESTART_REQUEST_CODE = 4002
        const val ACTION_STOP_SUPERVISOR = "com.pocketnode.agent.STOP_SUPERVISOR"
        const val ACTION_START_SERVER = "com.pocketnode.agent.START_EMBEDDED_SERVER"
        const val ACTION_STOP_SERVER = "com.pocketnode.agent.STOP_EMBEDDED_SERVER"
        const val ACTION_RESTART_SERVER = "com.pocketnode.agent.RESTART_EMBEDDED_SERVER"

        /** Start/stop/restart the embedded NAS from the UI (no Termux involved). */
        fun controlServer(context: Context, action: NasServerAction) {
            start(context)
            val intent = Intent(context, AgentSupervisorService::class.java).apply {
                this.action = when (action) {
                    NasServerAction.START -> ACTION_START_SERVER
                    NasServerAction.STOP -> ACTION_STOP_SERVER
                    NasServerAction.RESTART -> ACTION_RESTART_SERVER
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        private val _state = MutableStateFlow(SupervisorState())
        val state: StateFlow<SupervisorState> = _state

        fun start(context: Context) {
            val intent = Intent(context, AgentSupervisorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val store = SecureSessionStore(context, "pocketnode_agent_prefs")
            if (store.autoStartOnBoot) {
                AgentLogBuffer.log("INFO", "Boot completed; starting Agent supervisor")
                AgentSupervisorService.start(context)
            }
        }
    }
}
