package com.nuvio.app.features.livetv

import com.nuvio.app.core.storage.AppFileCache
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val PATH = "live_tv/sports_scores.json"
private const val OUTDATED_MILLIS = 10L * 60L * 1000L
private const val FORGOTTEN_MILLIS = 12L * 60L * 60L * 1000L
private const val KEPT_DAY_MILLIS = 24L * 60L * 60L * 1000L

private val cacheJson = Json { ignoreUnknownKeys = true }

internal class LiveTvSportsLoaded(
    val events: List<LiveTvSportsEvent>,
    val fetchedAtMillis: Long,
    val eventsAtMillis: Long = fetchedAtMillis,
    val day: Long = 0L,
    val failures: Int = 0,
    val error: String? = null,
    val calendar: Set<String>? = null,
) {
    fun expired() = LiveTvSportsLoaded(events, 0L, eventsAtMillis, day, failures, error, calendar)

    fun shownEvents(nowMillis: Long): List<LiveTvSportsEvent> {
        val age = nowMillis - eventsAtMillis
        return when {
            age < OUTDATED_MILLIS -> events
            age > FORGOTTEN_MILLIS -> events.filter { it.state != LiveTvSportsState.Live }
            else -> events.map { if (it.state == LiveTvSportsState.Live) it.copy(outdatedAtMillis = eventsAtMillis) else it }
        }
    }
}

@Serializable
internal class LiveTvSportsMotoGpCalendar(val seasonId: String, val events: List<MotoGpEvent>, val fetchedAtMillis: Long)

internal class LiveTvSportsSnapshot(
    val feeds: Map<String, LiveTvSportsLoaded> = emptyMap(),
    val days: Map<Long, LiveTvSportsLoaded> = emptyMap(),
    val schedules: Map<String, LiveTvSportsLoaded> = emptyMap(),
    val motoGpCalendar: LiveTvSportsMotoGpCalendar? = null,
    val pause: LiveTvSportsPause = LiveTvSportsPause(),
)

@Serializable
private class SavedLeague(
    val label: String,
    val path: String,
    val category: LiveTvSportsCategory,
    val feed: LiveTvSportsFeed,
)

@Serializable
private class SavedEvent(
    val id: String,
    val leagueId: String,
    val name: String,
    val startMillis: Long,
    val state: LiveTvSportsState,
    val statusDetail: String,
    val competitors: List<LiveTvSportsCompetitor>,
    val broadcasts: List<String>,
    val competition: String? = null,
)

@Serializable
private class SavedLoaded(
    val events: List<SavedEvent>,
    val fetchedAtMillis: Long,
    val eventsAtMillis: Long,
    val day: Long,
    val failures: Int = 0,
    val calendar: Set<String>? = null,
)

@Serializable
private class SavedSnapshot(
    val feeds: Map<String, SavedLoaded>,
    val days: Map<Long, SavedLoaded>,
    val schedules: Map<String, SavedLoaded>,
    val leagues: Map<String, SavedLeague>,
    val motoGpCalendar: LiveTvSportsMotoGpCalendar? = null,
    @SerialName("espnPause") val pause: LiveTvSportsPause = LiveTvSportsPause(),
)

private fun LiveTvSportsLoaded.toSaved() = SavedLoaded(
    events = events.map {
        SavedEvent(it.id, it.league.id, it.name, it.startMillis, it.state, it.statusDetail, it.competitors, it.broadcasts, it.competition)
    },
    fetchedAtMillis = fetchedAtMillis,
    eventsAtMillis = eventsAtMillis,
    day = day,
    failures = failures,
    calendar = calendar,
)

internal fun encodeLiveTvSportsSnapshot(snapshot: LiveTvSportsSnapshot): String {
    val otherLeagues = (snapshot.feeds.values + snapshot.days.values + snapshot.schedules.values)
        .flatMap { it.events }
        .map { it.league }
        .distinctBy { it.id }
        .filter { liveTvSportsLeague(it.id) == null }
    return cacheJson.encodeToString(
        SavedSnapshot(
            feeds = snapshot.feeds.mapValues { it.value.toSaved() },
            days = snapshot.days.mapValues { it.value.toSaved() },
            schedules = snapshot.schedules.mapValues { it.value.toSaved() },
            leagues = otherLeagues.associate { it.id to SavedLeague(it.label, it.path, it.category, it.feed) },
            motoGpCalendar = snapshot.motoGpCalendar,
            pause = snapshot.pause,
        ),
    )
}

internal fun decodeLiveTvSportsSnapshot(payload: String, nowMillis: Long): LiveTvSportsSnapshot {
    val saved = cacheJson.decodeFromString<SavedSnapshot>(payload)
    val leagues = saved.leagues.mapValues { (id, league) ->
        LiveTvSportsLeague(id, league.label, league.path, league.category, league.feed)
    }
    fun SavedLoaded.toLoaded() = LiveTvSportsLoaded(
        events = events.mapNotNull {
            val league = liveTvSportsLeague(it.leagueId) ?: leagues[it.leagueId] ?: return@mapNotNull null
            LiveTvSportsEvent(it.id, league, it.name, it.startMillis, it.state, it.statusDetail, it.competitors, it.broadcasts, it.competition)
        },
        fetchedAtMillis = fetchedAtMillis.takeIf { it <= nowMillis && failures == 0 } ?: 0L,
        eventsAtMillis = eventsAtMillis.takeIf { it <= nowMillis } ?: 0L,
        day = day,
        calendar = calendar,
    )
    fun <K> Map<K, SavedLoaded>.recent() = mapValues { it.value.toLoaded() }.filterValues { nowMillis - it.eventsAtMillis < KEPT_DAY_MILLIS }
    return LiveTvSportsSnapshot(
        feeds = saved.feeds.filterKeys { liveTvSportsLeague(it) != null }.mapValues { it.value.toLoaded() },
        days = saved.days.recent(),
        schedules = saved.schedules.recent(),
        motoGpCalendar = saved.motoGpCalendar,
        pause = saved.pause,
    )
}

internal object LiveTvSportsCache {
    fun read(nowMillis: Long): LiveTvSportsSnapshot? = runCatching {
        AppFileCache.read(PATH)?.takeIf { it.isNotBlank() }?.let { decodeLiveTvSportsSnapshot(it, nowMillis) }
    }.getOrNull()

    fun write(snapshot: LiveTvSportsSnapshot) {
        runCatching { AppFileCache.write(PATH, encodeLiveTvSportsSnapshot(snapshot)) }
    }
}
