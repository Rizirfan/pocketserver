package com.pocketdrive.nativebridge

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import expo.modules.kotlin.Promise
import expo.modules.kotlin.exception.Exceptions
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

@OptIn(UnstableApi::class)
class PocketDriveModule : Module() {

  private val context: Context
    get() = appContext.reactContext ?: throw Exceptions.ReactContextLost()

  private val secureVault by lazy { SecureVault(context) }
  private val mainHandler = Handler(Looper.getMainLooper())
  private val ioExecutor = Executors.newCachedThreadPool()

  private var pendingPickDocsPromise: Promise? = null
  private var pendingPickFolderPromise: Promise? = null

  // Dedicated module-level Media3 audio player so music/audio keeps playing across screens.
  private val audioHttpFactory = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
  private var audioPlayer: ExoPlayer? = null
  private var audioTitle: String = ""
  private var audioUrl: String = ""
  private val audioTicker = object : Runnable {
    override fun run() {
      emitAudioStatus()
      if (audioPlayer?.isPlaying == true) {
        mainHandler.postDelayed(this, 350L)
      }
    }
  }

  private fun ensureAudioPlayer(): ExoPlayer {
    audioPlayer?.let { return it }
    val p = ExoPlayer.Builder(context)
      .setMediaSourceFactory(
        DefaultMediaSourceFactory(DefaultDataSource.Factory(context, audioHttpFactory))
      )
      .build()
    p.addListener(object : Player.Listener {
      override fun onIsPlayingChanged(isPlaying: Boolean) {
        emitAudioStatus()
        mainHandler.removeCallbacks(audioTicker)
        if (isPlaying) mainHandler.post(audioTicker)
      }

      override fun onPlaybackStateChanged(playbackState: Int) {
        emitAudioStatus()
      }

      override fun onPlayerError(error: PlaybackException) {
        sendEvent(
          "onAudioStatus",
          mapOf(
            "active" to true,
            "title" to audioTitle,
            "uri" to audioUrl,
            "isPlaying" to false,
            "positionMs" to p.currentPosition.coerceAtLeast(0L),
            "durationMs" to p.duration.coerceAtLeast(0L),
            "isBuffering" to false,
            "error" to (error.message ?: "Audio playback failed")
          )
        )
      }
    })
    audioPlayer = p
    return p
  }

  private fun emitAudioStatus() {
    val p = audioPlayer ?: return
    sendEvent(
      "onAudioStatus",
      mapOf(
        "active" to audioUrl.isNotEmpty(),
        "title" to audioTitle,
        "uri" to audioUrl,
        "isPlaying" to p.isPlaying,
        "positionMs" to p.currentPosition.coerceAtLeast(0L),
        "durationMs" to p.duration.coerceAtLeast(0L),
        "isBuffering" to (p.playbackState == Player.STATE_BUFFERING),
        "ended" to (p.playbackState == Player.STATE_ENDED),
        "error" to null
      )
    )
  }

  override fun definition() = ModuleDefinition {
    Name("PocketDriveNative")

    Events("onAudioStatus")

    OnDestroy {
      mainHandler.post {
        mainHandler.removeCallbacks(audioTicker)
        audioPlayer?.release()
        audioPlayer = null
      }
      ioExecutor.shutdownNow()
    }

    OnActivityResult { _, payload ->
      if (payload.requestCode == PICK_DOCS_REQUEST_CODE) {
        val promise = pendingPickDocsPromise
        pendingPickDocsPromise = null
        if (payload.resultCode != Activity.RESULT_OK || payload.data == null) {
          promise?.resolve(emptyList<Map<String, Any>>())
          return@OnActivityResult
        }
        val picked = mutableListOf<Map<String, Any>>()
        val intentData = payload.data!!
        val clip = intentData.clipData
        if (clip != null && clip.itemCount > 0) {
          for (i in 0 until clip.itemCount) {
            clip.getItemAt(i).uri?.let { picked.add(describePickedUri(it)) }
          }
        } else {
          intentData.data?.let { picked.add(describePickedUri(it)) }
        }
        promise?.resolve(picked)
      } else if (payload.requestCode == PICK_FOLDER_REQUEST_CODE) {
        val promise = pendingPickFolderPromise
        pendingPickFolderPromise = null
        val treeUri = payload.data?.data
        if (payload.resultCode != Activity.RESULT_OK || treeUri == null) {
          promise?.resolve(null)
          return@OnActivityResult
        }
        runCatching {
          context.contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION
          )
        }
        val files = collectTreeFiles(treeUri)
        promise?.resolve(
          mapOf(
            "treeUri" to treeUri.toString(),
            "files" to files
          )
        )
      }
    }

    // ---- Rust Core & SQLite ----

    AsyncFunction("initRustCoreAsync") {
      RustBridge.ensureInitialized(context)
    }

    AsyncFunction("saveMovieProgressAsync") { movieName: String, posMs: Long, durMs: Long ->
      RustBridge.ensureInitialized(context)
      RustBridge.saveMovieProgressJson(movieName, posMs, durMs, System.currentTimeMillis())
    }

    AsyncFunction("listMovieProgressAsync") {
      RustBridge.ensureInitialized(context)
      RustBridge.listMovieProgressJson()
    }

    AsyncFunction("parseMovieMetadataBatchAsync") { itemsJson: String ->
      RustBridge.parseMovieMetadataJson(itemsJson)
    }

    AsyncFunction("upsertFolderContentsAsync") { payloadJson: String ->
      RustBridge.ensureInitialized(context)
      RustBridge.upsertFolderContentsJson(payloadJson)
    }

    AsyncFunction("listCachedFilesAsync") { folderId: String, offlineOnly: Boolean ->
      RustBridge.ensureInitialized(context)
      RustBridge.listCachedFilesJson(folderId, offlineOnly)
    }

    AsyncFunction("setFileOfflineStateAsync") { fileId: String, pinned: Boolean, localPath: String ->
      RustBridge.ensureInitialized(context)
      RustBridge.setFileOfflineStateJson(fileId, pinned, localPath)
    }

    AsyncFunction("upsertTransferAsync") { transferJson: String ->
      RustBridge.ensureInitialized(context)
      RustBridge.upsertTransferJson(transferJson)
    }

    AsyncFunction("listTransfersAsync") {
      RustBridge.ensureInitialized(context)
      RustBridge.listTransfersJson()
    }

    AsyncFunction("clearFinishedTransfersAsync") {
      RustBridge.ensureInitialized(context)
      RustBridge.clearFinishedTransfersJson()
    }

    AsyncFunction("saveServerConnectionAsync") { connJson: String ->
      RustBridge.ensureInitialized(context)
      RustBridge.saveServerConnectionJson(connJson)
    }

    AsyncFunction("downloadFileVerifiedAsync") {
        downloadUrl: String,
        token: String,
        fingerprint: String,
        filename: String,
        expectedSha256: String,
        isOfflinePin: Boolean,
        promise: Promise ->
      ioExecutor.execute {
        val dir = File(
          context.filesDir,
          if (isOfflinePin) "offline_vault" else "preview_cache"
        )
        if (!dir.exists()) dir.mkdirs()
        val safeName = filename.replace(Regex("""[^a-zA-Z0-9._-]"""), "_").ifBlank { "file.bin" }
        val outPath = File(dir, "${System.currentTimeMillis()}_$safeName").absolutePath
        val raw = RustBridge.downloadFileVerifiedJson(
          downloadUrl,
          token,
          fingerprint,
          outPath,
          expectedSha256
        )
        promise.resolve(raw)
      }
    }

    // ---- LAN mDNS & Secure Vault ----

    AsyncFunction("discoverServerAsync") { timeoutMs: Long, promise: Promise ->
      LanDiscovery.discoverOnce(context, timeoutMs.coerceIn(1000L, 10_000L)) { result ->
        promise.resolve(result)
      }
    }

    AsyncFunction("setSecureSecretAsync") { key: String, value: String ->
      secureVault.setSecret(key, value)
      true
    }

    AsyncFunction("getSecureSecretAsync") { key: String ->
      secureVault.getSecret(key)
    }

    AsyncFunction("removeSecureSecretAsync") { key: String ->
      secureVault.removeSecret(key)
      true
    }

    // ---- Background Audio Player (Media3) ----

    AsyncFunction("playAudioAsync") { uri: String, title: String, token: String, promise: Promise ->
      mainHandler.post {
        try {
          if (token.isNotBlank()) {
            audioHttpFactory.setDefaultRequestProperties(mapOf("Authorization" to "Bearer $token"))
          } else {
            audioHttpFactory.setDefaultRequestProperties(emptyMap())
          }
          val player = ensureAudioPlayer()
          audioTitle = title
          audioUrl = uri
          player.setMediaItem(MediaItem.fromUri(Uri.parse(uri)))
          player.prepare()
          player.playWhenReady = true
          player.play()
          emitAudioStatus()
          promise.resolve(true)
        } catch (e: Exception) {
          promise.reject("E_AUDIO", e.message, e)
        }
      }
    }

    AsyncFunction("setAudioPausedAsync") { paused: Boolean ->
      mainHandler.post {
        val p = audioPlayer ?: return@post
        p.playWhenReady = !paused
        if (paused) p.pause()
        else {
          if (p.playbackState == Player.STATE_ENDED) p.seekTo(0L)
          p.play()
        }
        emitAudioStatus()
      }
      true
    }

    AsyncFunction("seekAudioAsync") { posMs: Long ->
      mainHandler.post {
        audioPlayer?.seekTo(posMs.coerceAtLeast(0L))
        emitAudioStatus()
      }
      true
    }

    AsyncFunction("setAudioSpeedAsync") { speed: Float ->
      mainHandler.post {
        audioPlayer?.playbackParameters = PlaybackParameters(speed.coerceIn(0.5f, 2.5f))
      }
      true
    }

    AsyncFunction("stopAudioAsync") {
      mainHandler.post {
        mainHandler.removeCallbacks(audioTicker)
        audioPlayer?.stop()
        audioPlayer?.clearMediaItems()
        audioUrl = ""
        audioTitle = ""
        sendEvent("onAudioStatus", mapOf("active" to false, "isPlaying" to false))
      }
      true
    }

    // ---- Pickers, Share Receiver & Native Uploads ----

    AsyncFunction("pickDocumentsAsync") { promise: Promise ->
      val activity = appContext.currentActivity
      if (activity == null) {
        promise.reject("E_NO_ACTIVITY", "Current activity unavailable", null)
        return@AsyncFunction
      }
      if (pendingPickDocsPromise != null) {
        promise.reject("E_BUSY", "Document picker already open", null)
        return@AsyncFunction
      }
      pendingPickDocsPromise = promise
      val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "*/*"
        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
      }
      activity.startActivityForResult(intent, PICK_DOCS_REQUEST_CODE)
    }

    AsyncFunction("pickFolderTreeAsync") { promise: Promise ->
      val activity = appContext.currentActivity
      if (activity == null) {
        promise.reject("E_NO_ACTIVITY", "Current activity unavailable", null)
        return@AsyncFunction
      }
      if (pendingPickFolderPromise != null) {
        promise.reject("E_BUSY", "Folder picker already open", null)
        return@AsyncFunction
      }
      pendingPickFolderPromise = promise
      val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
      activity.startActivityForResult(intent, PICK_FOLDER_REQUEST_CODE)
    }

    AsyncFunction("getPendingSharedIntentAsync") {
      val activity = appContext.currentActivity ?: return@AsyncFunction null
      val intent = activity.intent ?: return@AsyncFunction null
      val action = intent.action ?: return@AsyncFunction null
      if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) {
        return@AsyncFunction null
      }
      val items = mutableListOf<Map<String, Any>>()
      val text = intent.getStringExtra(Intent.EXTRA_TEXT)
      if (action == Intent.ACTION_SEND) {
        @Suppress("DEPRECATION")
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        if (uri != null) items.add(describePickedUri(uri))
      } else {
        @Suppress("DEPRECATION")
        val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
        uris?.forEach { items.add(describePickedUri(it)) }
      }
      // Consume once so rotation/reload doesn't re-trigger.
      activity.intent = Intent(Intent.ACTION_MAIN)
      mapOf("text" to text, "items" to items)
    }

    AsyncFunction("uploadFileNativeAsync") {
        uploadUrl: String,
        token: String,
        contentUri: String,
        filename: String,
        mimeType: String,
        folderId: String,
        promise: Promise ->
      ioExecutor.execute {
        val result = uploadUriMultipart(uploadUrl, token, contentUri, filename, mimeType, folderId)
        promise.resolve(result)
      }
    }

    AsyncFunction("uploadTextContentAsync") {
        uploadUrl: String,
        token: String,
        filename: String,
        mimeType: String,
        textContent: String,
        folderId: String,
        promise: Promise ->
      ioExecutor.execute {
        val bytes = textContent.toByteArray(Charsets.UTF_8)
        val result = uploadBytesMultipart(uploadUrl, token, bytes, filename, mimeType, folderId)
        promise.resolve(result)
      }
    }

    // ---- Built-In Document, PDF, ZIP & System Helpers ----

    AsyncFunction("readLocalTextAsync") { localPath: String, maxBytes: Int, promise: Promise ->
      ioExecutor.execute {
        try {
          val file = File(localPath)
          if (!file.exists()) {
            promise.resolve("""{"ok":false,"error":"File not found"}""")
            return@execute
          }
          val limit = maxBytes.coerceIn(1024, 2 * 1024 * 1024)
          val totalSize = file.length()
          val truncated = totalSize > limit
          val toRead = minOf(totalSize, limit.toLong()).toInt()
          val buf = ByteArray(toRead)
          FileInputStream(file).use { fis ->
            var offset = 0
            while (offset < toRead) {
              val n = fis.read(buf, offset, toRead - offset)
              if (n <= 0) break
              offset += n
            }
          }
          val obj = JSONObject()
          obj.put("ok", true)
          obj.put("text", String(buf, Charsets.UTF_8))
          obj.put("truncated", truncated)
          obj.put("totalBytes", totalSize)
          promise.resolve(obj.toString())
        } catch (e: Exception) {
          promise.resolve(JSONObject().put("ok", false).put("error", e.message ?: "Read failed").toString())
        }
      }
    }

    AsyncFunction("getPdfInfoAsync") { localPath: String, promise: Promise ->
      ioExecutor.execute {
        try {
          val file = File(localPath)
          val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
          pfd.use {
            PdfRenderer(it).use { renderer ->
              promise.resolve(JSONObject().put("ok", true).put("pageCount", renderer.pageCount).toString())
            }
          }
        } catch (e: Exception) {
          promise.resolve(JSONObject().put("ok", false).put("error", e.message ?: "Invalid PDF").toString())
        }
      }
    }

    AsyncFunction("renderPdfPageAsync") { localPath: String, pageIndex: Int, targetWidth: Int, promise: Promise ->
      ioExecutor.execute {
        try {
          val file = File(localPath)
          val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
          pfd.use {
            PdfRenderer(it).use { renderer ->
              if (pageIndex < 0 || pageIndex >= renderer.pageCount) {
                promise.resolve(null)
                return@execute
              }
              renderer.openPage(pageIndex).use { page ->
                val w = targetWidth.coerceIn(320, 1800)
                val h = ((w.toFloat() / page.width.coerceAtLeast(1)) * page.height).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                val outDir = File(context.cacheDir, "pdf_pages").apply { mkdirs() }
                val outFile = File(outDir, "${file.name.hashCode()}_p$pageIndex.png")
                FileOutputStream(outFile).use { fos ->
                  bmp.compress(Bitmap.CompressFormat.PNG, 90, fos)
                }
                bmp.recycle()
                promise.resolve(Uri.fromFile(outFile).toString())
              }
            }
          }
        } catch (_: Exception) {
          promise.resolve(null)
        }
      }
    }

    AsyncFunction("readZipEntriesAsync") { localPath: String, promise: Promise ->
      ioExecutor.execute {
        try {
          val entries = JSONArray()
          ZipInputStream(BufferedInputStream(FileInputStream(localPath))).use { zis ->
            var entry = zis.nextEntry
            var count = 0
            while (entry != null && count < 500) {
              val obj = JSONObject()
              obj.put("name", entry.name)
              obj.put("isDirectory", entry.isDirectory)
              obj.put("size", entry.size)
              obj.put("compressedSize", entry.compressedSize)
              entries.put(obj)
              zis.closeEntry()
              entry = zis.nextEntry
              count++
            }
          }
          promise.resolve(JSONObject().put("ok", true).put("entries", entries).toString())
        } catch (e: Exception) {
          promise.resolve(JSONObject().put("ok", false).put("error", e.message ?: "Unable to read archive").toString())
        }
      }
    }

    AsyncFunction("extractZipEntryTextAsync") { localPath: String, entryName: String, promise: Promise ->
      ioExecutor.execute {
        try {
          ZipInputStream(BufferedInputStream(FileInputStream(localPath))).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
              if (entry.name == entryName && !entry.isDirectory) {
                val baos = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (total < 512 * 1024) {
                  val n = zis.read(buf)
                  if (n <= 0) break
                  baos.write(buf, 0, n)
                  total += n
                }
                promise.resolve(
                  JSONObject().put("ok", true).put("text", baos.toString("UTF-8")).toString()
                )
                return@execute
              }
              zis.closeEntry()
              entry = zis.nextEntry
            }
          }
          promise.resolve(JSONObject().put("ok", false).put("error", "Entry not found").toString())
        } catch (e: Exception) {
          promise.resolve(JSONObject().put("ok", false).put("error", e.message ?: "Extract failed").toString())
        }
      }
    }

    AsyncFunction("saveToDownloadsAsync") { localPath: String, filename: String, mimeType: String, promise: Promise ->
      ioExecutor.execute {
        try {
          val src = File(localPath)
          if (!src.exists()) {
            promise.resolve(false)
            return@execute
          }
          val safeMime = mimeType.ifBlank { "application/octet-stream" }
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
              put(MediaStore.Downloads.DISPLAY_NAME, filename)
              put(MediaStore.Downloads.MIME_TYPE, safeMime)
              put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PockDrive")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
              resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(src).use { inp -> inp.copyTo(out) }
              }
              promise.resolve(true)
              return@execute
            }
          }
          val dlDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "PockDrive"
          ).apply { mkdirs() }
          FileInputStream(src).use { inp ->
            FileOutputStream(File(dlDir, filename)).use { out -> inp.copyTo(out) }
          }
          promise.resolve(true)
        } catch (_: Exception) {
          promise.resolve(false)
        }
      }
    }

    AsyncFunction("openExternalAsync") { urlOrPath: String, title: String, mimeType: String ->
      try {
        val uri = if (urlOrPath.startsWith("http://") || urlOrPath.startsWith("https://")) {
          Uri.parse(urlOrPath)
        } else {
          val file = File(urlOrPath)
          FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(uri, mimeType.ifBlank { "*/*" })
          putExtra("title", title)
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Open with").apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        true
      } catch (_: Exception) {
        false
      }
    }

    AsyncFunction("shareLocalFileAsync") { localPath: String, mimeType: String ->
      try {
        val file = File(localPath)
        if (!file.exists()) return@AsyncFunction false
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
          type = mimeType.ifBlank { "*/*" }
          putExtra(Intent.EXTRA_STREAM, uri)
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share file").apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        true
      } catch (_: Exception) {
        false
      }
    }

    AsyncFunction("getClipboardTextAsync") {
      val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      val item = cm?.primaryClip?.getItemAt(0)
      item?.coerceToText(context)?.toString() ?: ""
    }

    AsyncFunction("setClipboardTextAsync") { text: String ->
      val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      cm?.setPrimaryClip(ClipData.newPlainText("Pock Drive", text))
      true
    }

    AsyncFunction("requestCameraPermissionAsync") { promise: Promise ->
      val pm = appContext.permissions
      if (pm == null) {
        promise.resolve(
          ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        )
        return@AsyncFunction
      }
      pm.askForPermissions({
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
          PackageManager.PERMISSION_GRANTED
        promise.resolve(granted)
      }, Manifest.permission.CAMERA)
    }

    AsyncFunction("setFullscreenLandscapeAsync") { enabled: Boolean ->
      val activity = appContext.currentActivity ?: return@AsyncFunction false
      mainHandler.post {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (enabled) {
          controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
          controller.hide(WindowInsetsCompat.Type.systemBars())
          activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
          controller.show(WindowInsetsCompat.Type.systemBars())
          activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
      }
      true
    }

    AsyncFunction("setImmersiveBarsAsync") { hide: Boolean ->
      val activity = appContext.currentActivity ?: return@AsyncFunction false
      mainHandler.post {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (hide) {
          controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
          controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
          controller.show(WindowInsetsCompat.Type.systemBars())
        }
      }
      true
    }

    View(PocketDriveVideoView::class) {
      Name("PocketDriveVideoView")
      Events("onStatus", "onTap")
      Prop("uri") { view: PocketDriveVideoView, uri: String? -> view.setUri(uri) }
      Prop("paused") { view: PocketDriveVideoView, paused: Boolean? -> view.setPaused(paused == true) }
      Prop("seekToMs") { view: PocketDriveVideoView, pos: Double? -> view.setSeekToMs(pos) }
      Prop("playbackSpeed") { view: PocketDriveVideoView, speed: Float? -> view.setPlaybackSpeed(speed) }
      Prop("fitCover") { view: PocketDriveVideoView, cover: Boolean? -> view.setFitCover(cover == true) }
      Prop("headersJson") { view: PocketDriveVideoView, hdr: String? -> view.setHeadersJson(hdr) }
    }

    View(PocketDriveZoomImageView::class) {
      Name("PocketDriveZoomImageView")
      Events("onSingleTap", "onZoomChange")
      Prop("uri") { view: PocketDriveZoomImageView, uri: String? -> view.setUri(uri) }
      Prop("authToken") { view: PocketDriveZoomImageView, tok: String? -> view.setAuthToken(tok) }
    }

    View(PocketDriveQrScannerView::class) {
      Name("PocketDriveQrScannerView")
      Events("onQrScanned")
      Prop("active") { view: PocketDriveQrScannerView, active: Boolean? -> view.setActive(active != false) }
    }
  }

  private fun describePickedUri(uri: Uri): Map<String, Any> {
    var name = "file"
    var size = 0L
    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
    context.contentResolver.query(
      uri,
      arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
      null,
      null,
      null
    )?.use { cursor ->
      if (cursor.moveToFirst()) {
        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
      }
    }
    return mapOf(
      "contentUri" to uri.toString(),
      "filename" to name,
      "mimeType" to mime,
      "sizeBytes" to size
    )
  }

  private fun collectTreeFiles(treeUri: Uri): List<Map<String, Any>> {
    val result = mutableListOf<Map<String, Any>>()
    fun walk(docId: String, prefix: String) {
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
      context.contentResolver.query(
        childrenUri,
        arrayOf(
          DocumentsContract.Document.COLUMN_DOCUMENT_ID,
          DocumentsContract.Document.COLUMN_DISPLAY_NAME,
          DocumentsContract.Document.COLUMN_MIME_TYPE,
          DocumentsContract.Document.COLUMN_SIZE
        ),
        null,
        null,
        null
      )?.use { c ->
        while (c.moveToNext() && result.size < 300) {
          val id = c.getString(0)
          val name = c.getString(1) ?: "item"
          val mime = c.getString(2) ?: "application/octet-stream"
          val size = c.getLong(3)
          if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
            walk(id, if (prefix.isEmpty()) name else "$prefix/$name")
          } else {
            val itemUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
            result.add(
              mapOf(
                "contentUri" to itemUri.toString(),
                "filename" to name,
                "relativePath" to if (prefix.isEmpty()) name else "$prefix/$name",
                "mimeType" to mime,
                "sizeBytes" to size
              )
            )
          }
        }
      }
    }
    runCatching {
      val rootId = DocumentsContract.getTreeDocumentId(treeUri)
      walk(rootId, "")
    }
    return result
  }

  private fun uploadUriMultipart(
    uploadUrl: String,
    token: String,
    contentUri: String,
    filename: String,
    mimeType: String,
    folderId: String
  ): String {
    return try {
      val bytes = context.contentResolver.openInputStream(Uri.parse(contentUri))?.use {
        it.readBytes()
      } ?: return """{"ok":false,"error":"Unable to open local file"}"""
      uploadBytesMultipart(uploadUrl, token, bytes, filename, mimeType, folderId)
    } catch (e: Exception) {
      JSONObject().put("ok", false).put("error", e.message ?: "Upload failed").toString()
    }
  }

  private fun uploadBytesMultipart(
    uploadUrl: String,
    token: String,
    bytes: ByteArray,
    filename: String,
    mimeType: String,
    folderId: String
  ): String {
    val boundary = "----PockDrive${UUID.randomUUID().toString().replace("-", "")}"
    var conn: HttpURLConnection? = null
    return try {
      conn = (URL(uploadUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        doOutput = true
        connectTimeout = 10_000
        readTimeout = 60_000
        if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
        setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
      }
      val folderPart = if (folderId.isNotBlank()) {
        "--$boundary\r\nContent-Disposition: form-data; name=\"folder_id\"\r\n\r\n$folderId\r\n"
      } else {
        ""
      }
      val header = folderPart +
        "--$boundary\r\n" +
        "Content-Disposition: form-data; name=\"file\"; filename=\"${filename.replace("\"", "_")}\"\r\n" +
        "Content-Type: ${mimeType.ifBlank { "application/octet-stream" }}\r\n\r\n"
      val footer = "\r\n--$boundary--\r\n"
      val headerBytes = header.toByteArray(Charsets.UTF_8)
      val footerBytes = footer.toByteArray(Charsets.UTF_8)
      conn.setFixedLengthStreamingMode(headerBytes.size.toLong() + bytes.size.toLong() + footerBytes.size.toLong())
      DataOutputStream(conn.outputStream).use { out ->
        out.write(headerBytes)
        out.write(bytes)
        out.write(footerBytes)
        out.flush()
      }
      val code = conn.responseCode
      val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
        ?.bufferedReader()?.use { it.readText() }.orEmpty()
      val outJson = JSONObject()
      outJson.put("ok", code in 200..299)
      outJson.put("status", code)
      if (code !in 200..299) {
        outJson.put("error", body.ifBlank { "HTTP $code" })
      } else {
        outJson.put("body", body)
      }
      outJson.toString()
    } catch (e: Exception) {
      JSONObject().put("ok", false).put("error", e.message ?: "Upload failed").toString()
    } finally {
      conn?.disconnect()
    }
  }

  companion object {
    private const val PICK_DOCS_REQUEST_CODE = 51001
    private const val PICK_FOLDER_REQUEST_CODE = 51002
  }
}
