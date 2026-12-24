package com.hipotech.wavevideo.data

import com.hipotech.wavevideo.model.PlaybackRules
import com.hipotech.wavevideo.model.Playlist
import com.hipotech.wavevideo.model.Video
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

interface LibraryRepository {
    val videos: Flow<List<Video>>
    val playlists: Flow<List<Playlist>>
    val playlistNames: Flow<Map<Long, List<String>>>
    val folders: Flow<List<FolderEntity>>
    val searches: Flow<List<String>>
    val lastScan: Flow<ScanHistoryEntity?>

    fun playlistItems(id: Long): Flow<List<Long>>
    suspend fun setFavorite(id: Long, favorite: Boolean)
    suspend fun saveProgress(id: Long, positionMs: Long, durationMs: Long)
    suspend fun markPlayStarted(id: Long)
    suspend fun clearHistory()
    suspend fun createPlaylist(name: String): Long
    suspend fun renamePlaylist(id: Long, name: String)
    suspend fun deletePlaylist(id: Long)
    suspend fun addToPlaylist(playlistId: Long, mediaId: Long)
    suspend fun removeFromPlaylist(playlistId: Long, mediaId: Long)
    suspend fun reorderPlaylist(playlistId: Long, mediaIds: List<Long>)
    suspend fun setPlaylistLast(playlistId: Long, mediaId: Long)
    suspend fun addFolder(kind: String, value: String, label: String)
    suspend fun removeFolder(kind: String, value: String)
    suspend fun addSearch(query: String)
    suspend fun clearSearches()
    suspend fun forget(mediaId: Long)
}

@Singleton
class RoomLibraryRepository @Inject constructor(private val db: WaveDatabase) : LibraryRepository {
    private val media get() = db.media()
    private val lists get() = db.playlists()
    private val meta get() = db.meta()

    override val folders = meta.observeFolders()
    override val searches = meta.observeSearches()
    override val lastScan = meta.observeLastScan()

    override val videos: Flow<List<Video>> = combine(media.observeAll(), folders) { rows, folders ->
        val excluded = folders.filter { it.kind == "excluded" }.map { it.value }
        rows.filterNot { row -> excluded.any { row.media.folder == it || row.media.folder.startsWith("$it/") } }
            .map { it.toVideo() }
    }

    override val playlists: Flow<List<Playlist>> = lists.observe().map { rows ->
        rows.map { Playlist(it.id, it.name, it.count, it.durationMs, it.lastMediaId) }
    }

    override val playlistNames = lists.observeNames().map { rows -> rows.groupBy({ it.mediaId }, { it.name }) }

    override fun playlistItems(id: Long) = lists.observeItems(id)

    override suspend fun setFavorite(id: Long, favorite: Boolean) {
        if (favorite) media.addFavorite(FavoriteEntity(id, System.currentTimeMillis())) else media.removeFavorite(id)
    }

    override suspend fun markPlayStarted(id: Long) {
        val old = media.history(id)
        media.putHistory(
            PlaybackHistoryEntity(id, old?.positionMs ?: 0, System.currentTimeMillis(), (old?.playCount ?: 0) + 1, old?.completed ?: false),
        )
    }

    override suspend fun saveProgress(id: Long, positionMs: Long, durationMs: Long) {
        val old = media.history(id)
        media.putHistory(
            PlaybackHistoryEntity(
                mediaId = id,
                positionMs = PlaybackRules.storedPosition(positionMs, durationMs),
                lastPlayed = System.currentTimeMillis(),
                playCount = old?.playCount ?: 1,
                completed = PlaybackRules.isCompleted(positionMs, durationMs) || (old?.completed == true && positionMs < PlaybackRules.MIN_RESUME_MS),
            ),
        )
    }

    override suspend fun clearHistory() = media.clearHistory()
    override suspend fun createPlaylist(name: String) =
        lists.create(PlaylistEntity(name = name.trim(), createdAt = System.currentTimeMillis()))
    override suspend fun renamePlaylist(id: Long, name: String) = lists.rename(id, name.trim())
    override suspend fun deletePlaylist(id: Long) = lists.delete(id)
    override suspend fun addToPlaylist(playlistId: Long, mediaId: Long) = lists.append(playlistId, mediaId)
    override suspend fun removeFromPlaylist(playlistId: Long, mediaId: Long) = lists.removeItem(playlistId, mediaId)
    override suspend fun reorderPlaylist(playlistId: Long, mediaIds: List<Long>) = lists.reorder(playlistId, mediaIds)
    override suspend fun setPlaylistLast(playlistId: Long, mediaId: Long) = lists.setLast(playlistId, mediaId)
    override suspend fun addFolder(kind: String, value: String, label: String) = meta.addFolder(FolderEntity(kind, value, label))
    override suspend fun removeFolder(kind: String, value: String) = meta.removeFolder(kind, value)

    override suspend fun addSearch(query: String) {
        if (query.isNotBlank()) meta.addSearch(SearchHistoryEntity(query.trim(), System.currentTimeMillis()))
    }

    override suspend fun clearSearches() = meta.clearSearches()
    override suspend fun forget(mediaId: Long) = media.delete(mediaId)

    private fun VideoRow.toVideo() = with(media) {
        Video(
            id, uri, name, folder, mimeType, sizeBytes, durationMs, width, height, frameRate, videoCodec, audioCodec,
            audioTracks, subtitleTracks, thumbnailPath, dateAdded, lastModified, available, favorite, positionMs,
            lastPlayed, playCount, completed,
        )
    }
}
