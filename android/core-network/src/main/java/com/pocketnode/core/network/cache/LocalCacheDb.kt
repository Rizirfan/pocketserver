package com.pocketnode.core.network.cache

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "cached_files")
data class CachedFileEntity(
    @PrimaryKey val id: String,
    val folderId: String?,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val sha256: String,
    val isStarred: Boolean,
    val updatedAt: String,
    val localPreviewPath: String? = null,
)

@Entity(tableName = "local_transfers")
data class LocalTransferEntity(
    @PrimaryKey val localId: String,
    val serverTransferId: String?,
    val direction: String, // "upload" | "download"
    val filename: String,
    val uriString: String,
    val folderId: String?,
    val totalBytes: Long,
    val transferredBytes: Long,
    val status: String, // "queued" | "in_progress" | "paused" | "completed" | "failed"
    val errorMessage: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Dao
interface CachedFileDao {
    @Query("SELECT * FROM cached_files WHERE (:folderId IS NULL AND folderId IS NULL) OR folderId = :folderId ORDER BY name ASC")
    suspend fun listInFolder(folderId: String?): List<CachedFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<CachedFileEntity>)

    @Query("DELETE FROM cached_files")
    suspend fun clearAll()
}

@Dao
interface LocalTransferDao {
    @Query("SELECT * FROM local_transfers ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<LocalTransferEntity>>

    @Query("SELECT * FROM local_transfers WHERE status IN ('queued', 'in_progress', 'paused') ORDER BY updatedAtMs ASC")
    suspend fun pendingOrPaused(): List<LocalTransferEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: LocalTransferEntity)

    @Query("DELETE FROM local_transfers WHERE localId = :localId")
    suspend fun deleteById(localId: String)

    @Query("DELETE FROM local_transfers WHERE status = 'completed'")
    suspend fun clearCompleted()
}

@Database(
    entities = [CachedFileEntity::class, LocalTransferEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class PocketNodeLocalDb : RoomDatabase() {
    abstract fun cachedFileDao(): CachedFileDao
    abstract fun localTransferDao(): LocalTransferDao

    companion object {
        @Volatile
        private var instance: PocketNodeLocalDb? = null

        fun get(context: Context): PocketNodeLocalDb {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PocketNodeLocalDb::class.java,
                    "pocketnode_local_cache.db",
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { instance = it }
            }
        }
    }
}
