package com.pocketnode.agent.service

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.SystemClock
import com.pocketnode.agent.rust.NativeAgentBridge
import org.json.JSONObject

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
        val cores = Runtime.getRuntime().availableProcessors()
        val uptimeSec = SystemClock.elapsedRealtime() / 1000.0

        val extDirs = context.getExternalFilesDirs(null)
        val sdCandidate = extDirs.drop(1).firstOrNull { it != null }
        val sdPath = if (sdCandidate != null) {
            val st = Environment.getExternalStorageState(sdCandidate)
            if (st == Environment.MEDIA_MOUNTED || st == Environment.MEDIA_MOUNTED_READ_ONLY) {
                sdCandidate.absolutePath
            } else ""
        } else ""

        val raw = runCatching {
            NativeAgentBridge.ensureInitialized(context)
            NativeAgentBridge.nativeCollectTelemetry(totalRam, availRam, cores, uptimeSec, sdPath)
        }.getOrNull()

        if (!raw.isNullOrBlank()) {
            runCatching {
                val obj = JSONObject(raw)
                val vols = obj.getJSONArray("volumes")
                val list = (0 until vols.length()).map { i ->
                    val v = vols.getJSONObject(i)
                    LocalVolumeReading(
                        id = v.optString("id"),
                        label = v.optString("label"),
                        path = v.optString("path"),
                        mounted = v.optBoolean("mounted", false),
                        totalBytes = v.optLong("total_bytes", 0L),
                        freeBytes = v.optLong("free_bytes", 0L),
                        usedBytes = v.optLong("used_bytes", 0L),
                    )
                }
                return LocalDeviceTelemetry(
                    deviceUptimeSeconds = obj.optDouble("device_uptime_seconds", uptimeSec),
                    ramTotalBytes = obj.optLong("ram_total_bytes", totalRam),
                    ramAvailBytes = obj.optLong("ram_avail_bytes", availRam),
                    ramUsedBytes = obj.optLong("ram_used_bytes", (totalRam - availRam).coerceAtLeast(0L)),
                    ramUsedPercent = obj.optDouble("ram_used_percent", 0.0).toFloat(),
                    cpuCores = obj.optInt("cpu_cores", cores),
                    volumes = list,
                )
            }
        }

        val usedRam = (totalRam - availRam).coerceAtLeast(0L)
        val ramPct = if (totalRam > 0) ((usedRam.toDouble() / totalRam.toDouble()) * 100.0).toFloat() else 0f
        return LocalDeviceTelemetry(
            deviceUptimeSeconds = uptimeSec,
            ramTotalBytes = totalRam,
            ramAvailBytes = availRam,
            ramUsedBytes = usedRam,
            ramUsedPercent = ramPct,
            cpuCores = cores,
            volumes = emptyList(),
        )
    }
}
