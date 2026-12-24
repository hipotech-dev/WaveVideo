package com.hipotech.wavevideo.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hipotech.wavevideo.model.Formats
import com.hipotech.wavevideo.ui.ActionButton
import com.hipotech.wavevideo.ui.ChoiceDialog
import com.hipotech.wavevideo.ui.EmptyState
import com.hipotech.wavevideo.ui.NameDialog
import com.hipotech.wavevideo.ui.ScreenTitle
import com.hipotech.wavevideo.ui.VideoListItem
import com.hipotech.wavevideo.ui.Wave
import com.hipotech.wavevideo.ui.rememberFocusMemory
import com.hipotech.wavevideo.ui.remembersFocus
import com.hipotech.wavevideo.ui.tvClickable

@Composable
fun PlaylistsScreen(actions: LibraryActions, model: PlaylistsViewModel = hiltViewModel()) {
    val playlists by model.playlists.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    val memory = rememberFocusMemory()
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenTitle("Playlists")
        ActionButton("New playlist", modifier = Modifier.remembersFocus(memory, "new", true)) { creating = true }
        if (playlists.isEmpty()) EmptyState("No playlists yet", "Create one, then add videos from their details page.")
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(playlists, key = { it.id }) { list ->
                Column(
                    Modifier.fillMaxWidth().remembersFocus(memory, "p${list.id}")
                        .tvClickable(zoom = 1.01f) { actions.playlist(list.id) }.padding(18.dp),
                ) {
                    Text(list.name, fontSize = 18.sp)
                    Text("${list.count} videos • ${Formats.duration(list.durationMs)}", color = Wave.Muted)
                }
            }
        }
    }
    if (creating) {
        NameDialog("New playlist", onDismiss = { creating = false }) {
            model.create(it)
            creating = false
        }
    }
}

@Composable
fun PlaylistScreen(id: Long, actions: LibraryActions, onDeleted: () -> Unit, model: PlaylistsViewModel = hiltViewModel()) {
    val playlists by model.playlists.collectAsStateWithLifecycle()
    val videos by model.videos.collectAsStateWithLifecycle()
    val ids by remember(id) { model.items(id) }.collectAsStateWithLifecycle(emptyList())
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    val memory = rememberFocusMemory()
    val playlist = playlists.firstOrNull { it.id == id }
    val byId = videos.associateBy { it.id }
    val entries = ids.mapNotNull { byId[it] }
    val playable = entries.filter { it.available }
    val context = "playlist:$id"

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        ScreenTitle(playlist?.name.orEmpty())
        Text("${entries.size} videos • ${Formats.duration(entries.sumOf { it.durationMs })}", color = Wave.Muted)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(8.dp)) {
            if (playable.isNotEmpty()) {
                item {
                    ActionButton("Play", Icons.Filled.PlayArrow, Modifier.remembersFocus(memory, "play", true)) {
                        actions.play(playable.first().id, context)
                    }
                }
                playable.firstOrNull { it.id == playlist?.lastMediaId }?.let { last ->
                    item { ActionButton("Resume playlist") { actions.play(last.id, context) } }
                }
                item { ActionButton("Shuffle", Icons.Filled.Shuffle) { actions.play(playable.random().id, context, shuffle = true) } }
            }
            item { ActionButton("Rename") { renaming = true } }
            item { ActionButton("Delete playlist") { deleting = true } }
        }
        if (entries.isEmpty()) EmptyState("This playlist is empty", "Open a video's details and choose Add to playlist.")
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(entries, key = { _, v -> v.id }) { _, video ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoListItem(video, Modifier.weight(1f).remembersFocus(memory, "v${video.id}")) {
                        if (video.available) actions.play(video.id, context)
                    }
                    ActionButton("Edit") { selected = video.id }
                }
            }
        }
    }

    selected?.let { mediaId ->
        val index = ids.indexOf(mediaId)
        ChoiceDialog("Playlist item", listOf("Move up", "Move down", "Remove from playlist"), onDismiss = { selected = null }) {
            when (it) {
                0 -> model.move(id, ids, index, index - 1)
                1 -> model.move(id, ids, index, index + 1)
                else -> model.remove(id, mediaId)
            }
            selected = null
        }
    }
    if (renaming && playlist != null) {
        NameDialog("Rename playlist", playlist.name, onDismiss = { renaming = false }) {
            model.rename(id, it)
            renaming = false
        }
    }
    if (deleting) {
        ChoiceDialog(
            "Delete this playlist?",
            listOf("Keep", "Delete playlist"),
            message = "Your video files are not deleted.",
            onDismiss = { deleting = false },
        ) {
            deleting = false
            if (it == 1) {
                model.delete(id)
                onDeleted()
            }
        }
    }
}
