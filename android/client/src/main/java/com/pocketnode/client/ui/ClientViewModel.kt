package com.pocketnode.client.ui

import android.app.Application
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.pocketnode.client.notifications.ClientNotifications
import com.pocketnode.client.transfers.TransferWorker
import com.pocketnode.core.network.api.ApiErrors
import com.pocketnode.core.network.api.PocketNodeClientFactory
import com.pocketnode.core.network.auth.SecureSessionStore
import com.pocketnode.core.network.cache.CachedFileEntity
import com.pocketnode.core.network.cache.LocalTransferEntity
import com.pocketnode.core.network.cache.PocketNodeLocalDb
import com.pocketnode.core.network.models.*
import com.pocketnode.core.network.pairing.QrPairingCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class ClientUiState(
    val isSignedIn: Boolean = false,
    val busy: Boolean = false,
    val serverUrl: String = "",
    /** True after a plain server URL was scanned/pasted: UI switches to the credentials form. */
    val plainUrlConnected: Boolean = false,
    val serverOnline: Boolean = false,
    val user: UserSummaryDto? = null,
    val errorMessage: String? = null,
    val feedbackMessage: String? = null,

    val currentFolderId: String? = null,
    val breadcrumbs: List<BreadcrumbDto> = listOf(BreadcrumbDto(null, "Home")),
    val folders: List<FolderDto> = emptyList(),
    val files: List<FileDto> = emptyList(),
    val sortBy: String = "name",
    val sortOrder: String = "asc",
    val isGridView: Boolean = false,
    val starredOnly: Boolean = false,
    val trashMode: Boolean = false,
    val searchQuery: String = "",
    val selectedFileIds: Set<String> = emptySet(),

    val recentFiles: List<FileDto> = emptyList(),
    val recentMode: String = "all",
    val sharedWithMe: List<ShareDto> = emptyList(),
    val sharedByMe: List<ShareDto> = emptyList(),
    val sessions: List<SessionDto> = emptyList(),
    val cacheSizeBytes: Long = 0L,
    /** Real server notifications (newest first) from /notifications. */
    val notifications: List<NotificationDto> = emptyList(),
    val unreadNotifications: Int = 0,

    val previewFile: FileDto? = null,
    val previewLocalFile: File? = null,
    val previewLoading: Boolean = false,
)

class ClientViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SecureSessionStore(application, "pocketnode_client_prefs")
    private val db = PocketNodeLocalDb.get(application)
    private val factory = PocketNodeClientFactory(store) {
        _ui.value = _ui.value.copy(
            isSignedIn = false,
            errorMessage = "Session expired or revoked. Please sign in again.",
        )
    }

    val transfers: StateFlow<List<LocalTransferEntity>> = db.localTransferDao()
        .observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _ui = MutableStateFlow(
        ClientUiState(
            isSignedIn = store.isSignedIn(),
            serverUrl = store.serverUrl,
        )
    )
    val ui: StateFlow<ClientUiState> = _ui

    private var pollJob: kotlinx.coroutines.Job? = null

    /** Server notification ids already surfaced to the user (dedupe across polls). */
    private val seenNotificationIds = mutableSetOf<String>()
    private var notificationsBaselineDone = false


    init {
        if (store.isSignedIn()) {
            refreshAll()
            startPolling()
        }
        recomputeCacheSize()
        observeCompletedUploads()
    }

    private fun observeCompletedUploads() {
        viewModelScope.launch {
            var initialized = false
            var seen = setOf<String>()
            transfers.collect { list ->
                val completedUploads = list.filter { it.direction == "upload" && it.status == "completed" }.map { it.localId }.toSet()
                if (!initialized) {
                    // First emission is the baseline (uploads finished before
                    // this VM started); initial loadDirectory already shows them.
                    initialized = true
                    seen = completedUploads
                    return@collect
                }
                val newlyDone = completedUploads - seen
                seen = completedUploads
                if (newlyDone.isNotEmpty()) {
                    // Show the new file(s) right away and update the quota bar
                    // (previously only the directory refreshed, and only when
                    // an earlier completion had already been seen).
                    refreshUserQuota()
                    when {
                        _ui.value.trashMode -> loadTrash()
                        _ui.value.starredOnly -> loadStarred()
                        _ui.value.searchQuery.isBlank() -> loadDirectory(_ui.value.currentFolderId)
                    }
                }
            }
        }
    }

    /**
     * Lightweight polling while signed in: quota + current listing, so files
     * uploaded from the Agent app, web app, or another phone appear without
     * restarting this app or manually refreshing.
     */
    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(20_000L)
                if (!store.isSignedIn()) break
                checkNotifications()
                refreshUserQuota()
                val s = _ui.value
                if (!s.trashMode && !s.starredOnly && s.searchQuery.isBlank() && s.selectedFileIds.isEmpty()) {
                    loadDirectory(s.currentFolderId)
                }
            }
        }
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    /**
     * Fetch real server notifications. New entries are posted as system
     * notifications and immediately auto-refresh the client (quota, recent,
     * shares) so server-side updates — e.g. a file uploaded from the Agent
     * or web app — show up here without waiting for a manual refresh.
     * The first fetch only establishes the baseline (no notification spam
     * for history).
     */
    private fun checkNotifications() {
        if (!store.isSignedIn()) return
        viewModelScope.launch {
            val items = runCatching {
                withContext(Dispatchers.IO) { factory.createApi().notifications(limit = 30) }
            }.getOrNull() ?: return@launch

            _ui.value = _ui.value.copy(notifications = items)

            if (!notificationsBaselineDone) {
                notificationsBaselineDone = true
                seenNotificationIds.addAll(items.map { it.id })
                return@launch
            }

            val fresh = items.filter { it.id !in seenNotificationIds }
            if (fresh.isEmpty()) return@launch
            seenNotificationIds.addAll(items.map { it.id })
            // Bound memory: keep only ids from the latest fetch window.
            if (seenNotificationIds.size > 200) {
                seenNotificationIds.retainAll(items.map { it.id }.toSet())
            }

            _ui.value = _ui.value.copy(unreadNotifications = _ui.value.unreadNotifications + fresh.size)

            // System notifications (cap per poll to avoid floods).
            val ctx = getApplication<Application>()
            fresh.take(3).forEach { note ->
                ClientNotifications.postUpdate(
                    context = ctx,
                    id = 3000 + (note.id.hashCode() and 0x3FFF),
                    title = note.title,
                    body = note.message,
                )
            }

            // Auto-update the client from the notification.
            refreshUserQuota()
            loadRecent(_ui.value.recentMode)
            if (fresh.any { it.action.startsWith("share.") }) {
                loadShares()
            }
        }
    }

    fun markNotificationsRead() {
        if (_ui.value.unreadNotifications != 0) {
            _ui.value = _ui.value.copy(unreadNotifications = 0)
        }
    }

    fun clearMessages() {
        _ui.value = _ui.value.copy(errorMessage = null, feedbackMessage = null)
    }

    fun updateServerUrl(url: String) {
        store.serverUrl = url
        _ui.value = _ui.value.copy(serverUrl = store.serverUrl)
    }

    fun signIn(username: String, password: String) {
        if (store.serverUrl.isBlank()) {
            _ui.value = _ui.value.copy(
                errorMessage = "Enter the server URL from PocketNode Agent (Network tab), e.g. http://192.168.1.50:8443 — or scan its QR."
            )
            return
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(busy = true, errorMessage = null)
            try {
                // Preflight: distinguish "server unreachable" from "wrong password"
                // so the user sees an actionable message instead of a raw failure.
                withContext(Dispatchers.IO) { factory.createApi().health() }
                val tokens = withContext(Dispatchers.IO) {
                    factory.createApi().login(
                        LoginRequestDto(
                            username = username.trim(),
                            password = password,
                            deviceName = "${Build.MANUFACTURER} ${Build.MODEL}",
                            deviceType = "android_client",
                            deviceIdentifier = store.getOrCreateDeviceIdentifier(),
                        )
                    )
                }
                store.saveSession(tokens)
                _ui.value = _ui.value.copy(
                    busy = false,
                    isSignedIn = true,
                    user = tokens.user,
                    serverOnline = true,
                )
                refreshAll()
                startPolling()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(
                    busy = false,
                    errorMessage = "Sign in failed — ${ApiErrors.userMessage(ex, store.serverUrl)}",
                )
            }
        }
    }

    /**
     * Handles everything a user can scan/paste from the Agent app:
     *  - a pairing QR (JSON with a one-time code) → signs in immediately, or
     *  - a plain server URL like http://192.168.1.50:8443 → connects to that
     *    server (same Wi-Fi, no Tailscale) and asks for username/password.
     */
    fun signInWithQrPayload(rawQr: String) {
        val parsed = QrPairingCodec.decode(rawQr)
        if (parsed == null) {
            _ui.value = _ui.value.copy(
                errorMessage = "Invalid QR/URL. Paste the server URL from PocketNode Agent, e.g. http://192.168.1.50:8443"
            )
            return
        }
        if (!QrPairingCodec.hasPairingCode(parsed)) {
            store.serverUrl = parsed.serverUrl
            viewModelScope.launch {
                _ui.value = _ui.value.copy(busy = true, serverUrl = store.serverUrl, errorMessage = null)
                try {
                    withContext(Dispatchers.IO) { factory.createApi(parsed.serverUrl).setupStatus() }
                    _ui.value = _ui.value.copy(
                        busy = false,
                        plainUrlConnected = true,
                        feedbackMessage = "Connected to ${parsed.serverUrl}. Sign in with your username and password.",
                    )
                } catch (ex: Exception) {
                    _ui.value = _ui.value.copy(
                        busy = false,
                        plainUrlConnected = true,
                        errorMessage = "Saved ${parsed.serverUrl} but could not connect — ${ApiErrors.userMessage(ex, parsed.serverUrl)}",
                    )
                }
            }
            return
        }
        store.serverUrl = parsed.serverUrl
        viewModelScope.launch {
            _ui.value = _ui.value.copy(busy = true, serverUrl = store.serverUrl, errorMessage = null)
            try {
                val tokens = withContext(Dispatchers.IO) {
                    factory.createApi(parsed.serverUrl).exchangeQrPairing(
                        QRExchangeRequestDto(
                            pairingCode = parsed.pairingCode,
                            deviceName = "${Build.MANUFACTURER} ${Build.MODEL}",
                            deviceType = "android_client",
                            deviceIdentifier = store.getOrCreateDeviceIdentifier(),
                        )
                    )
                }
                store.saveSession(tokens)
                _ui.value = _ui.value.copy(
                    busy = false,
                    isSignedIn = true,
                    user = tokens.user,
                    serverOnline = true,
                    feedbackMessage = "Paired as ${tokens.user.username}",
                )
                refreshAll()
                startPolling()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(
                    busy = false,
                    errorMessage = "QR pairing failed — ${ApiErrors.userMessage(ex, parsed.serverUrl)}",
                )
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { factory.createApi().logout() }
            } catch (_: Exception) {
            }
            stopPolling()
            seenNotificationIds.clear()
            notificationsBaselineDone = false
            store.clearSession()
            _ui.value = ClientUiState(isSignedIn = false, serverUrl = store.serverUrl)
        }
    }

    fun refreshAll() {
        if (!store.isSignedIn()) return
        viewModelScope.launch {
            val api = factory.createApi()
            try {
                val health = withContext(Dispatchers.IO) { api.health() }
                val me = withContext(Dispatchers.IO) { api.me() }
                _ui.value = _ui.value.copy(
                    serverOnline = health.status == "healthy",
                    user = me,
                )
            } catch (_: Exception) {
                _ui.value = _ui.value.copy(serverOnline = false)
            }
            loadDirectory(_ui.value.currentFolderId)
            loadRecent(_ui.value.recentMode)
            loadShares()
            loadSessions()
            checkNotifications()
        }
    }

    fun loadDirectory(folderId: String? = _ui.value.currentFolderId) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(
                currentFolderId = folderId,
                selectedFileIds = emptySet(),
                trashMode = false,
                starredOnly = false,
            )
            try {
                val listing = withContext(Dispatchers.IO) {
                    factory.createApi().listDirectory(
                        folderId = folderId,
                        sortBy = _ui.value.sortBy,
                        sortOrder = _ui.value.sortOrder,
                    )
                }
                withContext(Dispatchers.IO) {
                    db.cachedFileDao().upsertAll(
                        listing.files.map {
                            CachedFileEntity(
                                id = it.id,
                                folderId = it.folderId,
                                name = it.name,
                                sizeBytes = it.sizeBytes,
                                mimeType = it.mimeType,
                                sha256 = it.sha256,
                                isStarred = it.isStarred,
                                updatedAt = it.updatedAt,
                            )
                        }
                    )
                }
                _ui.value = _ui.value.copy(
                    breadcrumbs = listing.breadcrumbs,
                    folders = listing.folders,
                    files = listing.files,
                    serverOnline = true,
                )
            } catch (ex: Exception) {
                val cached = withContext(Dispatchers.IO) { db.cachedFileDao().listInFolder(folderId) }
                _ui.value = _ui.value.copy(
                    serverOnline = false,
                    files = cached.map {
                        FileDto(
                            id = it.id,
                            ownerId = store.userId.orEmpty(),
                            folderId = it.folderId,
                            name = it.name,
                            storageRoot = "internal",
                            sizeBytes = it.sizeBytes,
                            mimeType = it.mimeType,
                            sha256 = it.sha256,
                            isStarred = it.isStarred,
                            isTrashed = false,
                            createdAt = it.updatedAt,
                            updatedAt = it.updatedAt,
                            lastAccessedAt = null,
                        )
                    },
                    errorMessage = "Offline cache shown: ${ex.message}",
                )
            }
        }
    }

    fun searchFiles(query: String) {
        _ui.value = _ui.value.copy(searchQuery = query)
        if (query.isBlank()) {
            loadDirectory(_ui.value.currentFolderId)
            return
        }
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) { factory.createApi().search(query.trim()) }
                _ui.value = _ui.value.copy(folders = res.folders, files = res.files)
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Search failed: ${ex.message}")
            }
        }
    }

    fun loadStarred() {
        viewModelScope.launch {
            try {
                val rows = withContext(Dispatchers.IO) { factory.createApi().starred() }
                _ui.value = _ui.value.copy(starredOnly = true, trashMode = false, folders = emptyList(), files = rows)
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Failed to load starred files: ${ex.message}")
            }
        }
    }

    fun loadTrash() {
        viewModelScope.launch {
            try {
                val rows = withContext(Dispatchers.IO) { factory.createApi().trash() }
                _ui.value = _ui.value.copy(trashMode = true, starredOnly = false, folders = emptyList(), files = rows)
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Failed to load trash: ${ex.message}")
            }
        }
    }

    fun toggleSort(by: String) {
        val nextOrder = if (_ui.value.sortBy == by && _ui.value.sortOrder == "asc") "desc" else "asc"
        _ui.value = _ui.value.copy(sortBy = by, sortOrder = nextOrder)
        loadDirectory(_ui.value.currentFolderId)
    }

    fun toggleGridView() {
        _ui.value = _ui.value.copy(isGridView = !_ui.value.isGridView)
    }

    fun toggleSelection(fileId: String) {
        val cur = _ui.value.selectedFileIds.toMutableSet()
        if (!cur.add(fileId)) cur.remove(fileId)
        _ui.value = _ui.value.copy(selectedFileIds = cur)
    }

    fun clearSelection() {
        _ui.value = _ui.value.copy(selectedFileIds = emptySet())
    }

    fun createFolder(name: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    factory.createApi().createFolder(FolderCreateDto(name = name.trim(), parentId = _ui.value.currentFolderId))
                }
                loadDirectory(_ui.value.currentFolderId)
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Create folder failed: ${ex.message}")
            }
        }
    }

    fun uploadUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val folderId = _ui.value.currentFolderId
        viewModelScope.launch {
            uris.forEach { uri ->
                TransferWorker.enqueueUpload(getApplication(), uri, folderId)
            }
            _ui.value = _ui.value.copy(feedbackMessage = "Queued ${uris.size} upload(s).")
        }
    }

    fun uploadFolderTree(treeUri: Uri) {
        val ctx = getApplication<Application>()
        val parentFolderId = _ui.value.currentFolderId
        viewModelScope.launch {
            try {
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val folderName = rootDocId.substringAfterLast('/').ifBlank { "Uploaded Folder" }
                val createdRoot = withContext(Dispatchers.IO) {
                    factory.createApi().createFolder(FolderCreateDto(name = folderName, parentId = parentFolderId))
                }
                var queued = 0
                withContext(Dispatchers.IO) {
                    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
                    ctx.contentResolver.query(
                        childrenUri,
                        arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_MIME_TYPE),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        while (cursor.moveToNext()) {
                            val docId = cursor.getString(0)
                            val mime = cursor.getString(1)
                            if (mime != DocumentsContract.Document.MIME_TYPE_DIR) {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                TransferWorker.enqueueUpload(ctx, docUri, createdRoot.id)
                                queued++
                            }
                        }
                    }
                }
                _ui.value = _ui.value.copy(feedbackMessage = "Created folder '$folderName' and queued $queued file(s).")
                loadDirectory(parentFolderId)
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Folder upload failed: ${ex.message}")
            }
        }
    }

    fun enqueueDownload(file: FileDto) {
        viewModelScope.launch {
            TransferWorker.enqueueDownload(getApplication(), file.id, file.name, file.sizeBytes)
            _ui.value = _ui.value.copy(feedbackMessage = "Download queued: ${file.name}")
        }
    }

    fun cancelTransfer(localId: String) {
        viewModelScope.launch {
            db.localTransferDao().deleteById(localId)
            WorkManager.getInstance(getApplication()).cancelUniqueWork("transfer_$localId")
        }
    }

    fun pauseTransfer(localId: String) {
        WorkManager.getInstance(getApplication()).cancelUniqueWork("transfer_$localId")
        viewModelScope.launch {
            val existing = transfers.value.firstOrNull { it.localId == localId } ?: return@launch
            db.localTransferDao().upsert(existing.copy(status = "paused"))
        }
    }

    fun resumeOrRetryTransfer(localId: String) {
        viewModelScope.launch {
            val existing = transfers.value.firstOrNull { it.localId == localId } ?: return@launch
            db.localTransferDao().upsert(existing.copy(status = "queued", errorMessage = null))
            TransferWorker.scheduleWorker(getApplication(), localId)
        }
    }

    fun clearCompletedTransfers() {
        viewModelScope.launch { db.localTransferDao().clearCompleted() }
    }

    fun toggleStar(file: FileDto) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    factory.createApi().updateFile(file.id, FileUpdateDto(isStarred = !file.isStarred))
                }
                if (_ui.value.starredOnly) loadStarred() else loadDirectory(_ui.value.currentFolderId)
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Failed to update star: ${ex.message}")
            }
        }
    }

    fun renameFile(file: FileDto, newName: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    factory.createApi().updateFile(file.id, FileUpdateDto(name = newName.trim()))
                }
                loadDirectory(_ui.value.currentFolderId)
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Rename failed: ${ex.message}")
            }
        }
    }

    fun copyFile(file: FileDto) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    factory.createApi().copyFile(file.id, FileCopyDto(targetFolderId = _ui.value.currentFolderId))
                }
                loadDirectory(_ui.value.currentFolderId)
                refreshUserQuota()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Copy failed: ${ex.message}")
            }
        }
    }

    fun deleteFile(file: FileDto, permanent: Boolean = false) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { factory.createApi().deleteFile(file.id, permanent = permanent) }
                if (_ui.value.trashMode) loadTrash() else loadDirectory(_ui.value.currentFolderId)
                refreshUserQuota()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Delete failed: ${ex.message}")
            }
        }
    }

    fun deleteSelectedFiles() {
        val ids = _ui.value.selectedFileIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { id ->
                runCatching { withContext(Dispatchers.IO) { factory.createApi().deleteFile(id, false) } }
            }
            _ui.value = _ui.value.copy(selectedFileIds = emptySet(), feedbackMessage = "Moved ${ids.size} item(s) to trash.")
            loadDirectory(_ui.value.currentFolderId)
            refreshUserQuota()
        }
    }

    fun restoreFile(file: FileDto) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { factory.createApi().restoreFile(file.id) }
                loadTrash()
                refreshUserQuota()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Restore failed: ${ex.message}")
            }
        }
    }

    fun deleteFolder(folder: FolderDto) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { factory.createApi().deleteFolder(folder.id) }
                loadDirectory(_ui.value.currentFolderId)
                refreshUserQuota()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Delete folder failed: ${ex.message}")
            }
        }
    }

    fun openPreview(file: FileDto) {
        _ui.value = _ui.value.copy(previewFile = file, previewLocalFile = null, previewLoading = true)
        viewModelScope.launch {
            try {
                val target = withContext(Dispatchers.IO) { localCopyOf(file) }
                recomputeCacheSize()
                // Types the in-app preview can't render (documents, audio,
                // MKV/AVI…) go straight to the system default app — no
                // dialog, no chooser. If no app can open it, fall through
                // to the preview dialog's fallback panel.
                if (!ExternalFileOpener.isPreviewableInApp(file)) {
                    val opened = ExternalFileOpener.open(
                        getApplication<Application>(),
                        target,
                        ExternalFileOpener.effectiveMime(file),
                    )
                    if (opened) {
                        _ui.value = _ui.value.copy(previewFile = null, previewLocalFile = null, previewLoading = false)
                        return@launch
                    }
                }
                _ui.value = _ui.value.copy(previewLocalFile = target, previewLoading = false)
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(previewLoading = false, errorMessage = "Preview failed: ${ex.message}")
            }
        }
    }

    /** Downloads (or reuses from the preview cache) a local copy of [file]. */
    private suspend fun localCopyOf(file: FileDto): File {
        val previewDir = File(getApplication<Application>().cacheDir, "previews").apply { mkdirs() }
        val target = File(previewDir, "${file.id}_${file.name}")
        if (!target.exists() || target.length() != file.sizeBytes) {
            val resp = factory.createApi().downloadFile(file.id, inline = true)
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code()}")
            resp.body()?.byteStream()?.use { input ->
                FileOutputStream(target).use { out -> input.copyTo(out) }
            }
        }
        return target
    }

    fun showErrorMessage(message: String) {
        _ui.value = _ui.value.copy(errorMessage = message)
    }

    fun closePreview() {
        _ui.value = _ui.value.copy(previewFile = null, previewLocalFile = null, previewLoading = false)
    }

    fun loadRecent(mode: String = _ui.value.recentMode) {
        _ui.value = _ui.value.copy(recentMode = mode)
        viewModelScope.launch {
            runCatching {
                val rows = withContext(Dispatchers.IO) { factory.createApi().recent(mode) }
                _ui.value = _ui.value.copy(recentFiles = rows)
            }
        }
    }

    fun loadShares() {
        viewModelScope.launch {
            runCatching {
                val withMe = withContext(Dispatchers.IO) { factory.createApi().sharedWithMe() }
                val byMe = withContext(Dispatchers.IO) { factory.createApi().sharedByMe() }
                _ui.value = _ui.value.copy(sharedWithMe = withMe, sharedByMe = byMe)
            }
        }
    }

    fun createShare(itemType: String, itemId: String, targetUserId: String, permission: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    factory.createApi().createShare(ShareCreateDto(itemType, itemId, targetUserId, permission))
                }
                _ui.value = _ui.value.copy(feedbackMessage = "Share created.")
                loadShares()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Share failed: ${ex.message}")
            }
        }
    }

    fun revokeShare(shareId: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { factory.createApi().revokeShare(shareId) }
                loadShares()
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Revoke share failed: ${ex.message}")
            }
        }
    }

    fun loadSessions() {
        viewModelScope.launch {
            runCatching {
                val rows = withContext(Dispatchers.IO) { factory.createApi().sessions() }
                _ui.value = _ui.value.copy(sessions = rows)
            }
        }
    }

    fun revokeSession(sessionId: String) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { factory.createApi().revokeSession(sessionId) } }
            loadSessions()
        }
    }

    fun changePassword(currentPwd: String, newPwd: String) {
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    factory.createApi().changePassword(PasswordChangeRequestDto(currentPwd, newPwd))
                }
                if (res.isSuccessful) {
                    _ui.value = _ui.value.copy(feedbackMessage = "Password updated.")
                } else {
                    _ui.value = _ui.value.copy(errorMessage = "Password update failed (${res.code()}).")
                }
            } catch (ex: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Password update failed: ${ex.message}")
            }
        }
    }

    fun clearLocalCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                File(getApplication<Application>().cacheDir, "previews").deleteRecursively()
                db.cachedFileDao().clearAll()
            }
            recomputeCacheSize()
            _ui.value = _ui.value.copy(feedbackMessage = "Local preview and metadata cache cleared.")
        }
    }

    private fun refreshUserQuota() {
        viewModelScope.launch {
            runCatching {
                val me = withContext(Dispatchers.IO) { factory.createApi().me() }
                _ui.value = _ui.value.copy(user = me)
            }
        }
    }

    private fun recomputeCacheSize() {
        viewModelScope.launch(Dispatchers.IO) {
            val previewDir = File(getApplication<Application>().cacheDir, "previews")
            val size = previewDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            _ui.value = _ui.value.copy(cacheSizeBytes = size)
        }
    }
}
