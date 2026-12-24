@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.hipotech.wavevideo.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.hipotech.wavevideo.data.AppSettings
import com.hipotech.wavevideo.data.Diagnostics
import com.hipotech.wavevideo.data.LibraryRepository
import com.hipotech.wavevideo.data.SettingsRepository
import com.hipotech.wavevideo.model.PlaybackRules
import com.hipotech.wavevideo.model.RepeatSetting
import com.hipotech.wavevideo.model.StartDecision
import com.hipotech.wavevideo.model.SubtitleShifter
import com.hipotech.wavevideo.model.Video
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import com.google.common.util.concurrent.ListenableFuture
import com.hipotech.wavevideo.model.QueueBuilder
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TrackOption(val type: Int, val group: Int, val track: Int, val label: String, val selected: Boolean)

data class PlayRequest(
    val id: Long,
    val context: String = "all",
    val shuffle: Boolean = false,
    val restart: Boolean = false,
)

data class PlayerState(
    /** True from a play request until the session is closed. */
    val active: Boolean = false,
    val queuePosition: Int = 0,
    val queueSize: Int = 0,
    val queueName: String = "",
    val video: Video? = null,
    val settings: AppSettings = AppSettings(),
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val muted: Boolean = false,
    val repeat: RepeatSetting = RepeatSetting.OFF,
    val askResume: Boolean = false,
    val ended: Boolean = false,
    val failure: FailureKind? = null,
    val warning: String? = null,
    val tracks: List<TrackOption> = emptyList(),
    val subtitlesOff: Boolean = false,
    val externalSubtitle: String? = null,
    val subtitleDelayMs: Long = 0,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val audioOnly: Boolean = false,
)

/**
 * The one owner of the playback session. It lives as long as the app process, so leaving a screen
 * never stops playback; only [close] does. Use it from the main thread.
 */
@Singleton
class PlaybackCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val engine: PlaybackEngine,
) : Player.Listener {
    private val mutable = MutableStateFlow(PlayerState())
    val state = mutable.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val persist = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Whether there is a session at all. Changes rarely, unlike [state]. */
    val active: StateFlow<Boolean> =
        state.map { it.active }.stateIn(scope, SharingStarted.Eagerly, false)

    // Just enough to bring the queue back if Android ends the process.
    private val snapshot = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
    private val player by lazy { engine.player().also { it.addListener(this) } }
    private var connection: ListenableFuture<MediaController>? = null
    private var openJob: Job? = null

    private var queue: List<Long> = emptyList()
    private var index = 0
    private var playContext = "all"
    private var loadedId: Long? = null
    private var subtitleSource: Uri? = null
    private var subtitleExtension = "srt"
    private var startupAt = 0L

    /** The player that a video surface should show. */
    val videoPlayer: Player get() = player

    init {
        scope.launch {
            var ticks = 0
            while (isActive) {
                if (loadedId != null) {
                    mutable.update {
                        it.copy(positionMs = player.currentPosition, durationMs = player.duration.coerceAtLeast(0))
                    }
                    if (player.isPlaying && ++ticks % 10 == 0) save()
                }
                delay(500)
            }
        }
        scope.launch { settingsRepository.settings.collect { s -> mutable.update { it.copy(settings = s) } } }
        scope.launch {
            // Keeps favorite state current and ends the session if the playing video is removed.
            repository.videos.collect { videos ->
                val id = loadedId ?: return@collect
                val fresh = videos.firstOrNull { it.id == id }
                if (fresh == null) close() else mutable.update { it.copy(video = fresh) }
            }
        }
        restore()
    }

    fun start(request: PlayRequest) {
        connect()
        val same = loadedId == request.id && state.value.failure == null
        mutable.update { it.copy(active = true) }
        openJob?.cancel()
        openJob = scope.launch {
            val settings = settingsRepository.current()
            if (!same && loadedId == null) mutable.update { it.copy(speed = settings.speed) }
            engine.preferSoftwareDecoder = settings.preferSoftwareDecoder
            mutable.update { it.copy(settings = settings) }
            buildQueue(request, settings)
            if (same) {
                // Already loaded: just bring it forward, without reloading the file.
                publishQueue()
                if (request.restart) seekTo(0)
                if (state.value.ended) replay() else player.play()
            } else {
                save()
                open(restart = request.restart)
            }
        }
    }

    /** Ends the session: stops playback, frees the decoders and forgets the queue. */
    fun close() {
        openJob?.cancel()
        save()
        loadedId = null
        subtitleSource = null
        queue = emptyList()
        player.stop()
        player.clearMediaItems()
        player.volume = 1f
        connection?.let { MediaController.releaseFuture(it) }
        connection = null
        snapshot.edit().clear().apply()
        mutable.update { PlayerState(settings = it.settings, repeat = it.repeat) }
    }

    /** Video does not keep playing behind other apps unless the user asked for background audio. */
    fun onAppBackgrounded() {
        val current = state.value
        if (!current.active) return
        if (current.settings.backgroundAudio || current.audioOnly) save() else pause()
    }

    private fun connect() {
        if (connection == null) {
            connection = MediaController.Builder(
                context,
                SessionToken(context, ComponentName(context, PlaybackService::class.java)),
            ).buildAsync()
        }
    }

    private fun restore() {
        val ids = snapshot.getString("queue", null)?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty()
        if (ids.isEmpty()) return
        queue = ids
        index = snapshot.getInt("index", 0).coerceIn(ids.indices)
        playContext = snapshot.getString("context", null) ?: "all"
        mutable.update { it.copy(active = true) }
        openJob = scope.launch {
            val settings = settingsRepository.current()
            if (!settings.miniPlayer) {
                close()
                return@launch
            }
            connect()
            engine.preferSoftwareDecoder = settings.preferSoftwareDecoder
            mutable.update { it.copy(settings = settings, speed = settings.speed) }
            open(restart = false, paused = true)
        }
    }

    private suspend fun buildQueue(request: PlayRequest, settings: AppSettings) {
        playContext = request.context
        val playlistIds = if (playContext.startsWith("playlist:")) {
            repository.playlistItems(playContext.removePrefix("playlist:").toLong()).first()
        } else {
            emptyList()
        }
        queue = QueueBuilder.build(
            repository.videos.first(), playContext, playlistIds, settings.sort, request.id,
            if (request.shuffle) System.nanoTime() else null,
        )
        index = queue.indexOf(request.id).coerceAtLeast(0)
    }

    private suspend fun publishQueue() {
        val name = when {
            playContext.startsWith("playlist:") -> {
                val id = playContext.removePrefix("playlist:").toLongOrNull()
                repository.playlists.first().firstOrNull { it.id == id }?.name ?: "Playlist"
            }
            playContext.startsWith("folder:") -> playContext.substringAfterLast('/').removePrefix("folder:")
            playContext == "favorites" -> "Favorites"
            else -> "All videos"
        }
        mutable.update {
            it.copy(
                queuePosition = index + 1, queueSize = queue.size, queueName = name,
                hasNext = index + 1 < queue.size, hasPrevious = index > 0,
            )
        }
        snapshot.edit().putString("queue", queue.joinToString(",")).putInt("index", index)
            .putString("context", playContext).apply()
    }

    private suspend fun open(restart: Boolean, paused: Boolean = false) {
        val id = queue.getOrNull(index) ?: return close()
        val video = repository.videos.first().firstOrNull { it.id == id }
        subtitleSource = null
        loadedId = null
        player.stop()
        player.clearMediaItems()
        if (video == null) {
            if (paused) close() else mutable.update { it.copy(failure = FailureKind.MISSING) }
            return
        }
        val decision = when {
            restart -> StartDecision.FROM_START
            paused -> StartDecision.RESUME
            else -> PlaybackRules.start(video.positionMs, state.value.settings.resume)
        }
        mutable.update {
            it.copy(
                video = video, ended = false, failure = null, warning = null, tracks = emptyList(),
                externalSubtitle = null, subtitleDelayMs = 0, positionMs = 0, durationMs = video.durationMs,
                askResume = decision == StartDecision.ASK, audioOnly = false,
            )
        }
        publishQueue()
        if (decision != StartDecision.ASK) {
            start(if (decision == StartDecision.RESUME) video.positionMs else 0, paused)
        }
    }

    fun answerResume(resume: Boolean) {
        val video = state.value.video ?: return
        mutable.update { it.copy(askResume = false) }
        start(if (resume) video.positionMs else 0)
    }

    private fun start(positionMs: Long, paused: Boolean = false) {
        val video = state.value.video ?: return
        val language = state.value.settings.subtitleLanguage
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setPreferredTextLanguage(language.ifEmpty { null })
            .build()
        startupAt = SystemClock.elapsedRealtime()
        load(item(video, null), positionMs, !paused)
        loadedId = video.id
        if (!paused) persist.launch {
            repository.markPlayStarted(video.id)
            if (playContext.startsWith("playlist:")) {
                repository.setPlaylistLast(playContext.removePrefix("playlist:").toLong(), video.id)
            }
        }
    }

    private fun load(item: MediaItem, positionMs: Long, playNow: Boolean = true) {
        player.setMediaItem(item, positionMs)
        player.setPlaybackSpeed(state.value.speed)
        player.prepare()
        player.playWhenReady = playNow
    }

    private fun item(video: Video, subtitle: File?): MediaItem {
        val builder = MediaItem.Builder()
            .setUri(Uri.parse(video.uri))
            .setMediaId(video.id.toString())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(video.title).build())
        if (subtitle != null) {
            val mime = when (subtitle.extension) {
                "vtt" -> MimeTypes.TEXT_VTT
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            builder.setSubtitleConfigurations(
                listOf(
                    MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subtitle))
                        .setMimeType(mime)
                        .setLabel("External file")
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build(),
                ),
            )
        }
        return builder.build()
    }

    fun loadSubtitle(uri: Uri, name: String) {
        val extension = name.substringAfterLast('.', "").lowercase()
        if (extension !in setOf("srt", "vtt", "ass", "ssa")) {
            mutable.update { it.copy(warning = "Choose an SRT, VTT, ASS or SSA subtitle file.") }
            return
        }
        subtitleSource = uri
        subtitleExtension = extension
        mutable.update { it.copy(externalSubtitle = name, subtitleDelayMs = 0) }
        applySubtitle(0)
    }

    /** Delay works for external files only: the player has no offset control for embedded tracks. */
    fun shiftSubtitle(deltaMs: Long) {
        if (subtitleSource == null) return
        val delayMs = state.value.subtitleDelayMs + deltaMs
        mutable.update { it.copy(subtitleDelayMs = delayMs) }
        applySubtitle(delayMs)
    }

    private fun applySubtitle(delayMs: Long) {
        val source = subtitleSource ?: return
        val video = state.value.video ?: return
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(source)?.use { it.readBytes() } ?: return@runCatching null
                    var text = bytes.toString(Charsets.UTF_8)
                    // Older subtitle files are often Windows-1252.
                    if ('\uFFFD' in text) text = bytes.toString(charset("windows-1252"))
                    File(context.cacheDir, "subtitle_$delayMs.$subtitleExtension").apply {
                        writeText(SubtitleShifter.shift(text.removePrefix("\uFEFF"), delayMs))
                    }
                }.getOrNull()
            }
            if (file == null) {
                mutable.update { it.copy(warning = "The subtitle file could not be read.") }
            } else {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .build()
                load(item(video, file), player.currentPosition)
            }
        }
    }

    fun togglePlay() {
        if (state.value.ended) replay() else if (player.playWhenReady) pause() else player.play()
    }

    fun play() = player.play()

    fun pause() {
        player.pause()
        save()
    }

    fun seekBy(deltaMs: Long) = seekTo(player.currentPosition + deltaMs)

    fun seekTo(positionMs: Long) {
        val end = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        player.seekTo(positionMs.coerceIn(0, end))
        mutable.update { it.copy(ended = false, positionMs = player.currentPosition) }
    }

    fun replay() {
        mutable.update { it.copy(ended = false) }
        player.seekTo(0)
        player.play()
    }

    fun skip(direction: Int) {
        val target = index + direction
        if (target !in queue.indices) return
        save()
        index = target
        openJob?.cancel()
        openJob = scope.launch { open(restart = false) }
    }

    fun retry() {
        mutable.update { it.copy(failure = null) }
        player.prepare()
    }

    fun setSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
        mutable.update { it.copy(speed = speed) }
    }

    fun toggleMute() {
        val muted = !state.value.muted
        player.volume = if (muted) 0f else 1f
        mutable.update { it.copy(muted = muted) }
    }

    fun cycleRepeat() = mutable.update { it.copy(repeat = RepeatSetting.entries[(it.repeat.ordinal + 1) % 3]) }

    fun toggleFavorite() {
        val video = state.value.video ?: return
        mutable.update { it.copy(video = video.copy(favorite = !video.favorite)) }
        persist.launch { repository.setFavorite(video.id, !video.favorite) }
    }

    fun setAspect(mode: Int) = scope.launch { settingsRepository.update { it.copy(aspect = mode) } }

    fun selectTrack(option: TrackOption) {
        val group = player.currentTracks.groups.getOrNull(option.group) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(option.type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.track))
            .build()
        mutable.update { if (option.type == C.TRACK_TYPE_TEXT) it.copy(subtitlesOff = false) else it }
    }

    fun disableSubtitles() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        mutable.update { it.copy(subtitlesOff = true) }
    }

    fun dismissWarning() = mutable.update { it.copy(warning = null) }

    fun save() {
        val id = loadedId ?: return
        val position = player.currentPosition
        val duration = player.duration
        if (duration <= 0) return
        persist.launch { repository.saveProgress(id, position, duration) }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) = mutable.update { it.copy(playing = isPlaying) }

    override fun onPlaybackStateChanged(playbackState: Int) {
        mutable.update { it.copy(buffering = playbackState == Player.STATE_BUFFERING) }
        if (playbackState == Player.STATE_READY && startupAt > 0) {
            Diagnostics.log("perf", "video startup ${SystemClock.elapsedRealtime() - startupAt} ms")
            startupAt = 0
        }
        if (playbackState != Player.STATE_ENDED || loadedId == null) return
        save()
        val current = state.value
        val next = PlaybackRules.nextIndex(index, queue.size, current.repeat)
        val advance = next != null && (current.settings.autoPlayNext || current.repeat != RepeatSetting.OFF)
        when {
            current.repeat == RepeatSetting.ONE -> replay()
            advance && next != null -> {
                index = next
                openJob?.cancel()
                openJob = scope.launch { open(restart = true) }
            }
            else -> mutable.update { it.copy(ended = true) }
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        Diagnostics.log("player", "${error.errorCodeName}: ${error.cause?.javaClass?.simpleName}")
        mutable.update { it.copy(failure = classify(error)) }
    }

    override fun onTracksChanged(tracks: Tracks) {
        val options = mutableListOf<TrackOption>()
        tracks.groups.forEachIndexed { g, group ->
            if (group.type != C.TRACK_TYPE_AUDIO && group.type != C.TRACK_TYPE_TEXT) return@forEachIndexed
            for (t in 0 until group.length) {
                if (!group.isTrackSupported(t)) continue
                val format = group.getTrackFormat(t)
                val label = listOfNotNull(
                    format.label,
                    format.language,
                    format.sampleMimeType?.substringAfter('/'),
                    format.channelCount.takeIf { it > 0 }?.let { "$it ch" },
                ).joinToString(" • ").ifEmpty { "Track ${options.size + 1}" }
                options += TrackOption(group.type, g, t, label, group.isTrackSelected(t))
            }
        }
        val problem = unsupportedStream(tracks)
        val hasVideo = tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }
        mutable.update {
            it.copy(
                tracks = options,
                audioOnly = !hasVideo && tracks.groups.isNotEmpty(),
                warning = problem?.let { kind -> "${kind.title}. ${kind.advice}" } ?: it.warning,
            )
        }
    }
}
