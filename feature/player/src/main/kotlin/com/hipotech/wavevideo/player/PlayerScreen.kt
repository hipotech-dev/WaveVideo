@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.hipotech.wavevideo.player

import android.app.PictureInPictureParams
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Rational
import android.util.TypedValue
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.hipotech.wavevideo.model.Formats
import com.hipotech.wavevideo.ui.ActionButton
import com.hipotech.wavevideo.ui.ChoiceDialog
import com.hipotech.wavevideo.ui.Wave
import com.hipotech.wavevideo.ui.tvClickable
import kotlinx.coroutines.delay

val aspectModes = listOf("Fit", "Fill (crop)", "Zoom 125%", "Stretch", "Original size")
val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

private enum class Panel { SPEED, AUDIO, SUBTITLES, ASPECT, INFO }

private tailrec fun Context.activity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

@Composable
fun PlayerScreen(onExit: () -> Unit, viewModel: PlayerViewModel = hiltViewModel()) {
    val model = viewModel.playback
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.activity() }
    var controls by rememberSaveable { mutableStateOf(true) }
    var locked by rememberSaveable { mutableStateOf(false) }
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var interaction by remember { mutableIntStateOf(0) }
    var inPip by remember { mutableStateOf(Build.VERSION.SDK_INT >= 24 && activity?.isInPictureInPictureMode == true) }
    var hint by remember { mutableStateOf<String?>(null) }
    val root = remember { FocusRequester() }
    val playButton = remember { FocusRequester() }
    val seekMs = state.settings.seekSeconds * 1000L
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            model.loadSubtitle(uri, name ?: uri.lastPathSegment.orEmpty())
        }
    }

    // Full screen and orientation while playing; both restored on exit.
    DisposableEffect(state.settings.rotation) {
        val window = activity?.window
        val insets = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        insets?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets?.hide(WindowInsetsCompat.Type.systemBars())
        activity?.requestedOrientation = when (state.settings.rotation) {
            1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            2 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose {
            insets?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    LaunchedEffect(state.active) { if (!state.active) onExit() }

    DisposableEffect(activity) {
        val pip = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> {
            inPip = it.isInPictureInPictureMode
            if (inPip) controls = false
        }
        activity?.addOnPictureInPictureModeChangedListener(pip)
        onDispose {
            activity?.removeOnPictureInPictureModeChangedListener(pip)
        }
    }

    LaunchedEffect(controls, locked, panel, interaction, state.playing) {
        if (controls && state.playing && panel == null) {
            delay(state.settings.autoHideSeconds * 1000L)
            controls = false
        }
    }
    LaunchedEffect(controls, locked) {
        runCatching { if (controls && !locked) playButton.requestFocus() else root.requestFocus() }
    }
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(2500)
            hint = null
        }
    }

    BackHandler {
        when {
            locked -> hint = "Controls locked. Hold OK to unlock."
            controls -> controls = false
            else -> onExit()
        }
    }

    fun handleKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        // Volume keys always belong to the system.
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE) return false
        if (code == KeyEvent.KEYCODE_BACK) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
        if (locked) {
            if (ok && down && event.repeatCount >= 8) {
                locked = false
                controls = true
            } else if (down) {
                hint = "Controls locked. Hold OK to unlock."
            }
            return true
        }
        val media: (() -> Unit)? = when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> model::togglePlay
            KeyEvent.KEYCODE_MEDIA_PLAY -> { { model.play() } }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> model::pause
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { { model.seekBy(seekMs) } }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { { model.seekBy(-seekMs) } }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { { model.skip(1) } }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { { model.skip(-1) } }
            KeyEvent.KEYCODE_MENU -> { { controls = !controls } }
            else -> null
        }
        if (media != null) {
            if (down) media()
            return true
        }
        if (down) interaction++
        if (controls) return false
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (down) model.seekBy(-seekMs)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) model.seekBy(seekMs)
            // Reveal on key up, so the same press cannot also click the button that gains focus.
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER ->
                if (!down) controls = true
            else -> return false
        }
        return true
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { handleKey(it.nativeKeyEvent) }
            .focusRequester(root)
            .focusable()
            .pointerInput(locked) {
                detectTapGestures(
                    onTap = { if (locked) hint = "Controls locked. Press and hold to unlock." else controls = !controls },
                    onLongPress = { locked = false },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { PlayerView(it).apply { useController = false; isFocusable = false; descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS } },
            update = { view ->
                view.player = model.videoPlayer
                view.keepScreenOn = state.playing
                val settings = state.settings
                view.resizeMode = when (settings.aspect) {
                    1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    3 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
                val video = state.video
                val original = settings.aspect == 4 && video != null && video.width > 0 && view.width > 0
                val scale = when {
                    settings.aspect == 2 -> 1.25f
                    original && video != null -> {
                        val fitted = minOf(view.width.toFloat() / video.width, view.height.toFloat() / video.height)
                        if (fitted > 1f) 1f / fitted else 1f
                    }
                    else -> 1f
                }
                view.videoSurfaceView?.let { it.scaleX = scale; it.scaleY = scale }
                view.subtitleView?.apply {
                    setStyle(
                        CaptionStyleCompat(
                            settings.subtitleColor,
                            android.graphics.Color.argb((settings.subtitleBackground * 255).toInt(), 0, 0, 0),
                            android.graphics.Color.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                            android.graphics.Color.BLACK,
                            null,
                        ),
                    )
                    setApplyEmbeddedStyles(false)
                    setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, 22f * settings.subtitleScale)
                    setBottomPaddingFraction(settings.subtitlePosition)
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )

        if (state.buffering) CircularProgressIndicator()
        hint?.let { Text(it, Modifier.align(Alignment.TopCenter).background(Color.Black.copy(alpha = 0.7f)).padding(16.dp)) }

        if (controls && !locked && !inPip) {
            Column(
                Modifier.fillMaxWidth().align(Alignment.BottomCenter).background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 32.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(state.video?.title.orEmpty(), fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                val progress = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
                SeekBar(progress, state.durationMs, seekMs, model::seekBy, model::seekTo)
                Text("${Formats.duration(state.positionMs)} / ${Formats.duration(state.durationMs)}", color = Wave.Muted)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(6.dp)) {
                    if (state.hasPrevious) item { ActionButton("Previous", Icons.Filled.SkipPrevious) { model.skip(-1) } }
                    item { ActionButton("-${state.settings.seekSeconds}s", Icons.Filled.FastRewind) { model.seekBy(-seekMs) } }
                    item {
                        ActionButton(
                            if (state.playing) "Pause" else "Play",
                            if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            Modifier.focusRequester(playButton),
                        ) { model.togglePlay() }
                        LaunchedEffect(Unit) { runCatching { playButton.requestFocus() } }
                    }
                    item { ActionButton("+${state.settings.seekSeconds}s", Icons.Filled.FastForward) { model.seekBy(seekMs) } }
                    if (state.hasNext) item { ActionButton("Next", Icons.Filled.SkipNext) { model.skip(1) } }
                    item { ActionButton("Subtitles") { panel = Panel.SUBTITLES } }
                    item { ActionButton("Audio") { panel = Panel.AUDIO } }
                    item { ActionButton("${state.speed}x") { panel = Panel.SPEED } }
                    item { ActionButton(aspectModes[state.settings.aspect.coerceIn(0, 4)]) { panel = Panel.ASPECT } }
                    item {
                        ActionButton(
                            "Favorite",
                            if (state.video?.favorite == true) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            selected = state.video?.favorite == true,
                        ) { model.toggleFavorite() }
                    }
                    item { ActionButton(state.repeat.label) { model.cycleRepeat() } }
                    item { ActionButton(if (state.muted) "Unmute" else "Mute") { model.toggleMute() } }
                    if (!audio.isVolumeFixed) {
                        item {
                            ActionButton("Volume -") {
                                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                            }
                        }
                        item {
                            ActionButton("Volume +") {
                                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                            }
                        }
                    }
                    item { ActionButton("Lock") { locked = true; controls = false; hint = "Controls locked. Hold OK to unlock." } }
                    if (Build.VERSION.SDK_INT >= 26 && context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                        item {
                            ActionButton("Picture in picture") {
                                val entered = runCatching {
                                    val v = state.video
                                    val params = PictureInPictureParams.Builder()
                                    if (v != null && v.width > 0 && v.height > 0) {
                                        // Android only accepts ratios between about 1:2.39 and 2.39:1.
                                        val ratio = (v.width.toFloat() / v.height).coerceIn(0.42f, 2.38f)
                                        params.setAspectRatio(Rational((ratio * 1000).toInt(), 1000))
                                    }
                                    activity?.enterPictureInPictureMode(params.build())
                                }
                                if (entered.getOrNull() != true) hint = "Picture in picture is not available."
                            }
                        }
                    }
                    item { ActionButton("Info") { panel = Panel.INFO } }
                }
            }
        }
    }

    fun close() {
        panel = null
    }
    when (panel) {
        Panel.SPEED -> ChoiceDialog("Playback speed", speeds.map { "${it}x" }, speeds.indexOf(state.speed), onDismiss = ::close) {
            model.setSpeed(speeds[it])
            close()
        }
        Panel.ASPECT -> ChoiceDialog("Picture size", aspectModes, state.settings.aspect, onDismiss = ::close) {
            model.setAspect(it)
            close()
        }
        Panel.AUDIO -> {
            val tracks = state.tracks.filter { it.type == C.TRACK_TYPE_AUDIO }
            ChoiceDialog(
                "Audio track",
                tracks.map { it.label },
                tracks.indexOfFirst { it.selected },
                message = if (tracks.isEmpty()) "No playable audio track in this video." else null,
                onDismiss = ::close,
            ) {
                model.selectTrack(tracks[it])
                close()
            }
        }
        Panel.SUBTITLES -> {
            val tracks = state.tracks.filter { it.type == C.TRACK_TYPE_TEXT }
            val external = state.externalSubtitle != null
            val extra = buildList {
                add("Off")
                add("Load subtitle file…")
                if (external) {
                    add("Show 0.5 s earlier")
                    add("Show 0.5 s later")
                }
            }
            val selected = if (state.subtitlesOff) 0 else tracks.indexOfFirst { it.selected }.let { if (it < 0) -1 else it + extra.size }
            ChoiceDialog(
                "Subtitles",
                extra + tracks.map { it.label },
                selected,
                message = if (external) "Delay: ${state.subtitleDelayMs / 1000.0} s" else "Delay can be adjusted for loaded subtitle files.",
                onDismiss = ::close,
            ) { choice ->
                when {
                    choice == 0 -> { model.disableSubtitles(); close() }
                    choice == 1 -> {
                        close()
                        try {
                            subtitlePicker.launch(arrayOf("*/*"))
                        } catch (e: ActivityNotFoundException) {
                            hint = "This device has no file picker."
                        }
                    }
                    choice < extra.size -> model.shiftSubtitle(if (choice == 2) -500 else 500)
                    else -> { model.selectTrack(tracks[choice - extra.size]); close() }
                }
            }
        }
        Panel.INFO -> state.video?.let { v ->
            ChoiceDialog(
                v.name,
                listOf("OK"),
                message = "${v.width} × ${v.height}\n${Formats.size(v.sizeBytes)}\nVideo: ${v.videoCodec ?: "unknown"}\n" +
                    "Audio: ${v.audioCodec ?: "unknown"}\nFolder: ${v.folder}",
                onDismiss = ::close,
            ) { close() }
        }
        null -> Unit
    }

    if (state.askResume) {
        ChoiceDialog(
            "Continue watching?",
            listOf("Resume from ${Formats.duration(state.video?.positionMs ?: 0)}", "Start over"),
            onDismiss = onExit,
        ) { model.answerResume(it == 0) }
    }
    if (state.ended) {
        val options = listOfNotNull("Replay", "Next video".takeIf { state.hasNext }, "Back to library")
        ChoiceDialog("Finished", options, onDismiss = onExit) {
            when (options[it]) {
                "Replay" -> model.replay()
                "Next video" -> model.skip(1)
                else -> onExit()
            }
        }
    }
    state.failure?.let { failure ->
        val options = listOfNotNull("Try again", "Next video".takeIf { state.hasNext }, "Back")
        ChoiceDialog(failure.title, options, message = failure.advice, onDismiss = onExit) {
            when (options[it]) {
                "Try again" -> model.retry()
                "Next video" -> model.skip(1)
                else -> onExit()
            }
        }
    }
    state.warning?.let {
        ChoiceDialog("Notice", listOf("Continue"), message = it, onDismiss = model::dismissWarning) { model.dismissWarning() }
    }
}

@Composable
private fun SeekBar(progress: Float, durationMs: Long, stepMs: Long, seekBy: (Long) -> Unit, seekTo: (Long) -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .onPreviewKeyEvent {
                val delta = when (it.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> -stepMs
                    KeyEvent.KEYCODE_DPAD_RIGHT -> stepMs
                    else -> return@onPreviewKeyEvent false
                }
                if (it.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) seekBy(delta)
                true
            }
            .pointerInput(durationMs) {
                detectTapGestures { seekTo((durationMs * (it.x / size.width)).toLong()) }
            }
            .tvClickable(corner = 8.dp, color = Color.Transparent, zoom = 1f) {}
            .padding(vertical = 10.dp, horizontal = 4.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(8.dp).background(Color.White.copy(alpha = 0.25f))) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Wave.Accent))
        }
    }
}
