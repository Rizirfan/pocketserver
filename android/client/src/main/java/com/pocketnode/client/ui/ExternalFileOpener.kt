package com.pocketnode.client.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.pocketnode.core.network.models.FileDto
import java.io.File

/**
 * Opens a downloaded file in the system's default app for its type —
 * directly, with no app-chooser in between.
 *
 * The file must already exist locally (preview cache or downloads dir,
 * both exposed by FileProvider in file_paths.xml).
 */
object ExternalFileOpener {

    /**
     * Effective MIME for viewing: the server-provided type when usable,
     * otherwise inferred from the filename extension, else any type.
     * ("application/octet-stream" is treated as unknown.)
     */
    fun effectiveMime(file: FileDto): String {
        val mime = file.mimeType.lowercase().trim()
        if (mime.isNotBlank() && mime != "application/octet-stream") return mime
        val ext = file.name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
    }

    /** Category check on the effective MIME + filename extension. */
    fun isImage(file: FileDto): Boolean {
        val mime = effectiveMime(file)
        val lower = file.name.lowercase()
        return mime.startsWith("image/") || imageExtensions.any { lower.endsWith(it) }
    }

    fun isPdf(file: FileDto): Boolean =
        effectiveMime(file) == "application/pdf" || file.name.lowercase().endsWith(".pdf")

    /** Containers Android's MediaPlayer (VideoView) can actually play. */
    private val playableVideoExtensions = listOf(".mp4", ".webm", ".mov", ".m4v", ".3gp", ".ogv")

    fun isPlayableVideo(file: FileDto): Boolean {
        val lower = file.name.lowercase()
        if (playableVideoExtensions.any { lower.endsWith(it) }) return true
        val mime = effectiveMime(file)
        return mime == "video/mp4" || mime == "video/webm" || mime == "video/3gpp" ||
            mime == "video/quicktime" || mime == "video/x-m4v"
    }

    /** True when the in-app preview dialog can render this file type. */
    fun isPreviewableInApp(file: FileDto): Boolean =
        isImage(file) || isPdf(file) || isPlayableVideo(file)

    private val imageExtensions = listOf(".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp", ".avif", ".heic", ".heif")

    /**
     * Launch the default app for [localFile]. Returns false when no app
     * can handle the type (caller surfaces an error instead).
     */
    fun open(context: Context, localFile: File, mimeType: String): Boolean {
        if (!localFile.exists()) return false
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", localFile)
        }.getOrNull() ?: return false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
