package com.pocketnode.agent.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.pocketnode.agent.MainActivity
import com.pocketnode.agent.server.EmbeddedNasServer
import com.pocketnode.agent.server.NasServerAction
import com.pocketnode.core.network.api.PocketNodeClientFactory
import com.pocketnode.core.network.auth.SecureSessionStore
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

    override fun onCreate() {
        super.onCreate()
        sessionStore = SecureSessionStore(this, "pocketnode_agent_prefs")
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Starting embedded NAS server…"))
        _state.value = _state.value.copy(agentRunning = true)
        AgentLogBuffer.log("INFO", "Agent supervisor service started (embedded NAS, no Termux required)")
        // The Agent app *is* the server now: boot the embedded NAS immediately.
        startEmbeddedServer(manual = false)
        startMonitoringLoop()
    }

    private fun lanUrlFor(port: Int): String? {
        val ip = NetworkInspector.inspect().lanIp ?: NetworkInspector.inspect().tailscaleIp
        return ip?.let { "http://$it:$port" }
    }

    private fun startEmbeddedServer(manual: Boolean) {
        if (manual) stoppedManually = false
        val server = embeddedServer ?: EmbeddedNasServer(applicationContext) { sessionStore.configuredPort }
            .also { embeddedServer = it }
        val st = server.start()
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
        embeddedServer?.stop()
        _state.value = _state.value.copy(
            embeddedRunning = false, lanUrl = null, backendReachable = false,
            lastStatusMessage = "NAS server stopped",
        )
        updateNotification("NAS stopped • open PocketNode Agent to start")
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
                embeddedServer?.restart()
                val st = EmbeddedNasServer.state.value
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
                val lanUrl = _state.value.lanUrl ?: lanUrlFor(sessionStore.configuredPort)
                if (ok) {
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

                    if (sessionStore.autoRestartEnabled && !stoppedManually && consecutiveFailures == 2) {
                        AgentLogBuffer.log("WARN", "Embedded NAS unreachable; auto-recovering in-process")
                        val server = embeddedServer ?: EmbeddedNasServer(applicationContext) { sessionStore.configuredPort }
                            .also { embeddedServer = it }
                        val st = server.restart()
                        _state.value = _state.value.copy(
                            restartAttempts = _state.value.restartAttempts + 1,
                            embeddedRunning = st.running,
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
                "PocketNode NAS Supervisor",
                NotificationManager.IMPORTANCE_LOW,
            )
            channel.description = "Keeps PocketNode Agent monitoring active independently of the backend."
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
            .setContentTitle("PocketNode Agent")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .setContentIntent(pendingOpen)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(text))
    }

    override fun onDestroy() {
        embeddedServer?.stop()
        embeddedServer = null
        _state.value = _state.value.copy(agentRunning = false, embeddedRunning = false, lanUrl = null)
        AgentLogBuffer.log("INFO", "Agent supervisor service stopped")
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "pocketnode_agent_supervisor"
        private const val NOTIFICATION_ID = 4001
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
