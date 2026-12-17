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
import com.pocketnode.core.network.api.PocketNodeClientFactory
import com.pocketnode.core.network.auth.SecureSessionStore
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
    val lastStatusMessage: String = "Idle",
    val lastCheckedMs: Long = 0L,
    val restartAttempts: Int = 0,
)

class AgentSupervisorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var sessionStore: SecureSessionStore

    override fun onCreate() {
        super.onCreate()
        sessionStore = SecureSessionStore(this, "pocketnode_agent_prefs")
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Monitoring NAS backend"))
        _state.value = _state.value.copy(agentRunning = true)
        AgentLogBuffer.log("INFO", "Agent supervisor service started")
        startMonitoringLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SUPERVISOR -> {
                AgentLogBuffer.log("INFO", "Agent supervisor stop requested")
                stopSelf()
                return START_NOT_STICKY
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

                if (ok) {
                    consecutiveFailures = 0
                    _state.value = _state.value.copy(
                        backendReachable = true,
                        lastStatusMessage = "Backend healthy",
                        lastCheckedMs = System.currentTimeMillis(),
                    )
                    updateNotification("NAS running • Port ${sessionStore.configuredPort}")
                } else {
                    consecutiveFailures++
                    _state.value = _state.value.copy(
                        backendReachable = false,
                        lastStatusMessage = "Backend unreachable (check #$consecutiveFailures)",
                        lastCheckedMs = System.currentTimeMillis(),
                    )
                    updateNotification("NAS offline • Recovery=${if (sessionStore.autoRestartEnabled) "ON" else "OFF"}")

                    if (sessionStore.autoRestartEnabled && consecutiveFailures == 2) {
                        AgentLogBuffer.log("WARN", "Backend unreachable; triggering auto-recovery via Termux")
                        val res = TermuxBridge.executeAllowedAction(
                            applicationContext,
                            TermuxBridge.AllowedAction.START,
                            sessionStore.configuredPort,
                        )
                        _state.value = _state.value.copy(
                            restartAttempts = _state.value.restartAttempts + 1,
                            lastStatusMessage = res.message,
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
        _state.value = _state.value.copy(agentRunning = false)
        AgentLogBuffer.log("INFO", "Agent supervisor service stopped")
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "pocketnode_agent_supervisor"
        private const val NOTIFICATION_ID = 4001
        const val ACTION_STOP_SUPERVISOR = "com.pocketnode.agent.STOP_SUPERVISOR"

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
