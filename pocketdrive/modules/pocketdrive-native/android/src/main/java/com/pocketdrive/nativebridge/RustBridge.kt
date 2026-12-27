package com.pocketdrive.nativebridge

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Safe JNI wrapper around `libpocketdrive_core.so`.
 */
object RustBridge {
  val isLoaded: Boolean = try {
    System.loadLibrary("pocketdrive_core")
    true
  } catch (_: UnsatisfiedLinkError) {
    false
  }

  private var initialized = false

  @Synchronized
  fun ensureInitialized(context: Context): Boolean {
    if (!isLoaded) return false
    if (initialized) return true
    val dbFile = File(context.filesDir, "pocketdrive.db")
    val res = parseEnvelope(initDatabase(dbFile.absolutePath))
    initialized = res.optBoolean("ok", false)
    return initialized
  }

  fun saveMovieProgressJson(
    movieName: String,
    positionMs: Long,
    durationMs: Long,
    updatedAtMs: Long
  ): String {
    if (!initialized) return """{"ok":false,"error":"Rust core not initialized"}"""
    return saveMovieProgress(movieName, positionMs, durationMs, updatedAtMs)
  }

  fun listMovieProgressJson(): String {
    if (!initialized) return """{"ok":false,"error":"Rust core not initialized"}"""
    return listMovieProgress()
  }

  fun parseMovieMetadataJson(itemsJson: String): String {
    if (!isLoaded) return """{"ok":false,"error":"Rust core not loaded"}"""
    return parseMovieMetadataBatch(itemsJson)
  }

  fun upsertFolderContentsJson(payloadJson: String): String {
    if (!initialized) return """{"ok":false,"error":"Rust core not initialized"}"""
    return upsertFolderContents(payloadJson)
  }

  fun listCachedFilesJson(folderId: String, offlineOnly: Boolean): String {
    if (!initialized) return """{"ok":false,"error":"Rust core not initialized"}"""
    return listCachedFiles(folderId, if (offlineOnly) 1L else 0L)
  }

  fun setFileOfflineStateJson(fileId: String, pinned: Boolean, localPath: String): String {
    if (!initialized) return """{"ok":false,"error":"Rust core not initialized"}"""
    return setFileOfflineState(fileId, if (pinned) 1L else 0L, localPath)
  }

  fun upsertTransferJson(transferJson: String): String {
    if (!initialized) return """{"ok":false,"error":"Rust core not initialized"}"""
    return upsertTransfer(transferJson)
  }

  fun listTransfersJson(): String {
    if (!initialized) return """{"ok":false,"error":"Rust core not initialized"}"""
    return listTransfers()
  }

  fun clearFinishedTransfersJson(): String {
    if (!initialized) return """{"ok":false,"error":"Rust core not initialized"}"""
    return clearFinishedTransfers()
  }

  fun saveServerConnectionJson(connJson: String): String {
    if (!initialized) return """{"ok":false,"error":"Rust core not initialized"}"""
    return saveServerConnection(connJson)
  }

  fun downloadFileVerifiedJson(
    downloadUrl: String,
    token: String,
    fingerprint: String,
    outputPath: String,
    expectedSha256: String
  ): String {
    if (!isLoaded) return """{"ok":false,"error":"Rust core not loaded"}"""
    return downloadFileVerified(downloadUrl, token, fingerprint, outputPath, expectedSha256)
  }

  private fun parseEnvelope(raw: String): JSONObject =
    try {
      JSONObject(raw)
    } catch (_: Exception) {
      JSONObject().put("ok", false).put("error", raw)
    }

  private external fun initDatabase(dbPath: String): String
  private external fun saveMovieProgress(
    movieName: String,
    positionMs: Long,
    durationMs: Long,
    updatedAtMs: Long
  ): String
  private external fun listMovieProgress(): String
  private external fun parseMovieMetadataBatch(itemsJson: String): String
  private external fun upsertFolderContents(payloadJson: String): String
  private external fun listCachedFiles(folderId: String, offlineOnly: Long): String
  private external fun setFileOfflineState(fileId: String, pinned: Long, localPath: String): String
  private external fun upsertTransfer(transferJson: String): String
  private external fun listTransfers(): String
  private external fun clearFinishedTransfers(): String
  private external fun saveServerConnection(connJson: String): String
  private external fun downloadFileVerified(
    downloadUrl: String,
    token: String,
    fingerprint: String,
    outputPath: String,
    expectedSha256: String
  ): String
}
