package com.nuvio.app.features.livetv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.calendar.rememberDateText
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_retry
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
import nuvio.composeapp.generated.resources.live_tv_sports_empty_title
import nuvio.composeapp.generated.resources.live_tv_sports_filter_live
import nuvio.composeapp.generated.resources.live_tv_sports_hub_channel_count
import nuvio.composeapp.generated.resources.live_tv_sports_hub_empty_message
import nuvio.composeapp.generated.resources.live_tv_sports_hub_follow
import nuvio.composeapp.generated.resources.live_tv_sports_hub_following
import nuvio.composeapp.generated.resources.live_tv_sports_hub_games
import nuvio.composeapp.generated.resources.live_tv_sports_hub_highlights
import nuvio.composeapp.generated.resources.live_tv_sports_hub_my_teams
import nuvio.composeapp.generated.resources.live_tv_sports_hub_no_replays
import nuvio.composeapp.generated.resources.live_tv_sports_hub_no_streams
import nuvio.composeapp.generated.resources.live_tv_sports_hub_open_details
import nuvio.composeapp.generated.resources.live_tv_sports_hub_show_all_streams
import nuvio.composeapp.generated.resources.live_tv_sports_hub_video_clip
import nuvio.composeapp.generated.resources.live_tv_sports_hub_video_recap
import nuvio.composeapp.generated.resources.live_tv_sports_hub_video_condensed
import nuvio.composeapp.generated.resources.live_tv_sports_hub_video_full
import nuvio.composeapp.generated.resources.live_tv_sports_hub_replay_failed
import nuvio.composeapp.generated.resources.live_tv_sports_hub_catchup
import nuvio.composeapp.generated.resources.live_tv_sports_hub_no_teams_message
import nuvio.composeapp.generated.resources.live_tv_sports_hub_no_teams_title
import nuvio.composeapp.generated.resources.live_tv_sports_hub_pick_teams
import nuvio.composeapp.generated.resources.live_tv_sports_hub_reason_broadcaster
import nuvio.composeapp.generated.resources.live_tv_sports_hub_reason_guide
import nuvio.composeapp.generated.resources.live_tv_sports_hub_reason_name
import nuvio.composeapp.generated.resources.live_tv_sports_hub_replays
import nuvio.composeapp.generated.resources.live_tv_sports_hub_search_teams
import nuvio.composeapp.generated.resources.live_tv_sports_hub_table
import nuvio.composeapp.generated.resources.live_tv_sports_hub_teams_empty
import nuvio.composeapp.generated.resources.live_tv_sports_hub_teams_failed
import nuvio.composeapp.generated.resources.live_tv_sports_hub_today
import nuvio.composeapp.generated.resources.live_tv_sports_hub_tomorrow
import nuvio.composeapp.generated.resources.live_tv_sports_hub_unfollow
import nuvio.composeapp.generated.resources.live_tv_sports_hub_where_to_watch
import nuvio.composeapp.generated.resources.live_tv_sports_hub_yesterday
import nuvio.composeapp.generated.resources.live_tv_sports_live_badge
import nuvio.composeapp.generated.resources.live_tv_sports_load_failed
import nuvio.composeapp.generated.resources.live_tv_sports_no_channels
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

@Stable
internal class LiveTvSportsHub(
    private val filterState: MutableState<String>,
    private val dayState: MutableState<Int>,
) {
    var filter by filterState
    var day by dayState
    var page by mutableStateOf<LiveTvSportsPage?>(null)
    var follows by mutableStateOf(LiveTvSportsFollowState())
    var channelMatches by mutableStateOf<Map<String, List<LiveTvSportsChannelMatch>>>(emptyMap())
    var addonMatches by mutableStateOf<Map<String, List<LiveTvSportsAddonEvent>>>(emptyMap())
    var toggledGroups by mutableStateOf<Set<String>>(emptySet())
    var openEventKey by mutableStateOf<String?>(null)
    var isPickingTeams by mutableStateOf(false)
    var showsTables by mutableStateOf(false)
    var tables by mutableStateOf<Map<String, Result<LiveTvSportsTable?>>>(emptyMap())
    var tableLeagues by mutableStateOf<Map<String, Set<String>>>(emptyMap())
    var fullTables by mutableStateOf<Set<String>>(emptySet())
    var tableRetries by mutableStateOf(0)

    val isShowingTables: Boolean
        get() = filter == LIVE_TV_SPORTS_FILTER_MINE && showsTables && follows.teams.isNotEmpty()

    fun toggleTable(leagueId: String) {
        fullTables = if (leagueId in fullTables) fullTables - leagueId else fullTables + leagueId
    }

    fun isExpanded(group: LiveTvSportsGroup): Boolean = group.expandedByDefault != ("$filter/${group.key}" in toggledGroups)

    fun toggle(group: LiveTvSportsGroup) {
        val key = "$filter/${group.key}"
        toggledGroups = if (key in toggledGroups) toggledGroups - key else toggledGroups + key
    }
}

@Composable
internal fun rememberLiveTvSportsHub(
    active: Boolean,
    state: LiveTvSportsUiState,
    channels: List<LiveTvChannel>,
    epgPrograms: Map<String, List<LiveTvEpgProgram>>,
    nowMillis: Long,
): LiveTvSportsHub {
    val filterState = rememberSaveable { mutableStateOf(LIVE_TV_SPORTS_FILTER_ALL) }
    val dayState = rememberSaveable { mutableStateOf(0) }
    val hub = remember { LiveTvSportsHub(filterState, dayState) }
    val follows by LiveTvSportsFollows.state.collectAsStateWithLifecycle()
    val addonState by LiveTvSportsAddonRepository.uiState.collectAsStateWithLifecycle()
    var matcher by remember { mutableStateOf<LiveTvSportsMatcher?>(null) }
    val today = remember(nowMillis) { liveTvSportsToday() }

    LaunchedEffect(active) { if (active) LiveTvSportsFollows.sync() }
    LaunchedEffect(follows) { hub.follows = follows }
    LaunchedEffect(active, hub.day, today) { if (active) LiveTvSportsRepository.showDay(hub.day) }
    LaunchedEffect(active, follows.teams) { if (active) LiveTvSportsRepository.loadSchedules(follows.teams) }
    LaunchedEffect(active, state.events, hub.filter, hub.day, follows.teamKeys, follows.leagueIds, today) {
        if (!active) return@LaunchedEffect
        val query = LiveTvSportsQuery(
            filter = hub.filter,
            dayStartMillis = liveTvSportsDayStart(today + hub.day),
            dayEndMillis = liveTvSportsDayStart(today + hub.day + 1),
            todayStartMillis = liveTvSportsDayStart(today),
            teamKeys = follows.teamKeys,
            leagueIds = follows.leagueIds,
        )
        hub.page = withContext(Dispatchers.Default) { buildLiveTvSportsPage(state.events, query) }
    }
    LaunchedEffect(active, channels, epgPrograms) {
        matcher = if (active) withContext(Dispatchers.Default) { LiveTvSportsMatcher(channels, epgPrograms) } else null
    }
    val pageEvents = hub.page?.events.orEmpty()
    val signatures = remember(pageEvents) { pageEvents.map { "${it.matchSignature}:${it.state == LiveTvSportsState.Finished}" } }
    LaunchedEffect(matcher, signatures) {
        val current = matcher ?: return@LaunchedEffect
        val matches = withContext(Dispatchers.Default) {
            current.match(pageEvents) { ensureActive() } +
                current.matchCatchup(pageEvents, LiveTvSportsAirings.all(), nowMillis) { ensureActive() }
        }
        hub.channelMatches = matches
        LiveTvSportsAirings.remember(matches, nowMillis)
    }
    LaunchedEffect(active, addonState.events, signatures) {
        if (!active) return@LaunchedEffect
        hub.addonMatches = withContext(Dispatchers.Default) {
            LiveTvSportsAddonMatcher(addonState.events).match(pageEvents, liveTvSportsDayStart(today) + HALF_DAY_MILLIS)
        }
    }
    LaunchedEffect(active, hub.isShowingTables, follows.teams, state.events, hub.tableRetries) {
        if (!active || !hub.isShowingTables) return@LaunchedEffect
        val leagues = withContext(Dispatchers.Default) { followedTableLeagues(follows.teams, state.events) }
        hub.tableLeagues = leagues
        leagues.keys.forEach { leagueId ->
            val league = liveTvSportsLeague(leagueId) ?: return@forEach
            launch {
                val table = LiveTvSportsDetailsRepository.table(league)
                hub.tables += leagueId to table
            }
        }
    }
    LaunchedEffect(hub.page, hub.filter) {
        val page = hub.page ?: return@LaunchedEffect
        val isValid = hub.filter == LIVE_TV_SPORTS_FILTER_ALL || hub.filter == LIVE_TV_SPORTS_FILTER_MINE ||
            (hub.filter == LIVE_TV_SPORTS_FILTER_LIVE && page.liveCount > 0) ||
            page.categories.any { it.first.filterKey == hub.filter }
        if (!isValid && state.hasLoaded && !state.isLoading && !state.isLoadingDay) hub.filter = LIVE_TV_SPORTS_FILTER_ALL
    }
    return hub
}

private const val HALF_DAY_MILLIS = 12L * 60L * 60L * 1000L

@Composable
internal fun LiveTvSportsControls(hub: LiveTvSportsHub, allLabel: String) {
    val page = hub.page ?: LiveTvSportsPage()
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
    ) {
        item(key = "all") {
            LiveTvPanelFilterChip(
                label = allLabel,
                selected = hub.filter == LIVE_TV_SPORTS_FILTER_ALL,
                onClick = { hub.filter = LIVE_TV_SPORTS_FILTER_ALL },
                count = page.total,
            )
        }
        item(key = "mine") {
            LiveTvPanelFilterChip(
                label = stringResource(Res.string.live_tv_sports_hub_my_teams),
                selected = hub.filter == LIVE_TV_SPORTS_FILTER_MINE,
                onClick = { hub.filter = LIVE_TV_SPORTS_FILTER_MINE },
            )
        }
        if (page.liveCount > 0) {
            item(key = "live") {
                LiveTvPanelFilterChip(
                    label = stringResource(Res.string.live_tv_sports_filter_live),
                    selected = hub.filter == LIVE_TV_SPORTS_FILTER_LIVE,
                    onClick = { hub.filter = LIVE_TV_SPORTS_FILTER_LIVE },
                    count = page.liveCount,
                )
            }
        }
        items(page.categories, key = { it.first.name }) { (category, count) ->
            LiveTvPanelFilterChip(
                label = stringResource(category.labelRes),
                selected = hub.filter == category.filterKey,
                onClick = { hub.filter = category.filterKey },
                count = count,
            )
        }
    }
    if (hub.filter == LIVE_TV_SPORTS_FILTER_MINE && hub.follows.teams.isNotEmpty()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
        ) {
            LiveTvPanelFilterChip(
                label = stringResource(Res.string.live_tv_sports_hub_games),
                selected = !hub.showsTables,
                onClick = { hub.showsTables = false },
            )
            LiveTvPanelFilterChip(
                label = stringResource(Res.string.live_tv_sports_hub_table),
                selected = hub.showsTables,
                onClick = { hub.showsTables = true },
            )
        }
    }
    if (hub.filter != LIVE_TV_SPORTS_FILTER_MINE && hub.filter != LIVE_TV_SPORTS_FILTER_LIVE) {
        LazyRow(
            state = rememberLazyListState(initialFirstVisibleItemIndex = (hub.day + LIVE_TV_SPORTS_DAYS_BACK - 1).coerceAtLeast(0)),
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
        ) {
            items((-LIVE_TV_SPORTS_DAYS_BACK..LIVE_TV_SPORTS_DAYS_AHEAD).toList(), key = { it }) { offset ->
                LiveTvPanelFilterChip(
                    label = sportsDayLabel(offset),
                    selected = hub.day == offset,
                    onClick = { hub.day = offset },
                )
            }
        }
    }
}

@Composable
private fun sportsDayLabel(offset: Int): String = when (offset) {
    -1 -> stringResource(Res.string.live_tv_sports_hub_yesterday)
    0 -> stringResource(Res.string.live_tv_sports_hub_today)
    1 -> stringResource(Res.string.live_tv_sports_hub_tomorrow)
    else -> rememberDateText(liveTvSportsToday() + offset, "EEEMMMd")
}

internal fun LazyListScope.liveTvSportsHubContent(
    hub: LiveTvSportsHub,
    state: LiveTvSportsUiState,
    nowMillis: Long,
) {
    val page = hub.page
    val isMine = hub.filter == LIVE_TV_SPORTS_FILTER_MINE
    when {
        isMine && hub.follows.teams.isEmpty() -> item(key = "sports-no-teams") {
            HomeEmptyStateCard(
                title = stringResource(Res.string.live_tv_sports_hub_no_teams_title),
                message = stringResource(Res.string.live_tv_sports_hub_no_teams_message),
                actionLabel = stringResource(Res.string.live_tv_sports_hub_pick_teams),
                onActionClick = { hub.isPickingTeams = true },
            )
        }

        hub.isShowingTables -> liveTvSportsFollowedTables(hub)

        page == null || (page.groups.isEmpty() && (state.isLoading || state.isLoadingDay || !state.hasLoaded)) ->
            item(key = "sports-loading") { SportsLoading() }

        page.groups.isEmpty() && state.errorMessage != null -> item(key = "sports-error") {
            HomeEmptyStateCard(
                title = stringResource(Res.string.live_tv_sports_load_failed),
                message = state.errorMessage,
                actionLabel = stringResource(Res.string.action_retry),
                onActionClick = LiveTvSportsRepository::refresh,
            )
        }

        page.groups.isEmpty() -> item(key = "sports-empty") {
            HomeEmptyStateCard(
                title = stringResource(Res.string.live_tv_sports_empty_title),
                message = stringResource(Res.string.live_tv_sports_hub_empty_message),
            )
        }

        else -> page.groups.forEach { group ->
            val isExpanded = hub.isExpanded(group)
            item(key = "sports-group:${group.key}", contentType = "sports-group") {
                SportsGroupHeader(group = group, isExpanded = isExpanded, onClick = { hub.toggle(group) })
            }
            if (isExpanded) {
                items(
                    items = group.events,
                    key = { "sports:${group.key}:${it.key}" },
                    contentType = { "sports-event" },
                ) { event ->
                    SportsEventCard(
                        event = event,
                        channelCount = hub.channelMatches[event.key]?.size ?: 0,
                        addons = hub.addonMatches[event.key].orEmpty(),
                        followedKeys = hub.follows.teamKeys,
                        showLeague = group.title !is LiveTvSportsGroupTitle.League,
                        hideScores = hub.follows.hideScores,
                        nowMillis = nowMillis,
                        onClick = { hub.openEventKey = event.key },
                    )
                }
            }
        }
    }
}

@Composable
internal fun SportsLoading() {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(color = MaterialTheme.nuvio.colors.accent, strokeWidth = 2.dp)
    }
}

@Composable
private fun SportsGroupHeader(group: LiveTvSportsGroup, isExpanded: Boolean, onClick: () -> Unit) {
    val title = when (val title = group.title) {
        LiveTvSportsGroupTitle.MyTeams -> stringResource(Res.string.live_tv_sports_hub_my_teams)
        is LiveTvSportsGroupTitle.League -> title.league.label
        is LiveTvSportsGroupTitle.Day -> sportsDayLabel(title.offset)
    }
    val league = (group.title as? LiveTvSportsGroupTitle.League)?.league
    LiveTvGroupHeader(
        title = title,
        count = group.events.size,
        isExpanded = isExpanded,
        onClick = onClick,
        badge = if (group.liveCount > 0) "${stringResource(Res.string.live_tv_sports_live_badge)} ${group.liveCount}" else null,
        trailing = league?.let {
            {
                IconButton(onClick = { LiveTvSportsFollows.toggleLeague(it.id) }) {
                    FollowIcon(isFollowed = group.isFollowed)
                }
            }
        },
    )
}

@Composable
private fun FollowIcon(isFollowed: Boolean) {
    val tokens = MaterialTheme.nuvio
    Icon(
        imageVector = if (isFollowed) Icons.Rounded.Star else Icons.Rounded.StarBorder,
        contentDescription = stringResource(
            if (isFollowed) Res.string.live_tv_sports_hub_unfollow else Res.string.live_tv_sports_hub_follow,
        ),
        tint = if (isFollowed) tokens.colors.warning else tokens.colors.textMuted,
        modifier = Modifier.size(20.dp),
    )
}

@Composable
internal fun LiveTvGroupHeader(
    title: String,
    count: Int,
    isExpanded: Boolean,
    onClick: () -> Unit,
    badge: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(tokens.shapes.compactCard)
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
    ) {
        Icon(
            imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = if (isExpanded) tokens.colors.accent else tokens.colors.textMuted,
        )
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            color = tokens.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (badge != null) SportsLiveBadge(badge)
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = tokens.colors.textMuted,
        )
        trailing?.invoke()
    }
}

@Composable
private fun SportsLiveBadge(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFFE53935))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun SportsEventCard(
    event: LiveTvSportsEvent,
    channelCount: Int,
    addons: List<LiveTvSportsAddonEvent>,
    followedKeys: Set<String>,
    showLeague: Boolean,
    hideScores: Boolean,
    nowMillis: Long,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(tokens.shapes.compactCard)
            .background(tokens.colors.surface)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (showLeague) sportsLeagueLine(event) else event.competition.orEmpty(),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            SportsStatus(event = event, hideScores = hideScores, nowMillis = nowMillis)
        }
        if (event.competitors.size >= 2) {
            event.competitors.forEach { competitor ->
                SportsCompetitorRow(
                    event = event,
                    competitor = competitor,
                    isFollowed = event.teamKey(competitor)?.let { it in followedKeys } == true,
                    hideScores = hideScores,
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
        SportsSourceLine(event = event, channelCount = channelCount, addons = addons)
    }
}

private fun sportsLeagueLine(event: LiveTvSportsEvent): String =
    listOfNotNull(event.league.label, event.competition).joinToString(" · ")

@Composable
private fun SportsSourceLine(event: LiveTvSportsEvent, channelCount: Int, addons: List<LiveTvSportsAddonEvent>) {
    val tokens = MaterialTheme.nuvio
    val hasSources = channelCount > 0 || addons.isNotEmpty()
    val text = when {
        hasSources -> buildList {
            if (channelCount > 0) {
                add(pluralStringResource(Res.plurals.live_tv_sports_hub_channel_count, channelCount, channelCount))
            }
            addAll(addons.map { it.addonName }.distinct().take(3))
        }.joinToString(" · ")
        event.state == LiveTvSportsState.Finished -> stringResource(Res.string.live_tv_sports_hub_replays)
        event.broadcasts.isNotEmpty() -> stringResource(Res.string.live_tv_sports_broadcast, event.broadcasts.take(3).joinToString(", "))
        else -> return
    }
    val isPlayable = hasSources || event.state == LiveTvSportsState.Finished
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (isPlayable) {
            Icon(
                imageVector = if (hasSources) Icons.Rounded.PlayArrow else Icons.Rounded.Replay,
                contentDescription = null,
                tint = tokens.colors.accent,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (isPlayable) tokens.colors.accent else tokens.colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SportsStatus(event: LiveTvSportsEvent, hideScores: Boolean, nowMillis: Long) {
    val tokens = MaterialTheme.nuvio
    when (event.state) {
        LiveTvSportsState.Live -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SportsLiveBadge(stringResource(Res.string.live_tv_sports_live_badge))
            if (event.statusDetail.isNotBlank() && !hideScores) {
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
            text = event.statusDetail.takeIf { it.isNotBlank() && !hideScores } ?: formatSportsStart(event.startMillis, nowMillis),
            style = MaterialTheme.typography.labelMedium,
            color = tokens.colors.textMuted,
            maxLines = 1,
        )
    }
}

private fun formatSportsStart(startMillis: Long, nowMillis: Long): String {
    val zone = TimeZone.currentSystemDefault()
    val start = Instant.fromEpochMilliseconds(startMillis).toLocalDateTime(zone)
    val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(zone).date
    val time = formatLiveTvEpgTime(startMillis)
    if (start.date == today) return time
    val (_, month, day) = start.date.toString().split('-')
    return "$day/$month $time"
}

@Composable
private fun SportsCompetitorRow(
    event: LiveTvSportsEvent,
    competitor: LiveTvSportsCompetitor,
    isFollowed: Boolean,
    hideScores: Boolean,
    onFollowClick: (() -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    val isLoser = !hideScores && event.state == LiveTvSportsState.Finished &&
        !competitor.isWinner && event.competitors.any { it.isWinner }
    val textColor = if (isLoser) tokens.colors.textMuted else tokens.colors.textPrimary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SportsLogo(url = competitor.logoUrl, size = 26.dp)
        Text(
            text = competitor.name,
            style = MaterialTheme.typography.titleSmall,
            color = textColor,
            fontWeight = if (competitor.isWinner && !hideScores) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        when {
            onFollowClick != null -> IconButton(onClick = onFollowClick) { FollowIcon(isFollowed) }
            isFollowed -> Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                tint = tokens.colors.warning,
                modifier = Modifier.size(14.dp),
            )
        }
        if (event.state != LiveTvSportsState.Upcoming && !hideScores && !competitor.score.isNullOrBlank()) {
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
internal fun SportsLogo(url: String?, size: Dp, fallback: ImageVector = Icons.Rounded.EmojiEvents) {
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        } else {
            Icon(
                imageVector = fallback,
                contentDescription = null,
                tint = MaterialTheme.nuvio.colors.textMuted,
                modifier = Modifier.size(size * 0.7f),
            )
        }
    }
}

@Composable
internal fun LiveTvSportsSheets(
    hub: LiveTvSportsHub,
    events: List<LiveTvSportsEvent>,
    nowMillis: Long,
    onChannelClick: (LiveTvChannel) -> Unit,
    onAddonEventClick: (LiveTvSportsAddonEvent) -> Unit,
    onStreamsClick: (LiveTvSportsAddonEvent) -> Unit,
    onStreamPlay: (LiveTvSportsStreamPlayback) -> Unit,
    onVodClick: (LiveTvVodPlayback) -> Unit,
) {
    val event = remember(events, hub.openEventKey) { hub.openEventKey?.let { key -> events.firstOrNull { it.key == key } } }
    if (event != null) {
        SportsEventSheet(
            event = event,
            channels = hub.channelMatches[event.key].orEmpty(),
            addonEvents = hub.addonMatches[event.key].orEmpty(),
            follows = hub.follows,
            nowMillis = nowMillis,
            onChannelClick = onChannelClick,
            onAddonEventClick = onAddonEventClick,
            onStreamsClick = onStreamsClick,
            onStreamPlay = onStreamPlay,
            onVodClick = onVodClick,
            onDismiss = { hub.openEventKey = null },
        )
    }
    if (hub.isPickingTeams) {
        SportsTeamPickerSheet(follows = hub.follows, onDismiss = { hub.isPickingTeams = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SportsEventSheet(
    event: LiveTvSportsEvent,
    channels: List<LiveTvSportsChannelMatch>,
    addonEvents: List<LiveTvSportsAddonEvent>,
    follows: LiveTvSportsFollowState,
    nowMillis: Long,
    onChannelClick: (LiveTvChannel) -> Unit,
    onAddonEventClick: (LiveTvSportsAddonEvent) -> Unit,
    onStreamsClick: (LiveTvSportsAddonEvent) -> Unit,
    onStreamPlay: (LiveTvSportsStreamPlayback) -> Unit,
    onVodClick: (LiveTvVodPlayback) -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    val isFinished = event.state == LiveTvSportsState.Finished
    val replays by produceState<LiveTvSportsReplays?>(null, event.key, isFinished) {
        value = if (isFinished) LiveTvSportsAddonRepository.findReplays(event) else null
    }
    val videos by produceState<List<LiveTvSportsVideo>?>(null, event.key, isFinished) {
        value = if (isFinished) LiveTvSportsVideoRepository.find(event) else null
    }
    var openingId by remember { mutableStateOf<String?>(null) }
    var tab by remember(event.key) { mutableStateOf(LiveTvSportsSheetTab.Watch) }
    val tabs = remember(event.league) { event.league.sheetTabs() }
    fun dismissThen(action: () -> Unit) {
        coroutineScope.launch {
            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
            action()
        }
    }

    fun <T : Any> open(id: String, load: suspend () -> T?, play: (T) -> Unit) {
        if (openingId != null) return
        openingId = id
        coroutineScope.launch {
            val playback = load()
            openingId = null
            if (playback == null) {
                NuvioToastController.show(getString(Res.string.live_tv_sports_hub_replay_failed))
            } else {
                dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                play(playback)
            }
        }
    }

    val addonStreams = remember(event.key) { mutableStateMapOf<String, LiveTvSportsStreams>() }
    val addonItems = (addonEvents + replays?.events.orEmpty()).distinctBy { it.streamKey }
    LaunchedEffect(event.key, addonItems.map { it.streamKey }) {
        addonItems.filter { it.streamKey !in addonStreams }.forEach { item ->
            launch { addonStreams[item.streamKey] = LiveTvSportsStreamRepository.streams(item) }
        }
    }
    val addonActions = SportsAddonActions(
        openingId = openingId,
        onPlay = { item, listed, index ->
            val stream = listed.streams[index]
            if (stream.playsFromSportsHub) {
                open(
                    id = "${item.streamKey}#$index",
                    load = { LiveTvSportsStreamRepository.playable(item, listed, stream) },
                    play = { playable ->
                        if (playable.playableDirectUrl != null) {
                            onStreamPlay(LiveTvSportsStreamPlayback(item, playable))
                        } else {
                            onStreamsClick(item)
                        }
                    },
                )
            } else {
                dismissThen { onStreamsClick(item) }
            }
        },
        onDetails = { item -> dismissThen { onAddonEventClick(item) } },
    )

    NuvioModalBottomSheet(onDismissRequest = { dismissThen {} }, sheetState = sheetState) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = sportsLeagueLine(event),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.colors.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                SportsStatus(event = event, hideScores = follows.hideScores, nowMillis = nowMillis)
            }
            if (event.competitors.size >= 2) {
                event.competitors.forEach { competitor ->
                    val team = event.followableTeam(competitor)
                    SportsCompetitorRow(
                        event = event,
                        competitor = competitor,
                        isFollowed = event.teamKey(competitor)?.let { it in follows.teamKeys } == true,
                        hideScores = follows.hideScores,
                        onFollowClick = team?.let { { LiveTvSportsFollows.toggleTeam(it) } },
                    )
                }
            } else {
                Text(
                    text = event.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (event.broadcasts.isNotEmpty()) {
                Text(
                    text = stringResource(Res.string.live_tv_sports_broadcast, event.broadcasts.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                )
            }
        }
        if (tabs.size > 1) {
            SportsSheetTabs(tabs = tabs, selected = tab, onSelect = { tab = it })
        }
        if (tab == LiveTvSportsSheetTab.Stats) SportsStatsTab(event = event, hideScores = follows.hideScores)
        if (tab == LiveTvSportsSheetTab.Table) {
            SportsTableTab(event = event, followedKeys = follows.teamKeys, hideScores = follows.hideScores)
        }
        if (tab == LiveTvSportsSheetTab.Watch) {
            val liveChannels = if (isFinished) emptyList() else channels
            if (addonEvents.isNotEmpty() || !isFinished) {
                SportsSheetSection(stringResource(Res.string.live_tv_sports_hub_where_to_watch))
                SportsAddonStreams(items = addonEvents, streams = addonStreams, actions = addonActions)
                liveChannels.forEach { match ->
                    SportsSourceRow(
                        title = match.channel.name,
                        subtitle = listOfNotNull(sportsMatchReason(match), match.channel.playlistName).joinToString(" · "),
                        logoUrl = match.channel.logoUrl,
                        fallback = Icons.Rounded.Tv,
                        onClick = { dismissThen { onChannelClick(match.channel) } },
                    )
                }
                if (addonEvents.isEmpty() && liveChannels.isEmpty()) {
                    SportsSheetNote(stringResource(Res.string.live_tv_sports_no_channels))
                }
            }
            if (isFinished) {
                SportsSheetSection(stringResource(Res.string.live_tv_sports_hub_replays))
                SportsReplays(
                    replays = replays?.events?.filterNot { replay -> addonEvents.any { it.streamKey == replay.streamKey } },
                    streams = addonStreams,
                    addonActions = addonActions,
                    channels = channels,
                    videos = videos,
                    openingId = openingId,
                    onChannelClick = { match -> open(match.channel.id, { catchupPlayback(event, match) }, onVodClick) },
                    onVideoClick = { video -> open(video.id, { videoPlayback(video) }, onVodClick) },
                )
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}

private suspend fun videoPlayback(video: LiveTvSportsVideo): LiveTvVodPlayback? =
    LiveTvSportsVideoRepository.playableUrl(video)?.let { url ->
        LiveTvVodPlayback(
            id = "sports-video:${video.id}",
            title = video.title,
            streamUrl = url,
            headers = emptyMap(),
            streamType = null,
            posterUrl = null,
        )
    }

@Composable
private fun SportsReplays(
    replays: List<LiveTvSportsAddonEvent>?,
    streams: Map<String, LiveTvSportsStreams>,
    addonActions: SportsAddonActions,
    channels: List<LiveTvSportsChannelMatch>,
    videos: List<LiveTvSportsVideo>?,
    openingId: String?,
    onChannelClick: (LiveTvSportsChannelMatch) -> Unit,
    onVideoClick: (LiveTvSportsVideo) -> Unit,
) {
    val (highlights, fullReplays) = replays.orEmpty().partition { it.isHighlights }
    val (fullVideos, shortVideos) = videos.orEmpty().partition { it.kind == LiveTvSportsVideoKind.Full }
    SportsAddonStreams(items = fullReplays, streams = streams, actions = addonActions)
    channels.forEach { match ->
        SportsSourceRow(
            title = match.channel.name,
            subtitle = listOfNotNull(
                stringResource(Res.string.live_tv_sports_hub_catchup),
                sportsMatchReason(match),
                match.channel.playlistName,
            ).joinToString(" · "),
            logoUrl = match.channel.logoUrl,
            fallback = Icons.Rounded.Tv,
            isOpening = openingId == match.channel.id,
            onClick = { onChannelClick(match) },
        )
    }
    fullVideos.forEach { video -> SportsVideoRow(video, openingId == video.id) { onVideoClick(video) } }
    SportsAddonStreams(items = highlights, streams = streams, actions = addonActions)
    shortVideos.forEach { video -> SportsVideoRow(video, openingId == video.id) { onVideoClick(video) } }
    when {
        replays == null || videos == null -> SportsLoading()
        replays.isEmpty() && channels.isEmpty() && videos.isEmpty() ->
            SportsSheetNote(stringResource(Res.string.live_tv_sports_hub_no_replays))
    }
}

@Composable
private fun SportsVideoRow(video: LiveTvSportsVideo, isOpening: Boolean, onClick: () -> Unit) {
    val kind = stringResource(
        when (video.kind) {
            LiveTvSportsVideoKind.Full -> Res.string.live_tv_sports_hub_video_full
            LiveTvSportsVideoKind.Condensed -> Res.string.live_tv_sports_hub_video_condensed
            LiveTvSportsVideoKind.Recap -> Res.string.live_tv_sports_hub_video_recap
            LiveTvSportsVideoKind.Highlights -> Res.string.live_tv_sports_hub_highlights
            LiveTvSportsVideoKind.Clip -> Res.string.live_tv_sports_hub_video_clip
        },
    )
    SportsSourceRow(
        title = video.title,
        subtitle = listOfNotNull(
            if (video.youTubeId != null) "YouTube" else null,
            video.provider,
            kind,
            video.duration,
        ).distinct().joinToString(" · "),
        logoUrl = null,
        fallback = Icons.Rounded.SmartDisplay,
        isOpening = isOpening,
        onClick = onClick,
    )
}

private fun LiveTvSportsEvent.followableTeam(competitor: LiveTvSportsCompetitor): LiveTvSportsTeam? {
    val teamId = competitor.teamId ?: return null
    if (liveTvSportsLeague(league.id)?.hasTeams != true) return null
    return LiveTvSportsTeam(teamId, league.id, competitor.name, competitor.logoUrl)
}

@Composable
private fun sportsMatchReason(match: LiveTvSportsChannelMatch): String = when (match.reason) {
    LiveTvSportsMatchReason.Guide -> stringResource(Res.string.live_tv_sports_hub_reason_guide, match.program?.title.orEmpty())
    LiveTvSportsMatchReason.ChannelName -> stringResource(Res.string.live_tv_sports_hub_reason_name)
    LiveTvSportsMatchReason.Broadcaster -> stringResource(Res.string.live_tv_sports_hub_reason_broadcaster)
}

@Composable
internal fun SportsSheetSection(title: String) {
    Text(
        text = title,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.nuvio.colors.textMuted,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
internal fun SportsSheetNote(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.nuvio.colors.textMuted,
    )
}

private class SportsAddonActions(
    val openingId: String?,
    val onPlay: (item: LiveTvSportsAddonEvent, listed: LiveTvSportsStreams, index: Int) -> Unit,
    val onDetails: (LiveTvSportsAddonEvent) -> Unit,
)

private const val STREAMS_SHOWN_PER_ADDON = 8

@Composable
private fun SportsAddonStreams(
    items: List<LiveTvSportsAddonEvent>,
    streams: Map<String, LiveTvSportsStreams>,
    actions: SportsAddonActions,
) {
    items.groupBy { it.manifestUrl.ifBlank { it.addonName } }.forEach { (addonKey, addonItems) ->
        key(addonKey) { SportsAddonGroup(items = addonItems, streams = streams, actions = actions) }
    }
}

@Composable
private fun SportsAddonGroup(
    items: List<LiveTvSportsAddonEvent>,
    streams: Map<String, LiveTvSportsStreams>,
    actions: SportsAddonActions,
) {
    val tokens = MaterialTheme.nuvio
    var showAll by remember { mutableStateOf(false) }
    val isLoading = items.any { it.streamKey !in streams }
    val rows = items.flatMap { item ->
        val listed = streams[item.streamKey] ?: return@flatMap emptyList()
        listed.streams.indices.map { index -> Triple(item, listed, index) }
    }
    val addon = items.first()
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
    ) {
        Text(
            text = if (addon.isHighlights) {
                "${addon.addonName} · ${stringResource(Res.string.live_tv_sports_hub_highlights)}"
            } else {
                addon.addonName
            },
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            color = tokens.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = tokens.colors.accent,
                strokeWidth = 2.dp,
            )
        }
    }
    val shown = if (showAll) rows else rows.take(STREAMS_SHOWN_PER_ADDON)
    shown.forEach { (item, listed, index) ->
        val stream = listed.streams[index]
        val label = remember(stream) { sportsStreamLabel(stream.name, stream.description, item.name) }
        SportsSourceRow(
            title = label.title,
            subtitle = label.details ?: item.name.takeIf { it != label.title }.orEmpty(),
            logoUrl = stream.addonLogo,
            fallback = Icons.Rounded.Extension,
            isOpening = actions.openingId == "${item.streamKey}#$index",
            onClick = { actions.onPlay(item, listed, index) },
            onLongClick = if (item.opensDetails) {
                { actions.onDetails(item) }
            } else {
                null
            },
            maxLines = 2,
            badge = label.quality,
        )
    }
    if (rows.size > shown.size) {
        Text(
            text = stringResource(Res.string.live_tv_sports_hub_show_all_streams, rows.size),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showAll = true }
                .padding(horizontal = 20.dp, vertical = 12.dp),
            style = MaterialTheme.typography.labelLarge,
            color = tokens.colors.accent,
            fontWeight = FontWeight.SemiBold,
        )
    }
    if (rows.isEmpty() && !isLoading) {
        val withDetails = items.filter { it.opensDetails }
        if (withDetails.isEmpty()) SportsSheetNote(stringResource(Res.string.live_tv_sports_hub_no_streams))
        withDetails.forEach { item ->
            SportsSourceRow(
                title = item.name,
                subtitle = stringResource(Res.string.live_tv_sports_hub_open_details),
                logoUrl = null,
                fallback = Icons.Rounded.Extension,
                onClick = { actions.onDetails(item) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SportsSourceRow(
    title: String,
    subtitle: String,
    logoUrl: String?,
    fallback: ImageVector,
    onClick: () -> Unit,
    isOpening: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    maxLines: Int = 1,
    badge: String? = null,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SportsLogo(url = logoUrl, size = 36.dp, fallback = fallback)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = tokens.colors.textPrimary,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (badge != null) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.accent,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
        if (isOpening) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = tokens.colors.accent,
                strokeWidth = 2.dp,
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = tokens.colors.accent,
            )
        }
    }
}

private val teamPickerLeagues = liveTvSportsLeagues.filter { it.hasTeams }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SportsTeamPickerSheet(follows: LiveTvSportsFollowState, onDismiss: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    var category by remember { mutableStateOf(LiveTvSportsCategory.Soccer) }
    var leagueId by remember { mutableStateOf(teamPickerLeagues.first().id) }
    var query by remember { mutableStateOf("") }
    val categories = remember { teamPickerLeagues.map { it.category }.distinct().sorted() }
    val leagues = remember(category) { teamPickerLeagues.filter { it.category == category } }
    val teams by produceState<Result<List<LiveTvSportsTeam>>?>(null, leagueId) {
        value = null
        val league = liveTvSportsLeague(leagueId) ?: return@produceState
        value = try {
            Result.success(LiveTvSportsRepository.teams(league))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }
    val visibleTeams = remember(teams, query) {
        val wanted = normalizeSportsName(query)
        teams?.getOrNull().orEmpty().filter { wanted.isBlank() || normalizeSportsName(it.name).contains(wanted) }
    }

    NuvioModalBottomSheet(
        scrollContent = false,
        fullHeight = true,
        onDismissRequest = {
            coroutineScope.launch { dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss) }
        },
        sheetState = sheetState,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            item(key = "title") {
                Text(
                    text = stringResource(Res.string.live_tv_sports_hub_pick_teams),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.titleLarge,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (follows.teams.isNotEmpty()) {
                item(key = "followed-title") { SportsSheetSection(stringResource(Res.string.live_tv_sports_hub_following)) }
                items(follows.teams, key = { "followed:${it.key}" }) { team ->
                    SportsTeamRow(team = team, isFollowed = true)
                }
            }
            item(key = "categories") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                ) {
                    items(categories, key = { it.name }) { item ->
                        LiveTvPanelFilterChip(
                            label = stringResource(item.labelRes),
                            selected = item == category,
                            onClick = {
                                category = item
                                leagueId = teamPickerLeagues.first { it.category == item }.id
                                query = ""
                            },
                        )
                    }
                }
            }
            if (leagues.size > 1) {
                item(key = "leagues:${category.name}") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                    ) {
                        items(leagues, key = { it.id }) { league ->
                            LiveTvPanelFilterChip(
                                label = league.label,
                                selected = league.id == leagueId,
                                onClick = {
                                    leagueId = league.id
                                    query = ""
                                },
                            )
                        }
                    }
                }
            }
            item(key = "search") {
                NuvioInputField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(Res.string.live_tv_sports_hub_search_teams),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            val result = teams
            when {
                result == null -> item(key = "loading") { SportsLoading() }
                result.isFailure -> item(key = "failed") {
                    SportsSheetNote(stringResource(Res.string.live_tv_sports_hub_teams_failed))
                }
                visibleTeams.isEmpty() -> item(key = "none") {
                    SportsSheetNote(stringResource(Res.string.live_tv_sports_hub_teams_empty))
                }
                else -> items(visibleTeams, key = { "team:${it.key}" }) { team ->
                    SportsTeamRow(team = team, isFollowed = team.key in follows.teamKeys)
                }
            }
        }
    }
}

@Composable
private fun SportsTeamRow(team: LiveTvSportsTeam, isFollowed: Boolean) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { LiveTvSportsFollows.toggleTeam(team) }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SportsLogo(url = team.logoUrl, size = 30.dp)
        Text(
            text = team.name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = tokens.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        FollowIcon(isFollowed)
    }
}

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
