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
import kotlinx.coroutines.delay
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
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_sports_hub_paused
import nuvio.composeapp.generated.resources.live_tv_sports_hub_refused
import org.jetbrains.compose.resources.getString
import kotlin.time.Clock
import kotlin.time.Instant

object LiveTvSportsRepository {
    private class FetchedFeed(val events: List<LiveTvSportsEvent>, val calendar: Set<String>? = null)

    private const val ESPN_BASE = "https://site.api.espn.com/apis/site/v2/sports"
    private const val CRICKET_BY_DAY = "https://site.web.api.espn.com/apis/site/v2/sports/cricket/scorepanel?dates="
    private const val MOTO_GP_BASE = "https://api.motogp.pulselive.com/motogp/v1/results"
    private const val LOG_TAG = "LiveTvSports"
    private const val HOUR_MILLIS = 60L * 60L * 1000L
    private const val MOTO_GP_CALENDAR_MAX_AGE_MILLIS = 12 * HOUR_MILLIS
    private const val PAST_DAY_MAX_AGE_MILLIS = 12 * HOUR_MILLIS
    private const val COMING_DAY_MAX_AGE_MILLIS = 3 * HOUR_MILLIS
    private const val SCHEDULE_MAX_AGE_MILLIS = 3 * HOUR_MILLIS
    private const val CALENDAR_MAX_AGE_MILLIS = 72 * HOUR_MILLIS
    private const val RETRY_MILLIS = 10L * 60L * 1000L
    private const val MANUAL_REFRESH_GAP_MILLIS = 30_000L
    private const val MANUAL_REFRESH_FEEDBACK_MILLIS = 400L
    private const val SAVE_DELAY_MILLIS = 3_000L
    private const val SAVE_GAP_MILLIS = 3L * 60L * 1000L
    private const val MAX_KEPT_DAYS = 3
    private const val MAX_KEPT_TEAM_LISTS = 12

    private val refusedStatuses = setOf(403, 429, 503)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val requestPermits = Semaphore(6)
    private val publishLock = Mutex()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val espnHeaders = mapOf("Accept" to "application/json")
    private val motoGpHeaders = mapOf(
        "Accept" to "application/json",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36",
    )
    private val _uiState = MutableStateFlow(LiveTvSportsUiState())
    val uiState: StateFlow<LiveTvSportsUiState> = _uiState.asStateFlow()
    private val feeds = mutableMapOf<String, LiveTvSportsLoaded>()
    private val days = LinkedHashMap<Long, LiveTvSportsLoaded>()
    private val schedules = mutableMapOf<String, LiveTvSportsLoaded>()
    private val teamLists = LinkedHashMap<String, List<LiveTvSportsTeam>>()
    private var motoGpCalendar: LiveTvSportsMotoGpCalendar? = null
    private var shownDay = 0
    private var followedTeams: List<LiveTvSportsTeam> = emptyList()
    private var job: Job? = null
    private var followJob: Job? = null
    private var dayJob: Job? = null
    private var scheduleJob: Job? = null
    private var saveJob: Job? = null
    private var savedAtMillis = 0L
    private val restoreLock = Mutex()
    private var isRestored = false

    fun refreshIfStale() {
        if (job?.isActive == true) return
        job = scope.launch {
            restore()
            followJob?.join()
            val due = dueLeagues()
            when {
                due.isNotEmpty() -> {
                    val today = liveTvSportsToday()
                    load(due, isVisible = feeds.values.count { it.day == today } < due.size)
                }
                !_uiState.value.hasLoaded || _uiState.value.isLoading -> publish(isLast = true)
            }
        }
    }

    fun refreshFollowed(teams: List<LiveTvSportsTeam>) {
        if (job?.isActive == true || followJob?.isActive == true) return
        followJob = scope.launch {
            restore()
            val leagueIds = followedSportsLeagueIds(teams, _uiState.value.events, nowMillis())
            val due = dueLeagues().filter { it.id in leagueIds }
            if (due.isNotEmpty()) load(due, isVisible = false)
        }
    }

    fun refresh() {
        days.keys.toList().forEach { day -> days[day] = days.getValue(day).expired() }
        schedules.keys.toList().forEach { team -> schedules[team] = schedules.getValue(team).expired() }
        job?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        job = scope.launch {
            restore()
            followJob?.join()
            val now = nowMillis()
            val today = liveTvSportsToday()
            val leagues = liveTvSportsLeagues.filter { league ->
                val feed = feeds[league.id] ?: return@filter true
                val gap = if (feed.events.isEmpty() && feed.failures == 0) HOUR_MILLIS else MANUAL_REFRESH_GAP_MILLIS
                feed.day != today || now - feed.fetchedAtMillis >= gap
            }
            if (leagues.isEmpty()) {
                delay(MANUAL_REFRESH_FEEDBACK_MILLIS)
                publish(isLast = true)
            } else {
                load(leagues, isVisible = true)
            }
        }
        showDay(shownDay)
        loadSchedules(followedTeams)
    }

    suspend fun refreshLeague(leagueId: String) {
        val league = liveTvSportsLeague(leagueId) ?: return
        val refresh = scope.launch {
            restore()
            job?.join()
            if (league in dueLeagues()) load(listOf(league), isVisible = false)
        }
        refresh.join()
    }

    private fun dueLeagues(): List<LiveTvSportsLeague> {
        val now = nowMillis()
        val today = liveTvSportsToday()
        val dates = espnDays(today - 1, today + 1)
        val isPaused = LiveTvSportsEspn.isPaused()
        return liveTvSportsLeagues.filter { league ->
            if (isPaused && league.feed != LiveTvSportsFeed.MotoGp) return@filter false
            val feed = feeds[league.id] ?: return@filter true
            if (feed.day != today && feed.failures == 0) {
                now - feed.fetchedAtMillis >= CALENDAR_MAX_AGE_MILLIS ||
                    feed.events.any { it.state == LiveTvSportsState.Live } ||
                    !calendarHasNoGames(feed.calendar, dates)
            } else {
                now >= liveTvSportsNextCheckMillis(league, feed.events, feed.fetchedAtMillis, feed.failures)
            }
        }
    }

    private suspend fun load(leagues: List<LiveTvSportsLeague>, isVisible: Boolean) {
        _uiState.update { it.copy(isLoading = isVisible, errorMessage = null) }
        if (feeds.isNotEmpty()) publish()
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
                val error = result.exceptionOrNull()
                if (error?.isSportsLimit == true) return@forEach
                feeds[league.id] = LiveTvSportsLoaded(
                    events = fetched?.events ?: previous?.events.orEmpty(),
                    fetchedAtMillis = fetchedAt,
                    eventsAtMillis = if (fetched != null) fetchedAt else previous?.eventsAtMillis ?: 0L,
                    day = today,
                    failures = when (error) {
                        null -> 0
                        is LiveTvSportsHttpException -> (previous?.failures ?: 0) + 1
                        else -> 1
                    },
                    error = error?.let { it.message ?: it::class.simpleName },
                    calendar = fetched?.calendar ?: previous?.calendar,
                )
            }
            publish(isLast = index == batches.lastIndex)
        }
        scheduleSave()
    }

    fun showDay(offset: Int) {
        shownDay = offset
        dayJob?.cancel()
        val epochDay = liveTvSportsToday() + offset
        val isNearby = offset in -1..1
        _uiState.update { it.copy(isLoadingDay = !isNearby && !isDayFresh(epochDay)) }
        if (isNearby) return
        dayJob = scope.launch {
            restore()
            val kept = days.remove(epochDay)?.also { days[epochDay] = it }
            if (kept != null) publish()
            if (isDayFresh(epochDay)) {
                _uiState.update { it.copy(isLoadingDay = false) }
                return@launch
            }
            job?.join()
            val dates = espnDays(epochDay, epochDay)
            val leagues = liveTvSportsLeagues.filterNot { calendarHasNoGames(feeds[it.id]?.calendar, dates) }
            val priorityIds = liveTvSportsLeagues.take(LiveTvSportsPriorityLeagues).mapTo(mutableSetOf()) { it.id }
            val events = kept?.events.orEmpty().groupBy { it.league.id }.toMutableMap()
            var hasFailures = false
            val batches = leagues.partition { it.id in priorityIds }.toList().filter { it.isNotEmpty() }
            batches.forEachIndexed { index, batch ->
                val results = withContext(Dispatchers.Default) {
                    batch.map { league -> async { league.id to fetch(league, dates, epochDay, epochDay).getOrNull() } }.awaitAll()
                }
                results.forEach { (leagueId, fetched) ->
                    if (fetched != null) events[leagueId] = fetched.events else hasFailures = true
                }
                val now = nowMillis()
                val fetchedAt = when {
                    index != batches.lastIndex -> 0L
                    hasFailures -> now - dayMaxAgeMillis(epochDay) + RETRY_MILLIS
                    else -> now
                }
                days.remove(epochDay)
                days[epochDay] = LiveTvSportsLoaded(events.values.flatten(), fetchedAt, eventsAtMillis = now)
                while (days.size > MAX_KEPT_DAYS) days.remove(days.keys.first())
                publish()
            }
            val pausedMessage = if (hasFailures && LiveTvSportsEspn.isPaused()) pausedText() else null
            _uiState.update { it.copy(isLoadingDay = false, errorMessage = pausedMessage ?: it.errorMessage) }
            scheduleSave()
        }
    }

    private fun dayMaxAgeMillis(epochDay: Long): Long =
        if (epochDay < liveTvSportsToday()) PAST_DAY_MAX_AGE_MILLIS else COMING_DAY_MAX_AGE_MILLIS

    private fun isDayFresh(epochDay: Long): Boolean =
        days[epochDay]?.let { nowMillis() - it.fetchedAtMillis < dayMaxAgeMillis(epochDay) } == true

    fun loadSchedules(teams: List<LiveTvSportsTeam>) {
        followedTeams = teams
        scheduleJob?.cancel()
        scheduleJob = scope.launch {
            restore()
            publish()
            val now = nowMillis()
            val due = teams.filter { team ->
                schedules[team.key]?.let { now - it.fetchedAtMillis >= SCHEDULE_MAX_AGE_MILLIS } != false
            }
            if (due.isEmpty()) return@launch
            val results = withContext(Dispatchers.Default) {
                due.map { team -> async { team.key to requestPermits.withPermit { fetchSchedule(team) } } }.awaitAll()
            }
            val fetchedAt = nowMillis()
            results.forEach { (key, events) ->
                val previous = schedules[key]
                schedules[key] = if (events != null) {
                    LiveTvSportsLoaded(events, fetchedAt)
                } else {
                    LiveTvSportsLoaded(
                        events = previous?.events.orEmpty(),
                        fetchedAtMillis = fetchedAt - SCHEDULE_MAX_AGE_MILLIS + RETRY_MILLIS,
                        eventsAtMillis = previous?.eventsAtMillis ?: 0L,
                    )
                }
            }
            publish()
            scheduleSave()
        }
    }

    private suspend fun restore() = restoreLock.withLock {
        if (isRestored) return@withLock
        val saved = withContext(Dispatchers.Default) { LiveTvSportsCache.read(nowMillis()) }
        isRestored = true
        if (saved == null) return@withLock
        LiveTvSportsEspn.restore(saved.pause)
        feeds.putAll(saved.feeds)
        days.putAll(saved.days)
        schedules.putAll(saved.schedules)
        motoGpCalendar = saved.motoGpCalendar
        publish()
    }

    private fun scheduleSave() {
        if (saveJob?.isActive == true) return
        saveJob = scope.launch {
            delay(maxOf(SAVE_DELAY_MILLIS, savedAtMillis + SAVE_GAP_MILLIS - nowMillis()))
            savedAtMillis = nowMillis()
            val followedKeys = followedTeams.mapTo(mutableSetOf()) { it.key }
            val snapshot = LiveTvSportsSnapshot(
                feeds = feeds.toMap(),
                days = days.toMap(),
                schedules = schedules.filterKeys { it in followedKeys },
                motoGpCalendar = motoGpCalendar,
                pause = LiveTvSportsEspn.pause,
            )
            withContext(Dispatchers.Default) { LiveTvSportsCache.write(snapshot) }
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

    private suspend fun pausedText(): String = getString(
        if (LiveTvSportsEspn.pause.isRefused) Res.string.live_tv_sports_hub_refused else Res.string.live_tv_sports_hub_paused,
    )

    private suspend fun publish(isLast: Boolean = false) = publishLock.withLock {
        val loaded = liveTvSportsLeagues.mapNotNull { league -> feeds[league.id]?.let { league to it } }
        val followedKeys = followedTeams.mapTo(mutableSetOf()) { it.key }
        val sources = loaded.map { it.second } + days.values + schedules.filterKeys { it in followedKeys }.values
        val now = nowMillis()
        val events = withContext(Dispatchers.Default) { sources.flatMap { it.shownEvents(now) }.distinctBy { it.key } }
        val failures = loaded.mapNotNull { (league, feed) ->
            feed.error?.let { "${league.label}: $it" }
        }
        if (isLast) {
            InAppLogger.info(LOG_TAG, "refresh: ${events.size} events, ${loaded.size} leagues, ${failures.size} failed")
        }
        val errorMessage = when {
            !isLast || events.isNotEmpty() -> null
            LiveTvSportsEspn.isPaused() -> pausedText()
            else -> failures.takeIf { it.isNotEmpty() }?.take(3)?.joinToString("\n")
        }
        _uiState.update { state ->
            state.copy(
                isLoading = state.isLoading && !isLast,
                hasLoaded = state.hasLoaded || isLast || events.isNotEmpty(),
                errorMessage = if (isLast) errorMessage else state.errorMessage,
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
            if (!error.isSportsLimit) InAppLogger.warn(LOG_TAG, "${league.id} failed: ${error.message ?: error::class.simpleName}")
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

        val whole = attempt("${dates.first()}-${dates.last()}")
        val status = (whole.exceptionOrNull() as? LiveTvSportsHttpException)?.status
        if (status == null || status in refusedStatuses || dates.size == 1) return whole.getOrThrow()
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
                if (!error.isSportsLimit) InAppLogger.warn(LOG_TAG, "schedule of ${team.name} failed: ${error.message ?: error::class.simpleName}")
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
            if (error.isSportsLimit) throw error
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
                LiveTvSportsMotoGpCalendar(seasonId, events, now).also { motoGpCalendar = it }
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

    private suspend fun fetchElement(url: String): JsonElement = json.parseToJsonElement(httpGetTextWithHeaders(url, motoGpHeaders))

    private suspend fun fetchObject(url: String): JsonObject = LiveTvSportsEspn.get(url, espnHeaders)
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
