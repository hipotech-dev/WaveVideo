package com.hipotech.wavevideo.library

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hipotech.wavevideo.data.DeleteOutcome
import com.hipotech.wavevideo.model.Formats
import com.hipotech.wavevideo.ui.ActionButton
import com.hipotech.wavevideo.ui.ChoiceDialog
import com.hipotech.wavevideo.ui.EmptyState
import com.hipotech.wavevideo.ui.NameDialog
import com.hipotech.wavevideo.ui.ScreenTitle
import com.hipotech.wavevideo.ui.Thumbnail
import com.hipotech.wavevideo.ui.Wave
import com.hipotech.wavevideo.ui.rememberFocusMemory
import com.hipotech.wavevideo.ui.remembersFocus
import com.hipotech.wavevideo.ui.tvClickable
import java.text.DateFormat
import java.util.Date
import androidx.compose.foundation.layout.padding

@Composable
fun DetailsScreen(id: Long, actions: LibraryActions, onGone: () -> Unit, model: DetailsViewModel = hiltViewModel()) {
    val videos by model.videos.collectAsStateWithLifecycle()
    val playlists by model.playlists.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val memory = rememberFocusMemory()
    var adding by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var retry by rememberSaveable { mutableStateOf(false) }
    val video = videos?.firstOrNull { it.id == id }

    lateinit var runDelete: () -> Unit
    val systemConfirm = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            if (retry) {
                runDelete()
            } else {
                model.forget(id)
                onGone()
            }
        }
    }
    runDelete = {
        video?.let { v ->
            model.delete(v) { outcome ->
                when (outcome) {
                    DeleteOutcome.Done -> onGone()
                    is DeleteOutcome.Confirm -> {
                        retry = outcome.retryAfter
                        systemConfirm.launch(IntentSenderRequest.Builder(outcome.sender).build())
                    }
                    is DeleteOutcome.Failed -> message = outcome.reason
                }
            }
        }
    }
    val writePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) runDelete() else message = "Deleting needs storage write permission."
    }

    if (video == null) {
        if (videos != null) EmptyState("Video not available", "It was removed from the library.", "Go back", onGone)
        return
    }

    val info = listOf(
        "File name" to video.name,
        "Container" to video.extension.uppercase(),
        "File size" to Formats.size(video.sizeBytes),
        "Resolution" to if (video.width > 0) "${video.width} × ${video.height}" else "Unknown",
        "Duration" to if (video.durationMs > 0) Formats.duration(video.durationMs) else "Unknown",
        "Video codec" to (video.videoCodec ?: "Unknown"),
        "Audio codec" to (video.audioCodec ?: "Unknown"),
        "Frame rate" to (video.frameRate?.let { "%.2f fps".format(it) } ?: "Unknown"),
        "Audio tracks" to (video.audioTracks?.toString() ?: "Unknown"),
        "Embedded subtitle tracks" to (video.subtitleTracks?.toString() ?: "Unknown"),
        "Location" to video.folder,
        "Modified" to DateFormat.getDateTimeInstance().format(Date(video.lastModified)),
    )

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Thumbnail(video, Modifier.widthIn(max = 520.dp).fillMaxWidth().aspectRatio(16f / 9f)) }
        item { ScreenTitle(video.title) }
        if (!video.available) item { Text("This file is currently unavailable. Reconnect its drive and rescan.", color = Wave.Error) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(8.dp)) {
                if (video.available) {
                    item {
                        ActionButton(
                            if (video.positionMs > 0) "Resume" else "Play",
                            Icons.Filled.PlayArrow,
                            Modifier.remembersFocus(memory, "play", true),
                        ) { actions.play(video.id) }
                    }
                    if (video.positionMs > 0) {
                        item { ActionButton("Restart", Icons.Filled.Replay) { actions.play(video.id, restart = true) } }
                    }
                }
                item {
                    ActionButton(
                        if (video.favorite) "Unfavorite" else "Favorite",
                        if (video.favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    ) { model.favorite(video) }
                }
                item { ActionButton("Add to playlist") { adding = true } }
                item { ActionButton("Open folder") { actions.folder(video.folder) } }
                if (video.available) {
                    item {
                        ActionButton("Share", Icons.Filled.Share) {
                            val send = Intent(Intent.ACTION_SEND)
                                .setType(video.mimeType ?: "video/*")
                                .putExtra(Intent.EXTRA_STREAM, Uri.parse(video.uri))
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            try {
                                context.startActivity(Intent.createChooser(send, "Share video"))
                            } catch (e: ActivityNotFoundException) {
                                message = "No app on this device can receive the video."
                            }
                        }
                    }
                    item { ActionButton("Delete", Icons.Filled.Delete) { confirming = true } }
                }
            }
        }
        // Rows are focusable so the D-pad can scroll through the whole panel.
        items(info) { (label, value) ->
            Column(Modifier.fillMaxWidth().tvClickable(color = Wave.Surface, zoom = 1f) {}.padding(12.dp)) {
                Text(label, color = Wave.Muted)
                Text(value)
            }
        }
    }

    if (adding) {
        ChoiceDialog("Add to playlist", listOf("New playlist…") + playlists.map { it.name }, onDismiss = { adding = false }) {
            adding = false
            if (it == 0) naming = true else model.addToPlaylist(playlists[it - 1].id, video.id)
        }
    }
    if (naming) {
        NameDialog("New playlist", onDismiss = { naming = false }) {
            model.createPlaylist(it, video.id)
            naming = false
        }
    }
    if (confirming) {
        ChoiceDialog(
            "Delete ${video.name}?",
            listOf("Keep the file", "Delete permanently"),
            message = "This removes the file from storage.",
            onDismiss = { confirming = false },
        ) {
            confirming = false
            if (it == 1) {
                val needsWrite = Build.VERSION.SDK_INT < 29 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                if (needsWrite) writePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else runDelete()
            }
        }
    }
    message?.let { ChoiceDialog("Something went wrong", listOf("OK"), message = it, onDismiss = { message = null }) { message = null } }
}
