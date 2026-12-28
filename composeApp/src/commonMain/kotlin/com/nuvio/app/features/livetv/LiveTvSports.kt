package com.nuvio.app.features.livetv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import co.touchlab.kermit.Logger
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_sports_broadcast
import nuvio.composeapp.generated.resources.live_tv_sports_category_australian_football
import nuvio.composeapp.generated.resources.live_tv_sports_category_baseball
import nuvio.composeapp.generated.resources.live_tv_sports_category_basketball
import nuvio.composeapp.generated.resources.live_tv_sports_category_cricket
import nuvio.composeapp.generated.resources.live_tv_sports_category_fighting
import nuvio.composeapp.generated.resources.live_tv_sports_category_football
import nuvio.composeapp.generated.resources.live_tv_sports_category_golf
import nuvio.composeapp.generated.resources.live_tv_sports_category_hockey
import nuvio.composeapp.generated.resources.live_tv_sports_category_lacrosse
import nuvio.composeapp.generated.resources.live_tv_sports_category_racing
import nuvio.composeapp.generated.resources.live_tv_sports_category_rugby
import nuvio.composeapp.generated.resources.live_tv_sports_category_soccer
import nuvio.composeapp.generated.resources.live_tv_sports_category_tennis
import nuvio.composeapp.generated.resources.live_tv_sports_category_volleyball
import nuvio.composeapp.generated.resources.live_tv_sports_live_badge
import nuvio.composeapp.generated.resources.live_tv_sports_no_channels
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.Instant

// ---------------------------------------------------------------------------------------------
// Repository
// ---------------------------------------------------------------------------------------------

object LiveTvSportsRepository {
    private class MotoGpCalendar(val seasonId: String, val events: List<MotoGpEvent>, val fetchedAtMillis: Long)

    private class LeagueFeed(val events: List<LiveTvSportsEvent>, val fetchedAtMillis: Long, val error: Throwable?)

    private const val MOTO_GP_BASE = "https://api.motogp.pulselive.com/motogp/v1/results"
    private const val MOTO_GP_CALENDAR_MAX_AGE_MILLIS = 12 * HOUR_MILLIS

    private val log = Logger.withTag("LiveTvSports")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val requestPermits = Semaphore(8)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val headers = mapOf(
        "Accept" to "application/json",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36",
    )
    private val _uiState = MutableStateFlow(LiveTvSportsUiState())
    val uiState: StateFlow<LiveTvSportsUiState> = _uiState.asStateFlow()
    private val feeds = mutableMapOf<String, LeagueFeed>()
    private var motoGpCalendar: MotoGpCalendar? = null
    private var job: Job? = null

    fun refreshIfStale() {
        if (_uiState.value.isLoading) return
        val now = Clock.System.now().toEpochMilliseconds()
        val due = liveTvSportsLeagues.filter { league ->
            val feed = feeds[league.id] ?: return@filter true
            now - feed.fetchedAtMillis >= liveTvSportsMaxAgeMillis(league, feed.events, feed.error != null)
        }
        if (due.isNotEmpty()) load(due)
    }

    fun refresh() = load(liveTvSportsLeagues)

    private fun load(leagues: List<LiveTvSportsLeague>) {
        job?.cancel()
        _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
        job = scope.launch {
            val range = espnDates(Clock.System.now().toEpochMilliseconds())
            val priorityIds = liveTvSportsLeagues.take(LiveTvSportsPriorityLeagues).mapTo(mutableSetOf()) { it.id }
            val (priority, others) = leagues.partition { it.id in priorityIds }
            val batches = listOf(priority, others).filter { it.isNotEmpty() }
            batches.forEachIndexed { index, batch ->
                val results = withContext(Dispatchers.Default) {
                    batch.map { league -> async { league to requestPermits.withPermit { fetch(league, range) } } }.awaitAll()
                }
                val fetchedAt = Clock.System.now().toEpochMilliseconds()
                results.forEach { (league, result) ->
                    feeds[league.id] = LeagueFeed(
                        events = result.getOrNull() ?: feeds[league.id]?.events.orEmpty(),
                        fetchedAtMillis = fetchedAt,
                        error = result.exceptionOrNull(),
                    )
                }
                publish(isLast = index == batches.lastIndex)
            }
        }
    }

    private suspend fun fetch(league: LiveTvSportsLeague, range: LiveTvSportsDates): Result<List<LiveTvSportsEvent>> =
        try {
            Result.success(
                when (league.feed) {
                    LiveTvSportsFeed.Cricket -> fetchCricket(league)
                    LiveTvSportsFeed.MotoGp -> fetchMotoGp(league)
                    else -> fetchLeague(league, range)
                },
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.w { "${league.id} failed: ${error.message}" }
            InAppLogger.warn(SPORTS_LOG_TAG, "${league.id} failed: ${error.message ?: error::class.simpleName}")
            Result.failure(error)
        }

    private fun publish(isLast: Boolean) {
        val nowMillis = Clock.System.now().toEpochMilliseconds()
        val loaded = liveTvSportsLeagues.mapNotNull { league -> feeds[league.id]?.let { league to it } }
        val events = loaded
            .flatMap { (_, feed) -> feed.events }
            .filter { event ->
                when (event.state) {
                    LiveTvSportsState.Live -> true
                    LiveTvSportsState.Upcoming -> event.startMillis - nowMillis <= 48 * HOUR_MILLIS
                    LiveTvSportsState.Finished -> nowMillis - event.startMillis <= 18 * HOUR_MILLIS
                }
            }
            .distinctBy { "${it.league.id}:${it.id}" }
            .sortedWith(liveTvSportsEventOrder)
        val failures = loaded.mapNotNull { (league, feed) ->
            feed.error?.let { "${league.label}: ${it.message ?: it::class.simpleName}" }
        }
        if (isLast) {
            InAppLogger.info(
                SPORTS_LOG_TAG,
                "refresh: ${events.size} shown, ${loaded.size} leagues loaded, ${failures.size} failed",
            )
        }
        _uiState.value = LiveTvSportsUiState(
            isLoading = !isLast,
            hasLoaded = isLast || _uiState.value.hasLoaded || events.isNotEmpty(),
            errorMessage = failures.takeIf { isLast && events.isEmpty() && it.isNotEmpty() }?.take(3)?.joinToString("\n"),
            events = events,
            updatedAtMillis = nowMillis,
        )
    }

    private suspend fun fetchLeague(league: LiveTvSportsLeague, dates: LiveTvSportsDates): List<LiveTvSportsEvent> {
        val base = "$ESPN_BASE/${league.path}/scoreboard"
        suspend fun attempt(dateValue: String): Result<List<LiveTvSportsEvent>> = try {
            Result.success(parseEspnScoreboard(fetchObject("$base?dates=$dateValue&limit=1000${league.query}"), league))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Result.failure(error)
        }

        attempt(dates.range).onSuccess { return it }
        val firstDay = attempt(dates.days.first()).getOrThrow()
        return firstDay + dates.days.drop(1).flatMap { attempt(it).getOrNull().orEmpty() }
    }

    private suspend fun fetchCricket(league: LiveTvSportsLeague): List<LiveTvSportsEvent> = try {
        parseEspnScoreboard(fetchObject("$ESPN_BASE/cricket/scorepanel"), league)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        InAppLogger.warn(SPORTS_LOG_TAG, "cricket scorepanel failed: ${error.message ?: error::class.simpleName}")
        parseEspnScoreboard(
            fetchObject("https://site.api.espn.com/apis/personalized/v2/scoreboard/header?sport=cricket&region=in"),
            league,
        )
    }

    private suspend fun fetchMotoGp(league: LiveTvSportsLeague): List<LiveTvSportsEvent> {
        val now = Clock.System.now().toEpochMilliseconds()
        val calendar = motoGpCalendar
            ?.takeIf { now - it.fetchedAtMillis < MOTO_GP_CALENDAR_MAX_AGE_MILLIS }
            ?: run {
                val seasonId = parseMotoGpSeasonId(fetchElement("$MOTO_GP_BASE/seasons")) ?: error("no current season")
                val events = parseMotoGpEvents(fetchElement("$MOTO_GP_BASE/events?seasonUuid=$seasonId"))
                MotoGpCalendar(seasonId, events, now).also { motoGpCalendar = it }
            }
        val from = isoDay(now - 24 * HOUR_MILLIS)
        val until = isoDay(now + 48 * HOUR_MILLIS)
        return calendar.events.filter { it.lastDay >= from && it.firstDay <= until }.flatMap { event ->
            val categoryId = parseMotoGpCategoryId(fetchElement("$MOTO_GP_BASE/categories?seasonUuid=${calendar.seasonId}"))
                ?: return@flatMap emptyList()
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

private const val HOUR_MILLIS = 60L * 60L * 1000L
private const val SPORTS_LOG_TAG = "LiveTvSports"
private const val ESPN_BASE = "https://site.api.espn.com/apis/site/v2/sports"

private fun isoDay(millis: Long): String =
    Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.UTC).date.toString()

private fun zonedToEpochMillis(localDateTime: String, zoneId: String): Long? = runCatching {
    LocalDateTime.parse(localDateTime).toInstant(TimeZone.of(zoneId)).toEpochMilliseconds()
}.getOrNull()

private val liveTvSportsEventOrder = Comparator<LiveTvSportsEvent> { a, b ->
    val rank = { event: LiveTvSportsEvent ->
        when (event.state) {
            LiveTvSportsState.Live -> 0
            LiveTvSportsState.Upcoming -> 1
            LiveTvSportsState.Finished -> 2
        }
    }
    val byRank = rank(a).compareTo(rank(b))
    when {
        byRank != 0 -> byRank
        a.state == LiveTvSportsState.Finished -> b.startMillis.compareTo(a.startMillis)
        else -> a.startMillis.compareTo(b.startMillis)
    }
}

internal class LiveTvSportsDates(val range: String, val days: List<String>)

/**
 * ESPN scoreboards are keyed by US Eastern calendar days. Covers yesterday through the day after
 * tomorrow, in Eastern time (fixed UTC-5; the one-hour DST error only shifts the window edges).
 */
private fun espnDates(nowMillis: Long): LiveTvSportsDates {
    val easternOffsetMillis = -5 * HOUR_MILLIS
    fun ymd(millis: Long): String {
        val date = Instant.fromEpochMilliseconds(millis + easternOffsetMillis).toLocalDateTime(TimeZone.UTC).date
        return "${date.year}${date.monthNumber.toString().padStart(2, '0')}${date.dayOfMonth.toString().padStart(2, '0')}"
    }
    val days = (-1..2).map { offset -> ymd(nowMillis + offset * 24 * HOUR_MILLIS) }
    return LiveTvSportsDates(range = "${days.first()}-${days.last()}", days = days)
}

// ---------------------------------------------------------------------------------------------
// Channel matching
// ---------------------------------------------------------------------------------------------

private val channelNoiseTokens = setOf(
    "hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "h265", "h264", "1080p", "720p", "50fps", "60fps",
    "raw", "vip", "backup", "live", "tv",
)

internal fun normalizeSportsName(value: String): String =
    value.lowercase()
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .split(' ')
        .filter { it.isNotBlank() && it !in channelNoiseTokens }
        .joinToString(" ")

/**
 * Finds playlist channels that probably carry [event]: channels named after both teams (event
 * channels many providers create per match) rank first, then channels whose name matches one of
 * ESPN's broadcaster names as a whole-word sequence.
 */
internal fun matchSportsChannels(
    event: LiveTvSportsEvent,
    channels: List<Pair<LiveTvChannel, String>>,
    limit: Int = 8,
): List<LiveTvChannel> {
    val teamKeys = event.competitors
        .map { normalizeSportsName(it.shortName).ifBlank { normalizeSportsName(it.name) } }
        .filter { it.length >= 3 }
    val broadcastKeys = event.broadcasts.map(::normalizeSportsName).filter { it.length >= 3 }
    val leagueKeys = event.league.channelKeywords
    if (teamKeys.size < 2 && broadcastKeys.isEmpty() && leagueKeys.isEmpty()) return emptyList()
    return channels.asSequence()
        .mapNotNull { (channel, normalized) ->
            val padded = " $normalized "
            val score = when {
                teamKeys.size >= 2 && teamKeys.all { padded.contains(" $it ") } -> 3
                broadcastKeys.any { it == normalized } -> 2
                broadcastKeys.any { padded.contains(" $it ") } -> 1
                leagueKeys.any { padded.contains(" $it ") } -> 1
                else -> 0
            }
            if (score > 0) channel to score else null
        }
        .sortedWith(compareByDescending<Pair<LiveTvChannel, Int>> { it.second }.thenBy { it.first.name.length })
        .take(limit)
        .map { it.first }
        .toList()
}

// ---------------------------------------------------------------------------------------------
// UI
// ---------------------------------------------------------------------------------------------

@Composable
internal fun LiveTvSportsControls(
    allLabel: String,
    liveLabel: String,
    leagues: List<LiveTvSportsLeague>,
    hasLive: Boolean,
    selectedFilter: String,
    counts: Map<String, Int>,
    onFilterSelected: (String) -> Unit,
) {
    val categories = leagues.map { it.category }.distinct().sorted()
    val selectedCategory = categories.firstOrNull { it.filterKey == selectedFilter }
        ?: leagues.firstOrNull { it.id == selectedFilter }?.category
    val categoryLeagues = leagues.filter { it.category == selectedCategory }
    LiveTvSportsChipRow {
        LiveTvPanelFilterChip(
            label = allLabel,
            selected = selectedFilter == LIVE_TV_SPORTS_FILTER_ALL,
            onClick = { onFilterSelected(LIVE_TV_SPORTS_FILTER_ALL) },
            count = counts[LIVE_TV_SPORTS_FILTER_ALL],
        )
        if (hasLive) {
            LiveTvPanelFilterChip(
                label = liveLabel,
                selected = selectedFilter == LIVE_TV_SPORTS_FILTER_LIVE,
                onClick = { onFilterSelected(LIVE_TV_SPORTS_FILTER_LIVE) },
                count = counts[LIVE_TV_SPORTS_FILTER_LIVE],
            )
        }
        categories.forEach { category ->
            LiveTvPanelFilterChip(
                label = stringResource(category.labelRes),
                selected = selectedCategory == category,
                onClick = { onFilterSelected(category.filterKey) },
                count = counts[category.filterKey],
            )
        }
    }
    if (categoryLeagues.size > 1) {
        LiveTvSportsChipRow {
            categoryLeagues.forEach { league ->
                LiveTvPanelFilterChip(
                    label = league.label,
                    selected = selectedFilter == league.id,
                    onClick = {
                        onFilterSelected(if (selectedFilter == league.id) league.category.filterKey else league.id)
                    },
                    count = counts[league.id],
                )
            }
        }
    }
}

@Composable
private fun LiveTvSportsChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

internal val LiveTvSportsCategory.filterKey: String
    get() = "sport:$name"

private val LiveTvSportsCategory.labelRes: StringResource
    get() = when (this) {
        LiveTvSportsCategory.Soccer -> Res.string.live_tv_sports_category_soccer
        LiveTvSportsCategory.Football -> Res.string.live_tv_sports_category_football
        LiveTvSportsCategory.Basketball -> Res.string.live_tv_sports_category_basketball
        LiveTvSportsCategory.Baseball -> Res.string.live_tv_sports_category_baseball
        LiveTvSportsCategory.Cricket -> Res.string.live_tv_sports_category_cricket
        LiveTvSportsCategory.Fighting -> Res.string.live_tv_sports_category_fighting
        LiveTvSportsCategory.Hockey -> Res.string.live_tv_sports_category_hockey
        LiveTvSportsCategory.Tennis -> Res.string.live_tv_sports_category_tennis
        LiveTvSportsCategory.Racing -> Res.string.live_tv_sports_category_racing
        LiveTvSportsCategory.Rugby -> Res.string.live_tv_sports_category_rugby
        LiveTvSportsCategory.Golf -> Res.string.live_tv_sports_category_golf
        LiveTvSportsCategory.Volleyball -> Res.string.live_tv_sports_category_volleyball
        LiveTvSportsCategory.AustralianFootball -> Res.string.live_tv_sports_category_australian_football
        LiveTvSportsCategory.Lacrosse -> Res.string.live_tv_sports_category_lacrosse
    }

internal const val LIVE_TV_SPORTS_FILTER_ALL = "all"
internal const val LIVE_TV_SPORTS_FILTER_LIVE = "live"

internal fun LazyListScope.liveTvSportsList(
    events: List<LiveTvSportsEvent>,
    matchedChannels: Map<String, List<LiveTvChannel>>,
    matchedAddonEvents: Map<String, List<LiveTvSportsAddonEvent>>,
    nowMillis: Long,
    onChannelClick: (LiveTvChannel) -> Unit,
    onAddonEventClick: (LiveTvSportsAddonEvent) -> Unit,
) {
    items(events, key = { "sports:${it.league.id}:${it.id}" }) { event ->
        LiveTvSportsEventCard(
            event = event,
            channels = matchedChannels["${event.league.id}:${event.id}"].orEmpty(),
            addonEvents = matchedAddonEvents["${event.league.id}:${event.id}"].orEmpty(),
            nowMillis = nowMillis,
            onChannelClick = onChannelClick,
            onAddonEventClick = onAddonEventClick,
        )
    }
}

@Composable
private fun LiveTvSportsEventCard(
    event: LiveTvSportsEvent,
    channels: List<LiveTvChannel>,
    addonEvents: List<LiveTvSportsAddonEvent>,
    nowMillis: Long,
    onChannelClick: (LiveTvChannel) -> Unit,
    onAddonEventClick: (LiveTvSportsAddonEvent) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Surface(
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            channels.firstOrNull()?.let(onChannelClick)
                ?: addonEvents.firstOrNull()?.let(onAddonEventClick)
        },
        enabled = channels.isNotEmpty() || addonEvents.isNotEmpty(),
        color = tokens.colors.surface,
        shape = tokens.shapes.compactCard,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = listOfNotNull(event.league.label, event.competition).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textMuted,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                LiveTvSportsStatus(event = event, nowMillis = nowMillis)
            }
            if (event.competitors.size >= 2) {
                event.competitors.forEach { competitor ->
                    LiveTvSportsCompetitorRow(
                        competitor = competitor,
                        showScore = event.state != LiveTvSportsState.Upcoming,
                        dimmed = event.state == LiveTvSportsState.Finished &&
                            event.competitors.any { it.isWinner } && !competitor.isWinner,
                    )
                }
            } else {
                Text(
                    text = event.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (event.broadcasts.isNotEmpty()) {
                Text(
                    text = stringResource(Res.string.live_tv_sports_broadcast, event.broadcasts.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (channels.isNotEmpty() || addonEvents.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                ) {
                    addonEvents.forEach { addonEvent ->
                        LiveTvSportsAddonChip(addonEvent = addonEvent, onClick = { onAddonEventClick(addonEvent) })
                    }
                    channels.forEach { channel ->
                        LiveTvSportsChannelChip(channel = channel, onClick = { onChannelClick(channel) })
                    }
                }
            } else if (event.state != LiveTvSportsState.Finished) {
                Text(
                    text = stringResource(Res.string.live_tv_sports_no_channels),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted.copy(alpha = 0.7f),
                )
            }
        }
    }
}

@Composable
private fun LiveTvSportsStatus(event: LiveTvSportsEvent, nowMillis: Long) {
    val tokens = MaterialTheme.nuvio
    when (event.state) {
        LiveTvSportsState.Live -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(Res.string.live_tv_sports_live_badge),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFFE53935))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            if (event.statusDetail.isNotBlank()) {
                Text(
                    text = event.statusDetail,
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textSecondary,
                    maxLines = 1,
                )
            }
        }

        LiveTvSportsState.Upcoming -> Text(
            text = formatSportsStart(event.startMillis, nowMillis),
            style = MaterialTheme.typography.labelMedium,
            color = tokens.colors.accent,
            fontWeight = FontWeight.SemiBold,
        )

        LiveTvSportsState.Finished -> Text(
            text = event.statusDetail.ifBlank { formatSportsStart(event.startMillis, nowMillis) },
            style = MaterialTheme.typography.labelMedium,
            color = tokens.colors.textMuted,
        )
    }
}

private fun formatSportsStart(startMillis: Long, nowMillis: Long): String {
    val zone = TimeZone.currentSystemDefault()
    val start = Instant.fromEpochMilliseconds(startMillis).toLocalDateTime(zone)
    val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(zone).date
    val time = formatLiveTvEpgTime(startMillis)
    return if (start.date == today) {
        time
    } else {
        "${start.dayOfMonth.toString().padStart(2, '0')}/${start.monthNumber.toString().padStart(2, '0')} $time"
    }
}

@Composable
private fun LiveTvSportsCompetitorRow(
    competitor: LiveTvSportsCompetitor,
    showScore: Boolean,
    dimmed: Boolean,
) {
    val tokens = MaterialTheme.nuvio
    val textColor = if (dimmed) tokens.colors.textMuted else tokens.colors.textPrimary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.size(26.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (!competitor.logoUrl.isNullOrBlank()) {
                AsyncImage(
                    model = competitor.logoUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.SportsSoccer,
                    contentDescription = null,
                    tint = tokens.colors.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Text(
            text = competitor.name,
            style = MaterialTheme.typography.titleSmall,
            color = textColor,
            fontWeight = if (competitor.isWinner) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (showScore && !competitor.score.isNullOrBlank()) {
            Text(
                text = competitor.score,
                style = MaterialTheme.typography.titleMedium,
                color = textColor,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun LiveTvSportsChannelChip(
    channel: LiveTvChannel,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .clip(tokens.shapes.chip)
            .background(tokens.colors.overlaySelected)
            .clickable(onClick = onClick)
            .padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(tokens.colors.surfaceCard),
            contentAlignment = Alignment.Center,
        ) {
            if (!channel.logoUrl.isNullOrBlank()) {
                AsyncImage(
                    model = channel.logoUrl,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(2.dp),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = tokens.colors.accent,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Text(
            text = channel.name,
            style = MaterialTheme.typography.labelLarge,
            color = tokens.colors.accent,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun LiveTvSportsAddonChip(
    addonEvent: LiveTvSportsAddonEvent,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .clip(tokens.shapes.chip)
            .background(tokens.colors.accent.copy(alpha = 0.18f))
            .clickable(onClick = onClick)
            .padding(start = 8.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = tokens.colors.accent,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = addonEvent.addonName,
            style = MaterialTheme.typography.labelLarge,
            color = tokens.colors.accent,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
