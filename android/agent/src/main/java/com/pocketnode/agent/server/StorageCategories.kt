package com.pocketnode.agent.server

/**
 * Physical storage layout on the server phone:
 *
 *   PocketNode/
 *   ├─ Images/      (photos)
 *   ├─ Videos/      (video files)
 *   ├─ Audio/       (music / audio files)
 *   ├─ Documents/   (pdf, office docs, text, …)
 *   ├─ Others/      (archives, everything else)
 *   └─ .pocketnode/ (internal: tmp uploads, backups, trash — not user files)
 *
 * `PocketNode/` is created in the phone's visible storage
 * (`/storage/emulated/0/PocketNode`) when the user grants "All files access";
 * otherwise the same layout lives in the app's external files area
 * (`Android/data/com.pocketnode.agent/files/PocketNode`). User files are
 * never stored in the app cache.
 */
object StorageCategories {
    const val IMAGES = "Images"
    const val VIDEOS = "Videos"
    const val AUDIO = "Audio"
    const val DOCUMENTS = "Documents"
    const val OTHERS = "Others"

    val ALL = listOf(IMAGES, VIDEOS, AUDIO, DOCUMENTS, OTHERS)

    private val imageExts = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "heic", "heif", "avif", "ico", "tiff", "tif")
    private val videoExts = setOf("mp4", "mkv", "webm", "mov", "3gp", "avi", "m4v", "ts", "wmv", "flv")
    private val audioExts = setOf("mp3", "wav", "ogg", "flac", "m4a", "aac", "opus", "mid", "midi", "amr", "ape", "wma", "aiff", "aif")
    private val docExts = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "rtf", "odt", "ods", "odp",
        "epub", "mobi",
    )

    fun categoryFor(mimeType: String?, filename: String): String {
        val mime = mimeType?.lowercase().orEmpty()
        when {
            mime.startsWith("image/") -> return IMAGES
            mime.startsWith("video/") -> return VIDEOS
            mime.startsWith("audio/") -> return AUDIO
            mime == "application/pdf" -> return DOCUMENTS
            mime.startsWith("text/") -> return DOCUMENTS
            mime.contains("msword") || mime.contains("wordprocessing") || mime.contains("spreadsheet") ||
                mime.contains("presentation") || mime.contains("ms-excel") || mime.contains("ms-powerpoint") ||
                mime.contains("officedocument") || mime.contains("opendocument") -> return DOCUMENTS
        }
        val ext = filename.substringAfterLast('.', "").lowercase()
        return when (ext) {
            in imageExts -> IMAGES
            in videoExts -> VIDEOS
            in audioExts -> AUDIO
            in docExts -> DOCUMENTS
            else -> OTHERS
        }
    }
}
