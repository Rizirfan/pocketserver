package com.pocketnode.movies

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.JsonParser
import com.pocketnode.core.network.api.ServerUrls
import com.pocketnode.core.network.diagnostics.LanServerDiscovery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class MoviesUiState(
    val serverUrl: String = DEFAULT_SERVER_URL,
    val serverOnline: Boolean = false,
    val loading: Boolean = false,
    val discovering: Boolean = false,
    val errorMessage: String? = null,
    val movies: List<MovieItem> = emptyList(),
    val progressMap: Map<String, MovieProgress> = emptyMap(),
    val searchQuery: String = "",
    val selectedMovie: MovieItem? = null,
    val playingMovie: MovieItem? = null,
    val startPositionMs: Long = 0L,
) {
    val filteredMovies: List<MovieItem>
        get() {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) return movies
            return movies.filter {
                it.cleanTitle.lowercase().contains(q) ||
                    it.name.lowercase().contains(q) ||
                    (it.language?.lowercase()?.contains(q) == true) ||
                    it.badges.any { b -> b.lowercase().contains(q) }
            }
        }

    val continueWatching: List<MovieItem>
        get() = movies
            .filter { (progressMap[it.name]?.positionMs ?: 0L) >= 5_000L }
            .sortedByDescending { progressMap[it.name]?.updatedAtMs ?: 0L }

    companion object {
        const val DEFAULT_SERVER_URL = "http://192.168.0.5:8443"
    }
}

class MoviesViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("pocketnode_movies_prefs", Context.MODE_PRIVATE)
    private val progressStore = MovieProgressStore(application)

    // Keep-alive strictly below EmbeddedNasServer's 30s Keep-Alive timeout.
    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(8, 20, TimeUnit.SECONDS))
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val _ui = MutableStateFlow(
        MoviesUiState(serverUrl = prefs.getString(KEY_SERVER_URL, MoviesUiState.DEFAULT_SERVER_URL).orEmpty())
    )
    val ui: StateFlow<MoviesUiState> = _ui

    init {
        refresh(autoDiscoverIfFailed = true)
    }

    fun updateSearch(q: String) {
        _ui.update { it.copy(searchQuery = q) }
    }

    fun openDetails(movie: MovieItem?) {
        _ui.update { it.copy(selectedMovie = movie) }
    }

    fun playMovie(movie: MovieItem, restart: Boolean = false) {
        val resumePos = if (restart) 0L else (_ui.value.progressMap[movie.name]?.positionMs ?: 0L)
        _ui.update {
            it.copy(
                selectedMovie = null,
                playingMovie = movie,
                startPositionMs = resumePos,
            )
        }
    }

    fun closePlayer() {
        val current = _ui.value.playingMovie
        _ui.update {
            val updatedMap = if (current != null) {
                val p = progressStore.get(current.name)
                if (p != null) it.progressMap + (current.name to p) else it.progressMap - current.name
            } else it.progressMap
            it.copy(playingMovie = null, progressMap = updatedMap)
        }
    }

    fun saveProgress(movieName: String, positionMs: Long, durationMs: Long) {
        progressStore.save(movieName, positionMs, durationMs)
        _ui.update {
            val p = progressStore.get(movieName)
            val updated = if (p != null) it.progressMap + (movieName to p) else it.progressMap - movieName
            it.copy(progressMap = updated)
        }
    }

    fun setServerUrl(raw: String) {
        val normalized = ServerUrls.normalizeForStorage(raw).ifBlank { MoviesUiState.DEFAULT_SERVER_URL }
        prefs.edit().putString(KEY_SERVER_URL, normalized).apply()
        _ui.update { it.copy(serverUrl = normalized, errorMessage = null) }
        refresh(autoDiscoverIfFailed = false)
    }

    fun discoverAndConnect() {
        viewModelScope.launch {
            _ui.update { it.copy(discovering = true, errorMessage = null) }
            val found = LanServerDiscovery.discover(
                context = getApplication<Application>(),
                timeoutMs = 4_000L,
            )
            if (found != null) {
                val url = ServerUrls.normalizeForStorage(found.url)
                prefs.edit().putString(KEY_SERVER_URL, url).apply()
                _ui.update { it.copy(serverUrl = url, discovering = false) }
                fetchMovies(url)
            } else {
                _ui.update {
                    it.copy(
                        discovering = false,
                        errorMessage = "No PocketNode Agent found on Wi-Fi. Make sure Agent is started.",
                    )
                }
            }
        }
    }

    fun refresh(autoDiscoverIfFailed: Boolean = true) {
        val url = _ui.value.serverUrl
        viewModelScope.launch {
            val ok = fetchMovies(url)
            if (!ok && autoDiscoverIfFailed) {
                _ui.update { it.copy(discovering = true) }
                val found = LanServerDiscovery.discover(
                    context = getApplication<Application>(),
                    timeoutMs = 3_500L,
                )
                _ui.update { it.copy(discovering = false) }
                if (found != null) {
                    val discoveredUrl = ServerUrls.normalizeForStorage(found.url)
                    prefs.edit().putString(KEY_SERVER_URL, discoveredUrl).apply()
                    _ui.update { it.copy(serverUrl = discoveredUrl) }
                    fetchMovies(discoveredUrl)
                }
            }
        }
    }

    private suspend fun fetchMovies(baseUrl: String): Boolean {
        _ui.update { it.copy(loading = true, errorMessage = null) }
        return try {
            val items = withContext(Dispatchers.IO) {
                val req = Request.Builder()
                    .url("${baseUrl.trimEnd('/')}/api/v1/movies")
                    .header("Cache-Control", "no-store")
                    .build()
                okHttpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) throw IllegalStateException("HTTP ${res.code}")
                    val body = res.body?.string().orEmpty()
                    val arr = JsonParser.parseString(body).asJsonArray
                    arr.mapNotNull { el ->
                        val obj = el.asJsonObject
                        val name = obj.get("name")?.asString ?: return@mapNotNull null
                        val title = obj.get("title")?.asString ?: name
                        val ext = obj.get("ext")?.asString ?: name.substringAfterLast('.', "")
                        val size = obj.get("size")?.asLong ?: 0L
                        val mtime = obj.get("mtime")?.asLong ?: 0L
                        MovieMetadataParser.parse(name, title, ext, size, mtime)
                    }
                }
            }
            val progress = progressStore.loadAll(items.map { it.name })
            _ui.update {
                it.copy(
                    loading = false,
                    serverOnline = true,
                    movies = items,
                    progressMap = progress,
                    errorMessage = null,
                )
            }
            true
        } catch (ex: Exception) {
            _ui.update {
                it.copy(
                    loading = false,
                    serverOnline = false,
                    errorMessage = "Cannot reach $baseUrl (${ex.message ?: "offline"})",
                )
            }
            false
        }
    }

    companion object {
        private const val KEY_SERVER_URL = "server_url"
    }
}
