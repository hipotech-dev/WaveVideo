@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.hipotech.wavevideo.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import com.hipotech.wavevideo.model.LibraryLogic
import com.hipotech.wavevideo.model.PlaybackRules
import com.hipotech.wavevideo.model.RepeatSetting
import com.hipotech.wavevideo.model.StartDecision
import com.hipotech.wavevideo.model.SubtitleShifter
import com.hipotech.wavevideo.model.Video
import com.hipotech.wavevideo.playback.FailureKind
import com.hipotech.wavevideo.playback.PlaybackEngine
import com.hipotech.wavevideo.playback.PlaybackService
import com.hipotech.wavevideo.playback.classify
import com.hipotech.wavevideo.playback.unsupportedStream
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TrackOption(val type: Int, val group: Int, val track: Int, val label: String, val selected: Boolean)

data class PlayerState(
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

@HiltViewModel
class PlayerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val engine: PlaybackEngine,
    private val saved: SavedStateHandle,
) : ViewModel(), Player.Listener {
    private val mutable = MutableStateFlow(PlayerState())
    val state = mutable.asStateFlow()

    // Outlives the screen so the final position is still written.
    private val persist = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val player = engine.player()
    private val connection = MediaController.Builder(
        context,
        SessionToken(context, ComponentName(context, PlaybackService::class.java)),
    ).buildAsync()

    private var queue: List<Long> = emptyList()
    private var index = 0
    private var loadedId: Long? = null
    private var subtitleSource: Uri? = null
    private var subtitleExtension = "srt"
    private var startupAt = 0L
    private val playContext: String = saved.get<String>("context") ?: "all"

    /** The player that the video surface should show. */
    val videoPlayer: Player get() = player

    init {
        player.addListener(this)
        viewModelScope.launch {
            val settings = settingsRepository.current()
            engine.preferSoftwareDecoder = settings.preferSoftwareDecoder
            mutable.update { it.copy(settings = settings, speed = settings.speed) }
            val videos = repository.videos.first()
            val requested: Long = saved.get<Long>("current") ?: saved.get<Long>("id") ?: -1
            queue = buildQueue(videos, settings, requested)
            index = queue.indexOf(requested).coerceAtLeast(0)
            open(restart = saved.get<Boolean>("restart") == true && saved.get<Long>("current") == null)
        }
        viewModelScope.launch {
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
        viewModelScope.launch {
            settingsRepository.settings.collect { s -> mutable.update { it.copy(settings = s) } }
        }
    }

    private suspend fun buildQueue(videos: List<Video>, settings: AppSettings, requested: Long): List<Long> {
        val available = videos.filter { it.available }
        val ids = when {
            playContext.startsWith("playlist:") -> {
                val playable = available.mapTo(HashSet()) { it.id }
                repository.playlistItems(playContext.removePrefix("playlist:").toLong()).first().filter { it in playable }
            }
            playContext.startsWith("folder:") ->
                LibraryLogic.sort(available.filter { it.folder == playContext.removePrefix("folder:") }, settings.sort).map { it.id }
            playContext == "favorites" -> LibraryLogic.sort(available.filter { it.favorite }, settings.sort).map { it.id }
            else -> LibraryLogic.sort(available, settings.sort).map { it.id }
        }.ifEmpty { listOf(requested) }
        if (saved.get<Boolean>("shuffle") != true) return ids
        // A stored seed keeps the same shuffled order after process death.
        val seed = saved.get<Long>("seed") ?: System.nanoTime().also { saved["seed"] = it }
        val first = saved.get<Long>("id") ?: requested
        return listOf(first) + ids.filter { it != first }.shuffled(java.util.Random(seed))
    }

    private suspend fun open(restart: Boolean) {
        val id = queue.getOrNull(index) ?: return
        val video = repository.videos.first().firstOrNull { it.id == id }
        subtitleSource = null
        loadedId = null
        player.stop()
        player.clearMediaItems()
        if (video == null) {
            mutable.update { it.copy(failure = FailureKind.MISSING) }
            return
        }
        saved["current"] = id
        val decision = if (restart) StartDecision.FROM_START else PlaybackRules.start(video.positionMs, state.value.settings.resume)
        mutable.update {
            it.copy(
                video = video, ended = false, failure = null, warning = null, tracks = emptyList(),
                externalSubtitle = null, subtitleDelayMs = 0, positionMs = 0, durationMs = video.durationMs,
                askResume = decision == StartDecision.ASK, audioOnly = false,
                hasNext = index + 1 < queue.size, hasPrevious = index > 0,
            )
        }
        if (decision != StartDecision.ASK) start(if (decision == StartDecision.RESUME) video.positionMs else 0)
    }

    fun answerResume(resume: Boolean) {
        val video = state.value.video ?: return
        mutable.update { it.copy(askResume = false) }
        start(if (resume) video.positionMs else 0)
    }

    private fun start(positionMs: Long) {
        val video = state.value.video ?: return
        val language = state.value.settings.subtitleLanguage
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setPreferredTextLanguage(language.ifEmpty { null })
            .build()
        startupAt = SystemClock.elapsedRealtime()
        load(item(video, null), positionMs)
        loadedId = video.id
        persist.launch {
            repository.markPlayStarted(video.id)
            if (playContext.startsWith("playlist:")) {
                repository.setPlaylistLast(playContext.removePrefix("playlist:").toLong(), video.id)
            }
        }
    }

    private fun load(item: MediaItem, positionMs: Long) {
        player.setMediaItem(item, positionMs)
        player.setPlaybackSpeed(state.value.speed)
        player.prepare()
        player.playWhenReady = true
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
        viewModelScope.launch {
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
        viewModelScope.launch { open(restart = false) }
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

    fun setAspect(mode: Int) = viewModelScope.launch { settingsRepository.update { it.copy(aspect = mode) } }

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
                viewModelScope.launch { open(restart = true) }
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

    override fun onCleared() {
        save()
        player.removeListener(this)
        player.stop()
        player.clearMediaItems()
        player.volume = 1f
        MediaController.releaseFuture(connection)
    }
}
