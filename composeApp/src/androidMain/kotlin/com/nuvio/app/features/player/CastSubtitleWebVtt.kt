package com.nuvio.app.features.player

/** One subtitle line for the Cast receiver. [text] is WebVTT cue text: escaped, may hold `<b>`, `<i>`, `<u>`. */
internal data class CastSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/**
 * Writes the WebVTT file the Cast receiver loads as a side-loaded text track. The Default Media
 * Receiver only renders WebVTT for side-loaded subtitles, so every format the app reads (SRT, ASS,
 * TTML, VTT) is converted to this before it is sent to the TV.
 */
internal object CastSubtitleWebVtt {

    /**
     * Builds the file. [offsetMs] is the user's subtitle delay: positive shows every line later,
     * the same as the local players' subtitle delay. Lines pushed entirely before 0 are dropped.
     */
    fun build(cues: List<CastSubtitleCue>, offsetMs: Long = 0L): String {
        val out = StringBuilder(cues.size * 64 + 16)
        out.append("WEBVTT\n\n")
        for (cue in cues.sortedBy { it.startMs }) {
            val end = cue.endMs + offsetMs
            if (end <= 0L) continue
            val start = (cue.startMs + offsetMs).coerceAtLeast(0L)
            if (end <= start) continue
            val text = cueBody(cue.text) ?: continue
            out.append(timestamp(start))
                .append(" --> ")
                .append(timestamp(end))
                .append('\n')
                .append(text)
                .append("\n\n")
        }
        return out.toString()
    }

    /** `HH:MM:SS.mmm`; hours keep growing past 99 rather than wrapping. */
    fun timestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val hours = clamped / 3_600_000L
        val minutes = (clamped / 60_000L) % 60L
        val seconds = (clamped / 1_000L) % 60L
        val millis = clamped % 1_000L
        return buildString(12) {
            append(hours.toString().padStart(2, '0'))
            append(':')
            append(minutes.toString().padStart(2, '0'))
            append(':')
            append(seconds.toString().padStart(2, '0'))
            append('.')
            append(millis.toString().padStart(3, '0'))
        }
    }

    /** Escapes plain text for a WebVTT cue payload. */
    fun escape(text: String): String {
        if (text.none { it == '&' || it == '<' || it == '>' }) return text
        val out = StringBuilder(text.length + 16)
        for (char in text) {
            when (char) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                else -> out.append(char)
            }
        }
        return out.toString()
    }

    /**
     * A blank line ends a cue in WebVTT and `-->` starts a new timing line, so neither may appear
     * inside the text. Returns null when nothing visible is left.
     */
    private fun cueBody(text: String): String? {
        val lines = text
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { it.trimEnd().replace("-->", "--&gt;") }
            .filter { line -> line.isNotBlank() }
        if (lines.isEmpty()) return null
        return lines.joinToString("\n")
    }
}
