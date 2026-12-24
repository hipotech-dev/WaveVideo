package com.hipotech.wavevideo.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hipotech.wavevideo.data.MediaAccess
import com.hipotech.wavevideo.model.Category
import com.hipotech.wavevideo.model.Formats
import com.hipotech.wavevideo.model.LibraryLogic
import com.hipotech.wavevideo.model.Video
import com.hipotech.wavevideo.ui.ActionButton
import com.hipotech.wavevideo.ui.EmptyState
import com.hipotech.wavevideo.ui.FocusMemory
import com.hipotech.wavevideo.ui.Thumbnail
import com.hipotech.wavevideo.ui.VideoCard
import com.hipotech.wavevideo.ui.Wave
import com.hipotech.wavevideo.ui.rememberFocusMemory
import com.hipotech.wavevideo.ui.remembersFocus
import com.hipotech.wavevideo.ui.tvClickable

/** Navigation actions the library screens can request. */
interface LibraryActions {
    fun details(id: Long)
    fun play(id: Long, context: String = "all", shuffle: Boolean = false, restart: Boolean = false)
    fun open(route: String)
    fun folder(name: String)
    fun playlist(id: Long)
    fun requestAccess()
}

@Composable
fun HomeScreen(actions: LibraryActions, model: LibraryViewModel = hiltViewModel()) {
    val videos by model.videos.collectAsStateWithLifecycle()
    val playlists by model.playlists.collectAsStateWithLifecycle()
    val scan by model.scan.collectAsStateWithLifecycle()
    val memory = rememberFocusMemory()
    val all = videos
    if (all == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val available = LibraryLogic.category(all, Category.ALL)
    val continuing = LibraryLogic.continueWatching(all).take(20)
    val recent = LibraryLogic.category(all, Category.RECENTLY_PLAYED)
    val hero = recent.firstOrNull() ?: LibraryLogic.category(all, Category.RECENTLY_ADDED).firstOrNull()
    val sections = listOf(
        "Continue watching" to continuing,
        "Recently added" to LibraryLogic.category(all, Category.RECENTLY_ADDED).take(20),
        "Recently played" to recent.take(20),
        "Favorites" to LibraryLogic.category(all, Category.FAVORITES).take(20),
    )

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item {
            Text("WAVEVIDEO", color = Wave.Cyan, fontWeight = FontWeight.Black, fontSize = 20.sp, letterSpacing = 4.sp)
        }
        if (model.access() != MediaAccess.FULL) {
            item {
                val partial = model.access() == MediaAccess.PARTIAL
                EmptyState(
                    if (partial) "Only selected videos are visible" else "Allow access to your videos",
                    "WaveVideo works offline and nothing leaves this device. " +
                        "If you prefer not to allow access, add single folders in Settings.",
                    if (partial) "Change access" else "Allow access",
                    actions::requestAccess,
                )
            }
        }
        if (scan.running) {
            item {
                Text(
                    "${scan.message}: ${scan.indexed} of ${scan.discovered} indexed, ${scan.skipped} skipped, ${scan.errors} errors",
                    color = Wave.Muted,
                )
            }
        }
        if (hero != null) {
            item { Hero(hero, memory, actions) }
        } else if (!scan.running) {
            item {
                EmptyState(
                    "No videos yet",
                    "Copy videos to this device or a USB drive, then scan. You can also add folders in Settings.",
                    "Scan library",
                    model::rescan,
                )
            }
        }
        sections.filter { it.second.isNotEmpty() }.forEach { (title, list) ->
            item(key = title) {
                Section(title) {
                    items(list, key = { it.id }) { video ->
                        VideoCard(video, Modifier.width(220.dp).remembersFocus(memory, "$title:${video.id}")) {
                            actions.details(video.id)
                        }
                    }
                }
            }
        }
        if (playlists.isNotEmpty()) {
            item {
                Section("My playlists") {
                    items(playlists, key = { it.id }) { list ->
                        Column(
                            Modifier.width(220.dp).remembersFocus(memory, "list:${list.id}")
                                .tvClickable { actions.playlist(list.id) }.padding(20.dp),
                        ) {
                            Text(list.name, maxLines = 1, fontSize = 18.sp)
                            Text("${list.count} videos • ${Formats.duration(list.durationMs)}", color = Wave.Muted)
                        }
                    }
                }
            }
        }
        val folders = available.groupBy { it.folder }
        if (folders.isNotEmpty()) {
            item {
                Section("Folders") {
                    items(folders.keys.sorted(), key = { it }) { name ->
                        Column(
                            Modifier.width(220.dp).remembersFocus(memory, "folder:$name")
                                .tvClickable { actions.folder(name) }.padding(20.dp),
                        ) {
                            Text(name.substringAfterLast('/'), maxLines = 1, fontSize = 18.sp)
                            Text("${folders.getValue(name).size} videos", color = Wave.Muted)
                        }
                    }
                }
            }
        }
        item {
            Section("Quick actions") {
                item { ActionButton("Scan library", Icons.Filled.Refresh, onClick = model::rescan) }
                if (scan.running) item { ActionButton("Cancel scan", onClick = model::cancelScan) }
                items(listOf("library", "search", "favorites", "playlists", "settings")) { route ->
                    ActionButton(route.replaceFirstChar { it.uppercase() }) { actions.open(route) }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            content = content,
        )
    }
}

@Composable
private fun Hero(video: Video, memory: FocusMemory, actions: LibraryActions) {
    Box(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(20.dp))) {
        Thumbnail(video, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Wave.Background))))
        Column(Modifier.align(Alignment.BottomStart).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(video.title, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(Formats.duration(video.durationMs), color = Wave.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionButton(
                    if (video.positionMs > 0) "Resume" else "Play",
                    Icons.Filled.PlayArrow,
                    Modifier.remembersFocus(memory, "hero:play", isDefault = true),
                ) { actions.play(video.id) }
                if (video.positionMs > 0) {
                    ActionButton("From beginning", Icons.Filled.Replay, Modifier.remembersFocus(memory, "hero:restart")) {
                        actions.play(video.id, restart = true)
                    }
                }
                ActionButton("Details", modifier = Modifier.remembersFocus(memory, "hero:details")) { actions.details(video.id) }
            }
        }
    }
}
