@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.hipotech.wavevideo.playback

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlaybackException

enum class FailureKind(val title: String, val advice: String) {
    MISSING("File not found", "It may have been moved or deleted, or its drive removed. Rescan the library."),
    PERMISSION("Permission needed", "Access to this file was removed. Grant media access or add the folder again."),
    CONTAINER("Unsupported file format", "This device's player cannot read this type of file."),
    CORRUPTED("Damaged file", "The file seems incomplete or corrupted. Try copying it again."),
    VIDEO_CODEC("Unsupported video codec", "This device has no decoder for the picture in this file."),
    AUDIO_CODEC("Unsupported audio codec", "This device has no decoder for the sound in this file."),
    DECODER("Decoder could not start", "Try again, or switch the software decoder preference in Settings."),
    OTHER("Playback failed", "Try again. Details are in Settings, Diagnostics."),
}

fun classify(error: PlaybackException): FailureKind {
    val format = (error as? ExoPlaybackException)
        ?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }
        ?.rendererFormat
    val isAudio = MimeTypes.isAudio(format?.sampleMimeType)
    return when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> FailureKind.MISSING
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> FailureKind.PERMISSION
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> FailureKind.CONTAINER
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
        -> FailureKind.CORRUPTED
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        -> if (isAudio) FailureKind.AUDIO_CODEC else FailureKind.VIDEO_CODEC
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        -> FailureKind.DECODER
        else -> FailureKind.OTHER
    }
}

/** A file can play with one stream missing instead of failing; report that too. */
fun unsupportedStream(tracks: Tracks): FailureKind? {
    fun unplayable(type: Int): Boolean {
        val groups = tracks.groups.filter { it.type == type }
        return groups.isNotEmpty() && groups.none { it.isSupported }
    }
    return when {
        unplayable(C.TRACK_TYPE_VIDEO) -> FailureKind.VIDEO_CODEC
        unplayable(C.TRACK_TYPE_AUDIO) -> FailureKind.AUDIO_CODEC
        else -> null
    }
}
