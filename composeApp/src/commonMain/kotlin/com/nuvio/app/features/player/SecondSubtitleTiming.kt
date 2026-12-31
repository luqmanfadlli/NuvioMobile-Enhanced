package com.nuvio.app.features.player

import kotlin.math.abs

private const val SNAP_WINDOW_MS = 600L
private const val MIN_SNAPPED_DURATION_MS = 300L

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
