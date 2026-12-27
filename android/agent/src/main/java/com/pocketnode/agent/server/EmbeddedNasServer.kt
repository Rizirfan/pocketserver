package com.pocketnode.agent.server

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.pocketnode.agent.service.AgentLogBuffer
import com.pocketnode.core.network.auth.SecureSessionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class EmbeddedServerState(
    val running: Boolean = false,
    val port: Int = 8443,
    val error: String? = null,
    val startedAtMs: Long = 0L,
)

enum class NasServerAction { START, STOP, RESTART }

/**
 * Native in-app NAS HTTP server running inside the Agent app.
 *
 * Replaces the Termux+Python backend for on-device use: no Termux, no Tailscale
 * required (reachable over the same Wi-Fi/LAN). It implements the exact
 * `/api/v1/...` contract used by the Agent, Client (User) and Web apps, with
 * metadata in SQLite ([NasStore]) and file bytes on the phone's storage.
 * The standalone Python backend in `backend/` remains supported for desktop/
 * Termux deployments and is API-compatible.
 */
class EmbeddedNasServer(private val appContext: Context, private val portProvider: () -> Int) {

    // Recreated on start/restart if the storage root changed (e.g. the user
    // just granted All-files access, switching to visible /sdcard/PocketNode);
    // recreation also runs the legacy-layout migration in NasStore.
    @Volatile private var store = NasStore(appContext)
    private val agentPrefs by lazy { SecureSessionStore(appContext, "pocketnode_agent_prefs") }
    private val gson = Gson()

    private val jellyfinHandler by lazy {
        JellyfinCompatHandler(
            serverIdProvider = {
                agentPrefs.serverId.ifBlank {
                    agentPrefs.getOrCreateDeviceIdentifier().also { agentPrefs.serverId = it }
                }
            },
            portProvider = portProvider,
            moviesDirProvider = { moviesDir() },
            movieExtensions = movieExtensions,
            cleanTitle = { cleanMovieTitle(it) },
            mimeFor = { name, fallback -> mimeFor(name, fallback) },
            writeJson = { sock, status, json -> writeJson(sock, status, json) },
            writeRaw = { sock, status, reason, contentType, body -> writeRaw(sock, status, reason, contentType, body) },
            writeEmpty = { sock, status -> writeEmpty(sock, status) },
            streamFile = { sock, file, mime, displayName, etag ->
                // Request object is supplied by handleJellyfin via thread-local.
                val activeReq = activeJellyfinReq.get()
                if (activeReq != null) {
                    streamDownload(
                        socket = sock,
                        req = activeReq,
                        file = file,
                        mime = mime,
                        displayName = displayName,
                        inline = true,
                        etag = etag,
                        username = "jellyfin",
                    )
                }
            },
        )
    }
    private val activeJellyfinReq = ThreadLocal<Request?>()

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var acceptThread: Thread? = null
    private val executor = Executors.newCachedThreadPool { r ->
        Thread(r, "pocketnode-nas-http").apply { isDaemon = true }
    }
    @Volatile private var startedAtMs: Long = 0L

    val isRunning: Boolean get() = serverSocket?.isClosed == false

    @Synchronized
    fun start(): EmbeddedServerState {
        if (isRunning) return currentState()
        refreshStoreIfRootChanged()
        moviesDir()
        val port = portProvider()
        return try {
            val socket = ServerSocket()
            socket.reuseAddress = true
            socket.bind(InetSocketAddress("0.0.0.0", port))
            serverSocket = socket
            startedAtMs = System.currentTimeMillis()
            acceptThread = Thread({ acceptLoop(socket) }, "pocketnode-nas-accept").apply {
                isDaemon = true
                start()
            }
            AgentLogBuffer.log("INFO", "Embedded NAS server listening on 0.0.0.0:$port (no Termux required)")
            _state.value = EmbeddedServerState(true, port, null, startedAtMs)
            _state.value
        } catch (ex: Exception) {
            AgentLogBuffer.log("ERROR", "Embedded NAS server failed to start: ${ex.message}")
            _state.value = EmbeddedServerState(false, port, ex.message ?: "bind failed")
            _state.value
        }
    }

    @Synchronized
    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread = null
        _state.value = EmbeddedServerState(false, portProvider(), null, 0L)
        AgentLogBuffer.log("INFO", "Embedded NAS server stopped")
    }

    @Synchronized
    fun restart(): EmbeddedServerState {
        stop()
        refreshStoreIfRootChanged(force = true)
        return start()
    }

    private fun refreshStoreIfRootChanged(force: Boolean = false) {
        val expected = NasStore.primaryRoot(appContext)
        val current = store.storageRoot
        val changed = runCatching { expected.canonicalPath != current.canonicalPath }.getOrDefault(true)
        if (force || changed) {
            store = NasStore(appContext)
            AgentLogBuffer.log("INFO", "NAS storage root: ${store.storageRoot.absolutePath}")
        }
    }

    private fun currentState(): EmbeddedServerState =
        _state.value.copy(running = isRunning, port = portProvider())

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            try {
                val client = socket.accept()
                executor.execute { handleClient(client) }
            } catch (ex: Exception) {
                if (!socket.isClosed) {
                    AgentLogBuffer.log("ERROR", "Accept loop error: ${ex.message}")
                }
                break
            }
        }
    }

    // ---------- HTTP transport ----------

    private class ApiException(val status: Int, val code: String, message: String) : Exception(message)

    private fun err(status: Int, code: String, message: String): Nothing = throw ApiException(status, code, message)

    private data class Request(
        val method: String,
        val path: String,
        val segments: List<String>,
        val query: Map<String, String>,
        val headers: Map<String, String>,
        val bodyFile: File?,
        val remoteIp: String,
        val userAgent: String?,
    ) {
        fun bodyText(): String = bodyFile?.readText(Charsets.UTF_8) ?: ""
        fun header(name: String): String? = headers[name.lowercase()]
        fun q(name: String, default: String? = null): String? = query[name] ?: default
    }

    private fun handleClient(socket: Socket) {
        val remoteIp = socket.inetAddress?.hostAddress
        socket.use { sock ->
            try {
                runCatching {
                    sock.soTimeout = 30_000
                    sock.tcpNoDelay = true
                }
                val input = BufferedInputStream(sock.getInputStream(), 16 * 1024)
                var requestsServed = 0
                while (!sock.isClosed && requestsServed < 100) {
                    val requestLine = try {
                        readLine(input)
                    } catch (_: java.net.SocketTimeoutException) {
                        break
                    } ?: break
                    if (requestLine.isBlank()) continue
                    val parts = requestLine.split(" ")
                    if (parts.size < 2) { writeSimple(sock, 400, "Bad Request"); break }
                    val method = parts[0].uppercase()
                    val rawTarget = parts[1]
                    val version = parts.getOrNull(2)?.uppercase() ?: "HTTP/1.1"

                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val line = readLine(input) ?: break
                        if (line.isEmpty()) break
                        val idx = line.indexOf(':')
                        if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                    }

                    // Spool body to a temp file (streaming, low memory for large files).
                    var bodyFile: File? = null
                    val chunked = headers["transfer-encoding"]?.contains("chunked", true) == true
                    val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
                    if (method in listOf("POST", "PUT", "PATCH") && (chunked || contentLength > 0)) {
                        bodyFile = File.createTempFile("pn-body-", ".tmp", store.tmpDir)
                        spoolBody(input, bodyFile, if (chunked) -1L else contentLength)
                    }

                    val (path, queryString) = rawTarget.split("?", limit = 2).let {
                        it[0] to (it.getOrNull(1) ?: "")
                    }
                    val query = parseQuery(queryString)
                    val segments = path.split("/").filter { it.isNotEmpty() }.map { URLDecoder.decode(it, "UTF-8") }
                    val req = Request(method, path, segments, query, headers, bodyFile, remoteIp ?: "127.0.0.1", headers["user-agent"])
                    var keepAlive = version != "HTTP/1.0" &&
                        headers["connection"]?.equals("close", ignoreCase = true) != true
                    try {
                        route(sock, req)
                    } catch (ex: ApiException) {
                        writeJson(sock, ex.status, errorJson(ex.code, ex.message ?: "Request failed"))
                    } catch (ex: Exception) {
                        AgentLogBuffer.log("ERROR", "Unhandled error ${req.method} ${req.path}: ${ex.message}")
                        ex.printStackTrace()
                        writeJson(sock, 500, errorJson("INTERNAL_ERROR", ex.message ?: "Internal error"))
                        keepAlive = false
                    } finally {
                        bodyFile?.let { runCatching { it.delete() } }
                    }
                    requestsServed++
                    if (!keepAlive) break
                }
            } catch (_: java.net.SocketException) {
                // Client disconnected normally.
            } catch (ex: Exception) {
                AgentLogBuffer.log("ERROR", "Client error: ${ex.message}")
            }
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (!(b == '\r'.code && prev == -1)) sb.append(b.toChar())
            prev = b
        }
        return sb.toString()
    }

    /** Copies request body to [out]. length=-1 means chunked decoding. */
    private fun spoolBody(input: InputStream, out: File, length: Long) {
        out.outputStream().buffered().use { dest ->
            if (length >= 0) {
                var remaining = length
                val buf = ByteArray(16 * 1024)
                while (remaining > 0) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                    if (n <= 0) break
                    dest.write(buf, 0, n); remaining -= n
                }
            } else {
                while (true) {
                    val sizeLine = readLine(input)?.trim() ?: break
                    val size = sizeLine.toIntOrNull(16) ?: 0
                    if (size <= 0) {
                        // consume trailers until empty line
                        while (true) { val l = readLine(input); if (l.isNullOrEmpty()) break }
                        break
                    }
                    var remaining = size
                    val buf = ByteArray(16 * 1024)
                    while (remaining > 0) {
                        val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining.toLong()).toInt())
                        if (n <= 0) break
                        dest.write(buf, 0, n); remaining -= n
                    }
                    // trailing CRLF after chunk
                    val c1 = input.read(); if (c1 == '\r'.code) input.read()
                }
            }
        }
    }

    private fun parseQuery(qs: String): Map<String, String> {
        if (qs.isBlank()) return emptyMap()
        return qs.split("&").mapNotNull { pair ->
            val kv = pair.split("=", limit = 2)
            if (kv.isEmpty()) null else URLDecoder.decode(kv[0], "UTF-8") to
                URLDecoder.decode(kv.getOrElse(1) { "" }, "UTF-8")
        }.toMap()
    }

    private fun writeSimple(socket: Socket, status: Int, text: String) {
        val body = text.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status $text\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply { write(head.toByteArray(Charsets.ISO_8859_1)); write(body); flush() }
    }

    // ---------- web UI ----------

    private fun serveWebAsset(socket: Socket, requestPath: String): Boolean {
        val clean = requestPath.substringBefore('?').substringBefore('#')
        val rel = clean.trim('/').ifEmpty { "index.html" }
        if (rel.contains("..")) return false
        val assetPath = "webapp/$rel"
        return try {
            val bytes = appContext.assets.open(assetPath).use { it.readBytes() }
            val mime = when {
                rel.endsWith(".html") -> "text/html; charset=utf-8"
                rel.endsWith(".js") -> "application/javascript; charset=utf-8"
                rel.endsWith(".css") -> "text/css; charset=utf-8"
                rel.endsWith(".json") -> "application/json; charset=utf-8"
                rel.endsWith(".png") -> "image/png"
                rel.endsWith(".jpg") || rel.endsWith(".jpeg") -> "image/jpeg"
                rel.endsWith(".svg") -> "image/svg+xml"
                rel.endsWith(".ico") -> "image/x-icon"
                rel.endsWith(".webmanifest") -> "application/manifest+json"
                rel.endsWith(".txt") -> "text/plain; charset=utf-8"
                else -> "application/octet-stream"
            }
            val head =
                "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: $mime\r\n" +
                    "Content-Length: ${bytes.size}\r\n" +
                    "Access-Control-Allow-Origin: *\r\n" +
                    "Cache-Control: no-cache\r\n" +
                    "Connection: keep-alive\r\n" +
                    "Keep-Alive: timeout=30, max=100\r\n\r\n"
            socket.getOutputStream().apply {
                write(head.toByteArray(Charsets.ISO_8859_1))
                write(bytes)
                flush()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    // ---------- write helpers ----------

    private fun writeJson(socket: Socket, status: Int, json: JsonElement) {
        val body = gson.toJson(json).toByteArray(Charsets.UTF_8)
        val reason = when (status) {
            200 -> "OK"; 201 -> "Created"; 204 -> "No Content"; 206 -> "Partial Content"
            400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 404 -> "Not Found"
            409 -> "Conflict"; 413 -> "Payload Too Large"; 416 -> "Range Not Satisfiable"
            422 -> "Unprocessable Entity"; 500 -> "Internal Server Error"; else -> "OK"
        }
        val head = "HTTP/1.1 $status $reason\r\nContent-Type: application/json\r\n" +
            "Cache-Control: no-store\r\n" +
            "Content-Length: ${body.size}\r\nAccess-Control-Allow-Origin: *\r\n" +
            "Access-Control-Allow-Methods: GET, POST, PUT, PATCH, DELETE, OPTIONS\r\n" +
            "Access-Control-Allow-Headers: Authorization, Content-Type, Range\r\n" +
            "Access-Control-Expose-Headers: Content-Disposition, Content-Range, Accept-Ranges, ETag\r\n" +
            "Connection: keep-alive\r\n" +
            "Keep-Alive: timeout=30, max=100\r\n\r\n"
        socket.getOutputStream().apply { write(head.toByteArray(Charsets.ISO_8859_1)); write(body); flush() }
    }

    private fun writeRaw(socket: Socket, status: Int, reason: String, contentType: String, bodyText: String) {
        val body = bodyText.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status $reason\r\nContent-Type: $contentType\r\n" +
            "Cache-Control: no-store\r\n" +
            "Content-Length: ${body.size}\r\nAccess-Control-Allow-Origin: *\r\n" +
            "Connection: keep-alive\r\n" +
            "Keep-Alive: timeout=30, max=100\r\n\r\n"
        socket.getOutputStream().apply { write(head.toByteArray(Charsets.ISO_8859_1)); write(body); flush() }
    }

    private fun writeEmpty(socket: Socket, status: Int) {
        val reason = when (status) {
            204 -> "No Content"; 404 -> "Not Found"; else -> "OK"
        }
        val head = "HTTP/1.1 $status $reason\r\nContent-Length: 0\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Connection: keep-alive\r\n" +
            "Keep-Alive: timeout=30, max=100\r\n\r\n"
        socket.getOutputStream().apply { write(head.toByteArray(Charsets.ISO_8859_1)); flush() }
    }

    private fun writeFileResponse(socket: Socket, req: Request, fileRow: NasStore.FileRow, inline: Boolean, username: String = "user") {
        val file = store.filePath(fileRow.relPath)
        if (!file.exists()) err(404, "FILE_NOT_FOUND", "Stored file is missing on disk")
        streamDownload(socket, req, file, fileRow.mimeType, fileRow.name, inline, fileRow.sha256, username)
        store.touchFileAccessed(fileRow.id)
    }

    /** Streams any file (NAS-managed or Agent root browsing) with Range support. */
    private fun streamDownload(
        socket: Socket, req: Request, file: File, mime: String, displayName: String, inline: Boolean, etag: String?,
        username: String = "user",
    ) {
        val total = file.length()
        val range = req.header("range")
        val quotedEtag = etag?.let { "\"$it\"" }
        val ifNoneMatch = req.header("if-none-match")
        if (quotedEtag != null && range == null && ifNoneMatch != null &&
            (ifNoneMatch.trim() == quotedEtag || ifNoneMatch.trim() == "*")
        ) {
            val notMod = "HTTP/1.1 304 Not Modified\r\n" +
                "ETag: $quotedEtag\r\n" +
                "Cache-Control: private, max-age=3600\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Connection: keep-alive\r\n" +
                "Keep-Alive: timeout=30, max=100\r\n\r\n"
            socket.getOutputStream().apply { write(notMod.toByteArray(Charsets.ISO_8859_1)); flush() }
            return
        }

        val disposition = if (inline) "inline" else "attachment"
        val safeName = displayName.replace('"', '_')
        val cacheHeader = if (inline && quotedEtag != null) "Cache-Control: private, max-age=3600\r\n" else ""
        val common = (quotedEtag?.let { "ETag: $it\r\n" } ?: "") +
            cacheHeader +
            "Content-Disposition: $disposition; filename=\"$safeName\"\r\n" +
            "Accept-Ranges: bytes\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Access-Control-Expose-Headers: Content-Disposition, Content-Range, Accept-Ranges, ETag\r\n" +
            "Connection: keep-alive\r\n" +
            "Keep-Alive: timeout=30, max=100\r\n"

        runCatching { socket.sendBufferSize = 512 * 1024 }

        val trackId = LiveTransferTracker.start(
            fileName = displayName,
            direction = TransferDirection.DOWNLOAD,
            totalBytes = total,
            username = username,
            clientIp = req.remoteIp,
        )

        fun streamTo(out: OutputStream, start: Long, length: Long) {
            var sent = 0L
            var lastReportMs = 0L
            RandomAccessFile(file, "r").use { raf ->
                if (start > 0) raf.seek(start)
                var remaining = length
                val buf = ByteArray(256 * 1024)
                while (remaining > 0) {
                    val n = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    remaining -= n
                    sent += n
                    val now = System.currentTimeMillis()
                    if (now - lastReportMs >= 500L) {
                        lastReportMs = now
                        LiveTransferTracker.update(trackId, sent, length)
                    }
                }
            }
        }

        val out = BufferedOutputStream(socket.getOutputStream(), 256 * 1024)
        try {
            if (range != null && range.startsWith("bytes=") && total > 0) {
                val spec = range.removePrefix("bytes=").split(",")[0].trim()
                val dash = spec.indexOf('-')
                if (dash < 0) err(400, "INVALID_RANGE", "Malformed Range header")
                val (startRaw, endRaw) = spec.substring(0, dash) to spec.substring(dash + 1)
                var start: Long; var end: Long
                if (startRaw.isEmpty()) {
                    val suffix = endRaw.toLongOrNull() ?: err(400, "INVALID_RANGE", "Malformed Range header")
                    start = maxOf(0L, total - suffix); end = total - 1
                } else {
                    start = startRaw.toLongOrNull() ?: err(400, "INVALID_RANGE", "Malformed Range header")
                    end = if (endRaw.isEmpty()) total - 1 else endRaw.toLongOrNull() ?: (total - 1)
                }
                if (start < 0 || start >= total || end < start) err(416, "RANGE_NOT_SATISFIABLE", "Requested range not satisfiable")
                end = minOf(end, total - 1)
                val length = end - start + 1
                val head = "HTTP/1.1 206 Partial Content\r\nContent-Type: $mime\r\n" +
                    "Content-Length: $length\r\nContent-Range: bytes $start-$end/$total\r\n$common\r\n"
                out.write(head.toByteArray(Charsets.ISO_8859_1))
                out.flush()
                streamTo(out, start, length)
                out.flush()
                LiveTransferTracker.finish(trackId, LiveTransferStatus.COMPLETED, length)
            } else {
                val head = "HTTP/1.1 200 OK\r\nContent-Type: $mime\r\n" +
                    "Content-Length: $total\r\n$common\r\n"
                out.write(head.toByteArray(Charsets.ISO_8859_1))
                out.flush()
                streamTo(out, 0, total)
                out.flush()
                LiveTransferTracker.finish(trackId, LiveTransferStatus.COMPLETED, total)
            }
        } catch (ex: Exception) {
            LiveTransferTracker.finish(trackId, LiveTransferStatus.FAILED, errorMessage = ex.message)
            throw ex
        }
    }

    // ---------- JSON builders (field names match PocketNodeApi DTOs) ----------

    private fun jstr(v: String?): JsonElement = v?.let { com.google.gson.JsonPrimitive(it) } ?: JsonNull.INSTANCE
    private fun jbool(v: Boolean) = com.google.gson.JsonPrimitive(v)
    private fun jlong(v: Long) = com.google.gson.JsonPrimitive(v)
    private fun jint(v: Int) = com.google.gson.JsonPrimitive(v)
    private fun jdoubleObj(v: Double?) = v?.let { com.google.gson.JsonPrimitive(it) } ?: JsonNull.INSTANCE

    private fun errorJson(code: String, message: String): JsonObject =
        JsonObject().apply {
            add("detail", JsonObject().apply { addProperty("code", code); addProperty("message", message) })
        }

    private fun userSummary(u: NasStore.UserRow): JsonObject = JsonObject().apply {
        val usage = store.usageForUser(u.id)
        addProperty("id", u.id); addProperty("username", u.username); addProperty("display_name", u.displayName)
        add("email", jstr(u.email)); addProperty("role", u.role); add("is_active", jbool(u.isActive))
        addProperty("quota_bytes", u.quotaBytes); addProperty("used_bytes", usage.activeBytes)
        addProperty("trash_bytes", usage.trashBytes)
    }

    private fun userDto(u: NasStore.UserRow): JsonObject = JsonObject().apply {
        val usage = store.usageForUser(u.id)
        addProperty("id", u.id); addProperty("username", u.username); add("email", jstr(u.email))
        addProperty("display_name", u.displayName); addProperty("role", u.role); add("is_active", jbool(u.isActive))
        addProperty("quota_bytes", u.quotaBytes); addProperty("used_bytes", usage.activeBytes)
        addProperty("trash_bytes", usage.trashBytes)
        addProperty("created_at", u.createdAt); addProperty("updated_at", u.updatedAt); add("last_login_at", jstr(u.lastLoginAt))
    }

    private fun deviceDto(d: NasStore.DeviceRow): JsonObject = JsonObject().apply {
        addProperty("id", d.id); addProperty("user_id", d.userId); addProperty("name", d.name)
        addProperty("device_type", d.deviceType); addProperty("device_identifier", d.deviceIdentifier)
        add("tailscale_ip", jstr(d.tailscaleIp)); add("is_authorized", jbool(d.isAuthorized))
        add("last_seen_at", jstr(d.lastSeenAt)); addProperty("created_at", d.createdAt); add("revoked_at", jstr(d.revokedAt))
    }

    private fun sessionDto(s: NasStore.SessionRow): JsonObject = JsonObject().apply {
        addProperty("id", s.id); addProperty("user_id", s.userId); addProperty("device_id", s.deviceId)
        add("ip_address", jstr(s.ipAddress)); add("user_agent", jstr(s.userAgent))
        addProperty("created_at", s.createdAt)
        addProperty("expires_at", Instant.ofEpochMilli(maxOf(s.refreshExpiresMs, 0)).toString())
        add("revoked_at", jstr(s.revokedAt))
    }

    private fun folderDto(f: NasStore.FolderRow): JsonObject = JsonObject().apply {
        addProperty("id", f.id); addProperty("owner_id", f.ownerId); add("parent_id", jstr(f.parentId))
        addProperty("name", f.name); addProperty("storage_root", f.storageRoot)
        add("is_shared_root", jbool(f.isSharedRoot)); add("is_trashed", jbool(f.isTrashed))
        addProperty("created_at", f.createdAt); addProperty("updated_at", f.updatedAt)
    }

    private fun fileDto(f: NasStore.FileRow): JsonObject = JsonObject().apply {
        addProperty("id", f.id); addProperty("owner_id", f.ownerId); add("folder_id", jstr(f.folderId))
        addProperty("name", f.name); addProperty("storage_root", f.storageRoot)
        addProperty("size_bytes", f.sizeBytes); addProperty("mime_type", f.mimeType); addProperty("sha256", f.sha256)
        add("is_starred", jbool(f.isStarred)); add("is_trashed", jbool(f.isTrashed))
        addProperty("created_at", f.createdAt); addProperty("updated_at", f.updatedAt); add("last_accessed_at", jstr(f.lastAccessedAt))
    }

    private fun shareDto(s: NasStore.ShareRow): JsonObject = JsonObject().apply {
        val ownerName = store.userById(s.ownerId)?.username ?: ""
        val withName = s.sharedWithUserId?.let { store.userById(it)?.username }
        addProperty("id", s.id); addProperty("item_type", s.itemType); addProperty("item_id", s.itemId)
        addProperty("item_name", s.itemName); addProperty("owner_id", s.ownerId); addProperty("owner_username", ownerName)
        add("shared_with_user_id", jstr(s.sharedWithUserId)); add("shared_with_username", jstr(withName))
        addProperty("permission", s.permission); add("expires_at", jstr(s.expiresAt)); addProperty("created_at", s.createdAt)
    }

    private fun auditDto(a: NasStore.AuditRow): JsonObject = JsonObject().apply {
        addProperty("id", a.id); add("user_id", jstr(a.userId)); add("device_id", jstr(a.deviceId))
        addProperty("action", a.action); add("target_type", jstr(a.targetType)); add("target_id", jstr(a.targetId))
        addProperty("status", a.status); add("detail", jstr(a.detail)); add("ip_address", jstr(a.ipAddress))
        addProperty("created_at", a.createdAt)
    }

    private fun transferDto(t: NasStore.TransferRow): JsonObject = JsonObject().apply {
        val transferred = t.tmpPath?.let { File(it).length().takeIf { f -> f > 0 } } ?: 0L
        addProperty("id", t.id); add("folder_id", jstr(t.folderId)); add("file_id", jstr(t.fileId))
        addProperty("direction", t.direction); addProperty("filename", t.filename)
        addProperty("total_bytes", t.totalBytes)
        addProperty("transferred_bytes", if (t.status == "completed") t.totalBytes else transferred)
        addProperty("chunk_size", t.chunkSize); addProperty("status", t.status)
        add("error_message", jstr(t.errorMessage)); addProperty("updated_at", t.updatedAt)
    }

    private fun tokenResponse(tokens: NasStore.IssuedTokens, user: NasStore.UserRow, deviceId: String): JsonObject =
        JsonObject().apply {
            addProperty("access_token", tokens.access); addProperty("refresh_token", tokens.refresh)
            addProperty("token_type", "bearer"); addProperty("expires_in", tokens.expiresInSeconds)
            addProperty("device_id", deviceId); addProperty("session_id", tokens.sessionId)
            add("user", userSummary(user))
        }

    private fun volumeDto(
        label: String, total: Long, free: Long, mounted: Boolean, path: String?,
        pocketnodeBytes: Long = 0L,
    ): JsonObject =
        JsonObject().apply {
            addProperty("id", if (label.contains("SD", true)) "sd_card" else "internal")
            addProperty("label", label); add("path", jstr(path))
            add("configured", jbool(mounted)); add("mounted", jbool(mounted)); add("writable", jbool(mounted))
            addProperty("total_bytes", total)
            // Whole-device volume usage — NOT PocketNode's footprint (pocketnode_bytes below).
            addProperty("used_bytes", maxOf(0L, total - free)); addProperty("free_bytes", free)
            addProperty("used_percent", if (total > 0) ((total - free) * 10000 / total) / 100.0 else 0.0)
            addProperty("pocketnode_bytes", pocketnodeBytes)
            add("low_storage", jbool(total > 0 && free < total * 0.05))
            add("error", if (mounted) jstr(null) else jstr("Not mounted"))
        }

    private fun volumesJson(): JsonArray {
        val arr = JsonArray()
        // All embedded files live on the internal volume; SD is browse-only here.
        val pocketnodeBytes = store.usageForAllUsers().values.sumOf { it.totalBytes }
        store.storageVolumes().forEach { (label, total, free) ->
            arr.add(volumeDto(label, total, free, total > 0, store.storageRoot.absolutePath, pocketnodeBytes))
        }
        val sdPath = store.getSetting("sd_card_path", "")
        if (sdPath.isNotBlank()) {
            val sd = File(sdPath)
            val mounted = sd.exists() && sd.canRead()
            arr.add(
                volumeDto(
                    "SD Card", if (mounted) sd.totalSpace else 0L,
                    if (mounted) sd.usableSpace else 0L, mounted, sdPath,
                )
            )
        }
        return arr
    }

    // ---------- auth helpers ----------

    private data class AuthCtx(val user: NasStore.UserRow, val session: NasStore.SessionRow, val device: NasStore.DeviceRow)

    private fun isAdmin(user: NasStore.UserRow) = user.role == "owner" || user.role == "admin"

    private fun requireAuth(req: Request): AuthCtx {
        val headerToken = req.header("authorization")?.removePrefix("Bearer ")?.trim()
        val queryToken = if (req.method == "GET" && req.path.endsWith("/download")) {
            req.q("token")?.trim()
        } else null
        val token = headerToken?.takeIf { it.isNotBlank() } ?: queryToken
        if (token.isNullOrBlank()) err(401, "AUTH_REQUIRED", "Authentication required")
        val session = store.sessionByAccess(token!!) ?: err(401, "INVALID_TOKEN", "Invalid or expired token")
        val user = store.userById(session.userId) ?: err(401, "INVALID_TOKEN", "User not found")
        if (!user.isActive) err(403, "ACCOUNT_DISABLED", "User account is disabled")
        val device = store.deviceById(session.deviceId) ?: err(401, "INVALID_TOKEN", "Device not found")
        if (!device.isAuthorized || device.revokedAt != null) err(403, "DEVICE_REVOKED", "Device access has been revoked")
        return AuthCtx(user, session, device)
    }

    private fun requireAdmin(auth: AuthCtx) {
        if (!isAdmin(auth.user)) err(403, "FORBIDDEN", "Owner or Admin role required")
    }

    /** True only for requests from this same device (Agent app loopback). */
    private fun isLoopback(ip: String): Boolean =
        ip == "127.0.0.1" || ip == "::1" || ip == "0:0:0:0:0:0:0:1" || ip.startsWith("127.")

    /** True for loopback, private LAN (RFC1918), or Tailscale CGNAT addresses. */
    private fun isLanOrLoopback(ip: String): Boolean {
        if (isLoopback(ip)) return true
        val parts = ip.split(".")
        if (parts.size != 4) return false
        val a = parts[0].toIntOrNull() ?: return false
        val b = parts[1].toIntOrNull() ?: return false
        return a == 10 ||
            (a == 192 && b == 168) ||
            (a == 172 && b in 16..31) ||
            (a == 100 && b in 64..127)
    }

    // ---------- Minimal LAN-only Movies library (no login, direct Range streaming) ----------

    private val movieExtensions = setOf("mp4", "mkv", "webm", "mov", "m4v", "3gp", "avi", "ogv")

    private fun moviesDir(): File {
        val dir = File(store.storageRoot, "Movies")
        if (!dir.exists()) runCatching { dir.mkdirs() }
        return dir
    }

    private fun cleanMovieTitle(filename: String): String {
        val base = filename.substringBeforeLast('.')
        return base.replace(Regex("[._-]+"), " ").trim().ifBlank { filename }
    }

    private fun handleMovies(socket: Socket, req: Request, rest: List<String>) {
        if (!isLanOrLoopback(req.remoteIp)) err(403, "FORBIDDEN", "Movies is LAN-only")
        val dir = moviesDir()
        when {
            rest.isEmpty() && req.method == "GET" -> {
                val files = dir.listFiles()
                    ?.filter { it.isFile && it.extension.lowercase() in movieExtensions }
                    ?.sortedByDescending { it.lastModified() }
                    ?: emptyList()
                val arr = JsonArray()
                files.forEach { f ->
                    arr.add(
                        JsonObject().apply {
                            addProperty("name", f.name)
                            addProperty("title", cleanMovieTitle(f.name))
                            addProperty("ext", f.extension.lowercase())
                            addProperty("size", f.length())
                            addProperty("mtime", f.lastModified())
                        }
                    )
                }
                writeJson(socket, 200, arr)
            }
            rest == listOf("stream") && req.method == "GET" -> {
                val name = req.q("name")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: err(400, "VALIDATION_ERROR", "Missing movie name")
                val target = File(dir, name)
                val canonicalDir = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
                val canonicalFile = runCatching { target.canonicalPath }.getOrElse { "" }
                if (!canonicalFile.startsWith(canonicalDir + File.separator) || !target.exists() || !target.isFile) {
                    err(404, "NOT_FOUND", "Movie not found")
                }
                streamDownload(
                    socket = socket,
                    req = req,
                    file = target,
                    mime = mimeFor(target.name, "video/mp4"),
                    displayName = target.name,
                    inline = true,
                    etag = "${target.length()}-${target.lastModified()}",
                    username = "movies",
                )
            }
            rest == listOf("thumb") && req.method == "GET" -> {
                val name = req.q("name")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: err(400, "VALIDATION_ERROR", "Missing movie name")
                val target = File(dir, name)
                val canonicalDir = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
                val canonicalFile = runCatching { target.canonicalPath }.getOrElse { "" }
                if (!canonicalFile.startsWith(canonicalDir + File.separator) || !target.exists() || !target.isFile) {
                    err(404, "NOT_FOUND", "Movie not found")
                }
                val thumb = getOrCreateMovieThumb(target) ?: err(404, "THUMB_UNAVAILABLE", "No thumbnail available")
                val bytes = thumb.readBytes()
                val head = "HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\n" +
                    "Content-Length: ${bytes.size}\r\n" +
                    "Cache-Control: public, max-age=86400\r\n" +
                    "Access-Control-Allow-Origin: *\r\n" +
                    "Connection: keep-alive\r\n" +
                    "Keep-Alive: timeout=30, max=100\r\n\r\n"
                socket.getOutputStream().apply {
                    write(head.toByteArray(Charsets.ISO_8859_1))
                    write(bytes)
                    flush()
                }
            }
            else -> err(404, "NOT_FOUND", "Movies endpoint not found")
        }
    }

    private val movieThumbSem = java.util.concurrent.Semaphore(2)

    private fun getOrCreateMovieThumb(video: File): File? {
        val cacheDir = File(store.storageRoot, ".pocketnode/movie_thumbs")
        if (!cacheDir.exists()) runCatching { cacheDir.mkdirs() }
        val keySeed = "${video.name}-${video.length()}-${video.lastModified()}"
        val key = MessageDigest.getInstance("MD5")
            .digest(keySeed.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val outFile = File(cacheDir, "$key.jpg")
        if (outFile.exists() && outFile.length() > 0L) return outFile

        movieThumbSem.acquire()
        try {
            if (outFile.exists() && outFile.length() > 0L) return outFile
            val mmr = MediaMetadataRetriever()
            return try {
                mmr.setDataSource(video.absolutePath)
                val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                // Pick ~8% into the movie (clamped 10s..180s) to skip black intro logos.
                val frameUs = when {
                    durMs > 120_000L -> minOf(180_000L, (durMs * 0.08).toLong()) * 1000L
                    durMs > 20_000L -> 10_000_000L
                    else -> 1_000_000L
                }
                val raw = mmr.getFrameAtTime(frameUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: return null
                val maxW = 540
                val scaled = if (raw.width > maxW) {
                    val h = ((raw.height.toFloat() / raw.width.toFloat()) * maxW).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(raw, maxW, h, true).also { if (it !== raw) raw.recycle() }
                } else raw
                FileOutputStream(outFile).use { fos ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos)
                }
                scaled.recycle()
                if (outFile.exists() && outFile.length() > 0L) outFile else null
            } catch (_: Exception) {
                null
            } finally {
                runCatching { mmr.release() }
            }
        } finally {
            movieThumbSem.release()
        }
    }

    // ---------- Minimal LAN-only quick message box (no login, compact JSON) ----------

    private val msgLock = Any()
    private val msgFile: File get() = File(appContext.filesDir, "quick_msg.json")

    private fun readQuickMsgs(): JsonArray {
        if (!msgFile.exists()) return JsonArray()
        return runCatching {
            val text = msgFile.readText(Charsets.UTF_8)
            if (text.isBlank()) JsonArray() else JsonParser.parseString(text).asJsonArray
        }.getOrElse { JsonArray() }
    }

    private fun writeQuickMsgs(arr: JsonArray) {
        val tmp = File(appContext.filesDir, "quick_msg.tmp")
        tmp.writeText(gson.toJson(arr), Charsets.UTF_8)
        tmp.renameTo(msgFile)
    }

    private fun handleQuickMsg(socket: Socket, req: Request, rest: List<String>) {
        if (!isLanOrLoopback(req.remoteIp)) err(403, "FORBIDDEN", "Quick Msg is LAN-only")
        when {
            rest.isEmpty() && req.method == "GET" -> {
                val arr = synchronized(msgLock) { readQuickMsgs() }
                writeJson(socket, 200, arr)
            }
            rest.isEmpty() && req.method == "POST" -> {
                val text = bodyJson(req).str("t").trim()
                if (text.isEmpty()) err(422, "VALIDATION_ERROR", "Message is empty")
                if (text.length > 1024) err(422, "VALIDATION_ERROR", "Max 1024 characters")
                val entry = JsonObject().apply {
                    addProperty("i", java.util.UUID.randomUUID().toString().replace("-", "").take(6))
                    addProperty("t", text)
                    addProperty("ts", System.currentTimeMillis() / 1000L)
                }
                synchronized(msgLock) {
                    val prev = readQuickMsgs()
                    val next = JsonArray().apply {
                        add(entry)
                        // Cap at 100 messages to keep storage minimal (a few KB max).
                        val keep = minOf(prev.size(), 99)
                        for (idx in 0 until keep) add(prev[idx])
                    }
                    writeQuickMsgs(next)
                }
                writeJson(socket, 201, entry)
            }
            rest.size == 1 && req.method == "DELETE" -> {
                val targetId = rest[0]
                synchronized(msgLock) {
                    val prev = readQuickMsgs()
                    val next = JsonArray()
                    for (idx in 0 until prev.size()) {
                        val obj = prev[idx].asJsonObject
                        if (obj.str("i") != targetId) next.add(obj)
                    }
                    writeQuickMsgs(next)
                }
                writeJson(socket, 200, JsonObject().apply { addProperty("ok", true) })
            }
            rest.isEmpty() && req.method == "DELETE" -> {
                synchronized(msgLock) { writeQuickMsgs(JsonArray()) }
                writeJson(socket, 200, JsonObject().apply { addProperty("ok", true) })
            }
            else -> err(404, "NOT_FOUND", "Message endpoint not found")
        }
    }

    private fun bodyJson(req: Request): JsonObject {
        val text = req.bodyText().trim()
        if (text.isEmpty()) return JsonObject()
        return runCatching { JsonParser.parseString(text).asJsonObject }.getOrElse { JsonObject() }
    }

    private fun JsonObject.strOrNull(name: String): String? =
        if (has(name) && !get(name).isJsonNull) get(name).asString else null

    private fun JsonObject.str(name: String, default: String = ""): String = strOrNull(name) ?: default

    private fun JsonObject.longOrNull(name: String): Long? =
        if (has(name) && !get(name).isJsonNull) runCatching { get(name).asLong }.getOrNull() else null

    private fun JsonObject.boolOrNull(name: String): Boolean? =
        if (has(name) && !get(name).isJsonNull) runCatching { get(name).asBoolean }.getOrNull() else null

    private fun issueForUser(
        req: Request, user: NasStore.UserRow, deviceName: String, deviceType: String, deviceIdentifier: String,
    ): JsonObject {
        val device = try {
            store.upsertDevice(user.id, deviceName, deviceType, deviceIdentifier, req.remoteIp)
        } catch (ex: IllegalStateException) {
            err(403, "DEVICE_REVOKED", "This device has been revoked by an administrator")
        }
        val tokens = store.issueSession(user.id, device.id, req.remoteIp, req.userAgent)
        return tokenResponse(tokens, user, device.id)
    }

    // ---------- permissions ----------

    private fun sharedPermission(user: NasStore.UserRow, file: NasStore.FileRow): String? {
        store.sharePermissionFor(user.id, "file", file.id)?.let { return it }
        var parentId = file.folderId
        var guard = 0
        while (parentId != null && guard++ < 32) {
            store.sharePermissionFor(user.id, "folder", parentId)?.let { return it }
            parentId = store.folderById(parentId)?.parentId
        }
        return null
    }

    private fun folderReadable(user: NasStore.UserRow, folder: NasStore.FolderRow): Boolean {
        if (isAdmin(user) || folder.ownerId == user.id) return true
        var cur: String? = folder.id
        var guard = 0
        while (cur != null && guard++ < 32) {
            if (store.sharePermissionFor(user.id, "folder", cur) != null) return true
            cur = store.folderById(cur)?.parentId
        }
        return false
    }

    private fun canReadFile(user: NasStore.UserRow, file: NasStore.FileRow): Boolean =
        isAdmin(user) || file.ownerId == user.id || sharedPermission(user, file) != null

    private fun canWrite(user: NasStore.UserRow, file: NasStore.FileRow): Boolean =
        isAdmin(user) || file.ownerId == user.id || sharedPermission(user, file) == "write"

    private fun visibleFiles(user: NasStore.UserRow, files: List<NasStore.FileRow>): List<NasStore.FileRow> =
        if (isAdmin(user)) files else files.filter { canReadFile(user, it) }

    private fun checkQuota(user: NasStore.UserRow, incoming: Long) {
        if (user.quotaBytes > 0 && store.usedBytes(user.id) + incoming > user.quotaBytes) {
            err(413, "QUOTA_EXCEEDED", "Storage quota exceeded")
        }
    }

    private fun mimeFor(filename: String, fallback: String?): String {
        val ext = filename.substringAfterLast('.', "").lowercase()
        val known = mapOf(
            "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "gif" to "image/gif",
            "webp" to "image/webp", "bmp" to "image/bmp", "svg" to "image/svg+xml",
            "mp4" to "video/mp4", "mkv" to "video/x-matroska", "webm" to "video/webm",
            "mov" to "video/quicktime", "3gp" to "video/3gpp", "avi" to "video/x-msvideo",
            "mp3" to "audio/mpeg", "wav" to "audio/wav", "ogg" to "audio/ogg", "flac" to "audio/flac",
            "m4a" to "audio/mp4", "aac" to "audio/aac", "opus" to "audio/opus", "amr" to "audio/amr",
            "pdf" to "application/pdf", "txt" to "text/plain", "md" to "text/markdown",
            "doc" to "application/msword",
            "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "xls" to "application/vnd.ms-excel",
            "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "ppt" to "application/vnd.ms-powerpoint",
            "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "zip" to "application/zip", "json" to "application/json", "csv" to "text/csv",
            "html" to "text/html", "apk" to "application/vnd.android.package-archive",
        )
        return known[ext] ?: fallback?.takeIf { it.isNotBlank() && it != "application/octet-stream" } ?: "application/octet-stream"
    }

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n <= 0) break; digest.update(buf, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun storeUploadedFile(
        auth: AuthCtx, source: File, rawName: String, folderId: String?, mime: String?,
    ): NasStore.FileRow {
        val owner = auth.user
        val name = store.uniqueFileName(owner.id, folderId, rawName)
        val size = source.length()
        checkQuota(store.userById(owner.id) ?: err(401, "INVALID_TOKEN", "User not found"), size)
        val resolvedMime = mimeFor(name, mime)
        // Physical placement: PocketNode/{Images|Videos|Audio|Documents|Others}/<name>
        // in the visible phone storage (or app-files fallback) — never cache.
        val category = store.categoryFor(resolvedMime, name)
        val dir = store.categoryDir(category)
        val storedName = store.uniquePhysicalName(dir, name)
        val dest = File(dir, storedName)
        source.inputStream().use { input -> dest.outputStream().use { out -> input.copyTo(out) } }
        val relPath = store.relPathOf(dest)
        val sha = sha256File(dest)
        return store.insertFile(owner.id, folderId, name, relPath, dest.length(), resolvedMime, sha)
    }

    /** Move a tracked file's bytes to [targetDir] with a unique name; updates its rel_path. */
    private fun movePhysicalFile(file: NasStore.FileRow, targetDir: File, desiredName: String): NasStore.FileRow? {
        val source = store.filePath(file.relPath)
        if (!source.exists()) return file
        targetDir.mkdirs()
        val storedName = store.uniquePhysicalName(targetDir, desiredName)
        val dest = File(targetDir, storedName)
        val ok = runCatching {
            if (source.renameTo(dest)) true
            else {
                source.inputStream().use { input -> dest.outputStream().use { out -> input.copyTo(out) } }
                source.delete()
            }
        }.getOrDefault(false)
        if (!ok) return file
        store.updateRelPath(file.id, store.relPathOf(dest))
        return store.fileById(file.id)
    }

    // ---------- routing ----------

    private fun route(socket: Socket, req: Request) {
        // CORS preflight
        if (req.method == "OPTIONS") {
            socket.getOutputStream().apply {
                write(("HTTP/1.1 204 No Content\r\nAccess-Control-Allow-Origin: *\r\n" +
                    "Access-Control-Allow-Methods: GET, POST, PUT, PATCH, DELETE, OPTIONS\r\n" +
                    "Access-Control-Allow-Headers: Authorization, Content-Type, Range, X-Emby-Authorization, X-Emby-Token, X-MediaBrowser-Token, X-Emby-Client, X-Emby-Device-Name, X-Emby-Device-Id, X-Emby-Client-Version\r\n" +
                    "Access-Control-Max-Age: 86400\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                    .toByteArray(Charsets.ISO_8859_1)); flush()
            }
            return
        }

        val seg = req.segments
        // Convenience root health (matches Python backend)
        if (req.method == "GET" && seg == listOf("health")) {
            writeJson(socket, 200, JsonObject().apply {
                addProperty("status", "ok"); addProperty("service", "POCK"); addProperty("api", "/api/v1/health")
            }); return
        }
        // Minimal LAN-only quick message web page (no login required).
        if (req.method == "GET" && seg == listOf("msg")) {
            if (!isLanOrLoopback(req.remoteIp)) err(403, "FORBIDDEN", "Quick Msg is LAN-only")
            if (serveWebAsset(socket, "/msg.html")) return
            err(404, "NOT_FOUND", "msg.html missing")
        }
        // Minimal LAN-only Netflix-style Movies web page (no login required).
        if (req.method == "GET" && seg == listOf("movies")) {
            if (!isLanOrLoopback(req.remoteIp)) err(403, "FORBIDDEN", "Movies is LAN-only")
            if (serveWebAsset(socket, "/movies.html")) return
            err(404, "NOT_FOUND", "movies.html missing")
        }
        // Minimal LAN-only Jellyfin-compatible API backed by /sdcard/PocketNode/Movies.
        if (jellyfinHandler.matches(seg)) {
            activeJellyfinReq.set(req)
            try {
                if (jellyfinHandler.handle(socket, req.method, seg, req.query, req.remoteIp, isLanOrLoopback(req.remoteIp))) {
                    return
                }
            } finally {
                activeJellyfinReq.remove()
            }
        }
        // Serve embedded web UI (static assets) for non-API GET requests.
        if (req.method == "GET" && seg.firstOrNull() != "api") {
            if (serveWebAsset(socket, req.path)) return
            // SPA fallback
            if (serveWebAsset(socket, "/index.html")) return
            writeJson(socket, 200, JsonObject().apply {
                addProperty("status", "ok"); addProperty("service", "POCK")
                addProperty("api", "/api/v1/health"); addProperty("embedded", true)
            }); return
        }
        if (seg.firstOrNull() != "api") err(404, "NOT_FOUND", "Not found")
        if (seg.getOrNull(1) != "v1") err(404, "NOT_FOUND", "Not found")
        val rest = seg.drop(2)

        when {
            rest == listOf("health") && req.method == "GET" -> handleHealth(socket)
            rest.firstOrNull() == "msg" -> handleQuickMsg(socket, req, rest.drop(1))
            rest.firstOrNull() == "movies" -> handleMovies(socket, req, rest.drop(1))
            rest.firstOrNull() == "auth" -> handleAuth(socket, req, rest.drop(1))
            rest.firstOrNull() == "users" -> handleUsers(socket, req, rest.drop(1))
            rest.firstOrNull() == "devices" -> handleDevices(socket, req, rest.drop(1))
            rest.firstOrNull() == "folders" -> handleFolders(socket, req, rest.drop(1))
            rest.firstOrNull() == "files" -> handleFiles(socket, req, rest.drop(1))
            rest.firstOrNull() == "transfers" -> handleTransfers(socket, req, rest.drop(1))
            rest.firstOrNull() == "notifications" -> handleNotifications(socket, req)
            rest.firstOrNull() == "shares" -> handleShares(socket, req, rest.drop(1))
            rest.firstOrNull() == "admin" -> handleAdmin(socket, req, rest.drop(1))
            else -> err(404, "NOT_FOUND", "Endpoint not found: ${req.method} ${req.path}")
        }
    }

    private fun handleHealth(socket: Socket) {
        val serverId = agentPrefs.serverId.ifBlank {
            agentPrefs.getOrCreateDeviceIdentifier().also { agentPrefs.serverId = it }
        }
        val json = JsonObject().apply {
            addProperty("status", "healthy"); addProperty("app_name", "POCK")
            addProperty("version", "embedded-1.0")
            addProperty("server_id", serverId)
            addProperty("uptime_seconds", (System.currentTimeMillis() - startedAtMs) / 1000.0)
            add("database_ok", jbool(true)); add("internal_storage_ok", jbool(store.storageRoot.exists()))
            add("sd_card_mounted", jbool(false))
        }
        writeJson(socket, 200, json)
    }

    private fun handleAuth(socket: Socket, req: Request, rest: List<String>) {
        when {
            rest == listOf("setup-status") && req.method == "GET" -> {
                writeJson(socket, 200, JsonObject().apply {
                    add("needs_bootstrap", jbool(store.needsBootstrap())); addProperty("app_name", "POCK")
                })
            }
            rest == listOf("bootstrap") && req.method == "POST" -> {
                if (!store.needsBootstrap()) err(409, "ALREADY_INITIALIZED", "PocketNode is already initialized")
                val body = bodyJson(req)
                val username = body.str("username").trim()
                if (username.length < 3) err(422, "VALIDATION_ERROR", "Username too short")
                val password = body.str("password")
                if (password.length < 8) err(422, "VALIDATION_ERROR", "Password must be at least 8 characters")
                val user = store.insertUser(
                    username, body.str("display_name", username), body.strOrNull("email"),
                    password, "owner", 0L,
                )
                val resp = issueForUser(
                    req, user, body.str("device_name", "POCK Device"), body.str("device_type", "agent"),
                    body.str("device_identifier", "pn-bootstrap"),
                )
                store.logAudit(user.id, null, "auth.bootstrap", "user", user.id, detail = "Owner created (embedded server)", ip = req.remoteIp)
                writeJson(socket, 201, resp)
            }
            rest == listOf("login") && req.method == "POST" -> {
                val body = bodyJson(req)
                val username = body.str("username").trim()
                val user = store.userByUsername(username)
                    ?: err(401, "INVALID_CREDENTIALS", "Invalid username or password")
                if (!user.isActive) err(403, "ACCOUNT_DISABLED", "User account is disabled")
                val lockedUntil = store.lockedUntilMs(user.id)
                if (lockedUntil > System.currentTimeMillis()) {
                    err(403, "ACCOUNT_LOCKED", "Account temporarily locked. Try again later.")
                } else if (lockedUntil > 0L) {
                    // Lock expired: clear stale lock/counter so the user can try again.
                    store.clearFailedLogins(user.id)
                    store.setSetting("__fail_${user.id}", "0")
                }
                if (!store.verifyPassword(body.str("password"), user.passwordHash, user.salt)) {
                    // track attempts in-memory via settings-free simple counter table reuse:
                    val attempts = (store.getSetting("__fail_${user.id}", "0").toIntOrNull() ?: 0) + 1
                    store.setSetting("__fail_${user.id}", attempts.toString())
                    if (attempts >= 5) store.recordFailedLogin(user.id, attempts, System.currentTimeMillis() + 15 * 60 * 1000)
                    store.logAudit(null, null, "auth.login", "user", user.id, status = "failure", detail = "Invalid password", ip = req.remoteIp)
                    err(401, "INVALID_CREDENTIALS", "Invalid username or password")
                }
                store.setSetting("__fail_${user.id}", "0")
                store.clearFailedLogins(user.id)
                val resp = issueForUser(
                    req, user, body.str("device_name", "POCK Device"),
                    body.str("device_type", "android_client"), body.str("device_identifier", "pn-login"),
                )
                store.logAudit(user.id, null, "auth.login", "user", user.id, detail = "Login via embedded server", ip = req.remoteIp)
                writeJson(socket, 200, resp)
            }
            rest == listOf("refresh") && req.method == "POST" -> {
                val body = bodyJson(req)
                val session = store.sessionByRefresh(body.str("refresh_token"))
                    ?: err(401, "INVALID_REFRESH_TOKEN", "Invalid refresh token")
                if (session.revokedAt != null) {
                    store.revokeSession(session.id)
                    err(401, "TOKEN_REUSE_DETECTED", "Session invalidated due to token reuse")
                }
                if (session.refreshExpiresMs <= System.currentTimeMillis()) {
                    store.revokeSession(session.id); err(401, "REFRESH_EXPIRED", "Refresh token expired")
                }
                val user = store.userById(session.userId) ?: err(401, "INVALID_REFRESH_TOKEN", "User not found")
                if (!user.isActive) err(403, "ACCOUNT_DISABLED", "User account is disabled")
                store.revokeSession(session.id)
                val device = store.deviceById(session.deviceId)
                val tokens = store.issueSession(session.userId, session.deviceId, req.remoteIp, req.userAgent)
                writeJson(socket, 200, tokenResponse(tokens, user, device?.id ?: session.deviceId))
            }
            rest == listOf("logout") && req.method == "POST" -> {
                val auth = requireAuth(req)
                store.revokeSession(auth.session.id)
                store.logAudit(auth.user.id, auth.device.id, "auth.logout", "session", auth.session.id, detail = null, ip = req.remoteIp)
                writeJson(socket, 204, JsonObject())
            }
            rest == listOf("me") && req.method == "GET" -> {
                val auth = requireAuth(req)
                writeJson(socket, 200, userSummary(auth.user))
            }
            rest == listOf("recovery/accounts") && req.method == "GET" -> {
                // Username recovery: listable ONLY from this device
                // (loopback) — never exposed to LAN clients.
                if (!isLoopback(req.remoteIp)) {
                    err(403, "RECOVERY_LOCAL_ONLY", "Account recovery is only available on the server device itself (Pock Agent app on the server phone).")
                }
                val arr = JsonArray().apply {
                    store.listUsers().forEach { u ->
                        add(JsonObject().apply {
                            addProperty("id", u.id); addProperty("username", u.username)
                            addProperty("display_name", u.displayName); add("email", jstr(u.email))
                            addProperty("role", u.role); add("is_active", jbool(u.isActive))
                            add("is_locked", jbool(store.lockedUntilMs(u.id) > System.currentTimeMillis()))
                        })
                    }
                }
                writeJson(socket, 200, arr)
            }
            rest == listOf("recovery/reset") && req.method == "POST" -> {
                // Forgotten password/username recovery (owner, admin or
                // client user): loopback-only, so only someone holding the
                // server phone can use it. Passwords are hashed — recovery
                // sets a NEW password, it never reveals the old one.
                if (!isLoopback(req.remoteIp)) {
                    err(403, "RECOVERY_LOCAL_ONLY", "Account recovery is only available on the server device itself (Pock Agent app on the server phone).")
                }
                val body = bodyJson(req)
                val newPassword = body.str("new_password")
                if (newPassword.length < 8) err(422, "VALIDATION_ERROR", "Password must be at least 8 characters")
                val updated = try {
                    store.resetCredentialsLocal(
                        body.str("username"), body.strOrNull("new_username"), newPassword,
                        source = "loopback recovery on server phone",
                    )
                } catch (ex: IllegalArgumentException) {
                    err(409, "USERNAME_EXISTS", ex.message ?: "New username already exists")
                } ?: err(404, "USER_NOT_FOUND", "No account with that username")
                writeJson(socket, 200, JsonObject().apply {
                    addProperty("id", updated.id); addProperty("username", updated.username)
                    addProperty("display_name", updated.displayName); add("email", jstr(updated.email))
                    addProperty("role", updated.role); add("is_active", jbool(updated.isActive))
                    add("is_locked", jbool(false))
                })
            }
            rest == listOf("password") && req.method == "POST" -> {
                val auth = requireAuth(req)
                val body = bodyJson(req)
                if (!store.verifyPassword(body.str("current_password"), auth.user.passwordHash, auth.user.salt)) {
                    err(401, "INVALID_PASSWORD", "Current password is incorrect")
                }
                val newPwd = body.str("new_password")
                if (newPwd.length < 8) err(422, "VALIDATION_ERROR", "Password must be at least 8 characters")
                store.updateUser(auth.user.id, null, null, null, null, newPwd)
                store.listSessions(auth.user.id).filter { it.id != auth.session.id && it.revokedAt == null }
                    .forEach { store.revokeSession(it.id) }
                store.logAudit(auth.user.id, auth.device.id, "auth.password_change", "user", auth.user.id, detail = null, ip = req.remoteIp)
                writeJson(socket, 204, JsonObject())
            }
            rest == listOf("sessions") && req.method == "GET" -> {
                val auth = requireAuth(req)
                val arr = JsonArray().apply { store.listSessions(auth.user.id).forEach { add(sessionDto(it)) } }
                writeJson(socket, 200, arr)
            }
            rest.size == 2 && rest[0] == "sessions" && req.method == "DELETE" -> {
                val auth = requireAuth(req)
                val target = store.listSessions(auth.user.id).firstOrNull { it.id == rest[1] }
                    ?: if (isAdmin(auth.user)) null else err(404, "SESSION_NOT_FOUND", "Session not found")
                if (target != null) store.revokeSession(target.id)
                else {
                    // admin revoking another user's session: look up via audit-free scan
                    val all = store.listUsers().flatMap { store.listSessions(it.id) }
                    val found = all.firstOrNull { it.id == rest[1] } ?: err(404, "SESSION_NOT_FOUND", "Session not found")
                    store.revokeSession(found.id)
                }
                writeJson(socket, 204, JsonObject())
            }
            rest == listOf("qr-pairing") && req.method == "POST" -> {
                val auth = requireAuth(req)
                val body = bodyJson(req)
                val targetId = body.strOrNull("target_user_id") ?: auth.user.id
                if (targetId != auth.user.id && !isAdmin(auth.user)) {
                    err(403, "FORBIDDEN", "Only owner/admin can create pairing tokens for other users")
                }
                val target = store.userById(targetId)?.takeIf { it.isActive }
                    ?: err(404, "NOT_FOUND", "Target user not found or inactive")
                val (code, expiresMs) = store.createQrCode(target.id, auth.user.id)
                store.logAudit(auth.user.id, auth.device.id, "auth.qr_create", "user", target.id, detail = "Created QR pairing token (LAN)", ip = req.remoteIp)
                writeJson(socket, 200, JsonObject().apply {
                    addProperty("pairing_code", code)
                    addProperty("server_url", body.str("server_url").trimEnd('/'))
                    addProperty("expires_at", Instant.ofEpochMilli(expiresMs).toString())
                    addProperty("target_username", target.username)
                })
            }
            rest == listOf("qr-exchange") && req.method == "POST" -> {
                val body = bodyJson(req)
                val userId = store.redeemQrCode(body.str("pairing_code"))
                    ?: err(401, "INVALID_PAIRING_CODE", "Invalid, used, or expired pairing code")
                val user = store.userById(userId)?.takeIf { it.isActive }
                    ?: err(403, "ACCOUNT_DISABLED", "Target user account is disabled")
                val resp = issueForUser(
                    req, user, body.str("device_name", "POCK Device"),
                    body.str("device_type", "android_client"), body.str("device_identifier", "pn-qr"),
                )
                store.logAudit(user.id, null, "auth.qr_exchange", "user", user.id, detail = "Device paired via QR (LAN)", ip = req.remoteIp)
                writeJson(socket, 200, resp)
            }
            else -> err(404, "NOT_FOUND", "Auth endpoint not found")
        }
    }

    private fun handleUsers(socket: Socket, req: Request, rest: List<String>) {
        val auth = requireAuth(req); requireAdmin(auth)
        when {
            rest.isEmpty() && req.method == "GET" -> {
                val arr = JsonArray().apply { store.listUsers().forEach { add(userDto(it)) } }
                writeJson(socket, 200, arr)
            }
            rest.isEmpty() && req.method == "POST" -> {
                val body = bodyJson(req)
                val username = body.str("username").trim()
                if (username.length < 3) err(422, "VALIDATION_ERROR", "Username too short")
                if (store.userByUsername(username) != null) err(409, "CONFLICT", "Username already exists")
                val password = body.str("password")
                if (password.length < 8) err(422, "VALIDATION_ERROR", "Password must be at least 8 characters")
                val role = body.str("role", "user").takeIf { it in listOf("owner", "admin", "user") } ?: "user"
                if (role == "owner" && auth.user.role != "owner") err(403, "FORBIDDEN", "Only owner can create owners")
                val user = store.insertUser(
                    username, body.str("display_name", username), body.strOrNull("email"),
                    password, role, body.longOrNull("quota_bytes") ?: (10L * 1024 * 1024 * 1024),
                )
                store.logAudit(auth.user.id, auth.device.id, "user.create", "user", user.id, detail = username, ip = req.remoteIp)
                writeJson(socket, 201, userDto(user))
            }
            rest.size == 1 && req.method == "PATCH" -> {
                val body = bodyJson(req)
                val target = store.userById(rest[0]) ?: err(404, "NOT_FOUND", "User not found")
                val newRole = body.strOrNull("role")
                if (target.role == "owner" && newRole != null && newRole != "owner") {
                    err(403, "FORBIDDEN", "Owner role cannot be changed")
                }
                val newUsername = body.strOrNull("username")?.trim()?.lowercase()
                if (!newUsername.isNullOrBlank() && newUsername != target.username) {
                    val existing = store.userByUsername(newUsername)
                    if (existing != null && existing.id != target.id) err(409, "CONFLICT", "Username already exists")
                }
                val newPassword = body.strOrNull("password")
                val updated = store.updateUser(
                    target.id, body.strOrNull("display_name"), newRole, body.boolOrNull("is_active"),
                    body.longOrNull("quota_bytes"), newPassword, newUsername,
                ) ?: err(404, "NOT_FOUND", "User not found")
                if (!newPassword.isNullOrBlank()) {
                    store.setSetting("__fail_${target.id}", "0")
                }
                writeJson(socket, 200, userDto(updated))
            }
            rest.size == 1 && req.method == "DELETE" -> {
                val target = store.userById(rest[0]) ?: err(404, "NOT_FOUND", "User not found")
                if (target.id == auth.user.id) err(403, "FORBIDDEN", "Cannot delete yourself")
                if (target.role == "owner") err(403, "FORBIDDEN", "Owner cannot be deleted")
                store.deleteUser(target.id)
                writeJson(socket, 204, JsonObject())
            }
            rest == listOf("permissions") && req.method == "POST" -> {
                writeJson(socket, 204, JsonObject())
            }
            else -> err(404, "NOT_FOUND", "Users endpoint not found")
        }
    }

    private fun handleDevices(socket: Socket, req: Request, rest: List<String>) {
        val auth = requireAuth(req)
        when {
            rest.isEmpty() && req.method == "GET" -> {
                val all = req.q("all") == "true"
                val devices = if (all && isAdmin(auth.user)) store.listDevices(true, null)
                else store.listDevices(false, auth.user.id)
                val arr = JsonArray().apply { devices.forEach { add(deviceDto(it)) } }
                writeJson(socket, 200, arr)
            }
            rest.size == 2 && rest[1] == "revoke" && req.method == "POST" -> {
                requireAdmin(auth)
                store.setDeviceAuthorized(rest[0], false)
                val d = store.deviceById(rest[0]) ?: err(404, "NOT_FOUND", "Device not found")
                writeJson(socket, 200, deviceDto(d))
            }
            rest.size == 2 && rest[1] == "authorize" && req.method == "POST" -> {
                requireAdmin(auth)
                store.setDeviceAuthorized(rest[0], true)
                val d = store.deviceById(rest[0]) ?: err(404, "NOT_FOUND", "Device not found")
                writeJson(socket, 200, deviceDto(d))
            }
            else -> err(404, "NOT_FOUND", "Devices endpoint not found")
        }
    }

    private fun handleFolders(socket: Socket, req: Request, rest: List<String>) {
        val auth = requireAuth(req)
        when {
            rest.isEmpty() && req.method == "GET" -> {
                val folderId = req.q("folder_id")?.takeIf { it.isNotBlank() && it != "null" }
                val sortBy = req.q("sort_by", "name") ?: "name"
                val descending = (req.q("sort_order", "asc") ?: "asc") == "desc"
                var current: NasStore.FolderRow? = null
                if (folderId != null) {
                    current = store.folderById(folderId) ?: err(404, "NOT_FOUND", "Folder not found")
                    if (!folderReadable(auth.user, current)) err(403, "FORBIDDEN", "No access to this folder")
                }
                val ownerScope = if (isAdmin(auth.user)) null else auth.user.id

                val folders = store.listFolders(ownerScope, folderId)
                val files = store.listFilesInFolder(ownerScope, folderId)
                val sortedFolders = if (descending) {
                    folders.sortedByDescending { f -> if (sortBy == "updated_at") f.updatedAt else f.name.lowercase() }
                } else {
                    folders.sortedBy { f -> if (sortBy == "updated_at") f.updatedAt else f.name.lowercase() }
                }
                val sortedFiles = when (sortBy) {
                    "updated_at" -> if (descending) files.sortedByDescending { it.updatedAt } else files.sortedBy { it.updatedAt }
                    "size" -> if (descending) files.sortedByDescending { it.sizeBytes } else files.sortedBy { it.sizeBytes }
                    else -> if (descending) files.sortedByDescending { it.name.lowercase() } else files.sortedBy { it.name.lowercase() }
                }
                val breadcrumbs = JsonArray()
                breadcrumbs.add(JsonObject().apply { add("id", JsonNull.INSTANCE); addProperty("name", "Home") })
                val chain = mutableListOf<NasStore.FolderRow>()
                var cur = current; var guard = 0
                while (cur != null && guard++ < 64) { chain += cur; cur = cur.parentId?.let { store.folderById(it) } }
                chain.reversed().forEach { f -> breadcrumbs.add(JsonObject().apply { addProperty("id", f.id); addProperty("name", f.name) }) }

                val json = JsonObject().apply {
                    if (current == null) add("folder", JsonNull.INSTANCE) else add("folder", folderDto(current))
                    add("breadcrumbs", breadcrumbs)
                    add("folders", JsonArray().apply { sortedFolders.forEach { add(folderDto(it)) } })
                    add("files", JsonArray().apply { sortedFiles.forEach { add(fileDto(it)) } })
                }
                writeJson(socket, 200, json)
            }
            rest.isEmpty() && req.method == "POST" -> {
                val body = bodyJson(req)
                val name = store.sanitizeFilename(body.str("name")).trim()
                if (name.isBlank()) err(422, "VALIDATION_ERROR", "Folder name is required")
                val parentId = body.strOrNull("parent_id")?.takeIf { it.isNotBlank() }
                if (parentId != null) {
                    val parent = store.folderById(parentId) ?: err(404, "NOT_FOUND", "Parent folder not found")
                    if (!folderReadable(auth.user, parent)) err(403, "FORBIDDEN", "No access to parent folder")
                    if (parent.ownerId != auth.user.id && !isAdmin(auth.user)) err(403, "FORBIDDEN", "Cannot create folders in shared folder")
                }
                if (store.folderNameExists(auth.user.id, parentId, name)) err(409, "CONFLICT", "Folder already exists")
                val folder = store.insertFolder(auth.user.id, parentId, name, body.str("storage_root", "internal"))
                store.logAudit(auth.user.id, auth.device.id, "folder.create", "folder", folder.id, detail = name, ip = req.remoteIp)
                writeJson(socket, 201, folderDto(folder))
            }
            rest.size == 1 && req.method == "PATCH" -> {
                val body = bodyJson(req)
                val folder = store.folderById(rest[0]) ?: err(404, "NOT_FOUND", "Folder not found")
                if (!isAdmin(auth.user) && folder.ownerId != auth.user.id) err(403, "FORBIDDEN", "No write access")
                val parentProvided = body.has("parent_id")
                val updated = store.updateFolder(
                    folder.id, body.strOrNull("name")?.let { store.sanitizeFilename(it) },
                    body.strOrNull("parent_id")?.takeIf { it.isNotBlank() }, parentProvided,
                ) ?: err(404, "NOT_FOUND", "Folder not found")
                writeJson(socket, 200, folderDto(updated))
            }
            rest.size == 1 && req.method == "DELETE" -> {
                val folder = store.folderById(rest[0]) ?: err(404, "NOT_FOUND", "Folder not found")
                if (!isAdmin(auth.user) && folder.ownerId != auth.user.id) err(403, "FORBIDDEN", "No write access")
                store.trashFolder(folder.id)
                store.logAudit(auth.user.id, auth.device.id, "folder.delete", "folder", folder.id, detail = folder.name, ip = req.remoteIp)
                writeJson(socket, 204, JsonObject())
            }
            else -> err(404, "NOT_FOUND", "Folders endpoint not found")
        }
    }

    private fun handleFiles(socket: Socket, req: Request, rest: List<String>) {
        val auth = requireAuth(req)
        when {
            rest == listOf("upload") && req.method == "POST" -> {
                val bodyFile = req.bodyFile ?: err(400, "VALIDATION_ERROR", "Missing upload body")
                val maxBytes = 512L * 1024 * 1024
                if (bodyFile.length() > maxBytes) {
                    err(413, "PAYLOAD_TOO_LARGE", "Multipart upload too large; use chunked upload for large files")
                }
                val contentType = req.header("content-type") ?: ""
                val boundary = contentType.substringAfter("boundary=", "").trim().trim('"')
                if (boundary.isBlank()) err(400, "VALIDATION_ERROR", "Missing multipart boundary")
                val bytes = bodyFile.readBytes()
                val parts = parseMultipart(bytes, boundary)
                val filePart = parts.firstOrNull { it.filename != null }
                    ?: err(422, "VALIDATION_ERROR", "No file part in upload")
                val folderId = parts.firstOrNull { it.name == "folder_id" }?.text?.takeIf { it.isNotBlank() && it != "null" }
                val tmp = File.createTempFile("pn-upload-", ".part", store.tmpDir)
                val trackId = LiveTransferTracker.start(
                    fileName = filePart.filename!!,
                    direction = TransferDirection.UPLOAD,
                    totalBytes = filePart.data.size.toLong(),
                    username = auth.user.username,
                    clientIp = req.remoteIp,
                )
                try {
                    tmp.writeBytes(filePart.data)
                    LiveTransferTracker.update(trackId, filePart.data.size.toLong(), filePart.data.size.toLong())
                    val row = storeUploadedFile(auth, tmp, filePart.filename!!, folderId, filePart.contentType)
                    LiveTransferTracker.finish(trackId, LiveTransferStatus.COMPLETED, row.sizeBytes)
                    store.logAudit(auth.user.id, auth.device.id, "file.upload", "file", row.id, detail = "Uploaded '${row.name}'", ip = req.remoteIp)
                    writeJson(socket, 201, fileDto(row))
                } catch (ex: Exception) {
                    LiveTransferTracker.finish(trackId, LiveTransferStatus.FAILED, errorMessage = ex.message)
                    throw ex
                } finally { tmp.delete() }
            }
            rest == listOf("search") && req.method == "GET" -> {
                val q = req.q("q") ?: err(422, "VALIDATION_ERROR", "Query required")
                if (q.length < 1) err(422, "VALIDATION_ERROR", "Query required")
                val ownerScope = if (isAdmin(auth.user)) null else auth.user.id
                val (folders, files) = store.searchFiles(ownerScope, q)
                val visFolders = if (isAdmin(auth.user)) folders else folders.filter { folderReadable(auth.user, it) }
                val visFiles = visibleFiles(auth.user, files)
                writeJson(socket, 200, JsonObject().apply {
                    addProperty("query", q)
                    add("folders", JsonArray().apply { visFolders.forEach { add(folderDto(it)) } })
                    add("files", JsonArray().apply { visFiles.forEach { add(fileDto(it)) } })
                })
            }
            rest == listOf("recent") && req.method == "GET" -> {
                val mode = req.q("mode", "all") ?: "all"
                var files = if (isAdmin(auth.user)) store.allFiles() else store.filesByOwner(auth.user.id, trashed = false, starred = null)
                files = visibleFiles(auth.user, files.filter { !it.isTrashed })
                files = when (mode) {
                    "opened" -> files.sortedByDescending { it.lastAccessedAt ?: "" }
                    "uploaded" -> files.sortedByDescending { it.createdAt }
                    "modified" -> files.sortedByDescending { it.updatedAt }
                    else -> files.sortedByDescending { it.lastAccessedAt ?: it.updatedAt }
                }.take(40)
                writeJson(socket, 200, JsonArray().apply { files.forEach { add(fileDto(it)) } })
            }
            rest == listOf("starred") && req.method == "GET" -> {
                val files = store.filesByOwner(auth.user.id, trashed = false, starred = true)
                writeJson(socket, 200, JsonArray().apply { files.forEach { add(fileDto(it)) } })
            }
            rest == listOf("trash") && req.method == "GET" -> {
                val files = store.filesByOwner(auth.user.id, trashed = true, starred = null)
                writeJson(socket, 200, JsonArray().apply { files.forEach { add(fileDto(it)) } })
            }
            rest.size == 1 && req.method == "GET" -> {
                val file = store.fileById(rest[0]) ?: err(404, "NOT_FOUND", "File not found")
                if (!canReadFile(auth.user, file)) err(403, "FORBIDDEN", "No read access to this file")
                writeJson(socket, 200, fileDto(file))
            }
            rest.size == 2 && rest[1] == "download" && req.method == "GET" -> {
                val file = store.fileById(rest[0]) ?: err(404, "NOT_FOUND", "File not found")
                if (file.isTrashed && file.ownerId != auth.user.id && !isAdmin(auth.user)) err(404, "NOT_FOUND", "File not found")
                if (!canReadFile(auth.user, file)) err(403, "FORBIDDEN", "No read access to this file")
                val inline = req.q("inline") == "true"
                writeFileResponse(socket, req, file, inline, auth.user.username)
            }
            rest.size == 1 && req.method == "PATCH" -> {
                val body = bodyJson(req)
                val file = store.fileById(rest[0]) ?: err(404, "NOT_FOUND", "File not found")
                if (!canWrite(auth.user, file)) err(403, "FORBIDDEN", "No write access to this file")
                val folderProvided = body.has("folder_id")
                val newFolderId = if (folderProvided) body.strOrNull("folder_id")?.takeIf { it.isNotBlank() } else null
                if (folderProvided && newFolderId != null) {
                    val dest = store.folderById(newFolderId) ?: err(404, "NOT_FOUND", "Target folder not found")
                    if (!folderReadable(auth.user, dest)) err(403, "FORBIDDEN", "No access to target folder")
                }
                val newName = body.strOrNull("name")?.let { store.sanitizeFilename(it) }
                var updated = store.updateFile(file.id, newName, newFolderId, folderProvided, body.boolOrNull("is_starred"))
                    ?: err(404, "NOT_FOUND", "File not found")
                // Keep the physical file in its PocketNode category folder in sync with renames.
                if (!newName.isNullOrBlank() && newName != file.name) {
                    val dir = if (updated.isTrashed) store.trashDir
                    else store.categoryDir(store.categoryFor(updated.mimeType, updated.name))
                    movePhysicalFile(store.fileById(file.id) ?: updated, dir, updated.name)?.let { updated = it }
                }
                writeJson(socket, 200, fileDto(updated))
            }
            rest.size == 2 && rest[1] == "copy" && req.method == "POST" -> {
                val body = bodyJson(req)
                val file = store.fileById(rest[0]) ?: err(404, "NOT_FOUND", "File not found")
                if (!canReadFile(auth.user, file)) err(403, "FORBIDDEN", "No read access to this file")
                val targetFolderId = body.strOrNull("target_folder_id")?.takeIf { it.isNotBlank() }
                if (targetFolderId != null) {
                    val dest = store.folderById(targetFolderId) ?: err(404, "NOT_FOUND", "Target folder not found")
                    if (!folderReadable(auth.user, dest)) err(403, "FORBIDDEN", "No access to target folder")
                    if (dest.ownerId != auth.user.id && !isAdmin(auth.user)) err(403, "FORBIDDEN", "Cannot copy into shared folder")
                }
                val src = store.filePath(file.relPath)
                if (!src.exists()) err(404, "FILE_NOT_FOUND", "Stored file is missing on disk")
                val owner = store.userById(auth.user.id) ?: err(401, "INVALID_TOKEN", "User not found")
                val requested = body.strOrNull("new_name") ?: file.name
                val name = store.uniqueFileName(owner.id, targetFolderId, requested)
                val tmp = File.createTempFile("pn-copy-", ".part", store.tmpDir)
                try {
                    src.inputStream().use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
                    val row = storeUploadedFile(auth, tmp, name, targetFolderId, file.mimeType)
                    writeJson(socket, 201, fileDto(row))
                } finally { tmp.delete() }
            }
            rest.size == 1 && req.method == "DELETE" -> {
                val file = store.fileById(rest[0]) ?: err(404, "NOT_FOUND", "File not found")
                if (!canWrite(auth.user, file)) err(403, "FORBIDDEN", "No write access to this file")
                val permanent = req.q("permanent") == "true"
                if (permanent) {
                    runCatching { store.filePath(file.relPath).delete() }
                    store.deleteFileRow(file.id)
                    store.logAudit(auth.user.id, auth.device.id, "file.delete_permanent", "file", file.id, detail = file.name, ip = req.remoteIp)
                } else {
                    // Move out of the visible category folder into PocketNode/.pocketnode/trash.
                    movePhysicalFile(file, store.trashDir, file.name)
                    store.setFileTrashed(file.id, true)
                    store.logAudit(auth.user.id, auth.device.id, "file.trash", "file", file.id, detail = file.name, ip = req.remoteIp)
                }
                writeJson(socket, 204, JsonObject())
            }
            rest.size == 2 && rest[1] == "restore" && req.method == "POST" -> {
                val file = store.fileById(rest[0]) ?: err(404, "NOT_FOUND", "File not found")
                if (!isAdmin(auth.user) && file.ownerId != auth.user.id) err(403, "FORBIDDEN", "No write access to this file")
                // Move back from PocketNode/.pocketnode/trash into its category folder.
                val dir = store.categoryDir(store.categoryFor(file.mimeType, file.name))
                movePhysicalFile(file, dir, file.name)
                store.setFileTrashed(file.id, false)
                val updated = store.fileById(file.id)!!
                writeJson(socket, 200, fileDto(updated))
            }
            else -> err(404, "NOT_FOUND", "Files endpoint not found")
        }
    }

    private data class MultipartPart(val name: String, val filename: String?, val contentType: String?, val data: ByteArray) {
        val text: String get() = data.toString(Charsets.UTF_8)
    }

    private fun parseMultipart(body: ByteArray, boundary: String): List<MultipartPart> {
        val delimiter = ("--$boundary").toByteArray(Charsets.ISO_8859_1)
        val parts = mutableListOf<MultipartPart>()
        var idx = indexOf(body, delimiter, 0)
        while (idx >= 0) {
            var pos = idx + delimiter.size
            // end marker "--" ?
            if (pos + 1 < body.size && body[pos].toInt() == '-'.code && body[pos + 1].toInt() == '-'.code) break
            // skip CRLF
            if (pos + 1 < body.size && body[pos].toInt() == '\r'.code && body[pos + 1].toInt() == '\n'.code) pos += 2
            else if (pos < body.size && body[pos].toInt() == '\n'.code) pos += 1
            val headerEnd = indexOf(body, byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte()), pos)
            if (headerEnd < 0) break
            val headerText = body.copyOfRange(pos, headerEnd).toString(Charsets.ISO_8859_1)
            val contentStart = headerEnd + 4
            val nextIdx = indexOf(body, delimiter, contentStart)
            if (nextIdx < 0) break
            // content ends before CRLF preceding delimiter
            var contentEnd = nextIdx
            if (contentEnd >= 2 && body[contentEnd - 2].toInt() == '\r'.code && body[contentEnd - 1].toInt() == '\n'.code) contentEnd -= 2
            val data = body.copyOfRange(contentStart, contentEnd)
            var name = ""; var filename: String? = null; var ctype: String? = null
            headerText.lines().forEach { line ->
                val lower = line.lowercase()
                if (lower.startsWith("content-disposition:")) {
                    name = Regex("name=\"([^\"]*)\"").find(line)?.groupValues?.get(1) ?: ""
                    filename = Regex("filename=\"([^\"]*)\"").find(line)?.groupValues?.get(1)
                } else if (lower.startsWith("content-type:")) {
                    ctype = line.substringAfter(':').trim()
                }
            }
            parts += MultipartPart(name, filename, ctype, data)
            idx = nextIdx
        }
        return parts
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray, from: Int): Int {
        if (needle.isEmpty()) return from
        outer@ for (i in from..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun handleTransfers(socket: Socket, req: Request, rest: List<String>) {
        val auth = requireAuth(req)
        when {
            rest.isEmpty() && req.method == "GET" -> {
                val arr = JsonArray().apply { store.listTransfers(auth.user.id).forEach { add(transferDto(it)) } }
                writeJson(socket, 200, arr)
            }
            rest == listOf("upload", "init") && req.method == "POST" -> {
                val body = bodyJson(req)
                val filename = store.sanitizeFilename(body.str("filename", "upload.bin"))
                val total = body.longOrNull("total_bytes") ?: 0L
                val folderId = body.strOrNull("folder_id")?.takeIf { it.isNotBlank() }
                if (folderId != null) {
                    val folder = store.folderById(folderId) ?: err(404, "NOT_FOUND", "Folder not found")
                    if (!folderReadable(auth.user, folder)) err(403, "FORBIDDEN", "No access to folder")
                }
                val user = store.userById(auth.user.id) ?: err(401, "INVALID_TOKEN", "User not found")
                checkQuota(user, total)
                val tmp = File(store.tmpDir, "transfer-${store.newId()}.part").apply { createNewFile() }
                val row = store.insertTransfer(
                    auth.user.id, folderId, filename, total,
                    body.longOrNull("chunk_size") ?: (512L * 1024),
                    tmp.absolutePath, body.strOrNull("mime_type"), body.strOrNull("sha256_expected"),
                )
                LiveTransferTracker.start(
                    fileName = filename,
                    direction = TransferDirection.UPLOAD,
                    totalBytes = total,
                    username = auth.user.username,
                    clientIp = req.remoteIp,
                    id = row.id,
                )
                writeJson(socket, 201, transferDto(row))
            }
            rest.size == 2 && rest[1] == "chunk" && req.method == "PUT" -> {
                val transfer = store.transferById(rest[0]) ?: err(404, "NOT_FOUND", "Transfer not found")
                if (transfer.userId != auth.user.id && !isAdmin(auth.user)) err(403, "FORBIDDEN", "No access to transfer")
                val offset = req.q("offset")?.toLongOrNull() ?: 0L
                val tmpPath = transfer.tmpPath ?: err(500, "INTERNAL_ERROR", "Transfer temp file missing")
                val tmp = File(tmpPath).apply { parentFile?.mkdirs(); if (!exists()) createNewFile() }
                val bodyFile = req.bodyFile ?: err(400, "VALIDATION_ERROR", "Missing chunk body")
                RandomAccessFile(tmp, "rw").use { raf ->
                    raf.seek(offset)
                    bodyFile.inputStream().use { input ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            raf.write(buf, 0, n)
                        }
                    }
                }
                val currentLen = tmp.length()
                LiveTransferTracker.update(transfer.id, currentLen, transfer.totalBytes)
                val updated = store.transferById(transfer.id)!!
                writeJson(socket, 200, JsonObject().apply {
                    addProperty("transfer_id", transfer.id); addProperty("offset", offset)
                    addProperty("transferred_bytes", currentLen); addProperty("status", updated.status)
                })
            }
            rest.size == 2 && rest[1] == "pause" && req.method == "POST" -> {
                val transfer = store.transferById(rest[0]) ?: err(404, "NOT_FOUND", "Transfer not found")
                store.updateTransfer(transfer.id, "paused", null, null)
                writeJson(socket, 200, transferDto(store.transferById(rest[0])!!))
            }
            rest.size == 2 && rest[1] == "cancel" && req.method == "POST" -> {
                val transfer = store.transferById(rest[0]) ?: err(404, "NOT_FOUND", "Transfer not found")
                transfer.tmpPath?.let { runCatching { File(it).delete() } }
                store.updateTransfer(transfer.id, "cancelled", null, "Cancelled by user")
                LiveTransferTracker.finish(transfer.id, LiveTransferStatus.CANCELLED, errorMessage = "Cancelled by user")
                writeJson(socket, 200, transferDto(store.transferById(rest[0])!!))
            }
            rest.size == 2 && rest[1] == "complete" && req.method == "POST" -> {
                val transfer = store.transferById(rest[0]) ?: err(404, "NOT_FOUND", "Transfer not found")
                if (transfer.userId != auth.user.id && !isAdmin(auth.user)) err(403, "FORBIDDEN", "No access to transfer")
                val tmp = File(transfer.tmpPath ?: "") 
                if (!tmp.exists()) err(404, "NOT_FOUND", "Upload data missing")
                if (transfer.totalBytes > 0 && tmp.length() < transfer.totalBytes) {
                    err(422, "VALIDATION_ERROR", "Upload incomplete: ${tmp.length()} of ${transfer.totalBytes} bytes")
                }
                val sha = sha256File(tmp)
                val expected = transfer.sha256Expected
                if (!expected.isNullOrBlank() && !expected.equals(sha, true)) {
                    store.updateTransfer(transfer.id, "failed", null, "SHA-256 mismatch")
                    LiveTransferTracker.finish(transfer.id, LiveTransferStatus.FAILED, errorMessage = "SHA-256 mismatch")
                    err(422, "VALIDATION_ERROR", "File integrity check failed (SHA-256 mismatch)")
                }
                val row = storeUploadedFile(auth, tmp, transfer.filename, transfer.folderId, transfer.mimeType)
                store.updateTransfer(transfer.id, "completed", row.id, null)
                LiveTransferTracker.finish(transfer.id, LiveTransferStatus.COMPLETED, row.sizeBytes)
                tmp.delete()
                store.logAudit(auth.user.id, auth.device.id, "file.upload", "file", row.id, detail = "Uploaded '${row.name}'", ip = req.remoteIp)
                writeJson(socket, 200, fileDto(row))
            }
            else -> err(404, "NOT_FOUND", "Transfers endpoint not found")
        }
    }

    private fun handleShares(socket: Socket, req: Request, rest: List<String>) {
        val auth = requireAuth(req)
        when {
            rest == listOf("with-me") && req.method == "GET" -> {
                val arr = JsonArray().apply {
                    store.listShares("shared_with_user_id=?", arrayOf(auth.user.id)).forEach { add(shareDto(it)) }
                }
                writeJson(socket, 200, arr)
            }
            rest == listOf("by-me") && req.method == "GET" -> {
                val arr = JsonArray().apply {
                    store.listShares("owner_id=?", arrayOf(auth.user.id)).forEach { add(shareDto(it)) }
                }
                writeJson(socket, 200, arr)
            }
            rest.isEmpty() && req.method == "POST" -> {
                val body = bodyJson(req)
                val itemType = body.str("item_type")
                val itemId = body.str("item_id")
                val withId = body.str("shared_with_user_id").trim()
                val permission = body.str("permission", "read")
                val targetUser = store.userById(withId)
                    ?: store.userByUsername(withId)
                    ?: err(404, "NOT_FOUND", "Target user '$withId' not found")
                val itemName: String
                if (itemType == "file") {
                    val file = store.fileById(itemId) ?: err(404, "NOT_FOUND", "File not found")
                    if (!isAdmin(auth.user) && file.ownerId != auth.user.id) err(403, "FORBIDDEN", "Only owner can share")
                    itemName = file.name
                } else if (itemType == "folder") {
                    val folder = store.folderById(itemId) ?: err(404, "NOT_FOUND", "Folder not found")
                    if (!isAdmin(auth.user) && folder.ownerId != auth.user.id) err(403, "FORBIDDEN", "Only owner can share")
                    itemName = folder.name
                } else err(422, "VALIDATION_ERROR", "item_type must be file or folder")
                val share = store.insertShare(itemType, itemId, itemName, auth.user.id, targetUser.id, permission)
                store.logAudit(auth.user.id, auth.device.id, "share.create", itemType, itemId, detail = "Shared with ${targetUser.username} ($permission)", ip = req.remoteIp)
                writeJson(socket, 201, shareDto(share))
            }
            rest.size == 1 && req.method == "DELETE" -> {
                val share = store.sharesById(rest[0]) ?: err(404, "NOT_FOUND", "Share not found")
                if (!isAdmin(auth.user) && share.ownerId != auth.user.id) err(403, "FORBIDDEN", "Only owner can revoke")
                store.deleteShare(share.id)
                writeJson(socket, 204, JsonObject())
            }
            else -> err(404, "NOT_FOUND", "Shares endpoint not found")
        }
    }

    // ---------- Agent-only root filesystem browsing ----------
    // Full phone-storage (root) access for the Agent/owner app ONLY.
    // requireAdmin() above guards every branch here; User-app roles get 403
    // and only ever see NAS-managed data through the files/folders APIs.

    private fun rootEntryJson(f: File): JsonObject = JsonObject().apply {
        addProperty("name", f.name.ifBlank { f.path })
        addProperty("path", f.canonicalPath)
        add("is_dir", jbool(f.isDirectory))
        addProperty("size_bytes", if (f.isDirectory) 0L else f.length())
        add("modified_at", jstr(Instant.ofEpochMilli(f.lastModified()).toString()))
        add("mime_type", jstr(if (f.isDirectory) null else mimeFor(f.name, null)))
    }

    private fun resolveRootPath(raw: String?): File {
        val requested = raw?.takeIf { it.isNotBlank() }
            ?: android.os.Environment.getExternalStorageDirectory().canonicalPath
        val canonical = runCatching { File(requested).canonicalFile }
            .getOrElse { err(400, "INVALID_PATH", "Invalid path") }
        val allowedStorage = File("/storage").canonicalPath
        if (canonical.path != allowedStorage && !canonical.path.startsWith("$allowedStorage/")) {
            err(403, "FORBIDDEN", "Path is outside phone storage")
        }
        return canonical
    }

    private fun handleRootBrowse(socket: Socket, req: Request, auth: AuthCtx, rest: List<String>) {
        when {
            rest == listOf("browse") && req.method == "GET" -> {
                val dir = resolveRootPath(req.q("path"))
                if (!dir.exists()) err(404, "NOT_FOUND", "Folder not found: ${dir.path}")
                if (!dir.isDirectory) err(422, "VALIDATION_ERROR", "Path is not a folder")
                val children = try {
                    dir.listFiles()?.toList()
                        ?: err(403, "FORBIDDEN", "Cannot read this folder. Grant 'All files access' to Pock Agent in Server settings, then restart the server.")
                } catch (ex: ApiException) { throw ex } catch (_: Exception) {
                    err(403, "FORBIDDEN", "Cannot read this folder (permission denied)")
                }
                val sorted = children.sortedWith(
                    compareByDescending<File> { it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                ).take(1000)
                writeJson(socket, 200, JsonObject().apply {
                    addProperty("path", dir.canonicalPath)
                    add("parent_path", jstr(dir.parentFile?.canonicalPath))
                    add("entries", JsonArray().apply { sorted.forEach { add(rootEntryJson(it)) } })
                })
            }
            rest == listOf("download") && req.method == "GET" -> {
                val target = resolveRootPath(req.q("path"))
                if (!target.exists() || !target.isFile) err(404, "NOT_FOUND", "File not found")
                streamDownload(socket, req, target, mimeFor(target.name, null), target.name, req.q("inline") == "true", null)
            }
            rest == listOf("mkdir") && req.method == "POST" -> {
                val body = bodyJson(req)
                val parent = resolveRootPath(body.strOrNull("parent_path"))
                if (!parent.isDirectory) err(404, "NOT_FOUND", "Parent folder not found")
                val name = store.sanitizeFilename(body.str("name"))
                if (name.isBlank()) err(422, "VALIDATION_ERROR", "Folder name is required")
                val dest = File(parent, name)
                if (dest.exists()) err(409, "CONFLICT", "Folder already exists")
                if (!dest.mkdirs()) err(403, "FORBIDDEN", "Cannot create folder here (permission denied)")
                store.logAudit(auth.user.id, auth.device.id, "root.mkdir", "folder", dest.path, detail = dest.path, ip = req.remoteIp)
                writeJson(socket, 201, rootEntryJson(dest))
            }
            rest == listOf("rename") && req.method == "POST" -> {
                val body = bodyJson(req)
                val target = resolveRootPath(body.strOrNull("path"))
                if (!target.exists()) err(404, "NOT_FOUND", "Not found")
                val newName = store.sanitizeFilename(body.str("new_name"))
                if (newName.isBlank()) err(422, "VALIDATION_ERROR", "New name is required")
                val dest = File(target.parentFile, newName)
                if (dest.exists()) err(409, "CONFLICT", "A file or folder with that name already exists")
                val ok = runCatching { target.renameTo(dest) }.getOrDefault(false)
                if (!ok) err(403, "FORBIDDEN", "Cannot rename here (permission denied)")
                store.logAudit(auth.user.id, auth.device.id, "root.rename", "file", dest.path, detail = "${target.path} -> ${dest.path}", ip = req.remoteIp)
                writeJson(socket, 200, rootEntryJson(dest))
            }
            rest == listOf("delete") && req.method == "POST" -> {
                val body = bodyJson(req)
                val target = resolveRootPath(body.strOrNull("path"))
                if (!target.exists()) err(404, "NOT_FOUND", "Not found")
                val storageRootPath = File("/storage").canonicalPath
                val emuRoot = android.os.Environment.getExternalStorageDirectory().canonicalPath
                if (target.canonicalPath == storageRootPath || target.canonicalPath == emuRoot) {
                    err(400, "VALIDATION_ERROR", "Refusing to delete the storage root")
                }
                if (target.isDirectory && body.boolOrNull("recursive") != true) {
                    err(409, "CONFLICT", "Folder is not empty — confirm recursive delete")
                }
                val ok = runCatching {
                    if (target.isDirectory) target.deleteRecursively() else target.delete()
                }.getOrDefault(false)
                if (!ok) err(403, "FORBIDDEN", "Cannot delete here (permission denied)")
                store.logAudit(auth.user.id, auth.device.id, "root.delete", "file", target.path, detail = target.path, ip = req.remoteIp)
                writeJson(socket, 204, JsonObject())
            }
            else -> err(404, "NOT_FOUND", "Root endpoint not found")
        }
    }

    /**
     * Real server notifications for the signed-in user, built from the audit
     * log (same action set + visibility rules as the Python backend):
     * your own actions, shares created for you, and activity on files/folders
     * shared with you. Owner/admin see all server activity.
     */
    private fun handleNotifications(socket: Socket, req: Request) {
        val auth = requireAuth(req)
        val limit = (req.q("limit")?.toIntOrNull() ?: 30).coerceIn(1, 100)
        val relevant = setOf(
            "file.upload", "file.upload_chunked", "file.copy", "file.update", "file.trash",
            "file.restore", "file.delete_permanent", "folder.create", "folder.update",
            "folder.trash", "share.create", "share.revoke",
        )
        val titles = mapOf(
            "file.upload" to "File uploaded",
            "file.upload_chunked" to "File uploaded",
            "file.copy" to "File copied",
            "file.update" to "File updated",
            "file.trash" to "Moved to trash",
            "file.restore" to "File restored",
            "file.delete_permanent" to "Deleted permanently",
            "folder.create" to "Folder created",
            "folder.update" to "Folder updated",
            "folder.trash" to "Folder moved to trash",
            "share.create" to "New share",
            "share.revoke" to "Share revoked",
        )
        val myShares = store.listShares("shared_with_user_id=?", arrayOf(auth.user.id))
        val sharedItemIds = myShares.map { it.itemId }.toSet()
        val sharedFolderIds = myShares.filter { it.itemType == "folder" }.map { it.itemId }.toSet()

        fun visible(e: NasStore.AuditRow): Boolean {
            if (e.userId == auth.user.id) return true
            if (isAdmin(auth.user)) return true
            if ((e.action == "share.create" || e.action == "share.revoke") && e.targetId in sharedItemIds) return true
            if (e.targetType == "file" && e.targetId != null) {
                if (e.targetId in sharedItemIds) return true
                val f = store.fileById(e.targetId)
                if (f != null && (f.ownerId == auth.user.id || f.folderId in sharedFolderIds)) return true
            }
            if (e.targetType == "folder" && e.targetId in sharedItemIds) return true
            return false
        }

        val arr = JsonArray()
        var emitted = 0
        for (entry in store.listAudit(200)) {
            if (entry.action !in relevant || !visible(entry)) continue
            val title = titles[entry.action] ?: entry.action
            arr.add(JsonObject().apply {
                addProperty("id", entry.id)
                addProperty("action", entry.action)
                addProperty("title", title)
                addProperty("message", entry.detail?.takeIf { it.isNotBlank() } ?: title)
                add("target_type", jstr(entry.targetType))
                add("target_id", jstr(entry.targetId))
                add("actor_id", jstr(entry.userId))
                addProperty("created_at", entry.createdAt)
            })
            if (++emitted >= limit) break
        }
        writeJson(socket, 200, arr)
    }

    private fun handleAdmin(socket: Socket, req: Request, rest: List<String>) {
        val auth = requireAuth(req); requireAdmin(auth)
        when {
            rest.firstOrNull() == "root" -> {
                handleRootBrowse(socket, req, auth, rest.drop(1))
            }
            rest == listOf("monitor") && req.method == "GET" -> {
                val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
                val metrics = JsonObject().apply {
                    addProperty("uptime_seconds", (System.currentTimeMillis() - startedAtMs) / 1000.0)
                    add("cpu_load_percent", JsonNull.INSTANCE)
                    addProperty("ram_total_bytes", mem.totalMem)
                    addProperty("ram_used_bytes", mem.totalMem - mem.availMem)
                    addProperty("ram_used_percent", if (mem.totalMem > 0) ((mem.totalMem - mem.availMem) * 10000 / mem.totalMem) / 100.0 else 0.0)
                    addProperty("platform", "android-embedded")
                    addProperty("python_version", "embedded-kotlin")
                }
                val users = store.listUsers()
                val json = JsonObject().apply {
                    addProperty("server_status", if (isRunning) "healthy" else "offline")
                    add("metrics", metrics)
                    add("volumes", volumesJson())
                    addProperty("active_users_count", users.count { it.isActive })
                    addProperty("total_users_count", users.size)
                    addProperty("authorized_devices_count", store.listDevices(true, null).count { it.isAuthorized })
                    addProperty("active_transfers_count", store.listTransfers(auth.user.id).count { it.status == "in_progress" })
                    add("recent_warnings", JsonArray())
                    add("recent_activity", JsonArray().apply { store.listAudit(8).forEach { add(auditDto(it)) } })
                }
                writeJson(socket, 200, json)
            }
            rest == listOf("storage") && req.method == "GET" -> {
                // Heal sizes/ghost rows from files changed outside PocketNode,
                // then report one grouped live-usage pass (same semantics as
                // the Python backend: active vs trash vs total tracked).
                store.reconcileFileSizes()
                val usages = store.usageForAllUsers()
                val empty = NasStore.Usage()
                val usersArr = JsonArray()
                store.listUsers().forEach { u ->
                    val usage = usages[u.id] ?: empty
                    usersArr.add(JsonObject().apply {
                        addProperty("user_id", u.id); addProperty("username", u.username)
                        addProperty("display_name", u.displayName); addProperty("role", u.role)
                        addProperty("quota_bytes", u.quotaBytes)
                        addProperty("used_bytes", usage.activeBytes); addProperty("file_count", usage.activeCount)
                        addProperty("trash_bytes", usage.trashBytes); addProperty("trash_file_count", usage.trashCount)
                    })
                }
                val activeBytes = usages.values.sumOf { it.activeBytes }
                val trashBytes = usages.values.sumOf { it.trashBytes }
                writeJson(socket, 200, JsonObject().apply {
                    add("volumes", volumesJson()); add("users", usersArr)
                    addProperty("active_bytes", activeBytes)
                    addProperty("total_tracked_bytes", activeBytes + trashBytes)
                    addProperty("trash_bytes", trashBytes)
                })
            }
            rest == listOf("audit-logs") && req.method == "GET" -> {
                val limit = req.q("limit")?.toIntOrNull() ?: 100
                writeJson(socket, 200, JsonArray().apply { store.listAudit(limit).forEach { add(auditDto(it)) } })
            }
            rest == listOf("logs") && req.method == "GET" -> {
                val lines = req.q("lines")?.toIntOrNull() ?: 150
                writeJson(socket, 200, JsonObject().apply {
                    add("lines", JsonArray().apply { AgentLogBuffer.snapshot().takeLast(lines).forEach { add(it) } })
                })
            }
            rest == listOf("settings") && req.method == "GET" -> {
                writeJson(socket, 200, JsonArray().apply {
                    // Always expose sd_card_path even when unset (Agent storage screen relies on it).
                    val settings = store.listSettings().toMutableList()
                    if (settings.none { it.first == "sd_card_path" }) {
                        settings += Triple("sd_card_path", "", store.nowIso())
                    }
                    settings.forEach { (k, v, updated) ->
                        add(JsonObject().apply { addProperty("key", k); addProperty("value", v); addProperty("updated_at", updated) })
                    }
                })
            }
            rest.size == 2 && rest[0] == "settings" && req.method == "PUT" -> {
                val body = bodyJson(req)
                val value = body.str("value", "")
                store.setSetting(rest[1], value)
                store.logAudit(auth.user.id, auth.device.id, "admin.setting_update", "setting", rest[1], detail = value, ip = req.remoteIp)
                val updatedAt = store.listSettings().firstOrNull { it.first == rest[1] }?.third ?: store.nowIso()
                writeJson(socket, 200, JsonObject().apply {
                    addProperty("key", rest[1]); addProperty("value", value); addProperty("updated_at", updatedAt)
                })
            }
            rest == listOf("backups") && req.method == "POST" -> {
                val includeFiles = req.q("include_files") == "true"
                val backup = createBackup(includeFiles)
                store.logAudit(auth.user.id, auth.device.id, "admin.backup_create", "backup", backup.first, detail = backup.first, ip = req.remoteIp)
                writeJson(socket, 201, backup.second)
            }
            rest == listOf("backups") && req.method == "GET" -> {
                val arr = JsonArray()
                store.backupsDir.listFiles()?.filter { it.name.endsWith(".zip") }
                    ?.sortedByDescending { it.lastModified() }?.forEach { f ->
                        arr.add(backupDto(f))
                    }
                writeJson(socket, 200, arr)
            }
            rest == listOf("recovery/reset") && req.method == "POST" -> {
                // Signed-in owner/admin resetting a locked-out account.
                // An admin may not reset the owner's credentials.
                val body = bodyJson(req)
                val target = store.userByUsername(body.str("username").trim())
                    ?: err(404, "USER_NOT_FOUND", "No account with that username")
                if (target.role == "owner" && auth.user.role != "owner") {
                    err(403, "FORBIDDEN", "Only the owner can reset the owner account's credentials")
                }
                val newPassword = body.str("new_password")
                if (newPassword.length < 8) err(422, "VALIDATION_ERROR", "Password must be at least 8 characters")
                val updated = try {
                    store.resetCredentialsLocal(
                        target.username, body.strOrNull("new_username"), newPassword,
                        source = "signed-in admin recovery by '${auth.user.username}'",
                    )
                } catch (ex: IllegalArgumentException) {
                    err(409, "USERNAME_EXISTS", ex.message ?: "New username already exists")
                } ?: err(404, "USER_NOT_FOUND", "No account with that username")
                writeJson(socket, 200, JsonObject().apply {
                    addProperty("id", updated.id); addProperty("username", updated.username)
                    addProperty("display_name", updated.displayName); add("email", jstr(updated.email))
                    addProperty("role", updated.role); add("is_active", jbool(updated.isActive))
                    add("is_locked", jbool(false))
                })
            }
            rest == listOf("factory-reset") && req.method == "POST" -> {
                // Owner-only wipe of ALL data + fresh owner account.
                // Requires the owner's current password + RESET confirmation
                // so a borrowed session token cannot wipe the server.
                if (auth.user.role != "owner") err(403, "FORBIDDEN", "Only the owner can factory-reset the server")
                val body = bodyJson(req)
                if (body.str("confirmation").trim() != "RESET") {
                    err(400, "CONFIRMATION_REQUIRED", "Type RESET to confirm wiping all data")
                }
                if (!store.verifyPassword(body.str("current_password"), auth.user.passwordHash, auth.user.salt)) {
                    err(401, "INVALID_PASSWORD", "Current password is incorrect")
                }
                val newUsername = body.str("new_username").trim()
                if (newUsername.length < 3) err(422, "VALIDATION_ERROR", "Username too short")
                val newPassword = body.str("new_password")
                if (newPassword.length < 8) err(422, "VALIDATION_ERROR", "Password must be at least 8 characters")
                val newOwner = store.factoryResetLocal(
                    newUsername, body.str("new_display_name", "Owner"), newPassword,
                )
                store.logAudit(
                    newOwner.id, null, "admin.factory_reset", "user", newOwner.id,
                    detail = "Factory reset via signed-in owner: all data wiped, fresh owner '${newOwner.username}' created",
                    ip = req.remoteIp,
                )
                val resp = issueForUser(
                    req, newOwner, body.str("device_name", "Pock Agent"),
                    body.str("device_type", "agent"),
                    body.str("device_identifier", auth.device.deviceIdentifier),
                )
                writeJson(socket, 200, resp)
            }
            else -> err(404, "NOT_FOUND", "Admin endpoint not found")
        }
    }

    private fun backupDto(file: File): JsonObject = JsonObject().apply {
        addProperty("filename", file.name); addProperty("path", file.absolutePath)
        addProperty("size_bytes", file.length()); addProperty("sha256", sha256File(file))
        addProperty("created_at", Instant.ofEpochMilli(file.lastModified()).toString())
    }

    private fun createBackup(includeFiles: Boolean): Pair<String, JsonObject> {
        val stamp = Instant.now().toString().replace(":", "-").replace(".", "-")
        val name = "pocketnode-backup-$stamp.zip"
        val dest = File(store.backupsDir, name)
        ZipOutputStream(BufferedOutputStream(dest.outputStream())).use { zip ->
            // Manifest of all files (metadata snapshot)
            val manifest = JsonObject().apply {
                addProperty("created_at", Instant.now().toString())
                addProperty("include_files", includeFiles)
                add("users", JsonArray().apply { store.listUsers().forEach { add(userDto(it).apply { remove("used_bytes") }) } })
                add("files", JsonArray().apply {
                    store.allFiles(10_000).forEach { f -> add(fileDto(f)) }
                })
            }
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(gson.toJson(manifest).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            if (includeFiles) {
                store.allFiles(10_000).forEach { f ->
                    val src = store.filePath(f.relPath)
                    if (src.exists()) {
                        zip.putNextEntry(ZipEntry("data/${f.ownerId}/${src.name}"))
                        src.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }
            // Database snapshot (best-effort copy while server is running)
            val dbFile = appContext.getDatabasePath(NasStore.DB_NAME)
            if (dbFile.exists()) {
                zip.putNextEntry(ZipEntry("pocketnode_nas.db"))
                dbFile.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return name to backupDto(dest)
    }

    companion object {
        private val _state = MutableStateFlow(EmbeddedServerState())
        val state: StateFlow<EmbeddedServerState> = _state
    }
}
