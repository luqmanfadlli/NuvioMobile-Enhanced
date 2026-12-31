package com.nuvio.app.features.livetv

internal const val LIVE_TV_SPORTS_FILTER_ALL = "all"
internal const val LIVE_TV_SPORTS_FILTER_LIVE = "live"
internal const val LIVE_TV_SPORTS_FILTER_MINE = "mine"
internal const val LIVE_TV_SPORTS_FILTER_WATCH = "watch"
internal const val LIVE_TV_SPORTS_DAYS_BACK = 7
internal const val LIVE_TV_SPORTS_DAYS_AHEAD = 14

private const val DAY = 24L * 60L * 60L * 1000L
private const val MINE_GROUP_KEY = "mine"
private const val LIVE_ROW_PER_LEAGUE = 3
private const val LIVE_ROW_LIMIT = 12

internal val LiveTvSportsCategory.filterKey: String
    get() = "sport:$name"

internal data class LiveTvSportsQuery(
    val filter: String,
    val dayStartMillis: Long,
    val dayEndMillis: Long,
    val todayStartMillis: Long,
    val teamKeys: Set<String>,
    val leagueIds: Set<String>,
)

internal sealed interface LiveTvSportsGroupTitle {
    data object MyTeams : LiveTvSportsGroupTitle
    data class League(val league: LiveTvSportsLeague) : LiveTvSportsGroupTitle
    data class Day(val offset: Int) : LiveTvSportsGroupTitle
}

internal data class LiveTvSportsGroup(
    val key: String,
    val title: LiveTvSportsGroupTitle,
    val events: List<LiveTvSportsEvent>,
    val isFollowed: Boolean,
    val expandedByDefault: Boolean,
) {
    val liveCount: Int = events.count { it.state == LiveTvSportsState.Live }
}

internal data class LiveTvSportsPage(
    val categories: List<Pair<LiveTvSportsCategory, Int>> = emptyList(),
    val total: Int = 0,
    val liveCount: Int = 0,
    val liveRow: List<LiveTvSportsEvent> = emptyList(),
    val groups: List<LiveTvSportsGroup> = emptyList(),
) {
    val events: List<LiveTvSportsEvent> = groups.flatMap { it.events }.distinctBy { it.key }
}

internal val liveTvSportsEventOrder = Comparator<LiveTvSportsEvent> { a, b ->
    val byState = a.state.rank.compareTo(b.state.rank)
    when {
        byState != 0 -> byState
        a.state == LiveTvSportsState.Finished -> b.startMillis.compareTo(a.startMillis)
        else -> a.startMillis.compareTo(b.startMillis)
    }
}

private val LiveTvSportsState.rank: Int
    get() = when (this) {
        LiveTvSportsState.Live -> 0
        LiveTvSportsState.Upcoming -> 1
        LiveTvSportsState.Finished -> 2
    }

private val leagueOrder = liveTvSportsLeagues.withIndex().associate { (index, league) -> league.id to index }

internal fun LiveTvSportsEvent.isFollowed(teamKeys: Set<String>): Boolean =
    teamKeys.isNotEmpty() && competitors.any { competitor -> teamKey(competitor)?.let { it in teamKeys } == true }

internal fun buildLiveTvSportsPage(events: List<LiveTvSportsEvent>, query: LiveTvSportsQuery): LiveTvSportsPage {
    val isToday = query.dayStartMillis == query.todayStartMillis
    val dayEvents = events.filter { event ->
        event.startMillis in query.dayStartMillis until query.dayEndMillis ||
            (isToday && event.state == LiveTvSportsState.Live)
    }
    val live = events.filter { it.state == LiveTvSportsState.Live }
    val page = LiveTvSportsPage(
        categories = dayEvents.groupingBy { it.league.category }.eachCount().toList().sortedBy { it.first },
        total = dayEvents.size,
        liveCount = live.size,
        liveRow = if (isToday && query.filter == LIVE_TV_SPORTS_FILTER_ALL) liveRow(live, query) else emptyList(),
    )
    val groups = when (query.filter) {
        LIVE_TV_SPORTS_FILTER_MINE -> groupMine(events, query)
        LIVE_TV_SPORTS_FILTER_LIVE -> groupByLeague(live, query, expandAll = true)
        LIVE_TV_SPORTS_FILTER_WATCH -> groupByLeague(dayEvents, query, expandAll = true)
        LIVE_TV_SPORTS_FILTER_ALL -> {
            val mine = dayEvents.filter { it.isFollowed(query.teamKeys) }
            val mineGroup = LiveTvSportsGroup(
                key = MINE_GROUP_KEY,
                title = LiveTvSportsGroupTitle.MyTeams,
                events = mine.sortedWith(liveTvSportsEventOrder),
                isFollowed = true,
                expandedByDefault = true,
            )
            listOf(mineGroup).filter { it.events.isNotEmpty() } + groupByLeague(dayEvents, query, expandAll = false)
        }
        else -> groupByLeague(dayEvents.filter { it.league.category.filterKey == query.filter }, query, expandAll = true)
    }
    return page.copy(groups = groups)
}

private fun liveRow(live: List<LiveTvSportsEvent>, query: LiveTvSportsQuery): List<LiveTvSportsEvent> {
    val shownPerLeague = mutableMapOf<String, Int>()
    return live
        .sortedWith(
            compareBy<LiveTvSportsEvent> { !it.isFollowed(query.teamKeys) }
                .thenBy { it.league.id !in query.leagueIds }
                .thenBy { leagueOrder[it.league.id] ?: Int.MAX_VALUE }
                .thenBy { it.startMillis },
        )
        .filter { event ->
            val shown = shownPerLeague[event.league.id] ?: 0
            shownPerLeague[event.league.id] = shown + 1
            shown < LIVE_ROW_PER_LEAGUE || event.isFollowed(query.teamKeys)
        }
        .take(LIVE_ROW_LIMIT)
}

private fun groupByLeague(
    events: List<LiveTvSportsEvent>,
    query: LiveTvSportsQuery,
    expandAll: Boolean,
): List<LiveTvSportsGroup> {
    val leagues = events.groupBy { it.league.id }.entries
        .sortedWith(
            compareBy<Map.Entry<String, List<LiveTvSportsEvent>>> { it.key !in query.leagueIds }
                .thenBy { leagueOrder[it.key] ?: Int.MAX_VALUE },
        )
    return leagues.mapIndexed { index, (leagueId, games) ->
        val isFollowed = leagueId in query.leagueIds
        LiveTvSportsGroup(
            key = "league:$leagueId",
            title = LiveTvSportsGroupTitle.League(games.first().league),
            events = games.sortedWith(liveTvSportsEventOrder),
            isFollowed = isFollowed,
            expandedByDefault = expandAll || isFollowed || index < 2 || leagues.size <= 4,
        )
    }
}

private fun groupMine(events: List<LiveTvSportsEvent>, query: LiveTvSportsQuery): List<LiveTvSportsGroup> {
    val from = query.todayStartMillis - LIVE_TV_SPORTS_DAYS_BACK * DAY
    val until = query.todayStartMillis + (LIVE_TV_SPORTS_DAYS_AHEAD + 1) * DAY
    val byDay = events
        .filter { it.isFollowed(query.teamKeys) && (it.state == LiveTvSportsState.Live || it.startMillis in from until until) }
        .groupBy { event ->
            if (event.state == LiveTvSportsState.Live) 0
            else (event.startMillis - query.todayStartMillis).floorDiv(DAY).toInt()
        }
    val ahead = byDay.keys.filter { it >= 0 }.sorted()
    val past = byDay.keys.filter { it < 0 }.sortedDescending()
    return (ahead + past).map { offset ->
        LiveTvSportsGroup(
            key = "day:$offset",
            title = LiveTvSportsGroupTitle.Day(offset),
            events = byDay.getValue(offset).sortedWith(liveTvSportsEventOrder),
            isFollowed = false,
            expandedByDefault = true,
        )
    }
}

private const val HOME_RECENT_MILLIS = 12L * 60L * 60L * 1000L
private const val HOME_LATE_START_MILLIS = 3L * 60L * 60L * 1000L
private const val HOME_UPCOMING_PER_TEAM = 3
private const val HOME_ROW_LIMIT = 20

internal fun liveTvSportsHomeEvents(
    events: List<LiveTvSportsEvent>,
    teamKeys: Set<String>,
    nowMillis: Long,
): List<LiveTvSportsEvent> {
    val mine = events.filter { it.isFollowed(teamKeys) }.distinctBy { it.key }
    val live = mine.filter { it.state == LiveTvSportsState.Live }.sortedBy { it.startMillis }
    val finished = mine
        .filter { it.state == LiveTvSportsState.Finished && it.startMillis >= nowMillis - HOME_RECENT_MILLIS }
        .sortedByDescending { it.startMillis }
    val shownPerTeam = mutableMapOf<String, Int>()
    val upcoming = mine
        .filter {
            it.state == LiveTvSportsState.Upcoming &&
                it.startMillis in nowMillis - HOME_LATE_START_MILLIS..nowMillis + LIVE_TV_SPORTS_DAYS_AHEAD * DAY
        }
        .sortedBy { it.startMillis }
        .filter { event ->
            val teams = event.competitors.mapNotNull(event::teamKey).filter { it in teamKeys }
            val isShown = teams.any { (shownPerTeam[it] ?: 0) < HOME_UPCOMING_PER_TEAM }
            if (isShown) teams.forEach { shownPerTeam[it] = (shownPerTeam[it] ?: 0) + 1 }
            isShown
        }
    return (live + finished + upcoming).take(HOME_ROW_LIMIT)
}

internal fun followedSportsLeagueIds(
    teams: List<LiveTvSportsTeam>,
    events: List<LiveTvSportsEvent>,
    nowMillis: Long,
): Set<String> {
    val teamKeys = teams.mapTo(mutableSetOf()) { it.key }
    return teams.mapTo(mutableSetOf()) { it.leagueId } +
        events.filter { it.startMillis in nowMillis - DAY..nowMillis + DAY && it.isFollowed(teamKeys) }.map { it.league.id }
}
