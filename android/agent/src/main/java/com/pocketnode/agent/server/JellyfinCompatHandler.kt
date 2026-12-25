package com.pocketnode.agent.server

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.pocketnode.core.network.diagnostics.NetworkInspector
import java.io.File
import java.net.Socket
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/**
 * Minimal LAN-only Jellyfin-compatible API layer backed directly by PocketNode's
 * `/sdcard/PocketNode/Movies` folder.
 *
 * Lets the official Jellyfin Android / TV / Web client connect directly to
 * `http://<agent-ip>:8443` with no Termux, PC, or separate Jellyfin server.
 * Supports discovery, public/passwordless LAN sign-in, library browsing, search,
 * playback info, and direct-play Range streaming.
 */
internal class JellyfinCompatHandler(
    private val serverIdProvider: () -> String,
    private val portProvider: () -> Int,
    private val moviesDirProvider: () -> File,
    private val movieExtensions: Set<String>,
    private val cleanTitle: (String) -> String,
    private val mimeFor: (String, String) -> String,
    private val writeJson: (Socket, Int, JsonElement) -> Unit,
    private val writeRaw: (Socket, Int, String, String, String) -> Unit,
    private val writeEmpty: (Socket, Int) -> Unit,
    private val streamFile: (Socket, File, String, String, String) -> Unit,
) {
    private val jellyfinVersion = "10.11.5"
    private val serverName = "PocketNode"
    private val userName = "PocketNode"
    private val userId by lazy { stableId("pn-jf-user") }
    private val moviesLibraryId by lazy { stableId("pn-jf-library-movies") }
    private val accessToken by lazy { stableId("pn-jf-token-${serverIdProvider()}") }

    private val jellyfinServerId: String
        get() = stableId("pn-jf-server-${serverIdProvider()}")

    private val topLevelPrefixes = setOf(
        "system", "users", "userviews", "library", "items", "videos",
        "shows", "sessions", "branding", "quickconnect", "displaypreferences",
        "genres", "studios", "persons", "audio", "playback", "socket",
        "emby", "jellyfin",
    )

    fun matches(rawSegments: List<String>): Boolean {
        val first = rawSegments.firstOrNull()?.lowercase() ?: return false
        return first in topLevelPrefixes
    }

    /**
     * Handles a Jellyfin-compatible HTTP request.
     * Returns `true` if the request was handled by this handler, `false` otherwise.
     */
    fun handle(
        socket: Socket,
        method: String,
        rawSegments: List<String>,
        query: Map<String, String>,
        remoteIp: String,
        isLanAllowed: Boolean,
    ): Boolean {
        if (!matches(rawSegments)) return false

        val normalized = rawSegments.map { it.lowercase() }.let { segs ->
            if (segs.firstOrNull() == "emby" || segs.firstOrNull() == "jellyfin") segs.drop(1) else segs
        }
        val origNormalized = if (rawSegments.firstOrNull()?.lowercase() in setOf("emby", "jellyfin")) {
            rawSegments.drop(1)
        } else {
            rawSegments
        }

        if (normalized.isEmpty()) return false

        if (!isLanAllowed) {
            writeJson(socket, 403, JsonObject().apply {
                addProperty("message", "Jellyfin compatibility endpoint is LAN-only")
            })
            return true
        }

        val m = method.uppercase()

        when {
            // ---------- System & Discovery ----------
            normalized == listOf("system", "ping") && (m == "GET" || m == "POST") -> {
                writeRaw(socket, 200, "OK", "text/plain; charset=utf-8", "Jellyfin Server")
            }
            normalized == listOf("system", "info", "public") && m == "GET" -> {
                writeJson(socket, 200, publicSystemInfo())
            }
            normalized == listOf("system", "info") && m == "GET" -> {
                writeJson(socket, 200, fullSystemInfo())
            }
            normalized == listOf("system", "endpoint") && m == "GET" -> {
                writeJson(socket, 200, JsonObject().apply {
                    addProperty("IsLocal", true)
                    addProperty("IsInNetwork", true)
                })
            }

            // ---------- Branding & QuickConnect ----------
            normalized == listOf("branding", "configuration") && m == "GET" -> {
                writeJson(socket, 200, JsonObject().apply {
                    addProperty("LoginDisclaimer", "PocketNode Movies (LAN)")
                    addProperty("CustomCss", "")
                    addProperty("SplashscreenEnabled", false)
                })
            }
            normalized == listOf("branding", "css") && m == "GET" -> {
                writeRaw(socket, 200, "OK", "text/css; charset=utf-8", "")
            }
            normalized == listOf("quickconnect", "enabled") && m == "GET" -> {
                writeRaw(socket, 200, "OK", "application/json", "false")
            }

            // ---------- Users & Auth ----------
            normalized == listOf("users", "public") && m == "GET" -> {
                val arr = JsonArray().apply { add(userDto()) }
                writeJson(socket, 200, arr)
            }
            normalized == listOf("users", "authenticatebyname") && m == "POST" -> {
                val body = JsonObject().apply {
                    add("User", userDto())
                    add("SessionInfo", sessionInfoDto(remoteIp))
                    addProperty("AccessToken", accessToken)
                    addProperty("ServerId", jellyfinServerId)
                }
                writeJson(socket, 200, body)
            }
            (normalized == listOf("users", "me") || (normalized.size == 2 && normalized[0] == "users")) && m == "GET" -> {
                writeJson(socket, 200, userDto())
            }

            // ---------- Sessions & Display Preferences ----------
            normalized.firstOrNull() == "sessions" && (m == "POST" || m == "DELETE") -> {
                writeEmpty(socket, 204)
            }
            normalized == listOf("sessions") && m == "GET" -> {
                writeJson(socket, 200, JsonArray().apply { add(sessionInfoDto(remoteIp)) })
            }
            normalized.firstOrNull() == "displaypreferences" && m == "GET" -> {
                val prefId = origNormalized.getOrElse(1) { "usersettings" }
                writeJson(socket, 200, JsonObject().apply {
                    addProperty("Id", prefId)
                    add("CustomPrefs", JsonObject())
                    addProperty("SortBy", "SortName")
                    addProperty("SortOrder", "Ascending")
                    addProperty("ViewType", "Thumb")
                    addProperty("RememberIndexing", false)
                    addProperty("RememberSorting", false)
                    addProperty("ScrollDirection", "Horizontal")
                    addProperty("ShowBackdrop", true)
                    addProperty("ShowSidebar", false)
                    addProperty("PrimaryImageHeight", 250)
                    addProperty("PrimaryImageWidth", 250)
                })
            }
            normalized.firstOrNull() == "displaypreferences" && m == "POST" -> {
                writeEmpty(socket, 204)
            }

            // ---------- Libraries / Views ----------
            (normalized == listOf("userviews") ||
                (normalized.size == 3 && normalized[0] == "users" && normalized[2] == "views") ||
                normalized == listOf("library", "mediafolders")) && m == "GET" -> {
                writeJson(socket, 200, queryResult(listOf(moviesLibraryDto())))
            }
            normalized == listOf("library", "virtualfolders") && m == "GET" -> {
                val arr = JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("Name", "Movies")
                        add("Locations", JsonArray().apply { add(moviesDirProvider().absolutePath) })
                        addProperty("CollectionType", "movies")
                        addProperty("ItemId", moviesLibraryId)
                        add("LibraryOptions", JsonObject())
                    })
                }
                writeJson(socket, 200, arr)
            }

            // ---------- Latest / Resume / NextUp ----------
            ((normalized.size == 4 && normalized[0] == "users" && normalized[2] == "items" && normalized[3] == "latest") ||
                normalized == listOf("items", "latest")) && m == "GET" -> {
                val limit = q(query, "limit")?.toIntOrNull()?.coerceIn(1, 200) ?: 16
                val arr = JsonArray()
                listMovies().take(limit).forEach { arr.add(movieItemDto(it)) }
                writeJson(socket, 200, arr)
            }
            ((normalized.size == 4 && normalized[0] == "users" && normalized[2] == "items" && normalized[3] == "resume") ||
                normalized == listOf("items", "resume") ||
                normalized == listOf("shows", "nextup")) && m == "GET" -> {
                writeJson(socket, 200, queryResult(emptyList()))
            }

            // ---------- Items List ----------
            ((normalized.size == 3 && normalized[0] == "users" && normalized[2] == "items") ||
                normalized == listOf("items")) && m == "GET" -> {
                handleItemsQuery(socket, query)
            }

            // ---------- Item Filters / Metadata ----------
            normalized == listOf("items", "filters") && m == "GET" -> {
                writeJson(socket, 200, JsonObject().apply {
                    add("Genres", JsonArray())
                    add("Tags", JsonArray())
                    add("OfficialRatings", JsonArray())
                    add("Years", JsonArray())
                })
            }
            normalized == listOf("items", "filters2") && m == "GET" -> {
                writeJson(socket, 200, JsonObject().apply {
                    add("Genres", JsonArray())
                    add("Tags", JsonArray())
                    add("OfficialRatings", JsonArray())
                })
            }
            normalized.firstOrNull() in setOf("genres", "studios", "persons") && m == "GET" -> {
                writeJson(socket, 200, queryResult(emptyList()))
            }

            // ---------- Playback Info ----------
            normalized.size == 3 && normalized[0] == "items" && normalized[2] == "playbackinfo" &&
                (m == "GET" || m == "POST") -> {
                val itemId = origNormalized[1].lowercase()
                val movie = findMovieById(itemId)
                if (movie == null) {
                    writeJson(socket, 404, JsonObject().apply { addProperty("message", "Movie not found") })
                } else {
                    writeJson(socket, 200, JsonObject().apply {
                        add("MediaSources", JsonArray().apply { add(mediaSourceDto(movie)) })
                        addProperty("PlaySessionId", UUID.randomUUID().toString().replace("-", ""))
                    })
                }
            }

            // ---------- Item Sub-resources ----------
            normalized.size >= 3 && normalized[0] == "items" && normalized[2] == "images" -> {
                writeEmpty(socket, 404)
            }
            normalized.size >= 3 && normalized[0] == "items" &&
                normalized[2] in setOf("localtrailers", "specialfeatures", "intros") && m == "GET" -> {
                writeJson(socket, 200, JsonArray())
            }
            normalized.size >= 3 && normalized[0] == "items" && normalized[2] == "similar" && m == "GET" -> {
                writeJson(socket, 200, queryResult(emptyList()))
            }
            normalized.size >= 3 && normalized[0] == "items" && normalized[2] == "thememedia" && m == "GET" -> {
                writeJson(socket, 200, JsonObject().apply {
                    add("ThemeVideosResult", queryResult(emptyList()))
                    add("ThemeSongsResult", queryResult(emptyList()))
                    add("SoundtrackSongsResult", queryResult(emptyList()))
                })
            }

            // ---------- Item Download ----------
            normalized.size == 3 && normalized[0] == "items" && normalized[2] == "download" && m == "GET" -> {
                val movie = findMovieById(origNormalized[1].lowercase())
                if (movie == null) {
                    writeJson(socket, 404, JsonObject().apply { addProperty("message", "Movie not found") })
                } else {
                    streamFile(socket, movie.file, movie.mime, movie.file.name, movie.etag)
                }
            }

            // ---------- Single Item Details ----------
            ((normalized.size == 4 && normalized[0] == "users" && normalized[2] == "items") ||
                (normalized.size == 2 && normalized[0] == "items")) && m == "GET" -> {
                val itemId = origNormalized.last().lowercase()
                when {
                    itemId == moviesLibraryId -> writeJson(socket, 200, moviesLibraryDto())
                    else -> {
                        val movie = findMovieById(itemId)
                        if (movie == null) {
                            writeJson(socket, 404, JsonObject().apply { addProperty("message", "Item not found") })
                        } else {
                            writeJson(socket, 200, movieItemDto(movie))
                        }
                    }
                }
            }

            // ---------- Direct-Play Video Streaming ----------
            normalized.size >= 3 && normalized[0] == "videos" &&
                (normalized[2] == "stream" || normalized[2].startsWith("stream.")) &&
                (m == "GET" || m == "HEAD") -> {
                val itemId = origNormalized[1].lowercase()
                val movie = findMovieById(itemId)
                if (movie == null) {
                    writeJson(socket, 404, JsonObject().apply { addProperty("message", "Video not found") })
                } else if (m == "HEAD") {
                    writeRaw(socket, 200, "OK", movie.mime, "")
                } else {
                    streamFile(socket, movie.file, movie.mime, movie.file.name, movie.etag)
                }
            }

            // ---------- UserData / Favorites / Played stubs ----------
            normalized.firstOrNull() == "users" && normalized.contains("playeditems") -> {
                writeJson(socket, 200, userDataDto())
            }
            normalized.firstOrNull() == "users" && normalized.contains("favoriteitems") -> {
                writeJson(socket, 200, userDataDto())
            }
            normalized.firstOrNull() == "audio" -> {
                writeEmpty(socket, 404)
            }
            normalized.firstOrNull() == "socket" -> {
                writeEmpty(socket, 404)
            }
            else -> {
                writeJson(socket, 404, JsonObject().apply { addProperty("message", "Not found") })
            }
        }
        return true
    }

    private fun handleItemsQuery(socket: Socket, query: Map<String, String>) {
        val idsParam = q(query, "ids")?.split(",")?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }?.toSet()
        val includeTypes = q(query, "includeitemtypes")?.split(",")?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }?.toSet()
        val search = q(query, "searchterm")?.trim()?.lowercase().orEmpty()
        val sortBy = q(query, "sortby")?.lowercase().orEmpty()
        val sortDesc = q(query, "sortorder")?.equals("descending", ignoreCase = true) == true
        val startIndex = q(query, "startindex")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val limit = q(query, "limit")?.toIntOrNull()?.coerceIn(1, 500) ?: 200

        // If client explicitly asks for folders/collection folders (no movies), return the Movies library.
        if (includeTypes != null && includeTypes.isNotEmpty() && "movie" !in includeTypes && "video" !in includeTypes) {
            writeJson(socket, 200, queryResult(emptyList()))
            return
        }

        var movies = listMovies()
        if (idsParam != null && idsParam.isNotEmpty()) {
            movies = movies.filter { it.id in idsParam }
        }
        if (search.isNotEmpty()) {
            movies = movies.filter { it.title.lowercase().contains(search) || it.file.name.lowercase().contains(search) }
        }
        movies = when {
            sortBy.contains("datecreated") -> movies.sortedBy { it.file.lastModified() }
            sortBy.contains("premiere") || sortBy.contains("year") -> movies.sortedBy { it.year ?: 0 }
            else -> movies.sortedBy { it.title.lowercase() }
        }
        if (sortDesc) movies = movies.reversed()

        val total = movies.size
        val page = movies.drop(startIndex).take(limit).map { movieItemDto(it) }
        writeJson(socket, 200, queryResult(page, totalRecordCount = total, startIndex = startIndex))
    }

    private data class MovieEntry(
        val id: String,
        val file: File,
        val title: String,
        val ext: String,
        val year: Int?,
        val mime: String,
        val etag: String,
    )

    private fun listMovies(): List<MovieEntry> {
        val dir = moviesDirProvider()
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val rootCanonical = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
        val result = mutableListOf<MovieEntry>()
        dir.walkTopDown()
            .maxDepth(4)
            .filter { it.isFile && it.extension.lowercase() in movieExtensions }
            .forEach { f ->
                val canonical = runCatching { f.canonicalPath }.getOrElse { return@forEach }
                if (!canonical.startsWith(rootCanonical + File.separator)) return@forEach
                val rel = canonical.removePrefix(rootCanonical + File.separator)
                val ext = f.extension.lowercase()
                val title = cleanTitle(f.name)
                val year = extractYear(f.name) ?: extractYear(f.parentFile?.name.orEmpty())
                val mime = mimeFor(f.name, if (ext == "mkv") "video/x-matroska" else "video/mp4")
                result += MovieEntry(
                    id = stableId("pn-jf-movie-$rel"),
                    file = f,
                    title = title,
                    ext = ext,
                    year = year,
                    mime = mime,
                    etag = "${f.length()}-${f.lastModified()}",
                )
            }
        return result.sortedByDescending { it.file.lastModified() }
    }

    private fun findMovieById(itemId: String): MovieEntry? =
        listMovies().firstOrNull { it.id == itemId }

    private fun publicSystemInfo(): JsonObject = JsonObject().apply {
        val host = NetworkInspector.inspect().lanIp ?: "127.0.0.1"
        addProperty("LocalAddress", "http://$host:${portProvider()}")
        addProperty("ServerName", serverName)
        addProperty("Version", jellyfinVersion)
        addProperty("ProductName", "Jellyfin Server")
        addProperty("OperatingSystem", "Android")
        addProperty("Id", jellyfinServerId)
        addProperty("StartupWizardCompleted", true)
    }

    private fun fullSystemInfo(): JsonObject = publicSystemInfo().apply {
        addProperty("OperatingSystemDisplayName", "Android (PocketNode Agent)")
        addProperty("HasPendingRestart", false)
        addProperty("IsShuttingDown", false)
        addProperty("SupportsLibraryMonitor", false)
        addProperty("WebSocketPortNumber", portProvider())
        addProperty("CanSelfRestart", false)
        addProperty("CanLaunchWebBrowser", false)
        addProperty("HasUpdateAvailable", false)
        addProperty("TranscodingTempPath", "")
        add("CompletedInstallations", JsonArray())
    }

    private fun userDto(): JsonObject = JsonObject().apply {
        addProperty("Name", userName)
        addProperty("ServerId", jellyfinServerId)
        addProperty("Id", userId)
        addProperty("HasPassword", false)
        addProperty("HasConfiguredPassword", false)
        addProperty("HasConfiguredEasyPassword", false)
        addProperty("EnableAutoLogin", true)
        add("Configuration", JsonObject().apply {
            addProperty("PlayDefaultAudioTrack", true)
            addProperty("DisplayMissingEpisodes", false)
            addProperty("EnableLocalPassword", false)
            addProperty("HidePlayedInLatest", false)
            addProperty("RememberAudioSelections", true)
            addProperty("RememberSubtitleSelections", true)
            add("OrderedViews", JsonArray().apply { add(moviesLibraryId) })
            add("LatestItemsExcludes", JsonArray())
            add("MyMediaExcludes", JsonArray())
        })
        add("Policy", JsonObject().apply {
            addProperty("IsAdministrator", true)
            addProperty("IsHidden", false)
            addProperty("IsDisabled", false)
            addProperty("EnableAllFolders", true)
            addProperty("EnableMediaPlayback", true)
            addProperty("EnableVideoPlaybackTranscoding", false)
            addProperty("EnableAudioPlaybackTranscoding", false)
            addProperty("EnableContentDownloading", true)
            add("EnabledFolders", JsonArray())
            add("BlockedTags", JsonArray())
            add("AllowedTags", JsonArray())
        })
    }

    private fun sessionInfoDto(remoteIp: String): JsonObject = JsonObject().apply {
        addProperty("Id", stableId("pn-jf-session-$remoteIp"))
        addProperty("UserId", userId)
        addProperty("UserName", userName)
        addProperty("Client", "PocketNode")
        addProperty("DeviceName", "Jellyfin Client")
        addProperty("DeviceId", stableId("pn-jf-device-$remoteIp"))
        addProperty("ApplicationVersion", jellyfinVersion)
        addProperty("IsActive", true)
        addProperty("SupportsRemoteControl", false)
        addProperty("SupportsMediaControl", false)
        addProperty("RemoteEndPoint", remoteIp)
        addProperty("LastActivityDate", Instant.now().toString())
        add("PlayState", JsonObject().apply {
            addProperty("CanSeek", true)
            addProperty("IsPaused", false)
            addProperty("IsMuted", false)
        })
    }

    private fun moviesLibraryDto(): JsonObject = JsonObject().apply {
        addProperty("Name", "Movies")
        addProperty("ServerId", jellyfinServerId)
        addProperty("Id", moviesLibraryId)
        addProperty("Etag", moviesLibraryId)
        addProperty("Type", "CollectionFolder")
        addProperty("CollectionType", "movies")
        addProperty("IsFolder", true)
        addProperty("Path", moviesDirProvider().absolutePath)
        add("UserData", userDataDto())
        add("ImageTags", JsonObject())
        add("BackdropImageTags", JsonArray())
    }

    private fun movieItemDto(movie: MovieEntry): JsonObject = JsonObject().apply {
        addProperty("Name", movie.title)
        addProperty("OriginalTitle", movie.title)
        addProperty("SortName", movie.title.lowercase())
        addProperty("ServerId", jellyfinServerId)
        addProperty("Id", movie.id)
        addProperty("Etag", stableId(movie.etag))
        addProperty("ParentId", moviesLibraryId)
        addProperty("Type", "Movie")
        addProperty("MediaType", "Video")
        addProperty("IsFolder", false)
        addProperty("IsHD", movie.file.name.contains("1080", true) || movie.file.name.contains("720", true))
        addProperty("Container", movie.ext)
        addProperty("Path", movie.file.absolutePath)
        addProperty("DateCreated", Instant.ofEpochMilli(movie.file.lastModified()).toString())
        addProperty("LocationType", "FileSystem")
        addProperty("VideoType", "VideoFile")
        addProperty("CanDownload", true)
        addProperty("CanDelete", false)
        addProperty("PlayAccess", "Full")
        if (movie.year != null) {
            addProperty("ProductionYear", movie.year)
            addProperty("PremiereDate", "${movie.year}-01-01T00:00:00Z")
        }
        add("MediaSources", JsonArray().apply { add(mediaSourceDto(movie)) })
        add("UserData", userDataDto())
        add("ImageTags", JsonObject())
        add("BackdropImageTags", JsonArray())
        add("ProviderIds", JsonObject())
        add("GenreItems", JsonArray())
        add("Genres", JsonArray())
        add("People", JsonArray())
        add("Studios", JsonArray())
        add("Tags", JsonArray())
        addProperty("LocalTrailerCount", 0)
        addProperty("SpecialFeatureCount", 0)
    }

    private fun mediaSourceDto(movie: MovieEntry): JsonObject = JsonObject().apply {
        addProperty("Protocol", "File")
        addProperty("Id", movie.id)
        addProperty("Path", movie.file.absolutePath)
        addProperty("Type", "Default")
        addProperty("Container", movie.ext)
        addProperty("Size", movie.file.length())
        addProperty("Name", movie.file.name)
        addProperty("IsRemote", false)
        addProperty("ETag", stableId(movie.etag))
        addProperty("SupportsTranscoding", false)
        addProperty("SupportsDirectStream", true)
        addProperty("SupportsDirectPlay", true)
        addProperty("IsInfiniteStream", false)
        addProperty("RequiresOpening", false)
        addProperty("RequiresClosing", false)
        addProperty("DirectStreamUrl", "/Videos/${movie.id}/stream?static=true&mediaSourceId=${movie.id}")
        add("MediaStreams", JsonArray().apply {
            add(JsonObject().apply {
                addProperty("Index", 0)
                addProperty("Type", "Video")
                addProperty("Codec", if (movie.file.name.contains("hevc", true) || movie.file.name.contains("x265", true)) "hevc" else "h264")
                addProperty("IsDefault", true)
                addProperty("IsForced", false)
                addProperty("IsExternal", false)
            })
            add(JsonObject().apply {
                addProperty("Index", 1)
                addProperty("Type", "Audio")
                addProperty("Codec", if (movie.file.name.contains("dd5", true) || movie.file.name.contains("ac3", true)) "ac3" else "aac")
                addProperty("IsDefault", true)
                addProperty("IsForced", false)
                addProperty("IsExternal", false)
            })
        })
    }

    private fun userDataDto(): JsonObject = JsonObject().apply {
        addProperty("PlaybackPositionTicks", 0L)
        addProperty("PlayCount", 0)
        addProperty("IsFavorite", false)
        addProperty("Played", false)
    }

    private fun queryResult(
        items: List<JsonObject>,
        totalRecordCount: Int = items.size,
        startIndex: Int = 0,
    ): JsonObject = JsonObject().apply {
        val arr = JsonArray()
        items.forEach { arr.add(it) }
        add("Items", arr)
        addProperty("TotalRecordCount", totalRecordCount)
        addProperty("StartIndex", startIndex)
    }

    private fun q(query: Map<String, String>, keyLower: String): String? =
        query.entries.firstOrNull { it.key.equals(keyLower, ignoreCase = true) }?.value

    private fun extractYear(text: String): Int? {
        val match = Regex("""\b(19\d{2}|20\d{2})\b""").find(text) ?: return null
        return match.groupValues[1].toIntOrNull()
    }

    private fun stableId(seed: String): String {
        val md = MessageDigest.getInstance("MD5").digest(seed.toByteArray(Charsets.UTF_8))
        return md.joinToString("") { "%02x".format(it) }
    }
}
