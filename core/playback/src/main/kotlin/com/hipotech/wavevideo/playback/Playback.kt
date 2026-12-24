@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.hipotech.wavevideo.playback

import android.app.PendingIntent
import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the single player instance, so there is never more than one playback session or decoder set.
 * The interface lets another engine be added later without touching the screens' wiring.
 * Call only from the main thread.
 */
interface PlaybackEngine {
    var preferSoftwareDecoder: Boolean
    fun player(): ExoPlayer
}

@Singleton
class ExoPlaybackEngine @Inject constructor(@ApplicationContext private val context: Context) : PlaybackEngine {
    @Volatile
    override var preferSoftwareDecoder = false
    private var instance: ExoPlayer? = null

    override fun player(): ExoPlayer = instance ?: create().also { instance = it }

    private fun create(): ExoPlayer {
        val selector = MediaCodecSelector { mimeType, secure, tunneling ->
            val decoders = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
            if (preferSoftwareDecoder) decoders.sortedBy { it.hardwareAccelerated } else decoders
        }
        val renderers = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(selector)
        val audio = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        return ExoPlayer.Builder(context, renderers)
            .setAudioAttributes(audio, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
    }
}

@dagger.Module
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface PlaybackModule {
    @dagger.Binds
    fun engine(implementation: ExoPlaybackEngine): PlaybackEngine
}

@AndroidEntryPoint
class PlaybackService : MediaSessionService() {
    @Inject lateinit var engine: PlaybackEngine
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val builder = MediaSession.Builder(this, engine.player())
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            builder.setSessionActivity(PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE))
        }
        session = builder.build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.release()
        session = null
        // The player is kept: a player screen may already be rebinding. stop() has freed its decoders.
        super.onDestroy()
    }
}
