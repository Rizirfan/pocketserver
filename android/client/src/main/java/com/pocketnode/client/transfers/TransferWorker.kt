package com.pocketnode.client.transfers

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.pocketnode.core.network.api.PocketNodeClientFactory
import com.pocketnode.core.network.auth.SecureSessionStore
import com.pocketnode.core.network.cache.LocalTransferEntity
import com.pocketnode.core.network.cache.PocketNodeLocalDb
import com.pocketnode.client.notifications.ClientNotifications
import com.pocketnode.core.network.models.TransferInitDto
import com.pocketnode.core.ui.components.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object TransferSpeedTracker {
    val speedsBytesPerSec = ConcurrentHashMap<String, Long>()
}

class TransferWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private val store = SecureSessionStore(appContext, "pocketnode_client_prefs")
    private val db = PocketNodeLocalDb.get(appContext)
    private val dao = db.localTransferDao()
    private val api = PocketNodeClientFactory(store).createApi()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val localId = inputData.getString(KEY_LOCAL_ID) ?: return@withContext Result.failure()
        val task = dao.pendingOrPaused().firstOrNull { it.localId == localId }
            ?: return@withContext Result.success()

        if (task.status == "paused") {
            return@withContext Result.success()
        }

        ensureChannel()
        setForeground(createForegroundInfo(task, transferred = task.transferredBytes, total = task.totalBytes))

        return@withContext try {
            if (task.direction == "upload") {
                performResumableUpload(task)
            } else {
                performResumableDownload(task)
            }
            Result.success()
        } catch (ex: Exception) {
            dao.upsert(
                task.copy(
                    status = "failed",
                    errorMessage = ex.message ?: "Transfer failed",
                    updatedAtMs = System.currentTimeMillis(),
                )
            )
            // Notify once retries are underway (not on the very first hiccup).
            if (runAttemptCount >= 1) {
                ClientNotifications.postTransferFinished(
                    context = applicationContext,
                    localId = task.localId,
                    upload = task.direction.equals("upload", true),
                    success = false,
                    filename = task.filename,
                    error = ex.message,
                )
            }
            Result.retry()
        } finally {
            TransferSpeedTracker.speedsBytesPerSec.remove(task.localId)
        }
    }

    private suspend fun performResumableUpload(initial: LocalTransferEntity) {
        val uri = Uri.parse(initial.uriString)
        val cr = applicationContext.contentResolver
        val mime = cr.getType(uri) ?: "application/octet-stream"
        val totalSize = initial.totalBytes
        val chunkSize = 512 * 1024 // 512 KB chunks for resilient mobile/Tailscale links

        // Compute SHA-256 of source file for end-to-end integrity check
        val digest = MessageDigest.getInstance("SHA-256")
        cr.openInputStream(uri)?.use { input ->
            val buf = ByteArray(65536)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        } ?: throw IllegalStateException("Cannot open source URI")
        val shaHex = digest.digest().joinToString("") { "%02x".format(it) }

        var serverTransferId = initial.serverTransferId
        var offset = initial.transferredBytes

        if (serverTransferId.isNullOrBlank()) {
            val initResp = api.initChunkedUpload(
                TransferInitDto(
                    filename = initial.filename,
                    totalBytes = totalSize,
                    folderId = initial.folderId,
                    mimeType = mime,
                    sha256Expected = shaHex,
                    chunkSize = chunkSize,
                )
            )
            serverTransferId = initResp.id
            offset = 0L
        }

        var current = initial.copy(
            serverTransferId = serverTransferId,
            status = "in_progress",
            errorMessage = null,
            updatedAtMs = System.currentTimeMillis(),
        )
        dao.upsert(current)

        cr.openInputStream(uri)?.use { input ->
            var skipped = 0L
            while (skipped < offset) {
                val s = input.skip(offset - skipped)
                if (s <= 0) break
                skipped += s
            }

            val buffer = ByteArray(chunkSize)
            var lastNotifMs = 0L
            while (offset < totalSize) {
                if (isStopped) {
                    dao.upsert(current.copy(status = "paused", transferredBytes = offset, updatedAtMs = System.currentTimeMillis()))
                    return
                }
                val read = input.read(buffer)
                if (read <= 0) break

                val startNs = System.nanoTime()
                val body = buffer.copyOf(read).toRequestBody("application/octet-stream".toMediaType())
                api.uploadChunk(serverTransferId, offset, body)
                val elapsedSec = ((System.nanoTime() - startNs).coerceAtLeast(1L)) / 1_000_000_000.0
                TransferSpeedTracker.speedsBytesPerSec[initial.localId] = (read / elapsedSec).toLong()

                offset += read
                current = current.copy(
                    transferredBytes = offset,
                    updatedAtMs = System.currentTimeMillis(),
                )
                dao.upsert(current)

                // Throttled progress notification naming this transfer.
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastNotifMs >= 700) {
                    lastNotifMs = nowMs
                    runCatching {
                        setForeground(createForegroundInfo(initial, transferred = offset, total = totalSize))
                    }
                }
            }
        }

        api.completeUpload(serverTransferId)
        dao.upsert(
            current.copy(
                transferredBytes = totalSize,
                status = "completed",
                updatedAtMs = System.currentTimeMillis(),
            )
        )
        ClientNotifications.postTransferFinished(
            context = applicationContext,
            localId = initial.localId,
            upload = true,
            success = true,
            filename = initial.filename,
        )
    }

    private suspend fun performResumableDownload(initial: LocalTransferEntity) {
        val fileId = initial.serverTransferId ?: throw IllegalStateException("Missing file id")
        val destDir = File(applicationContext.filesDir, "downloads").apply { mkdirs() }
        val targetFile = File(destDir, initial.filename)

        var current = initial.copy(status = "in_progress", errorMessage = null, updatedAtMs = System.currentTimeMillis())
        dao.upsert(current)

        val existingBytes = if (targetFile.exists()) targetFile.length() else 0L
        val rangeHeader = if (existingBytes > 0 && existingBytes < initial.totalBytes) "bytes=$existingBytes-" else null

        val resp = api.downloadFile(fileId, inline = false, range = rangeHeader)
        if (!resp.isSuccessful) {
            throw IllegalStateException("Download failed HTTP ${resp.code()}")
        }
        val body = resp.body() ?: throw IllegalStateException("Empty download body")
        val append = resp.code() == 206 && existingBytes > 0L

        var written = if (append) existingBytes else 0L
        FileOutputStream(targetFile, append).use { out ->
            body.byteStream().use { input ->
                val buf = ByteArray(65536)
                var lastReportMs = System.currentTimeMillis()
                var lastNotifMs = 0L
                var bytesSinceReport = 0L
                while (true) {
                    if (isStopped) {
                        dao.upsert(current.copy(status = "paused", transferredBytes = written, updatedAtMs = System.currentTimeMillis()))
                        return
                    }
                    val read = input.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    written += read
                    bytesSinceReport += read

                    val now = System.currentTimeMillis()
                    if (now - lastReportMs >= 400L) {
                        val dtSec = ((now - lastReportMs).coerceAtLeast(1L)) / 1000.0
                        TransferSpeedTracker.speedsBytesPerSec[initial.localId] = (bytesSinceReport / dtSec).toLong()
                        lastReportMs = now
                        bytesSinceReport = 0L
                        current = current.copy(transferredBytes = written, updatedAtMs = now)
                        dao.upsert(current)
                        if (now - lastNotifMs >= 700L) {
                            lastNotifMs = now
                            runCatching {
                                setForeground(createForegroundInfo(initial, transferred = written, total = initial.totalBytes))
                            }
                        }
                    }
                }
            }
        }

        dao.upsert(
            current.copy(
                uriString = targetFile.absolutePath,
                transferredBytes = written,
                totalBytes = written.coerceAtLeast(initial.totalBytes),
                status = "completed",
                updatedAtMs = System.currentTimeMillis(),
            )
        )
        ClientNotifications.postTransferFinished(
            context = applicationContext,
            localId = initial.localId,
            upload = false,
            success = true,
            filename = initial.filename,
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "PocketNode Transfers", NotificationManager.IMPORTANCE_LOW)
            applicationContext.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    /**
     * Live progress notification for this transfer: file name as the title,
     * direction + transferred/total + percent + speed as the text, with a
     * real progress bar. Each transfer gets its own notification id.
     */
    private fun createForegroundInfo(task: LocalTransferEntity, transferred: Long, total: Long): ForegroundInfo {
        val upload = task.direction.equals("upload", true)
        val speed = TransferSpeedTracker.speedsBytesPerSec[task.localId] ?: 0L
        val pct = if (total > 0) ((transferred.coerceAtMost(total) * 100L) / total).toInt() else 0
        val text = buildString {
            append(if (upload) "Uploading" else "Downloading")
            append(" · ${formatBytes(transferred)}")
            if (total > 0) append(" / ${formatBytes(total)} ($pct%)")
            if (speed > 0) append(" · ${formatBytes(speed)}/s")
        }
        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle(task.filename)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSmallIcon(if (upload) android.R.drawable.stat_sys_upload else android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (total > 0 && total <= Int.MAX_VALUE) {
            builder.setProgress(total.toInt(), transferred.coerceAtMost(total).toInt(), false)
            builder.setContentInfo("$pct%")
        } else {
            builder.setProgress(0, 0, true)
        }
        val notification = builder.build()
        val notifId = NOTIF_ID + (task.localId.hashCode() and 0x3FFF)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, notification)
        }
    }

    companion object {
        const val KEY_LOCAL_ID = "local_id"
        private const val CHANNEL_ID = "pocketnode_transfers"
        private const val NOTIF_ID = 5001

        fun resolveDisplayNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
            var name = "upload.bin"
            var size = 0L
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                    if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                }
            }
            return name to size
        }

        suspend fun enqueueUpload(context: Context, uri: Uri, folderId: String?): String {
            val (name, size) = resolveDisplayNameAndSize(context, uri)
            val localId = UUID.randomUUID().toString()
            val dao = PocketNodeLocalDb.get(context).localTransferDao()
            dao.upsert(
                LocalTransferEntity(
                    localId = localId,
                    serverTransferId = null,
                    direction = "upload",
                    filename = name,
                    uriString = uri.toString(),
                    folderId = folderId,
                    totalBytes = size,
                    transferredBytes = 0L,
                    status = "queued",
                )
            )
            scheduleWorker(context, localId)
            return localId
        }

        suspend fun enqueueDownload(context: Context, fileId: String, filename: String, sizeBytes: Long): String {
            val localId = UUID.randomUUID().toString()
            val dao = PocketNodeLocalDb.get(context).localTransferDao()
            dao.upsert(
                LocalTransferEntity(
                    localId = localId,
                    serverTransferId = fileId,
                    direction = "download",
                    filename = filename,
                    uriString = "",
                    folderId = null,
                    totalBytes = sizeBytes,
                    transferredBytes = 0L,
                    status = "queued",
                )
            )
            scheduleWorker(context, localId)
            return localId
        }

        fun scheduleWorker(context: Context, localId: String) {
            val req = OneTimeWorkRequestBuilder<TransferWorker>()
                .setInputData(workDataOf(KEY_LOCAL_ID to localId))
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("transfer_$localId", ExistingWorkPolicy.REPLACE, req)
        }
    }
}
