package com.pocketnode.agent.server

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Build
import android.os.Environment
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * SQLite-backed metadata store for the embedded (no-Termux) NAS server.
 * File bytes live on disk under [storageRoot]; this store only keeps metadata,
 * mirroring the Python backend's entities so both Android apps work unchanged.
 *
 * On-disk layout (see [StorageCategories]): user files are stored by category
 * in visible `PocketNode/Images|Videos|Audio|Documents|Others` folders — never in
 * the app cache. When the user grants "All files access" the root is the
 * visible `/storage/emulated/0/PocketNode`; otherwise it falls back to the
 * app-specific external files area with the same category layout.
 */
class NasStore(context: Context) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    private val appContext: Context = context.applicationContext

    /** Root that holds category folders right now (visible storage if permitted). */
    val storageRoot: File = primaryRoot(appContext).apply { mkdirs() }

    /** App-specific external root (fallback / previous location), for migration + resolution. */
    val appStorageRoot: File = File(
        appContext.getExternalFilesDir(null) ?: appContext.filesDir,
        "PocketNode",
    ).apply { mkdirs() }

    /** Visible shared-storage root (`/sdcard/PocketNode`), usable only with All-files access. */
    val visibleRoot: File = File(Environment.getExternalStorageDirectory(), "PocketNode")

    val internalDir: File = File(storageRoot, ".pocketnode").apply { mkdirs() }
    val tmpDir: File = File(internalDir, "tmp").apply { mkdirs() }
    val backupsDir: File = File(internalDir, "backups").apply { mkdirs() }
    val trashDir: File = File(internalDir, "trash").apply { mkdirs() }

    /** Kept for compatibility: internal area (formerly `data/`). */
    val dataDir: File = internalDir

    init {
        ensureCategoryDirs(appContext)
        migrateLegacyFiles()
        // Heal ghost rows/sizes left by files changed outside PocketNode.
        runCatching { reconcileFileSizes(minIntervalMs = 0L) }
    }

    fun categoryDir(category: String): File = File(storageRoot, category).apply { mkdirs() }

    fun categoryFor(mimeType: String?, filename: String): String =
        StorageCategories.categoryFor(mimeType, filename)

    /** First unused name in [dir] for [filename] (`name`, `name (1)`, `name (2)`, …). */
    fun uniquePhysicalName(dir: File, filename: String): String {
        val safe = sanitizeFilename(filename)
        if (!File(dir, safe).exists()) return safe
        val dot = safe.lastIndexOf('.')
        val stem = if (dot > 0) safe.substring(0, dot) else safe
        val ext = if (dot > 0) safe.substring(dot) else ""
        var i = 1
        while (true) {
            val candidate = "$stem ($i)$ext"
            if (!File(dir, candidate).exists()) return candidate
            i++
        }
    }

    /** Relative path (from the active root) for a file placed in [dir]. */
    fun relPathOf(file: File): String = file.relativeTo(storageRoot).path.replace('\\', '/')

    /**
     * Resolve a stored relative path to an existing file. Checks the active
     * root first, then the other root — so files keep working across the
     * "All files access" grant (root switch) before migration moves them.
     */
    fun resolveFile(relPath: String): File {
        val primary = File(storageRoot, relPath)
        if (primary.exists()) return primary
        val alternate = if (storageRoot == appStorageRoot) visibleRoot else appStorageRoot
        val alt = File(alternate, relPath)
        if (alt.exists()) return alt
        // Legacy layout lived under "<oldRoot>/data/users/..." — candidates above
        // already cover it when the old root is one of the two roots.
        return primary
    }

    @Synchronized
    fun updateRelPath(fileId: String, relPath: String) {
        val v = ContentValues().apply { put("rel_path", relPath); put("updated_at", nowIso()) }
        writableDatabase.update("files", v, "id=?", arrayOf(fileId))
    }

    /**
     * One-time (idempotent) move of previously stored files into the category
     * layout of the active root:
     *  - legacy `data/users/<user>/<id>-<name>` files → `<Category>/<name>`
     *  - files living in the inactive root → active root, same category
     *  - trashed files → `.pocketnode/trash/<name>`
     */
    private fun migrateLegacyFiles() {
        try {
            val rows = mutableListOf<Triple<String, String, Boolean>>() // id, relPath, trashed
            readableDatabase.query("files", arrayOf("id", "rel_path", "is_trashed"), null, null, null, null, null).use { c ->
                while (c.moveToNext()) {
                    rows += Triple(c.str("id")!!, c.str("rel_path")!!, c.bool("is_trashed"))
                }
            }
            for ((id, relPath, trashed) in rows) {
                val source = resolveFile(relPath)
                if (!source.exists()) continue
                val row = fileById(id) ?: continue
                val onActiveRoot = source.canonicalPath.startsWith(storageRoot.canonicalPath)
                // Expected physical folder for this file right now. Comparing it with
                // the current folder also re-classifies files when categories change
                // (e.g. audio previously stored under Others/ moves to Audio/).
                val expectedDir = if (trashed) ".pocketnode/trash" else categoryFor(row.mimeType, row.name)
                val currentDir = relPath.substringBefore('/')
                if (onActiveRoot && currentDir == expectedDir) continue
                if (onActiveRoot && trashed && relPath.startsWith(".pocketnode/trash/")) continue
                val targetDir = if (trashed) trashDir else categoryDir(expectedDir)
                val storedName = uniquePhysicalName(targetDir, row.name)
                val dest = File(targetDir, storedName)
                val ok = runCatching {
                    source.parentFile?.mkdirs()
                    if (source.renameTo(dest)) true
                    else {
                        source.inputStream().use { input -> dest.outputStream().use { out -> input.copyTo(out) } }
                        source.delete()
                    }
                }.getOrDefault(false)
                if (ok) updateRelPath(id, relPathOf(dest))
            }
        } catch (_: Exception) {
            // Migration is best-effort; resolveFile() still finds files in either root.
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE users(
            id TEXT PRIMARY KEY, username TEXT UNIQUE NOT NULL, display_name TEXT NOT NULL,
            email TEXT, password_hash TEXT NOT NULL, salt TEXT NOT NULL, role TEXT NOT NULL,
            is_active INTEGER NOT NULL DEFAULT 1, quota_bytes INTEGER NOT NULL DEFAULT 0,
            failed_attempts INTEGER NOT NULL DEFAULT 0, locked_until_ms INTEGER NOT NULL DEFAULT 0,
            created_at TEXT NOT NULL, updated_at TEXT NOT NULL, last_login_at TEXT)""")
        db.execSQL("""CREATE TABLE devices(
            id TEXT PRIMARY KEY, user_id TEXT NOT NULL, name TEXT NOT NULL, device_type TEXT NOT NULL,
            device_identifier TEXT NOT NULL, tailscale_ip TEXT, is_authorized INTEGER NOT NULL DEFAULT 1,
            last_seen_at TEXT, created_at TEXT NOT NULL, revoked_at TEXT,
            UNIQUE(user_id, device_identifier))""")
        db.execSQL("""CREATE TABLE sessions(
            id TEXT PRIMARY KEY, user_id TEXT NOT NULL, device_id TEXT NOT NULL,
            access_hash TEXT NOT NULL, refresh_hash TEXT NOT NULL,
            access_expires_ms INTEGER NOT NULL, refresh_expires_ms INTEGER NOT NULL,
            ip_address TEXT, user_agent TEXT, created_at TEXT NOT NULL, revoked_at TEXT)""")
        db.execSQL("""CREATE TABLE folders(
            id TEXT PRIMARY KEY, owner_id TEXT NOT NULL, parent_id TEXT, name TEXT NOT NULL,
            storage_root TEXT NOT NULL DEFAULT 'internal', is_shared_root INTEGER NOT NULL DEFAULT 0,
            is_trashed INTEGER NOT NULL DEFAULT 0,
            created_at TEXT NOT NULL, updated_at TEXT NOT NULL)""")
        db.execSQL("""CREATE TABLE files(
            id TEXT PRIMARY KEY, owner_id TEXT NOT NULL, folder_id TEXT, name TEXT NOT NULL,
            storage_root TEXT NOT NULL DEFAULT 'internal', rel_path TEXT NOT NULL,
            size_bytes INTEGER NOT NULL DEFAULT 0, mime_type TEXT NOT NULL, sha256 TEXT NOT NULL,
            is_starred INTEGER NOT NULL DEFAULT 0, is_trashed INTEGER NOT NULL DEFAULT 0,
            created_at TEXT NOT NULL, updated_at TEXT NOT NULL, last_accessed_at TEXT)""")
        db.execSQL("""CREATE TABLE shares(
            id TEXT PRIMARY KEY, item_type TEXT NOT NULL, item_id TEXT NOT NULL, item_name TEXT NOT NULL,
            owner_id TEXT NOT NULL, shared_with_user_id TEXT NOT NULL, permission TEXT NOT NULL,
            expires_at TEXT, created_at TEXT NOT NULL)""")
        db.execSQL("""CREATE TABLE audit_logs(
            id TEXT PRIMARY KEY, user_id TEXT, device_id TEXT, action TEXT NOT NULL,
            target_type TEXT, target_id TEXT, status TEXT NOT NULL DEFAULT 'success',
            detail TEXT, ip_address TEXT, created_at TEXT NOT NULL)""")
        db.execSQL("""CREATE TABLE settings(
            key TEXT PRIMARY KEY, value TEXT NOT NULL, updated_at TEXT NOT NULL)""")
        db.execSQL("""CREATE TABLE qr_codes(
            code_hash TEXT PRIMARY KEY, user_id TEXT NOT NULL, created_by TEXT NOT NULL,
            expires_ms INTEGER NOT NULL, used INTEGER NOT NULL DEFAULT 0)""")
        db.execSQL("""CREATE TABLE transfers(
            id TEXT PRIMARY KEY, user_id TEXT NOT NULL, folder_id TEXT, file_id TEXT,
            direction TEXT NOT NULL, filename TEXT NOT NULL, total_bytes INTEGER NOT NULL,
            chunk_size INTEGER NOT NULL, status TEXT NOT NULL, error_message TEXT,
            tmp_path TEXT, mime_type TEXT, sha256_expected TEXT,
            created_at TEXT NOT NULL, updated_at TEXT NOT NULL)""")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 is the first embedded schema; future migrations go here.
    }

    // ---------- helpers ----------

    fun nowIso(): String = Instant.now().toString()

    private fun Cursor.str(col: String): String? = getString(getColumnIndexOrThrow(col))
    private fun Cursor.long(col: String): Long = getLong(getColumnIndexOrThrow(col))
    private fun Cursor.int(col: String): Int = getInt(getColumnIndexOrThrow(col))
    private fun Cursor.bool(col: String): Boolean = int(col) != 0

    fun newId(): String = UUID.randomUUID().toString()

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun hashToken(raw: String): String = sha256Hex(raw.toByteArray(Charsets.UTF_8))

    fun generateToken(): String {
        val buf = ByteArray(36)
        SecureRandom().nextBytes(buf)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf)
    }

    fun hashPassword(password: String): Pair<String, String> {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = pbkdf2(password, salt)
        return Base64.getEncoder().encodeToString(hash) to Base64.getEncoder().encodeToString(salt)
    }

    fun verifyPassword(password: String, hashB64: String, saltB64: String): Boolean {
        return try {
            val salt = Base64.getDecoder().decode(saltB64)
            val expected = Base64.getDecoder().decode(hashB64)
            MessageDigest.isEqual(expected, pbkdf2(password, salt))
        } catch (_: Exception) {
            false
        }
    }

    private fun pbkdf2(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, 120_000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    fun sanitizeFilename(raw: String): String {
        val base = raw.replace('\\', '/').substringAfterLast('/').trim()
        val cleaned = base.map { if (it.isISOControl() || it == '"') '_' else it }.joinToString("").trim()
        return cleaned.ifBlank { "upload.bin" }.take(180)
    }

    /** Internal per-user area (no longer used for user files; kept for compatibility). */
    fun userDir(userId: String): File = File(internalDir, "users/$userId").apply { mkdirs() }

    /** Resolve a stored relative path to its file in whichever root currently holds it. */
    fun filePath(relPath: String): File = resolveFile(relPath)

    fun usedBytes(userId: String, db: SQLiteDatabase = writableDatabase): Long {
        db.rawQuery(
            "SELECT COALESCE(SUM(size_bytes),0) FROM files WHERE owner_id=? AND is_trashed=0",
            arrayOf(userId),
        ).use { c -> return if (c.moveToFirst()) c.getLong(0) else 0L }
    }

    /** Live per-user usage: active bytes count against quota; trash is reported separately. */
    data class Usage(
        val activeBytes: Long = 0L,
        val trashBytes: Long = 0L,
        val activeCount: Int = 0,
        val trashCount: Int = 0,
    ) {
        val totalBytes: Long get() = activeBytes + trashBytes
    }

    @Synchronized
    fun usageForUser(userId: String): Usage {
        readableDatabase.rawQuery(
            """SELECT
                COALESCE(SUM(CASE WHEN is_trashed=0 THEN size_bytes ELSE 0 END),0),
                COALESCE(SUM(CASE WHEN is_trashed=1 THEN size_bytes ELSE 0 END),0),
                COALESCE(SUM(CASE WHEN is_trashed=0 THEN 1 ELSE 0 END),0),
                COALESCE(SUM(CASE WHEN is_trashed=1 THEN 1 ELSE 0 END),0)
               FROM files WHERE owner_id=?""",
            arrayOf(userId),
        ).use { c ->
            return if (c.moveToFirst()) Usage(c.getLong(0), c.getLong(1), c.getInt(2), c.getInt(3)) else Usage()
        }
    }

    /** One grouped query for every user's usage (admin storage screen). */
    @Synchronized
    fun usageForAllUsers(): Map<String, Usage> {
        val out = mutableMapOf<String, Usage>()
        readableDatabase.rawQuery(
            """SELECT owner_id,
                COALESCE(SUM(CASE WHEN is_trashed=0 THEN size_bytes ELSE 0 END),0),
                COALESCE(SUM(CASE WHEN is_trashed=1 THEN size_bytes ELSE 0 END),0),
                COALESCE(SUM(CASE WHEN is_trashed=0 THEN 1 ELSE 0 END),0),
                COALESCE(SUM(CASE WHEN is_trashed=1 THEN 1 ELSE 0 END),0)
               FROM files GROUP BY owner_id""",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                out[c.getString(0)] = Usage(c.getLong(1), c.getLong(2), c.getInt(3), c.getInt(4))
            }
        }
        return out
    }

    @Volatile private var lastReconcileMs: Long = 0L

    /**
     * Sync tracked sizes with the bytes actually on disk (throttled).
     * Files deleted/resized outside PocketNode (phone file manager, the
     * Agent root browser) otherwise leave ghost rows inflating usage and
     * showing phantom entries forever. Missing files' rows are removed.
     * Returns the number of corrections made.
     */
    @Synchronized
    fun reconcileFileSizes(minIntervalMs: Long = 30_000L): Int {
        val now = System.currentTimeMillis()
        if (minIntervalMs > 0 && now - lastReconcileMs < minIntervalMs) return 0
        lastReconcileMs = now
        val rows = mutableListOf<Triple<String, String, Long>>()
        readableDatabase.query("files", arrayOf("id", "rel_path", "size_bytes"), null, null, null, null, null).use { c ->
            while (c.moveToNext()) rows += Triple(c.str("id")!!, c.str("rel_path")!!, c.long("size_bytes"))
        }
        var corrections = 0
        for ((id, relPath, size) in rows) {
            val physical = resolveFile(relPath)
            when {
                !physical.isFile -> {
                    writableDatabase.delete("files", "id=?", arrayOf(id))
                    corrections++
                }
                physical.length() != size -> {
                    val v = ContentValues().apply { put("size_bytes", physical.length()) }
                    writableDatabase.update("files", v, "id=?", arrayOf(id))
                    corrections++
                }
            }
        }
        return corrections
    }

    // ---------- data classes ----------

    data class UserRow(
        val id: String, val username: String, val displayName: String, val email: String?,
        val passwordHash: String, val salt: String, val role: String, val isActive: Boolean,
        val quotaBytes: Long, val createdAt: String, val updatedAt: String, val lastLoginAt: String?,
    )

    data class DeviceRow(
        val id: String, val userId: String, val name: String, val deviceType: String,
        val deviceIdentifier: String, val tailscaleIp: String?, val isAuthorized: Boolean,
        val lastSeenAt: String?, val createdAt: String, val revokedAt: String?,
    )

    data class SessionRow(
        val id: String, val userId: String, val deviceId: String,
        val ipAddress: String?, val userAgent: String?, val createdAt: String,
        val refreshExpiresMs: Long, val revokedAt: String?,
    )

    data class FolderRow(
        val id: String, val ownerId: String, val parentId: String?, val name: String,
        val storageRoot: String, val isSharedRoot: Boolean, val isTrashed: Boolean,
        val createdAt: String, val updatedAt: String,
    )

    data class FileRow(
        val id: String, val ownerId: String, val folderId: String?, val name: String,
        val storageRoot: String, val relPath: String, val sizeBytes: Long, val mimeType: String,
        val sha256: String, val isStarred: Boolean, val isTrashed: Boolean,
        val createdAt: String, val updatedAt: String, val lastAccessedAt: String?,
    )

    data class ShareRow(
        val id: String, val itemType: String, val itemId: String, val itemName: String,
        val ownerId: String, val sharedWithUserId: String?, val permission: String,
        val expiresAt: String?, val createdAt: String,
    )

    data class AuditRow(
        val id: String, val userId: String?, val deviceId: String?, val action: String,
        val targetType: String?, val targetId: String?, val status: String, val detail: String?,
        val ipAddress: String?, val createdAt: String,
    )

    data class TransferRow(
        val id: String, val userId: String, val folderId: String?, val fileId: String?,
        val direction: String, val filename: String, val totalBytes: Long, val chunkSize: Long,
        val status: String, val errorMessage: String?, val tmpPath: String?, val mimeType: String?,
        val sha256Expected: String?, val createdAt: String, val updatedAt: String,
    )

    // ---------- users ----------

    @Synchronized
    fun needsBootstrap(): Boolean {
        writableDatabase.rawQuery("SELECT COUNT(*) FROM users", null).use { c ->
            return c.moveToFirst() && c.getLong(0) == 0L
        }
    }

    @Synchronized
    fun userByUsername(username: String): UserRow? =
        // Case-insensitive so a soft-keyboard auto-capitalized first letter
        // ("Alice" for username "alice") does not lock the user out.
        queryUser("username=? COLLATE NOCASE", arrayOf(username.trim()))

    @Synchronized
    fun userById(id: String): UserRow? = queryUser("id=?", arrayOf(id))

    private fun queryUser(where: String, args: Array<String>): UserRow? {
        readableDatabase.query("users", null, where, args, null, null, null).use { c ->
            if (!c.moveToFirst()) return null
            return UserRow(
                id = c.str("id")!!, username = c.str("username")!!, displayName = c.str("display_name")!!,
                email = c.str("email"), passwordHash = c.str("password_hash")!!, salt = c.str("salt")!!,
                role = c.str("role")!!, isActive = c.bool("is_active"), quotaBytes = c.long("quota_bytes"),
                createdAt = c.str("created_at")!!, updatedAt = c.str("updated_at")!!, lastLoginAt = c.str("last_login_at"),
            )
        }
    }

    @Synchronized
    fun insertUser(
        username: String, displayName: String, email: String?, password: String,
        role: String, quotaBytes: Long,
    ): UserRow {
        val (hash, salt) = hashPassword(password)
        val now = nowIso()
        val id = newId()
        val v = ContentValues().apply {
            put("id", id); put("username", username.trim()); put("display_name", displayName.ifBlank { username })
            put("email", email); put("password_hash", hash); put("salt", salt); put("role", role)
            put("is_active", 1); put("quota_bytes", quotaBytes); put("created_at", now); put("updated_at", now)
            put("last_login_at", now)
        }
        writableDatabase.insertOrThrow("users", null, v)
        userDir(id)
        return userById(id)!!
    }

    @Synchronized
    fun listUsers(): List<UserRow> {
        val out = mutableListOf<UserRow>()
        readableDatabase.query("users", null, null, null, null, null, "created_at ASC").use { c ->
            while (c.moveToNext()) {
                out += UserRow(
                    id = c.str("id")!!, username = c.str("username")!!, displayName = c.str("display_name")!!,
                    email = c.str("email"), passwordHash = c.str("password_hash")!!, salt = c.str("salt")!!,
                    role = c.str("role")!!, isActive = c.bool("is_active"), quotaBytes = c.long("quota_bytes"),
                    createdAt = c.str("created_at")!!, updatedAt = c.str("updated_at")!!, lastLoginAt = c.str("last_login_at"),
                )
            }
        }
        return out
    }

    @Synchronized
    fun updateUser(
        id: String, displayName: String?, role: String?, isActive: Boolean?, quotaBytes: Long?, password: String?, username: String? = null,
    ): UserRow? {
        val v = ContentValues().apply {
            put("updated_at", nowIso())
            username?.let { put("username", it) }
            displayName?.let { put("display_name", it) }
            role?.let { put("role", it) }
            isActive?.let { put("is_active", if (it) 1 else 0) }
            quotaBytes?.let { put("quota_bytes", it) }
            password?.let {
                val (h, s) = hashPassword(it); put("password_hash", h); put("salt", s)
                // Password reset by admin should also unlock the account.
                put("failed_attempts", 0); put("locked_until_ms", 0L)
            }
        }
        writableDatabase.update("users", v, "id=?", arrayOf(id))
        return userById(id)
    }

    @Synchronized
    fun deleteUser(id: String): Boolean {
        val n = writableDatabase.delete("users", "id=?", arrayOf(id))
        return n > 0
    }

    @Synchronized
    fun recordFailedLogin(userId: String, attempts: Int, lockedUntilMs: Long) {
        val v = ContentValues().apply {
            put("failed_attempts", attempts); put("locked_until_ms", lockedUntilMs); put("updated_at", nowIso())
        }
        writableDatabase.update("users", v, "id=?", arrayOf(userId))
    }

    @Synchronized
    fun clearFailedLogins(userId: String) {
        val v = ContentValues().apply {
            put("failed_attempts", 0); put("locked_until_ms", 0L)
            put("last_login_at", nowIso()); put("updated_at", nowIso())
        }
        writableDatabase.update("users", v, "id=?", arrayOf(userId))
    }

    @Synchronized
    fun lockedUntilMs(userId: String): Long {
        readableDatabase.query("users", arrayOf("locked_until_ms"), "id=?", arrayOf(userId), null, null, null).use { c ->
            return if (c.moveToFirst()) c.long("locked_until_ms") else 0L
        }
    }

    // ---------- devices / sessions ----------

    /** Returns device, or throws IllegalStateException("DEVICE_REVOKED") if revoked. */
    @Synchronized
    fun upsertDevice(userId: String, name: String, type: String, identifier: String, ip: String?): DeviceRow {
        val db = writableDatabase
        db.query("devices", null, "user_id=? AND device_identifier=?", arrayOf(userId, identifier), null, null, null).use { c ->
            if (c.moveToFirst()) {
                val revoked = c.str("revoked_at") != null || !c.bool("is_authorized")
                if (revoked) throw IllegalStateException("DEVICE_REVOKED")
                val id = c.str("id")!!
                val v = ContentValues().apply {
                    put("name", name); put("device_type", type); put("last_seen_at", nowIso())
                    if (ip != null && ip.startsWith("100.")) put("tailscale_ip", ip)
                }
                db.update("devices", v, "id=?", arrayOf(id))
                return deviceById(id)!!
            }
        }
        val id = newId()
        val now = nowIso()
        val v = ContentValues().apply {
            put("id", id); put("user_id", userId); put("name", name); put("device_type", type)
            put("device_identifier", identifier)
            put("tailscale_ip", if (ip != null && ip.startsWith("100.")) ip else null)
            put("is_authorized", 1); put("last_seen_at", now); put("created_at", now)
        }
        db.insertOrThrow("devices", null, v)
        return deviceById(id)!!
    }

    @Synchronized
    fun deviceById(id: String): DeviceRow? {
        readableDatabase.query("devices", null, "id=?", arrayOf(id), null, null, null).use { c ->
            if (!c.moveToFirst()) return null
            return DeviceRow(
                id = c.str("id")!!, userId = c.str("user_id")!!, name = c.str("name")!!,
                deviceType = c.str("device_type")!!, deviceIdentifier = c.str("device_identifier")!!,
                tailscaleIp = c.str("tailscale_ip"), isAuthorized = c.bool("is_authorized"),
                lastSeenAt = c.str("last_seen_at"), createdAt = c.str("created_at")!!, revokedAt = c.str("revoked_at"),
            )
        }
    }

    @Synchronized
    fun listDevices(all: Boolean, userId: String?): List<DeviceRow> {
        val out = mutableListOf<DeviceRow>()
        val where = if (all || userId == null) null else "user_id=?"
        val args = if (all || userId == null) null else arrayOf(userId)
        readableDatabase.query("devices", null, where, args, null, null, "created_at DESC").use { c ->
            while (c.moveToNext()) {
                out += DeviceRow(
                    id = c.str("id")!!, userId = c.str("user_id")!!, name = c.str("name")!!,
                    deviceType = c.str("device_type")!!, deviceIdentifier = c.str("device_identifier")!!,
                    tailscaleIp = c.str("tailscale_ip"), isAuthorized = c.bool("is_authorized"),
                    lastSeenAt = c.str("last_seen_at"), createdAt = c.str("created_at")!!, revokedAt = c.str("revoked_at"),
                )
            }
        }
        return out
    }

    @Synchronized
    fun setDeviceAuthorized(deviceId: String, authorized: Boolean) {
        val v = ContentValues().apply {
            put("is_authorized", if (authorized) 1 else 0)
            put("revoked_at", if (authorized) null as String? else nowIso())
        }
        writableDatabase.update("devices", v, "id=?", arrayOf(deviceId))
        if (!authorized) {
            val s = ContentValues().apply { put("revoked_at", nowIso()) }
            writableDatabase.update("sessions", s, "device_id=? AND revoked_at IS NULL", arrayOf(deviceId))
        }
    }

    data class IssuedTokens(val access: String, val refresh: String, val expiresInSeconds: Int, val sessionId: String)

    companion object {
        const val DB_NAME = "pocketnode_nas.db"
        const val DB_VERSION = 1
        const val ACCESS_TTL_MS = 15L * 60L * 1000L
        const val REFRESH_TTL_MS = 30L * 24L * 60L * 60L * 1000L
        const val QR_TTL_MS = 120_000L

        /** True when the user granted "All files access" (MANAGE_EXTERNAL_STORAGE). */
        fun hasAllFilesAccess(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

        /**
         * Create the category folders (Images, Videos, Audio, Documents, Others)
         * in every storage root we may use — active root, visible
         * `/sdcard/PocketNode`, and the app-specific fallback — best-effort.
         * Without All-files access the visible-tree creation simply fails
         * silently; once granted, the next call (app open / server start)
         * creates any missing folders there, including Audio.
         */
        fun ensureCategoryDirs(context: Context) {
            val roots = listOf(
                primaryRoot(context),
                File(Environment.getExternalStorageDirectory(), "PocketNode"),
                File(
                    context.applicationContext.getExternalFilesDir(null) ?: context.applicationContext.filesDir,
                    "PocketNode",
                ),
            )
            roots.forEach { root ->
                runCatching { StorageCategories.ALL.forEach { File(root, it).mkdirs() } }
            }
        }

        /**
         * Active storage root: visible `/sdcard/PocketNode` when All-files
         * access is granted, else the app-specific external files area.
         * Either way the layout is `PocketNode/Images|Videos|Audio|Documents|Others`.
         */
        fun primaryRoot(context: Context): File {
            return if (hasAllFilesAccess(context)) {
                File(Environment.getExternalStorageDirectory(), "PocketNode")
            } else {
                File(
                    context.applicationContext.getExternalFilesDir(null) ?: context.applicationContext.filesDir,
                    "PocketNode",
                )
            }
        }
    }

    @Synchronized
    fun issueSession(userId: String, deviceId: String, ip: String?, ua: String?): IssuedTokens {
        val access = generateToken()
        val refresh = generateToken()
        val nowMs = System.currentTimeMillis()
        val sessionId = newId()
        val v = ContentValues().apply {
            put("id", sessionId); put("user_id", userId); put("device_id", deviceId)
            put("access_hash", hashToken(access)); put("refresh_hash", hashToken(refresh))
            put("access_expires_ms", nowMs + ACCESS_TTL_MS); put("refresh_expires_ms", nowMs + REFRESH_TTL_MS)
            put("ip_address", ip); put("user_agent", ua?.take(255)); put("created_at", nowIso())
        }
        writableDatabase.insertOrThrow("sessions", null, v)
        return IssuedTokens(access, refresh, (ACCESS_TTL_MS / 1000).toInt(), sessionId)
    }

    @Synchronized
    fun sessionByAccess(rawAccess: String): SessionRow? {
        readableDatabase.query(
            "sessions", null, "access_hash=?", arrayOf(hashToken(rawAccess)), null, null, null,
        ).use { c ->
            if (!c.moveToFirst()) return null
            if (c.str("revoked_at") != null) return null
            if (c.long("access_expires_ms") <= System.currentTimeMillis()) return null
            return SessionRow(
                id = c.str("id")!!, userId = c.str("user_id")!!, deviceId = c.str("device_id")!!,
                ipAddress = c.str("ip_address"), userAgent = c.str("user_agent"),
                createdAt = c.str("created_at")!!, refreshExpiresMs = c.long("refresh_expires_ms"),
                revokedAt = c.str("revoked_at"),
            )
        }
    }

    @Synchronized
    fun sessionByRefresh(rawRefresh: String): SessionRow? {
        readableDatabase.query(
            "sessions", null, "refresh_hash=?", arrayOf(hashToken(rawRefresh)), null, null, null,
        ).use { c ->
            if (!c.moveToFirst()) return null
            return SessionRow(
                id = c.str("id")!!, userId = c.str("user_id")!!, deviceId = c.str("device_id")!!,
                ipAddress = c.str("ip_address"), userAgent = c.str("user_agent"),
                createdAt = c.str("created_at")!!, refreshExpiresMs = c.long("refresh_expires_ms"),
                revokedAt = c.str("revoked_at"),
            )
        }
    }

    @Synchronized
    fun revokeSession(sessionId: String) {
        val v = ContentValues().apply { put("revoked_at", nowIso()) }
        writableDatabase.update("sessions", v, "id=?", arrayOf(sessionId))
    }

    @Synchronized
    fun listSessions(userId: String): List<SessionRow> {
        val out = mutableListOf<SessionRow>()
        readableDatabase.query("sessions", null, "user_id=?", arrayOf(userId), null, null, "created_at DESC", "50").use { c ->
            while (c.moveToNext()) {
                out += SessionRow(
                    id = c.str("id")!!, userId = c.str("user_id")!!, deviceId = c.str("device_id")!!,
                    ipAddress = c.str("ip_address"), userAgent = c.str("user_agent"),
                    createdAt = c.str("created_at")!!, refreshExpiresMs = c.long("refresh_expires_ms"),
                    revokedAt = c.str("revoked_at"),
                )
            }
        }
        return out
    }

    // ---------- folders / files ----------

    @Synchronized
    fun insertFolder(ownerId: String, parentId: String?, name: String, storageRoot: String = "internal"): FolderRow {
        val now = nowIso(); val id = newId()
        val v = ContentValues().apply {
            put("id", id); put("owner_id", ownerId); put("parent_id", parentId); put("name", name)
            put("storage_root", storageRoot); put("created_at", now); put("updated_at", now)
        }
        writableDatabase.insertOrThrow("folders", null, v)
        return folderById(id)!!
    }

    @Synchronized
    fun folderById(id: String): FolderRow? {
        readableDatabase.query("folders", null, "id=?", arrayOf(id), null, null, null).use { c ->
            if (!c.moveToFirst()) return null
            return FolderRow(
                id = c.str("id")!!, ownerId = c.str("owner_id")!!, parentId = c.str("parent_id"),
                name = c.str("name")!!, storageRoot = c.str("storage_root")!!,
                isSharedRoot = c.bool("is_shared_root"), isTrashed = c.bool("is_trashed"),
                createdAt = c.str("created_at")!!, updatedAt = c.str("updated_at")!!,
            )
        }
    }

    @Synchronized
    fun listFolders(ownerId: String?, parentId: String?, includeTrashed: Boolean = false): List<FolderRow> {
        val out = mutableListOf<FolderRow>()
        val clauses = mutableListOf<String>(); val args = mutableListOf<String>()
        if (ownerId != null) { clauses += "owner_id=?"; args += ownerId }
        if (!includeTrashed) clauses += "is_trashed=0"
        if (parentId == null) clauses += "parent_id IS NULL" else { clauses += "parent_id=?"; args += parentId }
        val where = clauses.joinToString(" AND ")
        writableDatabase.query("folders", null, where, args.toTypedArray(), null, null, "name COLLATE NOCASE ASC").use { c ->
            while (c.moveToNext()) {
                out += FolderRow(
                    id = c.str("id")!!, ownerId = c.str("owner_id")!!, parentId = c.str("parent_id"),
                    name = c.str("name")!!, storageRoot = c.str("storage_root")!!,
                    isSharedRoot = c.bool("is_shared_root"), isTrashed = c.bool("is_trashed"),
                    createdAt = c.str("created_at")!!, updatedAt = c.str("updated_at")!!,
                )
            }
        }
        return out
    }

    @Synchronized
    fun updateFolder(id: String, name: String?, parentId: String?, parentProvided: Boolean): FolderRow? {
        val v = ContentValues().apply {
            put("updated_at", nowIso())
            name?.let { put("name", it) }
            if (parentProvided) put("parent_id", parentId)
        }
        writableDatabase.update("folders", v, "id=?", arrayOf(id))
        return folderById(id)
    }

    @Synchronized
    fun trashFolder(id: String) {
        val v = ContentValues().apply { put("is_trashed", 1); put("updated_at", nowIso()) }
        writableDatabase.update("folders", v, "id=?", arrayOf(id))
    }

    @Synchronized
    fun insertFile(
        ownerId: String, folderId: String?, name: String, relPath: String, size: Long,
        mime: String, sha: String,
    ): FileRow {
        val now = nowIso(); val id = newId()
        val v = ContentValues().apply {
            put("id", id); put("owner_id", ownerId); put("folder_id", folderId); put("name", name)
            put("rel_path", relPath); put("size_bytes", size); put("mime_type", mime); put("sha256", sha)
            put("created_at", now); put("updated_at", now)
        }
        writableDatabase.insertOrThrow("files", null, v)
        return fileById(id)!!
    }

    @Synchronized
    fun fileById(id: String): FileRow? {
        readableDatabase.query("files", null, "id=?", arrayOf(id), null, null, null).use { c ->
            if (!c.moveToFirst()) return null
            return FileRow(
                id = c.str("id")!!, ownerId = c.str("owner_id")!!, folderId = c.str("folder_id"),
                name = c.str("name")!!, storageRoot = c.str("storage_root")!!, relPath = c.str("rel_path")!!,
                sizeBytes = c.long("size_bytes"), mimeType = c.str("mime_type")!!, sha256 = c.str("sha256")!!,
                isStarred = c.bool("is_starred"), isTrashed = c.bool("is_trashed"),
                createdAt = c.str("created_at")!!, updatedAt = c.str("updated_at")!!, lastAccessedAt = c.str("last_accessed_at"),
            )
        }
    }

    private fun fileFrom(c: Cursor): FileRow = FileRow(
        id = c.str("id")!!, ownerId = c.str("owner_id")!!, folderId = c.str("folder_id"),
        name = c.str("name")!!, storageRoot = c.str("storage_root")!!, relPath = c.str("rel_path")!!,
        sizeBytes = c.long("size_bytes"), mimeType = c.str("mime_type")!!, sha256 = c.str("sha256")!!,
        isStarred = c.bool("is_starred"), isTrashed = c.bool("is_trashed"),
        createdAt = c.str("created_at")!!, updatedAt = c.str("updated_at")!!, lastAccessedAt = c.str("last_accessed_at"),
    )

    @Synchronized
    fun listFilesInFolder(ownerId: String?, folderId: String?, sharedFileIds: List<String> = emptyList()): List<FileRow> {
        val out = mutableListOf<FileRow>()
        val clauses = mutableListOf<String>("is_trashed=0"); val args = mutableListOf<String>()
        if (folderId == null) clauses += "folder_id IS NULL" else { clauses += "folder_id=?"; args += folderId }
        if (ownerId != null) { clauses += "owner_id=?"; args += ownerId }
        writableDatabase.query("files", null, clauses.joinToString(" AND "), args.toTypedArray(), null, null, "name COLLATE NOCASE ASC").use { c ->
            while (c.moveToNext()) out += fileFrom(c)
        }
        if (sharedFileIds.isNotEmpty()) {
            sharedFileIds.forEach { fid ->
                fileById(fid)?.takeIf { !it.isTrashed && it.folderId == folderId }?.let { out += it }
            }
        }
        return out.distinctBy { it.id }
    }

    @Synchronized
    fun filesByOwner(ownerId: String, trashed: Boolean?, starred: Boolean?): List<FileRow> {
        val out = mutableListOf<FileRow>()
        val clauses = mutableListOf("owner_id=?"); val args = mutableListOf(ownerId)
        if (trashed != null) { clauses += "is_trashed=?"; args += if (trashed) "1" else "0" }
        if (starred == true) clauses += "is_starred=1"
        writableDatabase.query("files", null, clauses.joinToString(" AND "), args.toTypedArray(), null, null, "updated_at DESC").use { c ->
            while (c.moveToNext()) out += fileFrom(c)
        }
        return out
    }

    @Synchronized
    fun allFiles(limit: Int = 500): List<FileRow> {
        val out = mutableListOf<FileRow>()
        writableDatabase.query("files", null, "is_trashed=0", null, null, null, "updated_at DESC", limit.toString()).use { c ->
            while (c.moveToNext()) out += fileFrom(c)
        }
        return out
    }

    @Synchronized
    fun searchFiles(ownerId: String?, query: String): Pair<List<FolderRow>, List<FileRow>> {
        val like = "%$query%"
        val folders = mutableListOf<FolderRow>(); val files = mutableListOf<FileRow>()
        val fArgs = if (ownerId != null) arrayOf(like, ownerId) else arrayOf(like)
        val fWhere = "name LIKE ? COLLATE NOCASE AND is_trashed=0" + if (ownerId != null) " AND owner_id=?" else ""
        readableDatabase.query("folders", null, fWhere, fArgs, null, null, "name ASC").use { c ->
            while (c.moveToNext()) {
                folders += FolderRow(
                    id = c.str("id")!!, ownerId = c.str("owner_id")!!, parentId = c.str("parent_id"),
                    name = c.str("name")!!, storageRoot = c.str("storage_root")!!,
                    isSharedRoot = c.bool("is_shared_root"), isTrashed = c.bool("is_trashed"),
                    createdAt = c.str("created_at")!!, updatedAt = c.str("updated_at")!!,
                )
            }
        }
        readableDatabase.query("files", null, fWhere.replace("is_trashed", "is_trashed"), fArgs, null, null, "name ASC").use { c ->
            while (c.moveToNext()) files += fileFrom(c)
        }
        return folders to files
    }

    @Synchronized
    fun updateFile(id: String, name: String?, folderId: String?, folderProvided: Boolean, starred: Boolean?): FileRow? {
        val v = ContentValues().apply {
            put("updated_at", nowIso())
            name?.let { put("name", it) }
            if (folderProvided) put("folder_id", folderId)
            starred?.let { put("is_starred", if (it) 1 else 0) }
        }
        writableDatabase.update("files", v, "id=?", arrayOf(id))
        return fileById(id)
    }

    @Synchronized
    fun setFileTrashed(id: String, trashed: Boolean) {
        val v = ContentValues().apply { put("is_trashed", if (trashed) 1 else 0); put("updated_at", nowIso()) }
        writableDatabase.update("files", v, "id=?", arrayOf(id))
    }

    @Synchronized
    fun touchFileAccessed(id: String) {
        val v = ContentValues().apply { put("last_accessed_at", nowIso()) }
        writableDatabase.update("files", v, "id=?", arrayOf(id))
    }

    @Synchronized
    fun deleteFileRow(id: String) {
        writableDatabase.delete("files", "id=?", arrayOf(id))
    }

    @Synchronized
    fun nameExistsInFolder(ownerId: String, folderId: String?, name: String, excludeFileId: String? = null): Boolean {
        val clauses = mutableListOf("owner_id=?", "name=? COLLATE NOCASE", "is_trashed=0")
        val args = mutableListOf(ownerId, name)
        if (folderId == null) clauses += "folder_id IS NULL" else { clauses += "folder_id=?"; args += folderId }
        if (excludeFileId != null) { clauses += "id<>?"; args += excludeFileId }
        readableDatabase.query("files", arrayOf("id"), clauses.joinToString(" AND "), args.toTypedArray(), null, null, null).use { c ->
            return c.moveToFirst()
        }
    }

    @Synchronized
    fun folderNameExists(ownerId: String, parentId: String?, name: String): Boolean {
        val clauses = mutableListOf("owner_id=?", "name=? COLLATE NOCASE", "is_trashed=0")
        val args = mutableListOf(ownerId, name)
        if (parentId == null) clauses += "parent_id IS NULL" else { clauses += "parent_id=?"; args += parentId }
        readableDatabase.query("folders", arrayOf("id"), clauses.joinToString(" AND "), args.toTypedArray(), null, null, null).use { c ->
            return c.moveToFirst()
        }
    }

    fun uniqueFileName(ownerId: String, folderId: String?, rawName: String): String {
        var candidate = sanitizeFilename(rawName)
        if (!nameExistsInFolder(ownerId, folderId, candidate)) return candidate
        val dot = candidate.lastIndexOf('.')
        val stem = if (dot > 0) candidate.substring(0, dot) else candidate
        val ext = if (dot > 0) candidate.substring(dot) else ""
        var i = 1
        while (true) {
            candidate = "$stem ($i)$ext"
            if (!nameExistsInFolder(ownerId, folderId, candidate)) return candidate
            i++
        }
    }

    // ---------- shares ----------

    @Synchronized
    fun insertShare(itemType: String, itemId: String, itemName: String, ownerId: String, withUserId: String, permission: String): ShareRow {
        val now = nowIso(); val id = newId()
        val v = ContentValues().apply {
            put("id", id); put("item_type", itemType); put("item_id", itemId); put("item_name", itemName)
            put("owner_id", ownerId); put("shared_with_user_id", withUserId); put("permission", permission)
            put("created_at", now)
        }
        writableDatabase.insertOrThrow("shares", null, v)
        return sharesById(id)!!
    }

    @Synchronized
    fun sharesById(id: String): ShareRow? {
        readableDatabase.query("shares", null, "id=?", arrayOf(id), null, null, null).use { c ->
            if (!c.moveToFirst()) return null
            return ShareRow(
                id = c.str("id")!!, itemType = c.str("item_type")!!, itemId = c.str("item_id")!!,
                itemName = c.str("item_name")!!, ownerId = c.str("owner_id")!!,
                sharedWithUserId = c.str("shared_with_user_id"), permission = c.str("permission")!!,
                expiresAt = c.str("expires_at"), createdAt = c.str("created_at")!!,
            )
        }
    }

    @Synchronized
    fun listShares(where: String, args: Array<String>): List<ShareRow> {
        val out = mutableListOf<ShareRow>()
        readableDatabase.query("shares", null, where, args, null, null, "created_at DESC").use { c ->
            while (c.moveToNext()) {
                out += ShareRow(
                    id = c.str("id")!!, itemType = c.str("item_type")!!, itemId = c.str("item_id")!!,
                    itemName = c.str("item_name")!!, ownerId = c.str("owner_id")!!,
                    sharedWithUserId = c.str("shared_with_user_id"), permission = c.str("permission")!!,
                    expiresAt = c.str("expires_at"), createdAt = c.str("created_at")!!,
                )
            }
        }
        return out
    }

    @Synchronized
    fun deleteShare(id: String): Boolean = writableDatabase.delete("shares", "id=?", arrayOf(id)) > 0

    @Synchronized
    fun sharePermissionFor(userId: String, itemType: String, itemId: String): String? {
        readableDatabase.query(
            "shares", arrayOf("permission"), "shared_with_user_id=? AND item_type=? AND item_id=?",
            arrayOf(userId, itemType, itemId), null, null, null,
        ).use { c -> return if (c.moveToFirst()) c.str("permission") else null }
    }

    // ---------- audit / settings / qr / transfers ----------

    @Synchronized
    fun logAudit(userId: String?, deviceId: String?, action: String, targetType: String?, targetId: String?, status: String = "success", detail: String?, ip: String?) {
        val v = ContentValues().apply {
            put("id", newId()); put("user_id", userId); put("device_id", deviceId); put("action", action)
            put("target_type", targetType); put("target_id", targetId); put("status", status)
            put("detail", detail); put("ip_address", ip); put("created_at", nowIso())
        }
        runCatching { writableDatabase.insert("audit_logs", null, v) }
    }

    @Synchronized
    fun listAudit(limit: Int = 100): List<AuditRow> {
        val out = mutableListOf<AuditRow>()
        readableDatabase.query("audit_logs", null, null, null, null, null, "created_at DESC", limit.toString()).use { c ->
            while (c.moveToNext()) {
                out += AuditRow(
                    id = c.str("id")!!, userId = c.str("user_id"), deviceId = c.str("device_id"),
                    action = c.str("action")!!, targetType = c.str("target_type"), targetId = c.str("target_id"),
                    status = c.str("status")!!, detail = c.str("detail"), ipAddress = c.str("ip_address"),
                    createdAt = c.str("created_at")!!,
                )
            }
        }
        return out
    }

    @Synchronized
    fun getSetting(key: String, default: String = ""): String {
        readableDatabase.query("settings", arrayOf("value"), "key=?", arrayOf(key), null, null, null).use { c ->
            return if (c.moveToFirst()) c.str("value") ?: default else default
        }
    }

    @Synchronized
    fun setSetting(key: String, value: String) {
        val v = ContentValues().apply { put("key", key); put("value", value); put("updated_at", nowIso()) }
        writableDatabase.insertWithOnConflict("settings", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun listSettings(): List<Triple<String, String, String>> {
        val out = mutableListOf<Triple<String, String, String>>()
        readableDatabase.query("settings", null, null, null, null, null, "key ASC").use { c ->
            while (c.moveToNext()) out += Triple(c.str("key")!!, c.str("value")!!, c.str("updated_at")!!)
        }
        return out
    }

    @Synchronized
    fun createQrCode(userId: String, createdBy: String): Pair<String, Long> {
        val raw = generateToken()
        val expires = System.currentTimeMillis() + QR_TTL_MS
        val v = ContentValues().apply {
            put("code_hash", hashToken(raw)); put("user_id", userId); put("created_by", createdBy)
            put("expires_ms", expires); put("used", 0)
        }
        writableDatabase.insertOrThrow("qr_codes", null, v)
        return raw to expires
    }

    /** Returns target user id if valid (single-use), else null. */
    @Synchronized
    fun redeemQrCode(rawCode: String): String? {
        val db = writableDatabase
        db.query("qr_codes", null, "code_hash=?", arrayOf(hashToken(rawCode)), null, null, null).use { c ->
            if (!c.moveToFirst()) return null
            if (c.int("used") != 0) return null
            if (c.long("expires_ms") <= System.currentTimeMillis()) return null
            val userId = c.str("user_id")!!
            val v = ContentValues().apply { put("used", 1) }
            db.update("qr_codes", v, "code_hash=?", arrayOf(hashToken(rawCode)))
            return userId
        }
    }

    @Synchronized
    fun insertTransfer(
        userId: String, folderId: String?, filename: String, totalBytes: Long, chunkSize: Long,
        tmpPath: String?, mime: String?, shaExpected: String?,
    ): TransferRow {
        val now = nowIso(); val id = newId()
        val v = ContentValues().apply {
            put("id", id); put("user_id", userId); put("folder_id", folderId); put("direction", "upload")
            put("filename", filename); put("total_bytes", totalBytes); put("chunk_size", chunkSize)
            put("status", "in_progress"); put("tmp_path", tmpPath); put("mime_type", mime)
            put("sha256_expected", shaExpected); put("created_at", now); put("updated_at", now)
        }
        writableDatabase.insertOrThrow("transfers", null, v)
        return transferById(id)!!
    }

    @Synchronized
    fun transferById(id: String): TransferRow? {
        readableDatabase.query("transfers", null, "id=?", arrayOf(id), null, null, null).use { c ->
            if (!c.moveToFirst()) return null
            return TransferRow(
                id = c.str("id")!!, userId = c.str("user_id")!!, folderId = c.str("folder_id"),
                fileId = c.str("file_id"), direction = c.str("direction")!!, filename = c.str("filename")!!,
                totalBytes = c.long("total_bytes"), chunkSize = c.long("chunk_size"), status = c.str("status")!!,
                errorMessage = c.str("error_message"), tmpPath = c.str("tmp_path"), mimeType = c.str("mime_type"),
                sha256Expected = c.str("sha256_expected"), createdAt = c.str("created_at")!!, updatedAt = c.str("updated_at")!!,
            )
        }
    }

    @Synchronized
    fun updateTransfer(id: String, status: String?, fileId: String?, error: String?) {
        val v = ContentValues().apply {
            put("updated_at", nowIso())
            status?.let { put("status", it) }
            fileId?.let { put("file_id", it) }
            put("error_message", error)
        }
        writableDatabase.update("transfers", v, "id=?", arrayOf(id))
    }

    @Synchronized
    fun listTransfers(userId: String): List<TransferRow> {
        val out = mutableListOf<TransferRow>()
        readableDatabase.query("transfers", null, "user_id=?", arrayOf(userId), null, null, "created_at DESC", "50").use { c ->
            while (c.moveToNext()) {
                out += TransferRow(
                    id = c.str("id")!!, userId = c.str("user_id")!!, folderId = c.str("folder_id"),
                    fileId = c.str("file_id"), direction = c.str("direction")!!, filename = c.str("filename")!!,
                    totalBytes = c.long("total_bytes"), chunkSize = c.long("chunk_size"), status = c.str("status")!!,
                    errorMessage = c.str("error_message"), tmpPath = c.str("tmp_path"), mimeType = c.str("mime_type"),
                    sha256Expected = c.str("sha256_expected"), createdAt = c.str("created_at")!!, updatedAt = c.str("updated_at")!!,
                )
            }
        }
        return out
    }

    // ---------- local recovery & factory reset (server device only) ----------
    //
    // These run IN-PROCESS inside the Agent app on the server phone (or via
    // a loopback-only HTTP route) — physical possession of the server phone
    // is the credential. They are deliberately NOT reachable from the LAN:
    // a remote client must never be able to reset the owner password or
    // wipe the server. Passwords are stored as PBKDF2 hashes, so recovery
    // always means choosing a NEW password; usernames can be listed with
    // [listUsers] to recover a forgotten one.

    /**
     * Reset the password (and optionally username) of any account — owner,
     * admin or regular client user. Unlocks and re-activates the account
     * and revokes all of its sessions. Returns the updated user, or null
     * when no account has [username]. Throws IllegalArgumentException when
     * [newUsername] already belongs to another account.
     */
    @Synchronized
    fun resetCredentialsLocal(
        username: String,
        newUsername: String?,
        newPassword: String,
        source: String = "Agent app on server phone",
    ): UserRow? {
        val user = userByUsername(username.trim()) ?: return null
        val cleanNew = newUsername?.trim()?.takeIf { it.isNotBlank() }
        if (cleanNew != null && !cleanNew.equals(user.username, ignoreCase = true)) {
            val clash = userByUsername(cleanNew)
            if (clash != null && clash.id != user.id) {
                throw IllegalArgumentException("New username already exists")
            }
        }
        val updated = updateUser(user.id, null, null, true, null, newPassword, cleanNew)
            ?: return null
        // updateUser already clears failed_attempts/lockout on password
        // change; also drop the embedded server's __fail_ counter.
        setSetting("__fail_${user.id}", "0")
        listSessions(user.id).filter { it.revokedAt == null }.forEach { revokeSession(it.id) }
        logAudit(
            user.id, null, "auth.recovery_reset", "user", user.id,
            detail = "Credentials reset locally ($source); username now '${updated.username}'",
            ip = null,
        )
        return updated
    }

    /** Delete every child of [dir] (best effort); the directory itself stays. */
    private fun wipeDirContents(dir: File) {
        dir.listFiles()?.forEach { child ->
            runCatching {
                if (child.isDirectory) child.deleteRecursively() else child.delete()
            }
        }
    }

    /**
     * Remove all PocketNode-owned files from disk in every root this store
     * may use (visible `/sdcard/PocketNode`, app-files fallback): category
     * folders, trash, temp uploads, backups and per-user internal areas.
     * Nothing outside those PocketNode directories is touched.
     */
    fun wipePhysicalPocketNodeData() {
        val roots = listOf(storageRoot, appStorageRoot, visibleRoot)
            .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
        for (root in roots) {
            StorageCategories.ALL.forEach { wipeDirContents(File(root, it)) }
            wipeDirContents(File(root, ".pocketnode/trash"))
            wipeDirContents(File(root, ".pocketnode/tmp"))
            wipeDirContents(File(root, ".pocketnode/backups"))
            wipeDirContents(File(root, ".pocketnode/users"))
        }
        ensureCategoryDirs(appContext)
        tmpDir.mkdirs(); trashDir.mkdirs(); backupsDir.mkdirs()
    }

    /**
     * Factory reset: erase ALL data (every user/device/session/file/folder/
     * share/transfer/setting/audit row and every stored file) and create a
     * fresh owner (admin) server account. Returns the new owner row.
     * Callers must stop the embedded server first (the Agent ViewModel
     * does) so no request is in flight while the store is wiped.
     */
    @Synchronized
    fun factoryResetLocal(newUsername: String, displayName: String, newPassword: String): UserRow {
        val db = writableDatabase
        var newUser: UserRow? = null
        db.beginTransaction()
        try {
            for (table in listOf(
                "sessions", "qr_codes", "transfers", "shares", "files", "folders",
                "devices", "audit_logs", "settings", "users",
            )) {
                db.delete(table, null, null)
            }
            newUser = insertUser(
                newUsername.trim(),
                displayName.ifBlank { newUsername.trim() },
                null, newPassword, "owner", 0L,
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        wipePhysicalPocketNodeData()
        val owner = newUser!!
        logAudit(
            owner.id, null, "auth.bootstrap", "user", owner.id,
            detail = "Fresh owner created by factory reset (embedded server)", ip = null,
        )
        logAudit(
            owner.id, null, "admin.factory_reset", "user", owner.id,
            detail = "All data wiped; fresh owner '${owner.username}' created locally in Agent app",
            ip = null,
        )
        return owner
    }

    @Synchronized
    fun storageVolumes(): List<Triple<String, Long, Long>> {
        // (label, total, free) for internal storage root volume.
        val root = storageRoot
        val stat = runCatching {
            val total = root.totalSpace; val free = root.usableSpace
            Triple("Internal Storage", total, free)
        }.getOrDefault(Triple("Internal Storage", 0L, 0L))
        return listOf(stat)
    }
}
