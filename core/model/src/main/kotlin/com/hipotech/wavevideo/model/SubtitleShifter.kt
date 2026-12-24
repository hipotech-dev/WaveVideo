package com.hipotech.wavevideo.model

/**
 * Applies a delay to external subtitle text by rewriting its timestamps.
 * Positive values show subtitles later. Handles SRT, WebVTT and ASS/SSA dialogue lines.
 */
object SubtitleShifter {
    private val srtVtt = Regex("(?:(\\d{1,2}):)?(\\d{2}):(\\d{2})([,.])(\\d{3})")
    private val ass = Regex("^(Dialogue:[^,]*,)(\\d+):(\\d{2}):(\\d{2})\\.(\\d{2}),(\\d+):(\\d{2}):(\\d{2})\\.(\\d{2})")

    fun shift(text: String, delayMs: Long): String {
        if (delayMs == 0L) return text
        return text.lineSequence().joinToString("\n") { line ->
            when {
                "-->" in line -> srtVtt.replace(line) { m ->
                    val (h, min, s, separator, ms) = m.destructured
                    val total = millis(h.ifEmpty { "0" }, min, s) + ms.toLong() + delayMs
                    stamp(total.coerceAtLeast(0), separator, h.isNotEmpty())
                }
                line.startsWith("Dialogue:") -> ass.replace(line) { m ->
                    val g = m.groupValues
                    val start = millis(g[2], g[3], g[4]) + g[5].toLong() * 10 + delayMs
                    val end = millis(g[6], g[7], g[8]) + g[9].toLong() * 10 + delayMs
                    g[1] + assStamp(start.coerceAtLeast(0)) + "," + assStamp(end.coerceAtLeast(0))
                }
                else -> line
            }
        }
    }

    private fun millis(h: String, m: String, s: String) = (h.toLong() * 3600 + m.toLong() * 60 + s.toLong()) * 1000

    private fun stamp(t: Long, separator: String, hadHours: Boolean): String {
        val h = t / 3_600_000
        val rest = "%02d:%02d%s%03d".format(t / 60_000 % 60, t / 1000 % 60, separator, t % 1000)
        return if (hadHours || h > 0) "%02d:%s".format(h, rest) else rest
    }

    private fun assStamp(t: Long) = "%d:%02d:%02d.%02d".format(t / 3_600_000, t / 60_000 % 60, t / 1000 % 60, t % 1000 / 10)
}
