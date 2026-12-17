package com.pocketnode.agent.service

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import java.io.File

data class LocalVolumeReading(
    val id: String,
    val label: String,
    val path: String,
    val mounted: Boolean,
    val totalBytes: Long,
    val freeBytes: Long,
    val usedBytes: Long,
)

data class LocalDeviceTelemetry(
    val deviceUptimeSeconds: Double,
    val ramTotalBytes: Long,
    val ramAvailBytes: Long,
    val ramUsedBytes: Long,
    val ramUsedPercent: Float,
    val cpuCores: Int,
    val volumes: List<LocalVolumeReading>,
)

object DeviceTelemetry {

    fun collect(context: Context): LocalDeviceTelemetry {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val totalRam = memInfo.totalMem
        val availRam = memInfo.availMem
        val usedRam = (totalRam - availRam).coerceAtLeast(0L)
        val ramPct = if (totalRam > 0) ((usedRam.toDouble() / totalRam.toDouble()) * 100.0).toFloat() else 0f

        val volumes = mutableListOf<LocalVolumeReading>()
        val internalDir = Environment.getDataDirectory()
        volumes.add(readStatFs("internal", "Internal Storage", internalDir, mounted = true))

        // Detect removable SD card on Android 11 via externalFilesDirs (index > 0 is removable media)
        val extDirs = context.getExternalFilesDirs(null)
        val sdCandidate = extDirs.drop(1).firstOrNull { it != null }
        if (sdCandidate != null) {
            val state = Environment.getExternalStorageState(sdCandidate)
            val mounted = state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY
            volumes.add(readStatFs("sd_card", "SD Card", sdCandidate, mounted = mounted))
        } else {
            volumes.add(
                LocalVolumeReading(
                    id = "sd_card",
                    label = "SD Card",
                    path = "Not detected",
                    mounted = false,
                    totalBytes = 0L,
                    freeBytes = 0L,
                    usedBytes = 0L,
                )
            )
        }

        return LocalDeviceTelemetry(
            deviceUptimeSeconds = SystemClock.elapsedRealtime() / 1000.0,
            ramTotalBytes = totalRam,
            ramAvailBytes = availRam,
            ramUsedBytes = usedRam,
            ramUsedPercent = ramPct,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            volumes = volumes,
        )
    }

    private fun readStatFs(id: String, label: String, dir: File, mounted: Boolean): LocalVolumeReading {
        return try {
            val stat = StatFs(dir.absolutePath)
            val total = stat.totalBytes
            val free = stat.availableBytes
            val used = (total - free).coerceAtLeast(0L)
            LocalVolumeReading(
                id = id,
                label = label,
                path = dir.absolutePath,
                mounted = mounted,
                totalBytes = total,
                freeBytes = free,
                usedBytes = used,
            )
        } catch (_: Exception) {
            LocalVolumeReading(
                id = id,
                label = label,
                path = dir.absolutePath,
                mounted = false,
                totalBytes = 0L,
                freeBytes = 0L,
                usedBytes = 0L,
            )
        }
    }
}
