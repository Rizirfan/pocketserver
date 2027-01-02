package com.pocketnode.agent.rust

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Environment
import com.pocketnode.core.network.api.RustBridgeHooks
import com.pocketnode.core.network.auth.SecureSessionStore
import com.pocketnode.core.network.diagnostics.NetworkInspector
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

object NativeAgentBridge {
    init {
        System.loadLibrary("pocket_agent")
    }

    @Volatile
    private var initialized = false

    @Synchronized
    fun ensureInitialized(context: Context) {
        val appCtx = context.applicationContext
        val prefs = SecureSessionStore(appCtx, "pocketnode_agent_prefs")
        val serverId = prefs.serverId.ifBlank {
            prefs.getOrCreateDeviceIdentifier().also { prefs.serverId = it }
        }
        val storageRoot = primaryRoot(appCtx)
        val appStorageRoot = File(appCtx.getExternalFilesDir(null) ?: appCtx.filesDir, "PocketNode")
        val visibleRoot = File(Environment.getExternalStorageDirectory(), "PocketNode")

        if (!initialized) {
            val webappDir = extractWebappAssets(appCtx)
            val cfg = JSONObject().apply {
                put("db_path", appCtx.getDatabasePath("pocketnode_nas.db").absolutePath)
                put("files_dir", appCtx.filesDir.absolutePath)
                put("storage_root", storageRoot.absolutePath)
                put("app_storage_root", appStorageRoot.absolutePath)
                put("visible_root", visibleRoot.absolutePath)
                put("webapp_dir", webappDir.absolutePath)
                put("server_id", serverId)
            }.toString()
            nativeInit(cfg)

            RustBridgeHooks.apiDispatcher = { method, path, query, token, bodyJson ->
                val raw = nativeDispatchApi(method, path, query, token ?: "", bodyJson ?: "")
                val obj = JSONObject(raw)
                val status = obj.optInt("status", 500)
                val body = obj.opt("body")?.toString() ?: "{}"
                status to body
            }
            RustBridgeHooks.qrPixelGenerator = { content, sizePx ->
                nativeGenerateQrPixels(content, sizePx)
            }
            initialized = true
        } else {
            nativeUpdateRoots(
                storageRoot.absolutePath,
                appStorageRoot.absolutePath,
                visibleRoot.absolutePath,
            )
        }

        val lan = NetworkInspector.inspect().lanIp.orEmpty()
        nativeSetLanIp(lan)
    }

    fun hasAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

    fun primaryRoot(context: Context): File {
        return if (hasAllFilesAccess()) {
            File(Environment.getExternalStorageDirectory(), "PocketNode")
        } else {
            File(context.applicationContext.getExternalFilesDir(null) ?: context.applicationContext.filesDir, "PocketNode")
        }
    }

    private fun extractWebappAssets(context: Context): File {
        val outDir = File(context.filesDir, "webapp")
        val marker = File(outDir, ".ver_0_3_0")
        if (marker.exists() && File(outDir, "index.html").exists()) {
            return outDir
        }
        runCatching {
            copyAssetTree(context, "webapp", outDir)
            marker.writeText("1")
        }
        return outDir
    }

    private fun copyAssetTree(context: Context, assetPath: String, destDir: File) {
        val list = context.assets.list(assetPath).orEmpty()
        if (list.isEmpty()) {
            destDir.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                FileOutputStream(destDir).use { out -> input.copyTo(out) }
            }
        } else {
            destDir.mkdirs()
            for (child in list) {
                copyAssetTree(context, "$assetPath/$child", File(destDir, child))
            }
        }
    }

    /** Called back from Rust HTTP worker threads when a movie thumbnail JPEG is needed. */
    @JvmStatic
    fun extractMovieThumb(videoPath: String, outJpgPath: String): Boolean {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(videoPath)
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val frameUs = when {
                durMs > 120_000L -> minOf(180_000L, (durMs * 0.08).toLong()) * 1000L
                durMs > 20_000L -> 10_000_000L
                else -> 1_000_000L
            }
            val raw = mmr.getFrameAtTime(frameUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return false
            val maxW = 540
            val scaled = if (raw.width > maxW) {
                val h = ((raw.height.toFloat() / raw.width.toFloat()) * maxW).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(raw, maxW, h, true).also { if (it !== raw) raw.recycle() }
            } else raw
            File(outJpgPath).parentFile?.mkdirs()
            FileOutputStream(outJpgPath).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos)
            }
            scaled.recycle()
            File(outJpgPath).let { it.exists() && it.length() > 0L }
        } catch (_: Exception) {
            false
        } finally {
            runCatching { mmr.release() }
        }
    }

    external fun nativeInit(configJson: String): String
    external fun nativeUpdateRoots(storageRoot: String, appStorageRoot: String, visibleRoot: String): String
    external fun nativeSetLanIp(lanIp: String)
    external fun nativeStartServer(port: Int): String
    external fun nativeStopServer(): String
    external fun nativeRestartServer(port: Int): String
    external fun nativeGetServerState(): String
    external fun nativeDispatchApi(method: String, path: String, query: String, token: String, bodyJson: String): String
    external fun nativeGetRecoveryAccounts(): String
    external fun nativeLocalResetCredentials(currentUsername: String, newUsername: String, newPassword: String): String
    external fun nativeLocalFactoryReset(newUsername: String, displayName: String, newPassword: String): String
    external fun nativeCollectTelemetry(ramTotal: Long, ramAvail: Long, cpuCores: Int, uptimeSec: Double, sdPath: String): String
    external fun nativeGetLiveTransfers(): String
    external fun nativeClearRecentTransfers()
    external fun nativeLog(level: String, message: String)
    external fun nativeGetLogs(): String
    external fun nativeGenerateQrPixels(content: String, sizePx: Int): IntArray
    external fun nativeDiagnoseTcp(host: String, port: Int, timeoutMs: Int): String
    external fun nativeEnsureCategoryDirs()
    external fun nativeRootCopyFile(srcPath: String, destPath: String): String
}
