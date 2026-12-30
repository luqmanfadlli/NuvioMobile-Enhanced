package com.nuvio.app.features.livetv

import com.nuvio.app.core.storage.AppFileCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.Instant

@Serializable
internal data class SportsGuideAiring(
    val channelId: String,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
)

@Serializable
private data class SavedSportsAirings(val airings: Map<String, List<SportsGuideAiring>> = emptyMap())

internal object LiveTvSportsAirings {
    private const val PATH = "live_tv/sports_airings.json"
    private const val KEPT_MILLIS = 8L * 24L * 60L * 60L * 1000L
    private const val MAX_EVENTS = 800
    private val json = Json { ignoreUnknownKeys = true }
    private var loaded: Map<String, List<SportsGuideAiring>>? = null

    fun all(): Map<String, List<SportsGuideAiring>> = loaded ?: runCatching {
        AppFileCache.read(PATH)?.takeIf { it.isNotBlank() }?.let { json.decodeFromString<SavedSportsAirings>(it).airings }
    }.getOrNull().orEmpty().also { loaded = it }

    suspend fun remember(matches: Map<String, List<LiveTvSportsChannelMatch>>, nowMillis: Long) {
        val found = matches.mapNotNull { (key, channels) ->
            channels.mapNotNull { match ->
                val program = match.program ?: return@mapNotNull null
                if (match.channel.catchup == null) return@mapNotNull null
                SportsGuideAiring(match.channel.id, program.title, program.startMillis, program.endMillis)
            }.takeIf { it.isNotEmpty() }?.let { key to it }
        }.toMap()
        if (found.isEmpty()) return
        val current = all()
        val next = (current + found)
            .filterValues { airings -> airings.any { nowMillis - it.startMillis < KEPT_MILLIS } }
            .entries.sortedByDescending { it.value.first().startMillis }
            .take(MAX_EVENTS)
            .associate { it.toPair() }
        if (next == current) return
        loaded = next
        withContext(Dispatchers.Default) {
            runCatching { AppFileCache.write(PATH, json.encodeToString(SavedSportsAirings(next))) }
        }
    }
}

private const val MINUTE = 60_000L

private val LiveTvSportsCategory.usualMinutes: Int
    get() = when (this) {
        LiveTvSportsCategory.Soccer, LiveTvSportsCategory.Rugby -> 130
        LiveTvSportsCategory.Football -> 220
        LiveTvSportsCategory.Baseball -> 210
        LiveTvSportsCategory.Cricket -> 480
        LiveTvSportsCategory.Fighting -> 300
        LiveTvSportsCategory.Golf -> 360
        else -> 180
    }

internal suspend fun catchupPlayback(
    event: LiveTvSportsEvent,
    match: LiveTvSportsChannelMatch,
): LiveTvVodPlayback? {
    val now = Clock.System.now().toEpochMilliseconds()
    val channel = match.channel
    val catchup = channel.catchup ?: return null
    val start = match.program?.startMillis ?: (event.startMillis - 5 * MINUTE)
    val end = maxOf(
        match.program?.endMillis ?: 0L,
        event.startMillis + (event.league.category.usualMinutes + 20) * MINUTE,
    ).coerceAtMost(now)
    val zoned = if (catchup.timeZoneId == null && usesXtreamCatchup(channel.streamUrl, catchup)) {
        catchup.copy(timeZoneId = xtreamTimeZone(channel.streamUrl))
    } else {
        catchup
    }
    val url = buildCatchupUrl(channel.streamUrl, zoned, start, end, now, ::catchupClock) ?: return null
    return LiveTvVodPlayback(
        id = "catchup:${channel.id}:${event.key}",
        title = event.name,
        streamUrl = url,
        headers = channel.headers,
        streamType = channel.streamType.takeUnless { url.contains(".m3u8", ignoreCase = true) },
        posterUrl = channel.logoUrl,
    )
}

private fun catchupClock(epochSeconds: Long, zoneId: String?): CatchupClock {
    val zone = zoneId?.let { id -> runCatching { TimeZone.of(id) }.getOrNull() } ?: TimeZone.currentSystemDefault()
    val time = Instant.fromEpochSeconds(epochSeconds).toLocalDateTime(zone)
    val (year, month, day) = time.date.toString().split('-').map { it.toInt() }
    return CatchupClock(year, month, day, time.hour, time.minute, time.second)
}
