package com.pocketnode.agent.server

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

enum class TransferDirection { UPLOAD, DOWNLOAD }

enum class LiveTransferStatus { ACTIVE, COMPLETED, FAILED, CANCELLED }

data class LiveTransferEntry(
    val id: String,
    val fileName: String,
    val direction: TransferDirection,
    val username: String,
    val clientIp: String,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val status: LiveTransferStatus,
    val startedAtMs: Long,
    val updatedAtMs: Long,
    val errorMessage: String? = null,
) {
    val progress: Float
        get() = if (totalBytes > 0L) (bytesTransferred.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
}

data class LiveTransferSnapshot(
    val active: List<LiveTransferEntry> = emptyList(),
    val recent: List<LiveTransferEntry> = emptyList(),
    val activeUploads: Int = 0,
    val activeDownloads: Int = 0,
    val uploadSpeedBps: Long = 0L,
    val downloadSpeedBps: Long = 0L,
    val totalUploadedBytes: Long = 0L,
    val totalDownloadedBytes: Long = 0L,
    val completedUploads: Int = 0,
    val completedDownloads: Int = 0,
) {
    val allEntries: List<LiveTransferEntry>
        get() = active + recent
}

/**
 * Thread-safe live transfer tracker for the embedded NAS server.
 *
 * Publishes real-time upload and download activity (progress, speed, user,
 * client IP, and recent history) so the Agent Dashboard can display a live
 * transfer monitor on the same screen.
 */
object LiveTransferTracker {
    private const val MAX_RECENT = 25

    private val activeMap = ConcurrentHashMap<String, LiveTransferEntry>()
    private val recentList = CopyOnWriteArrayList<LiveTransferEntry>()
    private val totalUploaded = AtomicLong(0L)
    private val totalDownloaded = AtomicLong(0L)
    private val completedUploadsCount = AtomicLong(0L)
    private val completedDownloadsCount = AtomicLong(0L)
    private val lastEmitMs = AtomicLong(0L)

    private val _snapshot = MutableStateFlow(LiveTransferSnapshot())
    val snapshot: StateFlow<LiveTransferSnapshot> = _snapshot

    fun start(
        fileName: String,
        direction: TransferDirection,
        totalBytes: Long,
        username: String = "user",
        clientIp: String = "",
        id: String = UUID.randomUUID().toString(),
    ): String {
        val now = System.currentTimeMillis()
        activeMap[id] = LiveTransferEntry(
            id = id,
            fileName = fileName,
            direction = direction,
            username = username.ifBlank { "user" },
            clientIp = clientIp,
            bytesTransferred = 0L,
            totalBytes = totalBytes.coerceAtLeast(0L),
            speedBytesPerSec = 0L,
            status = LiveTransferStatus.ACTIVE,
            startedAtMs = now,
            updatedAtMs = now,
        )
        emit(force = true)
        return id
    }

    fun update(id: String, bytesTransferred: Long, totalBytes: Long? = null) {
        val existing = activeMap[id] ?: return
        val now = System.currentTimeMillis()
        val elapsedMs = (now - existing.startedAtMs).coerceAtLeast(1L)
        val clampedBytes = bytesTransferred.coerceAtLeast(0L)
        val delta = (clampedBytes - existing.bytesTransferred).coerceAtLeast(0L)
        if (delta > 0L) {
            if (existing.direction == TransferDirection.UPLOAD) totalUploaded.addAndGet(delta)
            else totalDownloaded.addAndGet(delta)
        }
        val speed = ((clampedBytes.toDouble() / elapsedMs.toDouble()) * 1000.0).toLong()
        activeMap[id] = existing.copy(
            bytesTransferred = clampedBytes,
            totalBytes = totalBytes?.coerceAtLeast(0L) ?: existing.totalBytes,
            speedBytesPerSec = speed,
            updatedAtMs = now,
        )
        emit(force = false)
    }

    fun finish(
        id: String,
        status: LiveTransferStatus = LiveTransferStatus.COMPLETED,
        finalBytes: Long? = null,
        errorMessage: String? = null,
    ) {
        val existing = activeMap.remove(id) ?: return
        val now = System.currentTimeMillis()
        val bytes = finalBytes ?: if (status == LiveTransferStatus.COMPLETED && existing.totalBytes > 0L) {
            existing.totalBytes
        } else {
            existing.bytesTransferred
        }
        val delta = (bytes - existing.bytesTransferred).coerceAtLeast(0L)
        if (delta > 0L) {
            if (existing.direction == TransferDirection.UPLOAD) totalUploaded.addAndGet(delta)
            else totalDownloaded.addAndGet(delta)
        }
        if (status == LiveTransferStatus.COMPLETED) {
            if (existing.direction == TransferDirection.UPLOAD) completedUploadsCount.incrementAndGet()
            else completedDownloadsCount.incrementAndGet()
        }
        val elapsedMs = (now - existing.startedAtMs).coerceAtLeast(1L)
        val avgSpeed = ((bytes.toDouble() / elapsedMs.toDouble()) * 1000.0).toLong()
        val completed = existing.copy(
            bytesTransferred = bytes,
            totalBytes = maxOf(existing.totalBytes, bytes),
            speedBytesPerSec = avgSpeed,
            status = status,
            updatedAtMs = now,
            errorMessage = errorMessage,
        )
        recentList.add(0, completed)
        while (recentList.size > MAX_RECENT) {
            recentList.removeAt(recentList.lastIndex)
        }
        emit(force = true)
    }

    fun clearRecent() {
        recentList.clear()
        emit(force = true)
    }

    private fun emit(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastEmitMs.get() < 150L) return
        lastEmitMs.set(now)
        val active = activeMap.values.sortedByDescending { it.updatedAtMs }
        val activeUploads = active.filter { it.direction == TransferDirection.UPLOAD }
        val activeDownloads = active.filter { it.direction == TransferDirection.DOWNLOAD }
        _snapshot.value = LiveTransferSnapshot(
            active = active,
            recent = recentList.toList(),
            activeUploads = activeUploads.size,
            activeDownloads = activeDownloads.size,
            uploadSpeedBps = activeUploads.sumOf { it.speedBytesPerSec },
            downloadSpeedBps = activeDownloads.sumOf { it.speedBytesPerSec },
            totalUploadedBytes = totalUploaded.get(),
            totalDownloadedBytes = totalDownloaded.get(),
            completedUploads = completedUploadsCount.get().toInt(),
            completedDownloads = completedDownloadsCount.get().toInt(),
        )
    }
}
