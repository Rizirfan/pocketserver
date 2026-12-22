package com.pocketnode.agent.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import com.pocketnode.agent.MainActivity
import com.pocketnode.agent.R
import com.pocketnode.agent.server.EmbeddedNasServer
import com.pocketnode.agent.server.LiveTransferTracker
import com.pocketnode.agent.server.NasServerAction
import com.pocketnode.agent.service.AgentSupervisorService
import com.pocketnode.agent.service.DeviceTelemetry
import com.pocketnode.core.ui.components.formatBytes

object PocketNodeWidgetUpdater {
    const val ACTION_REFRESH = "com.pocketnode.agent.widget.ACTION_REFRESH"
    const val ACTION_RESTART = "com.pocketnode.agent.widget.ACTION_RESTART"

    fun updateAll(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        val smallIds = mgr.getAppWidgetIds(ComponentName(context, PocketNodeSmallWidgetProvider::class.java))
        if (smallIds.isNotEmpty()) updateSmall(context, mgr, smallIds)
        val medIds = mgr.getAppWidgetIds(ComponentName(context, PocketNodeMediumWidgetProvider::class.java))
        if (medIds.isNotEmpty()) updateMedium(context, mgr, medIds)
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun actionIntent(context: Context, action: String, reqCode: Int): PendingIntent {
        val intent = Intent(context, PocketNodeMediumWidgetProvider::class.java).apply { this.action = action }
        return PendingIntent.getBroadcast(context, reqCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun updateSmall(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val tel = DeviceTelemetry.collect(context)
        val running = EmbeddedNasServer.state.value.running || AgentSupervisorService.state.value.backendReachable
        val live = LiveTransferTracker.snapshot.value
        val ramPct = tel.ramUsedPercent.toInt().coerceIn(0, 100)
        val disk = tel.volumes.firstOrNull { it.mounted }
        val diskPct = if (disk != null && disk.totalBytes > 0L) {
            ((disk.usedBytes.toDouble() / disk.totalBytes.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else 0
        val totalLive = live.activeUploads + live.activeDownloads

        ids.forEach { id ->
            val v = RemoteViews(context.packageName, R.layout.widget_agent_small)
            v.setTextColor(R.id.widget_status_dot, if (running) Color.parseColor("#10B981") else Color.parseColor("#EF4444"))
            v.setTextViewText(R.id.widget_uptime, if (running) "ONLINE" else "OFFLINE")
            v.setTextViewText(R.id.widget_ram_pct, "$ramPct%")
            v.setTextViewText(R.id.widget_disk_pct, "Disk $diskPct%")
            v.setTextViewText(R.id.widget_transfers, "$totalLive live")
            v.setTextViewText(R.id.widget_badge, if (running) "HEALTHY · 0 Alerts" else "SERVER OFFLINE")
            v.setTextColor(R.id.widget_badge, if (running) Color.parseColor("#34D399") else Color.parseColor("#F87171"))
            v.setOnClickPendingIntent(R.id.widget_root, openAppIntent(context))
            mgr.updateAppWidget(id, v)
        }
    }

    fun updateMedium(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val tel = DeviceTelemetry.collect(context)
        val running = EmbeddedNasServer.state.value.running || AgentSupervisorService.state.value.backendReachable
        val live = LiveTransferTracker.snapshot.value
        val ramPct = tel.ramUsedPercent.toInt().coerceIn(0, 100)
        val disk = tel.volumes.firstOrNull { it.mounted }
        val diskPct = if (disk != null && disk.totalBytes > 0L) {
            ((disk.usedBytes.toDouble() / disk.totalBytes.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else 0

        ids.forEach { id ->
            val v = RemoteViews(context.packageName, R.layout.widget_agent_medium)
            v.setTextColor(R.id.widget_status_dot, if (running) Color.parseColor("#10B981") else Color.parseColor("#EF4444"))
            v.setTextViewText(R.id.widget_status_sub, if (running) "ONLINE · Monitoring active" else "OFFLINE · Tap Restart NAS")
            v.setTextColor(R.id.widget_status_sub, if (running) Color.parseColor("#34D399") else Color.parseColor("#F87171"))
            v.setTextViewText(R.id.widget_live_transfers, "↑ ${live.activeUploads}  ↓ ${live.activeDownloads}")
            v.setTextViewText(R.id.widget_ram_text, "${formatBytes(tel.ramUsedBytes)} / ${formatBytes(tel.ramTotalBytes)} ($ramPct%)")
            v.setProgressBar(R.id.widget_ram_bar, 100, ramPct, false)
            if (disk != null) {
                v.setTextViewText(R.id.widget_disk_text, "${formatBytes(disk.usedBytes)} / ${formatBytes(disk.totalBytes)} ($diskPct%)")
            } else {
                v.setTextViewText(R.id.widget_disk_text, "--")
            }
            v.setProgressBar(R.id.widget_disk_bar, 100, diskPct, false)
            v.setOnClickPendingIntent(R.id.widget_root, openAppIntent(context))
            v.setOnClickPendingIntent(R.id.widget_btn_open, openAppIntent(context))
            v.setOnClickPendingIntent(R.id.widget_btn_restart, actionIntent(context, ACTION_RESTART, 101))
            v.setOnClickPendingIntent(R.id.widget_btn_refresh, actionIntent(context, ACTION_REFRESH, 102))
            mgr.updateAppWidget(id, v)
        }
    }
}

class PocketNodeSmallWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        PocketNodeWidgetUpdater.updateSmall(context, appWidgetManager, appWidgetIds)
    }
}

class PocketNodeMediumWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        PocketNodeWidgetUpdater.updateMedium(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            PocketNodeWidgetUpdater.ACTION_REFRESH -> PocketNodeWidgetUpdater.updateAll(context)
            PocketNodeWidgetUpdater.ACTION_RESTART -> {
                AgentSupervisorService.controlServer(context, NasServerAction.RESTART)
                PocketNodeWidgetUpdater.updateAll(context)
            }
        }
    }
}
