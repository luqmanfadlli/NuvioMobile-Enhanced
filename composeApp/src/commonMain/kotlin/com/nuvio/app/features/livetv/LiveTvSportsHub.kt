package com.nuvio.app.features.livetv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_retry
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
import nuvio.composeapp.generated.resources.live_tv_sports_hub_can_watch
import nuvio.composeapp.generated.resources.live_tv_sports_hub_empty_message
import nuvio.composeapp.generated.resources.live_tv_sports_hub_follow
import nuvio.composeapp.generated.resources.live_tv_sports_hub_following
import nuvio.composeapp.generated.resources.live_tv_sports_hub_games
import nuvio.composeapp.generated.resources.live_tv_sports_hub_my_teams
import nuvio.composeapp.generated.resources.live_tv_sports_hub_no_teams_message
import nuvio.composeapp.generated.resources.live_tv_sports_hub_no_teams_title
import nuvio.composeapp.generated.resources.live_tv_sports_hub_pick_teams
import nuvio.composeapp.generated.resources.live_tv_sports_hub_search_teams
import nuvio.composeapp.generated.resources.live_tv_sports_hub_table
import nuvio.composeapp.generated.resources.live_tv_sports_hub_teams_empty
import nuvio.composeapp.generated.resources.live_tv_sports_hub_teams_failed
import nuvio.composeapp.generated.resources.live_tv_sports_hub_unfollow
import nuvio.composeapp.generated.resources.live_tv_sports_load_failed
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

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

    fun hasSources(event: LiveTvSportsEvent): Boolean =
        !channelMatches[event.key].isNullOrEmpty() || !addonMatches[event.key].isNullOrEmpty()

    fun shownGroups(): List<LiveTvSportsGroup> {
        val groups = page?.groups.orEmpty()
        if (filter != LIVE_TV_SPORTS_FILTER_WATCH) return groups
        return groups.map { it.copy(events = it.events.filter(::hasSources)) }.filter { it.events.isNotEmpty() }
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
            hub.filter == LIVE_TV_SPORTS_FILTER_WATCH ||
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
    if (hub.filter != LIVE_TV_SPORTS_FILTER_MINE && hub.filter != LIVE_TV_SPORTS_FILTER_LIVE) {
        SportsDayStrip(selected = hub.day, onSelect = { hub.day = it })
    }
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
    ) {
        item(key = "all") {
            LiveTvPanelFilterChip(
                label = allLabel,
                selected = hub.filter == LIVE_TV_SPORTS_FILTER_ALL,
                onClick = { hub.filter = LIVE_TV_SPORTS_FILTER_ALL },
            )
        }
        item(key = "mine") {
            LiveTvPanelFilterChip(
                label = stringResource(Res.string.live_tv_sports_hub_my_teams),
                selected = hub.filter == LIVE_TV_SPORTS_FILTER_MINE,
                onClick = { hub.filter = LIVE_TV_SPORTS_FILTER_MINE },
            )
        }
        item(key = "watch") {
            LiveTvPanelFilterChip(
                label = stringResource(Res.string.live_tv_sports_hub_can_watch),
                selected = hub.filter == LIVE_TV_SPORTS_FILTER_WATCH,
                onClick = { hub.filter = LIVE_TV_SPORTS_FILTER_WATCH },
            )
        }
        if (page.liveCount > 0 && (hub.day != 0 || hub.filter != LIVE_TV_SPORTS_FILTER_ALL)) {
            item(key = "live") {
                LiveTvPanelFilterChip(
                    label = stringResource(Res.string.live_tv_sports_filter_live),
                    selected = hub.filter == LIVE_TV_SPORTS_FILTER_LIVE,
                    onClick = { hub.filter = LIVE_TV_SPORTS_FILTER_LIVE },
                    count = page.liveCount,
                )
            }
        }
        items(page.categories, key = { it.first.name }) { (category, _) ->
            LiveTvPanelFilterChip(
                label = stringResource(category.labelRes),
                selected = hub.filter == category.filterKey,
                onClick = { hub.filter = category.filterKey },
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
}

internal fun LazyListScope.liveTvSportsHubContent(
    hub: LiveTvSportsHub,
    state: LiveTvSportsUiState,
    nowMillis: Long,
) {
    val page = hub.page
    val groups = hub.shownGroups()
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

        page == null || (groups.isEmpty() && (state.isLoading || state.isLoadingDay || !state.hasLoaded)) ->
            item(key = "sports-loading") { SportsLoading() }

        groups.isEmpty() && state.errorMessage != null -> item(key = "sports-error") {
            HomeEmptyStateCard(
                title = stringResource(Res.string.live_tv_sports_load_failed),
                message = state.errorMessage,
                actionLabel = stringResource(Res.string.action_retry),
                onActionClick = LiveTvSportsRepository::refresh,
            )
        }

        groups.isEmpty() -> item(key = "sports-empty") {
            HomeEmptyStateCard(
                title = stringResource(Res.string.live_tv_sports_empty_title),
                message = stringResource(Res.string.live_tv_sports_hub_empty_message),
            )
        }

        else -> {
            if (page.liveRow.isNotEmpty() && hub.filter == LIVE_TV_SPORTS_FILTER_ALL) {
                item(key = "sports-live", contentType = "sports-live") {
                    SportsLiveRow(
                        events = page.liveRow,
                        total = page.liveCount,
                        hideScores = hub.follows.hideScores,
                        onEventClick = { hub.openEventKey = it.key },
                        onSeeAll = { hub.filter = LIVE_TV_SPORTS_FILTER_LIVE },
                    )
                }
            }
            groups.forEach { group ->
                val isExpanded = hub.isExpanded(group)
                item(key = "sports-group:${group.key}", contentType = "sports-group") {
                    SportsGroupHeader(group = group, isExpanded = isExpanded, onClick = { hub.toggle(group) })
                }
                if (isExpanded) {
                    val lastKey = group.events.last().key
                    items(
                        items = group.events,
                        key = { "sports:${group.key}:${it.key}" },
                        contentType = { "sports-event" },
                    ) { event ->
                        SportsEventRow(
                            event = event,
                            hasSources = hub.hasSources(event),
                            followedKeys = hub.follows.teamKeys,
                            showLeague = group.title !is LiveTvSportsGroupTitle.League,
                            hideScores = hub.follows.hideScores,
                            isLast = event.key == lastKey,
                            nowMillis = nowMillis,
                            onClick = { hub.openEventKey = event.key },
                        )
                    }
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
internal fun FollowIcon(isFollowed: Boolean) {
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

private val teamPickerLeagues = liveTvSportsLeagues.filter { it.hasTeams }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SportsTeamPickerSheet(follows: LiveTvSportsFollowState, onDismiss: () -> Unit) {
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
