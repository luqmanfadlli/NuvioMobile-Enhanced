package com.nuvio.app.features.livetv

import kotlinx.serialization.Serializable

private const val MINUTE = 60_000L
private const val HOUR = 60L * MINUTE
private const val LATE_START = 3 * HOUR
private const val REFUSALS_BEFORE_PAUSE = 3
private const val PAUSE_STEP_MEMORY = 30 * MINUTE
private const val LONGEST_PAUSE = 6 * HOUR
private val pauseSteps = listOf(5 * MINUTE, 15 * MINUTE, 30 * MINUTE, HOUR)

internal fun liveTvSportsNextCheckMillis(
    league: LiveTvSportsLeague,
    events: List<LiveTvSportsEvent>,
    fetchedAtMillis: Long,
    failures: Int = 0,
): Long {
    if (failures > 0) return fetchedAtMillis + minOf(5L shl (failures - 1).coerceAtMost(4), 60L) * MINUTE
    if (events.any { it.state == LiveTvSportsState.Live }) {
        val isSlow = league.feed == LiveTvSportsFeed.Tennis || league.category == LiveTvSportsCategory.Golf
        return fetchedAtMillis + if (isSlow) 5 * MINUTE else MINUTE
    }
    val starts = events.filter { it.state == LiveTvSportsState.Upcoming }.map { it.startMillis }
    if (starts.any { it in fetchedAtMillis - LATE_START..fetchedAtMillis }) return fetchedAtMillis + 5 * MINUTE
    val nextStart = starts.filter { it > fetchedAtMillis }.minOrNull()
    if (nextStart != null) return minOf(fetchedAtMillis + HOUR, nextStart + MINUTE)
    return fetchedAtMillis + if (events.isEmpty()) 12 * HOUR else 3 * HOUR
}

@Serializable
internal data class LiveTvSportsPause(
    val untilMillis: Long = 0L,
    val step: Int = 0,
    val refusals: Int = 0,
    val isRefused: Boolean = false,
) {
    fun isActive(nowMillis: Long): Boolean = nowMillis < untilMillis

    fun after(status: Int, retryAfterSeconds: Long?, nowMillis: Long): LiveTvSportsPause {
        if (isActive(nowMillis)) return this
        val isRefused = status == 403 || status == 503
        if (status != 429 && !(isRefused && refusals + 1 >= REFUSALS_BEFORE_PAUSE)) {
            return when {
                isRefused -> copy(refusals = refusals + 1)
                step > 0 && nowMillis - untilMillis > PAUSE_STEP_MEMORY -> LiveTvSportsPause()
                refusals > 0 -> copy(refusals = 0)
                else -> this
            }
        }
        val wait = maxOf(pauseSteps[step.coerceIn(pauseSteps.indices)], (retryAfterSeconds ?: 0L).coerceIn(0L, LONGEST_PAUSE / 1000L) * 1000L)
        return LiveTvSportsPause(untilMillis = nowMillis + wait, step = step + 1, isRefused = isRefused)
    }
}
