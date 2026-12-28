package app.bolbol.tv.core.cast

import app.bolbol.tv.core.player.subtitles.SubtitleCue
import app.bolbol.tv.core.player.subtitles.SubtitleTrack

/**
 * Writes the already cleaned and direction-fixed cues (core:player `VttParser`) in the formats TVs read.
 * [offsetMs] > 0 shows the text later, like the player's «دیرتر».
 */
internal object SubtitleExport {
    private const val BOM = '\uFEFF'
    private const val RLE = '\u202B'
    private const val PDF = '\u202C'

    /** Google Cast. */
    fun webVtt(track: SubtitleTrack, offsetMs: Int): String = buildString {
        append("WEBVTT\n\n")
        for (cue in track.shifted(offsetMs)) {
            append(time(cue.startMs, '.')).append(" --> ").append(time(cue.endMs, '.')).append('\n')
            cue.lines.forEach { append(it.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")).append('\n') }
            append('\n')
        }
    }

    /**
     * DLNA TVs. The BOM tells them the file is UTF-8 (many guess a Latin code page otherwise), and every line is
     * wrapped in an explicit right-to-left embedding because TV players lay SRT out left-to-right.
     */
    fun srt(track: SubtitleTrack, offsetMs: Int): String = buildString {
        append(BOM)
        track.shifted(offsetMs).forEachIndexed { i, cue ->
            append(i + 1).append("\r\n")
            append(time(cue.startMs, ',')).append(" --> ").append(time(cue.endMs, ',')).append("\r\n")
            cue.lines.forEach { append(RLE).append(it).append(PDF).append("\r\n") }
            append("\r\n")
        }
    }

    /** The TV-browser page: `[[startMs,endMs,"text"],…]`. */
    fun json(track: SubtitleTrack, offsetMs: Int): String =
        track.shifted(offsetMs).joinToString(",", "[", "]") { "[${it.startMs},${it.endMs},${jsonString(it.lines.joinToString("\n"))}]" }

    private fun SubtitleTrack.shifted(offsetMs: Int): List<SubtitleCue> = cues.mapNotNull {
        val end = it.endMs + offsetMs
        if (end <= 0) null else it.copy(startMs = (it.startMs + offsetMs).coerceAtLeast(0), endMs = end)
    }

    private fun time(ms: Long, separator: Char): String {
        fun Long.pad(n: Int) = toString().padStart(n, '0')
        return "${(ms / 3_600_000).pad(2)}:${(ms / 60_000 % 60).pad(2)}:${(ms / 1000 % 60).pad(2)}$separator${(ms % 1000).pad(3)}"
    }
}

/** A JSON string literal that is also safe inside an HTML script. */
internal fun jsonString(s: String): String = buildString(s.length + 2) {
    append('"')
    for (c in s) when {
        c == '"' || c == '\\' -> append('\\').append(c)
        c < ' ' || c == '<' || c == '\u2028' || c == '\u2029' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
        else -> append(c)
    }
    append('"')
}
