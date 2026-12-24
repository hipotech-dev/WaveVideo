package com.hipotech.wavevideo.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "media", indices = [Index("uri", unique = true), Index("name"), Index("folder"), Index("source")])
data class MediaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    val source: String,
    val name: String,
    val folder: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val frameRate: Float?,
    val videoCodec: String?,
    val audioCodec: String?,
    val audioTracks: Int?,
    val subtitleTracks: Int?,
    val thumbnailPath: String?,
    val dateAdded: Long,
    val lastModified: Long,
    val available: Boolean,
)

@Entity(
    tableName = "favorites",
    foreignKeys = [ForeignKey(entity = MediaEntity::class, parentColumns = ["id"], childColumns = ["mediaId"], onDelete = ForeignKey.CASCADE)],
)
data class FavoriteEntity(@PrimaryKey val mediaId: Long, val addedAt: Long)

@Entity(
    tableName = "history",
    foreignKeys = [ForeignKey(entity = MediaEntity::class, parentColumns = ["id"], childColumns = ["mediaId"], onDelete = ForeignKey.CASCADE)],
)
data class PlaybackHistoryEntity(
    @PrimaryKey val mediaId: Long,
    val positionMs: Long,
    val lastPlayed: Long,
    val playCount: Int,
    val completed: Boolean,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    val lastMediaId: Long? = null,
)

@Entity(
    tableName = "playlist_items",
    primaryKeys = ["playlistId", "mediaId"],
    foreignKeys = [
        ForeignKey(entity = PlaylistEntity::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = MediaEntity::class, parentColumns = ["id"], childColumns = ["mediaId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("mediaId")],
)
data class PlaylistItemEntity(val playlistId: Long, val mediaId: Long, val position: Int)

/** kind is "saf" (a folder the user added) or "excluded" (a library folder to hide). */
@Entity(tableName = "folders", primaryKeys = ["kind", "value"])
data class FolderEntity(val kind: String, val value: String, val label: String)

@Entity(tableName = "scan_history")
data class ScanHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    val finishedAt: Long,
    val discovered: Int,
    val indexed: Int,
    val skipped: Int,
    val errors: Int,
    val cancelled: Boolean,
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(@PrimaryKey val query: String, val usedAt: Long)

data class VideoRow(
    @Embedded val media: MediaEntity,
    val favorite: Boolean,
    val positionMs: Long,
    val lastPlayed: Long?,
    val playCount: Int,
    val completed: Boolean,
)

data class PlaylistRow(val id: Long, val name: String, val lastMediaId: Long?, val count: Int, val durationMs: Long)

data class PlaylistName(val mediaId: Long, val name: String)

private const val VIDEO_SELECT = """
    SELECT m.*, f.mediaId IS NOT NULL AS favorite, IFNULL(h.positionMs, 0) AS positionMs,
    h.lastPlayed AS lastPlayed, IFNULL(h.playCount, 0) AS playCount, IFNULL(h.completed, 0) AS completed
    FROM media m LEFT JOIN favorites f ON f.mediaId = m.id LEFT JOIN history h ON h.mediaId = m.id
"""

@Dao
interface MediaDao {
    @Query("$VIDEO_SELECT ORDER BY m.name COLLATE NOCASE")
    fun observeAll(): Flow<List<VideoRow>>

    @Query("SELECT * FROM media")
    suspend fun all(): List<MediaEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(media: MediaEntity): Long

    // Update, never REPLACE: REPLACE deletes the row and would cascade away favorites and playlists.
    @Update
    suspend fun update(media: MediaEntity)

    @Query("UPDATE media SET available = :available WHERE id IN (:ids)")
    suspend fun setAvailable(ids: List<Long>, available: Boolean)

    @Query("UPDATE media SET thumbnailPath = NULL")
    suspend fun clearThumbnails()

    @Query("DELETE FROM media WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE mediaId = :id")
    suspend fun removeFavorite(id: Long)

    @Query("SELECT * FROM history WHERE mediaId = :id")
    suspend fun history(id: Long): PlaybackHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putHistory(history: PlaybackHistoryEntity)

    @Query("DELETE FROM history")
    suspend fun clearHistory()
}

@Dao
interface PlaylistDao {
    @Query(
        """SELECT p.id, p.name, p.lastMediaId, COUNT(i.mediaId) AS count, IFNULL(SUM(m.durationMs), 0) AS durationMs
        FROM playlists p LEFT JOIN playlist_items i ON i.playlistId = p.id LEFT JOIN media m ON m.id = i.mediaId
        GROUP BY p.id ORDER BY p.name COLLATE NOCASE""",
    )
    fun observe(): Flow<List<PlaylistRow>>

    @Query("SELECT mediaId FROM playlist_items WHERE playlistId = :id ORDER BY position")
    fun observeItems(id: Long): Flow<List<Long>>

    @Query("SELECT i.mediaId, p.name FROM playlist_items i JOIN playlists p ON p.id = i.playlistId")
    fun observeNames(): Flow<List<PlaylistName>>

    @Insert
    suspend fun create(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE playlists SET lastMediaId = :mediaId WHERE id = :id")
    suspend fun setLast(id: Long, mediaId: Long)

    @Query("SELECT IFNULL(MAX(position), -1) + 1 FROM playlist_items WHERE playlistId = :id")
    suspend fun nextPosition(id: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addItem(item: PlaylistItemEntity)

    @Query("DELETE FROM playlist_items WHERE playlistId = :id AND mediaId = :mediaId")
    suspend fun removeItem(id: Long, mediaId: Long)

    @Query("UPDATE playlist_items SET position = :position WHERE playlistId = :id AND mediaId = :mediaId")
    suspend fun setPosition(id: Long, mediaId: Long, position: Int)

    @Transaction
    suspend fun reorder(id: Long, orderedMediaIds: List<Long>) {
        orderedMediaIds.forEachIndexed { index, mediaId -> setPosition(id, mediaId, index) }
    }

    @Transaction
    suspend fun append(id: Long, mediaId: Long) {
        addItem(PlaylistItemEntity(id, mediaId, nextPosition(id)))
    }
}

@Dao
interface LibraryMetaDao {
    @Query("SELECT * FROM folders ORDER BY label")
    fun observeFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE kind = :kind")
    suspend fun folders(kind: String): List<FolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFolder(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE kind = :kind AND value = :value")
    suspend fun removeFolder(kind: String, value: String)

    @Insert
    suspend fun addScan(scan: ScanHistoryEntity)

    @Query("SELECT * FROM scan_history ORDER BY id DESC LIMIT 1")
    fun observeLastScan(): Flow<ScanHistoryEntity?>

    @Query("SELECT query FROM search_history ORDER BY usedAt DESC LIMIT 8")
    fun observeSearches(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addSearch(search: SearchHistoryEntity)

    @Query("DELETE FROM search_history")
    suspend fun clearSearches()
}

@Database(
    entities = [
        MediaEntity::class, FavoriteEntity::class, PlaybackHistoryEntity::class, PlaylistEntity::class,
        PlaylistItemEntity::class, FolderEntity::class, ScanHistoryEntity::class, SearchHistoryEntity::class,
    ],
    version = 1,
)
abstract class WaveDatabase : RoomDatabase() {
    abstract fun media(): MediaDao
    abstract fun playlists(): PlaylistDao
    abstract fun meta(): LibraryMetaDao
}
