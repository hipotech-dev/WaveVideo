@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.hipotech.wavevideo.player

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import com.hipotech.wavevideo.model.Formats
import com.hipotech.wavevideo.playback.PlaybackCoordinator
import com.hipotech.wavevideo.ui.Thumbnail
import com.hipotech.wavevideo.ui.Wave
import com.hipotech.wavevideo.ui.tvClickable

/** The running session as a bar under the library. It shows the same player as the full screen. */
@Composable
fun MiniPlayer(playback: PlaybackCoordinator, onExpand: () -> Unit, modifier: Modifier = Modifier) {
    val state by playback.state.collectAsStateWithLifecycle()
    val video = state.video ?: return

    BoxWithConstraints(modifier.fillMaxWidth().background(Wave.Surface).testTag("mini-player")) {
        val roomy = maxWidth >= 520.dp
        Column {
            Box(Modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.15f))) {
                val progress = if (state.durationMs > 0) state.positionMs.toFloat() / state.durationMs else 0f
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(Wave.Accent))
            }
            Row(
                Modifier.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val width = if (roomy) 128.dp else 80.dp
                Box(Modifier.size(width, width * 9 / 16).background(Color.Black), contentAlignment = Alignment.Center) {
                    if (state.audioOnly || state.askResume || state.failure != null) {
                        Thumbnail(video, Modifier.fillMaxSize())
                    } else {
                        AndroidView(
                            factory = {
                                PlayerView(it).apply {
                                    useController = false
                                    isFocusable = false
                                    isClickable = false
                                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                                }
                            },
                            update = {
                                it.player = playback.videoPlayer
                                it.keepScreenOn = state.playing
                            },
                            onRelease = { it.player = null },
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (state.buffering) CircularProgressIndicator(Modifier.size(24.dp))
                    }
                }
                // The title is the expand target, so the video view never has to take remote focus.
                Column(
                    Modifier.weight(1f)
                        .tvClickable(color = Color.Transparent, zoom = 1f, onClick = onExpand)
                        .padding(8.dp),
                ) {
                    Text(video.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            state.failure != null -> "Could not play. Open for details."
                            state.askResume -> "Open to choose where to start"
                            else -> buildString {
                                if (state.queueSize > 1) {
                                    append("${state.queuePosition} of ${state.queueSize} in ${state.queueName} • ")
                                }
                                append(Formats.duration(state.positionMs))
                                append(" / ")
                                append(Formats.duration(state.durationMs))
                            }
                        },
                        color = Wave.Muted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (roomy && state.hasPrevious) MiniButton(Icons.Filled.SkipPrevious, "Previous") { playback.skip(-1) }
                MiniButton(
                    if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (state.playing) "Pause" else "Play",
                ) {
                    if (state.askResume || state.failure != null) onExpand() else playback.togglePlay()
                }
                if (state.hasNext) MiniButton(Icons.Filled.SkipNext, "Next") { playback.skip(1) }
                if (roomy) MiniButton(Icons.Filled.Fullscreen, "Full screen", onExpand)
                MiniButton(Icons.Filled.Close, "Close player") { playback.close() }
            }
        }
    }
}

@Composable
private fun MiniButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.tvClickable(corner = 24.dp, onClick = onClick).size(48.dp), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label)
    }
}
