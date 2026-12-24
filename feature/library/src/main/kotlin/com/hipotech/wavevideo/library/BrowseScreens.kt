package com.hipotech.wavevideo.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hipotech.wavevideo.model.Category
import com.hipotech.wavevideo.model.DurationFilter
import com.hipotech.wavevideo.model.LibraryFilter
import com.hipotech.wavevideo.model.LibraryLogic
import com.hipotech.wavevideo.model.ResolutionFilter
import com.hipotech.wavevideo.model.SortOrder
import com.hipotech.wavevideo.model.Video
import com.hipotech.wavevideo.model.WatchedFilter
import com.hipotech.wavevideo.ui.ActionButton
import com.hipotech.wavevideo.ui.ChoiceDialog
import com.hipotech.wavevideo.ui.EmptyState
import com.hipotech.wavevideo.ui.FocusMemory
import com.hipotech.wavevideo.ui.RemoteTextField
import com.hipotech.wavevideo.ui.ScreenTitle
import com.hipotech.wavevideo.ui.VideoCard
import com.hipotech.wavevideo.ui.VideoListItem
import com.hipotech.wavevideo.ui.Wave
import com.hipotech.wavevideo.ui.rememberFocusMemory
import com.hipotech.wavevideo.ui.remembersFocus
import com.hipotech.wavevideo.ui.tvClickable

@Composable
fun VideoCollection(videos: List<Video>, grid: Boolean, memory: FocusMemory, onClick: (Video) -> Unit) {
    val padding = PaddingValues(12.dp)
    if (grid) {
        LazyVerticalGrid(
            GridCells.Adaptive(200.dp),
            Modifier.fillMaxSize(),
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(videos, key = { it.id }) { video ->
                VideoCard(video, Modifier.remembersFocus(memory, "v${video.id}", video.id == videos.first().id)) { onClick(video) }
            }
        }
    } else {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(videos, key = { it.id }) { video ->
                VideoListItem(video, Modifier.remembersFocus(memory, "v${video.id}", video.id == videos.first().id)) { onClick(video) }
            }
        }
    }
}

private enum class Picker { CATEGORY, SORT, FORMAT, DURATION, RESOLUTION, WATCHED }

/** Used for the library, favorites and single folders. */
@Composable
fun BrowseScreen(
    actions: LibraryActions,
    folder: String? = null,
    favorites: Boolean = false,
    model: LibraryViewModel = hiltViewModel(),
) {
    val videos by model.videos.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    var category by rememberSaveable { mutableStateOf(if (favorites) Category.FAVORITES else Category.ALL) }
    var extension by rememberSaveable { mutableStateOf<String?>(null) }
    var duration by rememberSaveable { mutableStateOf(DurationFilter.ANY) }
    var resolution by rememberSaveable { mutableStateOf(ResolutionFilter.ANY) }
    var watched by rememberSaveable { mutableStateOf(WatchedFilter.ANY) }
    var query by rememberSaveable { mutableStateOf("") }
    var picker by rememberSaveable { mutableStateOf<Picker?>(null) }
    val memory = rememberFocusMemory()

    val base = LibraryLogic.category(videos.orEmpty(), category)
    val filtered = LibraryLogic.filter(base, LibraryFilter(extension, folder, duration, resolution, watched))
        .filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
    // Ranked categories keep their own order.
    val ranked = category in setOf(Category.RECENTLY_ADDED, Category.RECENTLY_PLAYED, Category.CONTINUE, Category.COMPLETED)
    val shown = if (ranked) filtered else LibraryLogic.sort(filtered, settings.sort)
    val playContext = when {
        folder != null -> "folder:$folder"
        category == Category.FAVORITES -> "favorites"
        else -> "all"
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        ScreenTitle(folder?.substringAfterLast('/') ?: if (favorites) "Favorites" else "Library")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(8.dp)) {
            if (shown.isNotEmpty()) {
                item { ActionButton("Play all", Icons.Filled.PlayArrow) { actions.play(shown.first().id, playContext) } }
                item { ActionButton("Shuffle", Icons.Filled.Shuffle) { actions.play(shown.random().id, playContext, shuffle = true) } }
            }
            if (folder == null && !favorites) item { ActionButton(category.label) { picker = Picker.CATEGORY } }
            item { ActionButton("Sort: ${settings.sort.label}") { picker = Picker.SORT } }
            item { ActionButton(extension?.uppercase() ?: "Any format") { picker = Picker.FORMAT } }
            item { ActionButton(duration.label) { picker = Picker.DURATION } }
            item { ActionButton(resolution.label) { picker = Picker.RESOLUTION } }
            item { ActionButton(watched.label) { picker = Picker.WATCHED } }
            item { ActionButton(if (settings.gridView) "Grid" else "List") { model.update { it.copy(gridView = !it.gridView) } } }
        }
        if (favorites) RemoteTextField(query, { query = it }, "Search favorites", Modifier.fillMaxWidth())
        if (videos != null && shown.isEmpty()) {
            EmptyState(
                if (favorites) "No favorites to show" else "Nothing to show",
                if (favorites) "Mark a video as favorite from its details page or while playing." else "Try another category or filter.",
            )
        } else {
            VideoCollection(shown, settings.gridView, memory) { actions.details(it.id) }
        }
    }

    fun close() {
        picker = null
    }
    val formats = videos.orEmpty().map { it.extension }.distinct().sorted()
    when (picker) {
        Picker.CATEGORY -> ChoiceDialog("Show", Category.entries.map { it.label }, category.ordinal, onDismiss = ::close) {
            category = Category.entries[it]
            close()
        }
        Picker.SORT -> ChoiceDialog("Sort by", SortOrder.entries.map { it.label }, settings.sort.ordinal, onDismiss = ::close) { i ->
            model.update { it.copy(sort = SortOrder.entries[i]) }
            close()
        }
        Picker.FORMAT -> ChoiceDialog(
            "Format",
            listOf("Any format") + formats.map { it.uppercase() },
            formats.indexOf(extension) + 1,
            onDismiss = ::close,
        ) {
            extension = formats.getOrNull(it - 1)
            close()
        }
        Picker.DURATION -> ChoiceDialog("Length", DurationFilter.entries.map { it.label }, duration.ordinal, onDismiss = ::close) {
            duration = DurationFilter.entries[it]
            close()
        }
        Picker.RESOLUTION -> ChoiceDialog("Resolution", ResolutionFilter.entries.map { it.label }, resolution.ordinal, onDismiss = ::close) {
            resolution = ResolutionFilter.entries[it]
            close()
        }
        Picker.WATCHED -> ChoiceDialog("Watched", WatchedFilter.entries.map { it.label }, watched.ordinal, onDismiss = ::close) {
            watched = WatchedFilter.entries[it]
            close()
        }
        null -> Unit
    }
}

@Composable
fun FoldersScreen(actions: LibraryActions, model: LibraryViewModel = hiltViewModel()) {
    val videos by model.videos.collectAsStateWithLifecycle()
    val folders = videos.orEmpty().filter { it.available }.groupBy { it.folder }.toSortedMap()
    val memory = rememberFocusMemory()
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        ScreenTitle("Folders")
        if (videos != null && folders.isEmpty()) {
            EmptyState("No folders yet", "Folders appear after a scan finds videos.", "Scan library", model::rescan)
        }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(folders.entries.toList(), key = { it.key }) { (name, list) ->
                Column(
                    Modifier.fillMaxWidth().remembersFocus(memory, name, name == folders.firstKey())
                        .tvClickable(zoom = 1.01f) { actions.folder(name) }.padding(18.dp),
                ) {
                    Text(name, fontSize = 18.sp)
                    Text("${list.size} videos", color = Wave.Muted)
                }
            }
        }
    }
}

@Composable
fun SearchScreen(actions: LibraryActions, model: SearchViewModel = hiltViewModel()) {
    val query by model.query.collectAsStateWithLifecycle()
    val results by model.results.collectAsStateWithLifecycle()
    val history by model.history.collectAsStateWithLifecycle()
    val memory = rememberFocusMemory()
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        ScreenTitle("Search")
        RemoteTextField(query, model::type, "Title, folder, format or playlist", Modifier.fillMaxWidth())
        if (query.isBlank()) {
            if (history.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(8.dp)) {
                    items(history) { ActionButton(it) { model.type(it) } }
                    item { ActionButton("Clear history") { model.clearHistory() } }
                }
            }
            EmptyState("Search your library", "Results come only from videos on this device.")
        } else if (results.isEmpty()) {
            EmptyState("No matches", "Check the spelling or try part of the name.")
        } else {
            VideoCollection(results, grid = false, memory) {
                model.remember()
                actions.details(it.id)
            }
        }
    }
}
