package com.pocketnode.agent.server

import com.pocketnode.agent.rust.NativeAgentBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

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

object LiveTransferTracker {
    private val _snapshot = MutableStateFlow(LiveTransferSnapshot())
    val snapshot: StateFlow<LiveTransferSnapshot> = _snapshot

    fun refreshFromRust(): LiveTransferSnapshot {
        val snap = runCatching {
            val raw = NativeAgentBridge.nativeGetLiveTransfers()
            if (raw.isBlank() || raw == "{}") LiveTransferSnapshot() else parseSnapshot(JSONObject(raw))
        }.getOrDefault(LiveTransferSnapshot())
        _snapshot.value = snap
        return snap
    }

    fun clearRecent() {
        runCatching { NativeAgentBridge.nativeClearRecentTransfers() }
        refreshFromRust()
    }

    private fun parseSnapshot(obj: JSONObject): LiveTransferSnapshot {
        val active = parseList(obj.optJSONArray("active"))
        val recent = parseList(obj.optJSONArray("recent"))
        return LiveTransferSnapshot(
            active = active,
            recent = recent,
            activeUploads = obj.optInt("active_uploads", 0),
            activeDownloads = obj.optInt("active_downloads", 0),
            uploadSpeedBps = obj.optLong("upload_speed_bps", 0L),
            downloadSpeedBps = obj.optLong("download_speed_bps", 0L),
            totalUploadedBytes = obj.optLong("total_uploaded_bytes", 0L),
            totalDownloadedBytes = obj.optLong("total_downloaded_bytes", 0L),
            completedUploads = obj.optInt("completed_uploads", 0),
            completedDownloads = obj.optInt("completed_downloads", 0),
        )
    }

    private fun parseList(arr: JSONArray?): List<LiveTransferEntry> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { i ->
            val e = arr.getJSONObject(i)
            val dir = if (e.optString("direction") == "DOWNLOAD") TransferDirection.DOWNLOAD else TransferDirection.UPLOAD
            val st = when (e.optString("status")) {
                "ACTIVE" -> LiveTransferStatus.ACTIVE
                "FAILED" -> LiveTransferStatus.FAILED
                "CANCELLED" -> LiveTransferStatus.CANCELLED
                else -> LiveTransferStatus.COMPLETED
            }
            LiveTransferEntry(
                id = e.optString("id"),
                fileName = e.optString("file_name"),
                direction = dir,
                username = e.optString("username"),
                clientIp = e.optString("client_ip"),
                bytesTransferred = e.optLong("bytes_transferred", 0L),
                totalBytes = e.optLong("total_bytes", 0L),
                speedBytesPerSec = e.optLong("speed_bytes_per_sec", 0L),
                status = st,
                startedAtMs = e.optLong("started_at_ms", 0L),
                updatedAtMs = e.optLong("updated_at_ms", 0L),
                errorMessage = if (e.isNull("error_message")) null else e.optString("error_message"),
            )
        }
    }
}
