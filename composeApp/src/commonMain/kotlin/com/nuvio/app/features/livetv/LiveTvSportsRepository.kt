package com.nuvio.app.features.livetv

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.time.Clock
import kotlin.time.Instant

object LiveTvSportsRepository {
    private class MotoGpCalendar(val seasonId: String, val events: List<MotoGpEvent>, val fetchedAtMillis: Long)

    private class LeagueFeed(
        val events: List<LiveTvSportsEvent>,
        val fetchedAtMillis: Long,
        val error: Throwable? = null,
        val calendar: Set<String>? = null,
    )

    private class FetchedFeed(val events: List<LiveTvSportsEvent>, val calendar: Set<String>? = null)

    private const val ESPN_BASE = "https://site.api.espn.com/apis/site/v2/sports"
    private const val CRICKET_BY_DAY = "https://site.web.api.espn.com/apis/site/v2/sports/cricket/scorepanel?dates="
    private const val MOTO_GP_BASE = "https://api.motogp.pulselive.com/motogp/v1/results"
    private const val LOG_TAG = "LiveTvSports"
    private const val HOUR_MILLIS = 60L * 60L * 1000L
    private const val MOTO_GP_CALENDAR_MAX_AGE_MILLIS = 12 * HOUR_MILLIS
    private const val DAY_MAX_AGE_MILLIS = 2 * HOUR_MILLIS
    private const val SCHEDULE_MAX_AGE_MILLIS = HOUR_MILLIS
    private const val MAX_KEPT_DAYS = 3
    private const val MAX_KEPT_TEAM_LISTS = 12

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val requestPermits = Semaphore(6)
    private val publishLock = Mutex()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val headers = mapOf(
        "Accept" to "application/json",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36",
    )
    private val _uiState = MutableStateFlow(LiveTvSportsUiState())
    val uiState: StateFlow<LiveTvSportsUiState> = _uiState.asStateFlow()
    private val feeds = mutableMapOf<String, LeagueFeed>()
    private val days = LinkedHashMap<Long, LeagueFeed>()
    private val schedules = mutableMapOf<String, LeagueFeed>()
    private val teamLists = LinkedHashMap<String, List<LiveTvSportsTeam>>()
    private var motoGpCalendar: MotoGpCalendar? = null
    private var shownDay = 0
    private var followedTeams: List<LiveTvSportsTeam> = emptyList()
    private var job: Job? = null
    private var dayJob: Job? = null
    private var scheduleJob: Job? = null

    fun refreshIfStale() {
        if (job?.isActive == true) return
        val now = nowMillis()
        val due = liveTvSportsLeagues.filter { league ->
            val feed = feeds[league.id] ?: return@filter true
            now - feed.fetchedAtMillis >= liveTvSportsMaxAgeMillis(league, feed.events, feed.error != null)
        }
        if (due.isNotEmpty()) load(due, isVisible = feeds.isEmpty())
    }

    fun refresh() {
        days.clear()
        schedules.clear()
        load(liveTvSportsLeagues, isVisible = true)
        showDay(shownDay)
        loadSchedules(followedTeams)
    }

    private fun load(leagues: List<LiveTvSportsLeague>, isVisible: Boolean) {
        job?.cancel()
        _uiState.update { it.copy(isLoading = isVisible, errorMessage = null) }
        job = scope.launch {
            val today = liveTvSportsToday()
            val dates = espnDays(today - 1, today + 1)
            val priorityIds = liveTvSportsLeagues.take(LiveTvSportsPriorityLeagues).mapTo(mutableSetOf()) { it.id }
            val batches = leagues.partition { it.id in priorityIds }.toList().filter { it.isNotEmpty() }
            batches.forEachIndexed { index, batch ->
                val results = withContext(Dispatchers.Default) {
                    batch.map { league -> async { league to fetch(league, dates, today - 1, today + 1) } }.awaitAll()
                }
                val fetchedAt = nowMillis()
                results.forEach { (league, result) ->
                    val previous = feeds[league.id]
                    val fetched = result.getOrNull()
                    feeds[league.id] = LeagueFeed(
                        events = fetched?.events ?: previous?.events.orEmpty(),
                        fetchedAtMillis = fetchedAt,
                        error = result.exceptionOrNull(),
                        calendar = fetched?.calendar ?: previous?.calendar,
                    )
                }
                publish(isLast = index == batches.lastIndex)
            }
        }
    }

    fun showDay(offset: Int) {
        shownDay = offset
        dayJob?.cancel()
        _uiState.update { it.copy(isLoadingDay = false) }
        if (offset in -1..1) return
        val epochDay = liveTvSportsToday() + offset
        val kept = days.remove(epochDay)
        if (kept != null) {
            days[epochDay] = kept
            if (nowMillis() - kept.fetchedAtMillis < DAY_MAX_AGE_MILLIS) {
                scope.launch { publish() }
                return
            }
        }
        _uiState.update { it.copy(isLoadingDay = true) }
        dayJob = scope.launch {
            job?.join()
            val dates = espnDays(epochDay, epochDay)
            val leagues = liveTvSportsLeagues.filterNot { calendarHasNoGames(feeds[it.id]?.calendar, dates) }
            val priorityIds = liveTvSportsLeagues.take(LiveTvSportsPriorityLeagues).mapTo(mutableSetOf()) { it.id }
            val events = mutableListOf<LiveTvSportsEvent>()
            leagues.partition { it.id in priorityIds }.toList().filter { it.isNotEmpty() }.forEach { batch ->
                events += withContext(Dispatchers.Default) {
                    batch.map { league -> async { fetch(league, dates, epochDay, epochDay).getOrNull()?.events.orEmpty() } }
                        .awaitAll()
                        .flatten()
                }
                days.remove(epochDay)
                days[epochDay] = LeagueFeed(events.toList(), nowMillis())
                while (days.size > MAX_KEPT_DAYS) days.remove(days.keys.first())
                publish()
            }
            _uiState.update { it.copy(isLoadingDay = false) }
        }
    }

    fun loadSchedules(teams: List<LiveTvSportsTeam>) {
        followedTeams = teams
        val keys = teams.mapTo(mutableSetOf()) { it.key }
        val removed = schedules.keys.filter { it !in keys }
        removed.forEach(schedules::remove)
        val now = nowMillis()
        val due = teams.filter { team ->
            schedules[team.key]?.let { now - it.fetchedAtMillis >= SCHEDULE_MAX_AGE_MILLIS } != false
        }
        if (due.isEmpty() && removed.isEmpty()) return
        scheduleJob?.cancel()
        scheduleJob = scope.launch {
            val results = withContext(Dispatchers.Default) {
                due.map { team -> async { team.key to requestPermits.withPermit { fetchSchedule(team) } } }.awaitAll()
            }
            val fetchedAt = nowMillis()
            results.forEach { (key, events) ->
                schedules[key] = LeagueFeed(events ?: schedules[key]?.events.orEmpty(), fetchedAt)
            }
            publish()
        }
    }

    suspend fun teams(league: LiveTvSportsLeague): List<LiveTvSportsTeam> {
        teamLists[league.id]?.let { return it }
        val teams = withContext(Dispatchers.Default) {
            parseEspnTeams(fetchObject("$ESPN_BASE/${league.path}/teams?limit=1000"), league)
        }
        if (teams.isNotEmpty()) {
            teamLists[league.id] = teams
            while (teamLists.size > MAX_KEPT_TEAM_LISTS) teamLists.remove(teamLists.keys.first())
        }
        return teams
    }

    private suspend fun publish(isLast: Boolean = false) = publishLock.withLock {
        val loaded = liveTvSportsLeagues.mapNotNull { league -> feeds[league.id]?.let { league to it } }
        val sources = loaded.map { it.second.events } + days.values.map { it.events } + schedules.values.map { it.events }
        val events = withContext(Dispatchers.Default) { sources.flatten().distinctBy { it.key } }
        val failures = loaded.mapNotNull { (league, feed) ->
            feed.error?.let { "${league.label}: ${it.message ?: it::class.simpleName}" }
        }
        if (isLast) {
            InAppLogger.info(LOG_TAG, "refresh: ${events.size} events, ${loaded.size} leagues, ${failures.size} failed")
        }
        _uiState.update { state ->
            state.copy(
                isLoading = state.isLoading && !isLast,
                hasLoaded = state.hasLoaded || isLast || events.isNotEmpty(),
                errorMessage = failures.takeIf { isLast && events.isEmpty() && it.isNotEmpty() }?.take(3)?.joinToString("\n"),
                events = events,
            )
        }
    }

    private suspend fun fetch(
        league: LiveTvSportsLeague,
        dates: List<String>,
        firstDay: Long,
        lastDay: Long,
    ): Result<FetchedFeed> = requestPermits.withPermit {
        try {
            Result.success(
                when (league.feed) {
                    LiveTvSportsFeed.Cricket -> FetchedFeed(fetchCricket(league, dates.takeIf { firstDay == lastDay }))
                    LiveTvSportsFeed.MotoGp -> FetchedFeed(fetchMotoGp(league, firstDay, lastDay))
                    else -> fetchLeague(league, dates)
                },
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            InAppLogger.warn(LOG_TAG, "${league.id} failed: ${error.message ?: error::class.simpleName}")
            Result.failure(error)
        }
    }

    private suspend fun fetchLeague(league: LiveTvSportsLeague, dates: List<String>): FetchedFeed {
        suspend fun attempt(dateValue: String): Result<FetchedFeed> = try {
            val root = fetchObject("$ESPN_BASE/${league.path}/scoreboard?dates=$dateValue&limit=1000${league.query}")
            Result.success(FetchedFeed(parseEspnScoreboard(root, league), parseEspnCalendar(root)))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Result.failure(error)
        }

        attempt("${dates.first()}-${dates.last()}").onSuccess { return it }
        val first = attempt(dates.first()).getOrThrow()
        val others = dates.drop(1).flatMap { attempt(it).getOrNull()?.events.orEmpty() }
        return FetchedFeed(first.events + others, first.calendar)
    }

    private suspend fun fetchSchedule(team: LiveTvSportsTeam): List<LiveTvSportsEvent>? {
        val league = liveTvSportsLeague(team.leagueId) ?: return emptyList()
        val base = "$ESPN_BASE/${league.path}/teams/${team.id}/schedule"
        val urls = if (league.category == LiveTvSportsCategory.Soccer) listOf(base, "$base?fixture=true") else listOf(base)
        val now = nowMillis()
        val from = now - (LIVE_TV_SPORTS_DAYS_BACK + 1) * 24 * HOUR_MILLIS
        val until = now + (LIVE_TV_SPORTS_DAYS_AHEAD + 2) * 24 * HOUR_MILLIS
        val results = urls.map { url ->
            try {
                parseEspnSchedule(fetchObject(url), league).filter { it.startMillis in from..until }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                InAppLogger.warn(LOG_TAG, "schedule of ${team.name} failed: ${error.message ?: error::class.simpleName}")
                null
            }
        }
        return if (results.all { it == null }) null else results.filterNotNull().flatten()
    }

    private suspend fun fetchCricket(league: LiveTvSportsLeague, dates: List<String>?): List<LiveTvSportsEvent> {
        if (dates != null) return dates.flatMap { parseEspnScoreboard(fetchObject(CRICKET_BY_DAY + it), league) }
        return try {
            parseEspnScoreboard(fetchObject("$ESPN_BASE/cricket/scorepanel"), league)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            InAppLogger.warn(LOG_TAG, "cricket scorepanel failed: ${error.message ?: error::class.simpleName}")
            parseEspnScoreboard(
                fetchObject("https://site.api.espn.com/apis/personalized/v2/scoreboard/header?sport=cricket&region=in"),
                league,
            )
        }
    }

    private suspend fun fetchMotoGp(league: LiveTvSportsLeague, firstDay: Long, lastDay: Long): List<LiveTvSportsEvent> {
        val now = nowMillis()
        val calendar = motoGpCalendar
            ?.takeIf { now - it.fetchedAtMillis < MOTO_GP_CALENDAR_MAX_AGE_MILLIS }
            ?: run {
                val seasonId = parseMotoGpSeasonId(fetchElement("$MOTO_GP_BASE/seasons")) ?: error("no current season")
                val events = parseMotoGpEvents(fetchElement("$MOTO_GP_BASE/events?seasonUuid=$seasonId"))
                MotoGpCalendar(seasonId, events, now).also { motoGpCalendar = it }
            }
        val from = LocalDate.fromEpochDays(firstDay).toString()
        val until = LocalDate.fromEpochDays(lastDay).toString()
        val weekends = calendar.events.filter { it.lastDay >= from && it.firstDay <= until }
        if (weekends.isEmpty()) return emptyList()
        val categoryId = parseMotoGpCategoryId(fetchElement("$MOTO_GP_BASE/categories?seasonUuid=${calendar.seasonId}"))
            ?: return emptyList()
        return weekends.flatMap { event ->
            parseMotoGpSessions(
                root = fetchElement("$MOTO_GP_BASE/sessions?eventUuid=${event.id}&categoryUuid=$categoryId"),
                event = event,
                league = league,
                nowMillis = now,
                toEpochMillis = ::zonedToEpochMillis,
            )
        }
    }

    private suspend fun fetchElement(url: String): JsonElement = json.parseToJsonElement(httpGetTextWithHeaders(url, headers))

    private suspend fun fetchObject(url: String): JsonObject =
        fetchElement(url) as? JsonObject ?: error("unexpected response")
}

private fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

internal fun liveTvSportsToday(): Long =
    Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date.toEpochDays().toLong()

internal fun liveTvSportsDayStart(epochDay: Long): Long =
    LocalDate.fromEpochDays(epochDay).atStartOfDayIn(TimeZone.currentSystemDefault()).toEpochMilliseconds()

private val espnZone: TimeZone by lazy {
    runCatching { TimeZone.of("America/New_York") }.getOrElse { TimeZone.of("UTC-5") }
}

private fun espnDays(firstDay: Long, lastDay: Long): List<String> {
    fun espnDay(millis: Long): Long = Instant.fromEpochMilliseconds(millis).toLocalDateTime(espnZone).date.toEpochDays().toLong()
    return (espnDay(liveTvSportsDayStart(firstDay))..espnDay(liveTvSportsDayStart(lastDay + 1) - 1))
        .map { LocalDate.fromEpochDays(it).toString().replace("-", "") }
}

private fun zonedToEpochMillis(localDateTime: String, zoneId: String): Long? = runCatching {
    LocalDateTime.parse(localDateTime).toInstant(TimeZone.of(zoneId)).toEpochMilliseconds()
}.getOrNull()
