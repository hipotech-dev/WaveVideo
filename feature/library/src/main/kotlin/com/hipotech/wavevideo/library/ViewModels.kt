package com.hipotech.wavevideo.library

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hipotech.wavevideo.data.AppSettings
import com.hipotech.wavevideo.data.DeleteOutcome
import com.hipotech.wavevideo.data.FileDeleter
import com.hipotech.wavevideo.data.LibraryRepository
import com.hipotech.wavevideo.data.MediaAccess
import com.hipotech.wavevideo.data.MediaScanner
import com.hipotech.wavevideo.data.SettingsRepository
import com.hipotech.wavevideo.data.mediaAccess
import com.hipotech.wavevideo.model.LibraryLogic
import com.hipotech.wavevideo.model.PlaybackRules
import com.hipotech.wavevideo.model.Video
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private fun <T> ViewModel.state(flow: Flow<T>, initial: T) =
    flow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val scanner: MediaScanner,
) : ViewModel() {
    /** null while the database is still loading. */
    val videos = state<List<Video>?>(repository.videos, null)
    val playlists = state(repository.playlists, emptyList())
    val settings = state(settingsRepository.settings, AppSettings())
    val scan = scanner.progress

    fun access(): MediaAccess = mediaAccess(context)
    fun rescan() {
        scanner.scan()
    }
    fun cancelScan() = scanner.cancel()

    fun update(change: (AppSettings) -> AppSettings) = viewModelScope.launch { settingsRepository.update(change) }
}

@HiltViewModel
class PlaylistsViewModel @Inject constructor(private val repository: LibraryRepository) : ViewModel() {
    val playlists = state(repository.playlists, emptyList())
    val videos = state(repository.videos, emptyList())

    fun items(id: Long) = repository.playlistItems(id)
    fun create(name: String, firstMediaId: Long? = null) = viewModelScope.launch {
        val id = repository.createPlaylist(name)
        if (firstMediaId != null) repository.addToPlaylist(id, firstMediaId)
    }
    fun rename(id: Long, name: String) = viewModelScope.launch { repository.renamePlaylist(id, name) }
    fun delete(id: Long) = viewModelScope.launch { repository.deletePlaylist(id) }
    fun add(playlistId: Long, mediaId: Long) = viewModelScope.launch { repository.addToPlaylist(playlistId, mediaId) }
    fun remove(playlistId: Long, mediaId: Long) = viewModelScope.launch { repository.removeFromPlaylist(playlistId, mediaId) }
    fun move(playlistId: Long, ids: List<Long>, from: Int, to: Int) = viewModelScope.launch {
        repository.reorderPlaylist(playlistId, PlaybackRules.move(ids, from, to))
    }
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(private val repository: LibraryRepository) : ViewModel() {
    private val text = MutableStateFlow("")
    val query = text.asStateFlow()
    val history = state(repository.searches, emptyList())
    val results = state(
        combine(text.debounce(250), repository.videos, repository.playlistNames) { q, videos, names ->
            LibraryLogic.search(videos, q, names)
        },
        emptyList(),
    )

    fun type(value: String) {
        text.value = value
    }
    /** Stores a search only once it led somewhere, keeping partial typing out of history. */
    fun remember() = viewModelScope.launch { repository.addSearch(text.value) }
    fun clearHistory() = viewModelScope.launch { repository.clearSearches() }
}

@HiltViewModel
class DetailsViewModel @Inject constructor(
    private val repository: LibraryRepository,
    private val deleter: FileDeleter,
) : ViewModel() {
    val videos = state<List<Video>?>(repository.videos, null)
    val playlists = state(repository.playlists, emptyList())

    fun favorite(video: Video) = viewModelScope.launch { repository.setFavorite(video.id, !video.favorite) }
    fun addToPlaylist(playlistId: Long, mediaId: Long) = viewModelScope.launch { repository.addToPlaylist(playlistId, mediaId) }
    fun createPlaylist(name: String, mediaId: Long) = viewModelScope.launch {
        repository.addToPlaylist(repository.createPlaylist(name), mediaId)
    }

    fun delete(video: Video, result: (DeleteOutcome) -> Unit) = viewModelScope.launch {
        val outcome = deleter.delete(video.uri)
        if (outcome == DeleteOutcome.Done) repository.forget(video.id)
        result(outcome)
    }

    /** Called after the system dialog confirmed a delete. */
    fun forget(id: Long) = viewModelScope.launch { repository.forget(id) }
}
