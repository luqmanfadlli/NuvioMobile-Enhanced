@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.graphics.Typeface
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import androidx.media3.common.C

/**
 * Turns a subtitle file the app can play (SRT, WebVTT, ASS/SSA, TTML) into the cues written to the
 * Cast receiver's WebVTT file. Parsing goes through the same Media3 path as the app's own subtitle
 * rendering, so the TV shows the same lines as the phone.
 */
internal object CastSubtitleCueConverter {
    private const val DEFAULT_CUE_DURATION_US = 4_000_000L

    fun convert(rawText: String, sourceUrl: String, stripSdh: Boolean): List<CastSubtitleCue> {
        // The receiver lays out right-to-left text itself; the phone's RTL rewrite would misplace punctuation.
        val parsed = parseSidecarTimedCuesRobust(rawText, sourceUrl, applyRtlFix = false).cues
        val out = ArrayList<CastSubtitleCue>(parsed.size)
        for (entry in parsed) {
            val startUs = entry.startTimeUs
            if (startUs == C.TIME_UNSET) continue
            val endUs = when {
                entry.endTimeUs != C.TIME_UNSET -> entry.endTimeUs
                entry.durationUs != C.TIME_UNSET -> startUs + entry.durationUs
                else -> startUs + DEFAULT_CUE_DURATION_US
            }
            val text = entry.cues
                .mapNotNull { cue -> cue.text?.let { cueText(it, stripSdh) } }
                .filter { it.isNotBlank() }
                .joinToString("\n")
            if (text.isBlank()) continue
            out += CastSubtitleCue(
                startMs = startUs / 1_000L,
                endMs = endUs / 1_000L,
                text = text,
            )
        }
        return out
    }

    private fun cueText(text: CharSequence, stripSdh: Boolean): String {
        if (stripSdh) {
            // The filter works on plain text, so styling is dropped for lines it has to edit.
            val plain = text.toString()
            val filtered = SubtitleSdhFilter.filter(plain) ?: return ""
            if (filtered != plain) return CastSubtitleWebVtt.escape(filtered)
        }
        return toWebVttMarkup(text)
    }

    /** Escapes [text] and keeps its bold, italic and underline spans as WebVTT `<b>`, `<i>`, `<u>` tags. */
    internal fun toWebVttMarkup(text: CharSequence): String {
        if (text !is Spanned) return CastSubtitleWebVtt.escape(text.toString())
        val marks = ArrayList<StyleMark>()
        for (span in text.getSpans(0, text.length, Any::class.java)) {
            val start = text.getSpanStart(span)
            val end = text.getSpanEnd(span)
            if (start < 0 || end <= start) continue
            when (span) {
                is StyleSpan -> {
                    if (span.style == Typeface.BOLD || span.style == Typeface.BOLD_ITALIC) {
                        marks += StyleMark(start, end, "b")
                    }
                    if (span.style == Typeface.ITALIC || span.style == Typeface.BOLD_ITALIC) {
                        marks += StyleMark(start, end, "i")
                    }
                }
                is UnderlineSpan -> marks += StyleMark(start, end, "u")
            }
        }
        if (marks.isEmpty()) return CastSubtitleWebVtt.escape(text.toString())

        // Re-open tags at every boundary so they always nest, even when spans overlap.
        val out = StringBuilder(text.length + marks.size * 8)
        val open = ArrayList<StyleMark>()
        for (index in text.indices) {
            val active = marks.filter { it.start <= index && index < it.end }
            var keep = 0
            while (keep < open.size && open[keep] in active) keep++
            for (closing in open.size - 1 downTo keep) {
                out.append("</").append(open[closing].tag).append('>')
                open.removeAt(closing)
            }
            for (opening in active.filter { it !in open }.sortedByDescending { it.end }) {
                out.append('<').append(opening.tag).append('>')
                open += opening
            }
            out.append(CastSubtitleWebVtt.escape(text[index].toString()))
        }
        for (closing in open.size - 1 downTo 0) {
            out.append("</").append(open[closing].tag).append('>')
        }
        return out.toString()
    }

    private data class StyleMark(val start: Int, val end: Int, val tag: String)
}
