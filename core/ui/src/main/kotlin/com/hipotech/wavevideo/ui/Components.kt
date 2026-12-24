package com.hipotech.wavevideo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.hipotech.wavevideo.model.Formats
import com.hipotech.wavevideo.model.Video
import java.io.File

@Composable
fun ActionButton(
    text: String,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .tvClickable(corner = 24.dp, color = if (selected) Wave.Violet else Wave.Elevated, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun Thumbnail(video: Video, modifier: Modifier = Modifier) {
    Box(modifier.background(Wave.Surface), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.Movie, contentDescription = null, tint = Wave.Muted, modifier = Modifier.size(40.dp))
        video.thumbnailPath?.let {
            AsyncImage(File(it), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (video.progress > 0f) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color.Black.copy(alpha = 0.6f))) {
                Box(Modifier.fillMaxWidth(video.progress).fillMaxHeight().background(Wave.Accent))
            }
        }
    }
}

private fun Video.subtitle(): String = buildString {
    append(if (durationMs > 0) Formats.duration(durationMs) else extension.uppercase())
    if (!available) append(" • Unavailable")
    else if (positionMs > 0) append(" • ${Formats.duration(durationMs - positionMs)} left")
    else if (completed) append(" • Watched")
}

@Composable
fun VideoCard(video: Video, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.tvClickable(onClick = onClick).padding(6.dp)) {
        Thumbnail(video, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(video.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (video.favorite) Icon(Icons.Filled.Favorite, "Favorite", tint = Wave.Error, modifier = Modifier.size(16.dp))
        }
        Text(video.subtitle(), color = Wave.Muted, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
fun VideoListItem(video: Video, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().tvClickable(zoom = 1.01f, onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(video, Modifier.width(112.dp).aspectRatio(16f / 9f))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(video.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 18.sp)
            Text("${video.subtitle()} • ${video.folder}", color = Wave.Muted, fontSize = 13.sp, maxLines = 1)
        }
    }
}

@Composable
fun ScreenTitle(text: String) {
    Text(text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
fun EmptyState(title: String, message: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.Movie, contentDescription = null, tint = Wave.Violet, modifier = Modifier.size(64.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(message, color = Wave.Muted, textAlign = TextAlign.Center)
        if (action != null) ActionButton(action, onClick = onAction)
    }
}

/** A remote-friendly list dialog. The selected entry (or the first) is focused when it opens. */
@Composable
fun ChoiceDialog(
    title: String,
    options: List<String>,
    selected: Int = -1,
    message: String? = null,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    val requester = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { ActionButton("Close", onClick = onDismiss) },
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (message != null) item { Text(message, color = Wave.Muted) }
                itemsIndexed(options) { index, option ->
                    val focusHere = index == selected.coerceAtLeast(0)
                    Text(
                        if (index == selected) "✓  $option" else option,
                        Modifier
                            .fillMaxWidth()
                            .then(if (focusHere) Modifier.focusRequester(requester) else Modifier)
                            .tvClickable(zoom = 1f) { onPick(index) }
                            .padding(14.dp),
                    )
                    if (focusHere) LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
                }
            }
        },
    )
}

/** Text field that lets the D-pad leave it with up and down, so remotes are never trapped. */
@Composable
fun RemoteTextField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        modifier = modifier.onPreviewKeyEvent { event ->
            val direction = when (event.key) {
                Key.DirectionDown -> FocusDirection.Down
                Key.DirectionUp -> FocusDirection.Up
                else -> null
            }
            if (direction != null && event.type == KeyEventType.KeyDown) focus.moveFocus(direction)
            direction != null
        },
    )
}

@Composable
fun NameDialog(title: String, initial: String = "", onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val requester = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            RemoteTextField(name, { name = it }, "Name", Modifier.focusRequester(requester))
            LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
        },
        confirmButton = { ActionButton("Save") { if (name.isNotBlank()) onConfirm(name.trim()) } },
        dismissButton = { ActionButton("Cancel", onClick = onDismiss) },
    )
}
