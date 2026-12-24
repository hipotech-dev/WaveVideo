package com.hipotech.wavevideo.model

enum class ResumeMode(val label: String) { ASK("Ask"), ALWAYS("Always resume"), NEVER("Start over") }

enum class StartDecision { FROM_START, RESUME, ASK }

enum class RepeatSetting(val label: String) { OFF("Repeat off"), ALL("Repeat all"), ONE("Repeat one") }

object PlaybackRules {
    const val MIN_RESUME_MS = 10_000L

    fun isCompleted(positionMs: Long, durationMs: Long): Boolean =
        durationMs > 0 && positionMs >= (durationMs * 95) / 100

    /** Position worth persisting: finished videos and barely started ones reset to zero. */
    fun storedPosition(positionMs: Long, durationMs: Long): Long =
        if (positionMs < MIN_RESUME_MS || isCompleted(positionMs, durationMs)) 0L else positionMs

    fun start(savedMs: Long, mode: ResumeMode): StartDecision = when {
        savedMs < MIN_RESUME_MS -> StartDecision.FROM_START
        mode == ResumeMode.ALWAYS -> StartDecision.RESUME
        mode == ResumeMode.NEVER -> StartDecision.FROM_START
        else -> StartDecision.ASK
    }

    /** Next index in the queue, or null when playback should stop. */
    fun nextIndex(current: Int, size: Int, repeat: RepeatSetting): Int? = when {
        size == 0 -> null
        repeat == RepeatSetting.ONE -> current
        current + 1 < size -> current + 1
        repeat == RepeatSetting.ALL -> 0
        else -> null
    }

    fun <T> move(items: List<T>, from: Int, to: Int): List<T> {
        if (from !in items.indices || to !in items.indices) return items
        return items.toMutableList().apply { add(to, removeAt(from)) }
    }
}

object Formats {
    fun duration(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    fun size(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> "%.0f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }

    private val videoExtensions =
        setOf("mp4", "mkv", "webm", "avi", "mov", "ts", "m2ts", "m4v", "3gp", "mpg", "mpeg", "flv")

    fun isVideoFile(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in videoExtensions

    /** Removes paths and content URIs from log text. */
    fun redact(message: String): String = message
        .replace(Regex("(content|file)://\\S+"), "<uri>")
        .replace(Regex("/(storage|sdcard|data|mnt)/.*"), "<path>")
}
