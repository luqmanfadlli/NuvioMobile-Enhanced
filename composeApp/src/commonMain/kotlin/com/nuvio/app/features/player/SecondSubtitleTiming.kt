package com.nuvio.app.features.player

import kotlin.math.abs
import kotlin.math.roundToLong

private const val SNAP_WINDOW_MS = 600L
private const val MIN_SNAPPED_DURATION_MS = 300L
private const val LINE_WINDOW_MS = 200L
private const val SAME_LINE_MS = 50L
private const val DISTINCT_SHIFT_MS = 1_000L
private const val MAX_LINE_SHIFT_MS = 90_000L
private const val RECENT_LINES = 16
private const val MIN_MATCHED_LINES = 7
private const val MIN_MATCHED_LINES_OTHER_SPEED = 10
private const val MIN_MATCHED_SHARE = 0.75
private const val MIN_LINES_AHEAD_OF_RUNNER_UP = 3
private val otherSpeeds = listOf(25.0 / 23.976, 23.976 / 25.0, 25.0 / 24.0, 24.0 / 25.0)

private fun nearestIndex(sorted: List<Long>, value: Long): Int {
    val found = sorted.binarySearch(value)
    if (found >= 0) return found
    val next = -found - 1
    return when {
        next == 0 -> 0
        next == sorted.size -> next - 1
        value - sorted[next - 1] <= sorted[next] - value -> next - 1
        else -> next
    }
}

private fun snappedTimes(times: List<Long>, mainTimes: List<Long>): Map<Long, Long> {
    if (times.isEmpty() || mainTimes.isEmpty()) return emptyMap()
    return buildMap {
        times.forEachIndexed { index, time ->
            val main = mainTimes[nearestIndex(mainTimes, time)]
            if (abs(main - time) <= SNAP_WINDOW_MS && nearestIndex(times, main) == index) put(time, main)
        }
    }
}

internal fun snapToMainSubtitle(
    second: List<SubtitleSyncCue>,
    main: List<SubtitleSyncCue>,
    estimatedEndStartsMs: Set<Long> = emptySet(),
): List<SubtitleSyncCue> {
    fun List<Long>.distinctSorted() = distinct().sorted()
    val starts = snappedTimes(
        second.map { it.startTimeMs }.distinctSorted(),
        main.map { it.startTimeMs }.distinctSorted(),
    )
    val ends = snappedTimes(
        second.map { it.endTimeMs }.distinctSorted(),
        main.filterNot { it.startTimeMs in estimatedEndStartsMs }.map { it.endTimeMs }.distinctSorted(),
    )
    return second.map { cue ->
        val start = starts[cue.startTimeMs] ?: cue.startTimeMs
        val end = ends[cue.endTimeMs] ?: cue.endTimeMs
        when {
            end - start >= MIN_SNAPPED_DURATION_MS -> cue.copy(startTimeMs = start, endTimeMs = end)
            cue.endTimeMs > start -> cue.copy(startTimeMs = start)
            else -> cue
        }
    }.sortedBy { it.startTimeMs }
}

internal data class LineTiming(val scale: Double, val shiftMs: Long) {
    fun retime(cues: List<SubtitleSyncCue>): List<SubtitleSyncCue> = cues.map {
        it.copy(startTimeMs = map(it.startTimeMs), endTimeMs = map(it.endTimeMs))
    }

    private fun map(timeMs: Long): Long = ((timeMs * scale).roundToLong() + shiftMs).coerceAtLeast(0L)

    fun isCloseTo(other: LineTiming?): Boolean =
        other != null && scale == other.scale && abs(shiftMs - other.shiftMs) <= SAME_LINE_MS
}

internal class ShownLines {
    private val starts = ArrayDeque<Long>()

    val recent: List<Long> get() = starts.toList()

    fun add(startMs: Long): Boolean {
        val isRepeated = starts.lastOrNull()?.let { abs(it - startMs) <= SAME_LINE_MS } == true
        if (isRepeated) return false
        starts.removeAll { abs(it - startMs) <= SAME_LINE_MS }
        starts.addLast(startMs)
        while (starts.size > RECENT_LINES) starts.removeFirst()
        return true
    }
}

private class LineFit(val shiftMs: Long, val matched: Int, val errorMs: Long)

internal fun matchShownLines(shownStartsMs: List<Long>, cues: List<SubtitleSyncCue>): LineTiming? {
    if (shownStartsMs.size < MIN_MATCHED_LINES || cues.isEmpty()) return null
    fun match(scale: Double, minMatched: Int): LineTiming? {
        val starts = cues.map { (it.startTimeMs * scale).roundToLong() }.distinct().sorted()
        fun errors(shiftMs: Long) = shownStartsMs.mapNotNull { shown ->
            val time = shown - shiftMs
            (time - starts[nearestIndex(starts, time)]).takeIf { abs(it) <= LINE_WINDOW_MS }
        }
        val fits = shownStartsMs.flatMap { shown -> starts.map { shown - it } }
            .filter { abs(it) <= MAX_LINE_SHIFT_MS }
            .distinct()
            .map { shift -> errors(shift).let { errors -> LineFit(shift, errors.size, errors.sumOf { abs(it) }) } }
        val best = fits.minWithOrNull(compareBy({ -it.matched }, { it.errorMs })) ?: return null
        if (best.matched < minMatched || best.matched < shownStartsMs.size * MIN_MATCHED_SHARE) return null
        val runnerUp = fits.filter { abs(it.shiftMs - best.shiftMs) > DISTINCT_SHIFT_MS }.maxOfOrNull { it.matched } ?: 0
        if (best.matched - runnerUp < MIN_LINES_AHEAD_OF_RUNNER_UP) return null
        val sorted = errors(best.shiftMs).sorted()
        return LineTiming(scale, best.shiftMs + sorted[sorted.size / 2])
    }
    return match(1.0, MIN_MATCHED_LINES)
        ?: otherSpeeds.firstNotNullOfOrNull { match(it, MIN_MATCHED_LINES_OTHER_SPEED) }
}
