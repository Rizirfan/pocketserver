package com.pocketnode.client.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * System notifications for the Client app:
 *  - [CHANNEL_UPDATES]: real server notifications (new files/shares/activity
 *    from the Agent server) and transfer finished/failed alerts.
 *  - [CHANNEL_TRANSFERS]: silent progress notifications (used as the
 *    foreground-service notification by TransferWorker).
 */
object ClientNotifications {
    const val CHANNEL_TRANSFERS = "pocketnode_transfers"
    const val CHANNEL_UPDATES = "pocketnode_updates"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_TRANSFERS, "PocketNode transfers", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Upload/download progress" }
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_UPDATES, "PocketNode updates", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "New files, shares and server activity" }
        )
    }

    /** Post a server notification. [id] should be stable per server event. */
    fun postUpdate(context: Context, id: Int, title: String, body: String) {
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    /** Post a transfer finished/failed notification naming the transfer. */
    fun postTransferFinished(
        context: Context,
        localId: String,
        upload: Boolean,
        success: Boolean,
        filename: String,
        error: String? = null,
    ) {
        ensureChannels(context)
        val title = when {
            success && upload -> "Upload complete"
            success -> "Download complete"
            upload -> "Upload failed"
            else -> "Download failed"
        }
        val body = if (success) filename else "$filename — ${error ?: "unknown error"}"
        val icon = when {
            !success -> android.R.drawable.stat_notify_error
            upload -> android.R.drawable.stat_sys_upload
            else -> android.R.drawable.stat_sys_download
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .build()
        val id = 7000 + (localId.hashCode() and 0x3FFF)
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }
}
