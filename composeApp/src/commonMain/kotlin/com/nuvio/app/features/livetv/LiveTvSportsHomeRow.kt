package com.nuvio.app.features.livetv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.LocalDynamicArtworkBackgroundActive
import com.nuvio.app.core.ui.LocalNuvioThemeTokens
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.NuvioThemeTokens
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.collectMappedAsState
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.settings.SettingsSwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_sports_home_above
import nuvio.composeapp.generated.resources.live_tv_sports_home_below
import nuvio.composeapp.generated.resources.live_tv_sports_home_description
import nuvio.composeapp.generated.resources.live_tv_sports_home_title
import nuvio.composeapp.generated.resources.live_tv_sports_hub_my_teams
import org.jetbrains.compose.resources.stringResource

private const val HOME_REFRESH_MILLIS = 30_000L

internal val LiveTvSportsHomeRowReserveHeight = 196.dp

data class LiveTvSportsActions(
    val onChannelClick: (LiveTvChannel) -> Unit = {},
    val onVodClick: (LiveTvVodPlayback) -> Unit = {},
    val onEventClick: (MetaPreview) -> Unit = {},
    val onStreamsClick: (LiveTvSportsAddonEvent) -> Unit = {},
    val onStreamPlay: (LiveTvSportsStreamPlayback) -> Unit = {},
) {
    fun openAddonEvent(event: LiveTvSportsAddonEvent) {
        if (event.opensDetails) {
            onEventClick(
                MetaPreview(
                    id = event.id,
                    type = event.type,
                    name = event.name,
                    poster = event.poster,
                    posterShape = if (event.landscape) PosterShape.Landscape else PosterShape.Poster,
                ),
            )
        } else {
            onStreamsClick(event)
        }
    }
}

@Stable
internal class LiveTvSportsHomeRow {
    var events by mutableStateOf<List<LiveTvSportsEvent>>(emptyList())
    var isEnabled by mutableStateOf(false)
    var hideScores by mutableStateOf(false)
    var position by mutableStateOf(LiveTvSportsHomePosition.AboveContinueWatching)
    var hasOpenedEvent by mutableStateOf(false)
        private set
    val openEventState = mutableStateOf<String?>(null)
    val isVisible by derivedStateOf { isEnabled && events.isNotEmpty() }

    fun open(event: LiveTvSportsEvent) {
        hasOpenedEvent = true
        openEventState.value = event.key
    }
}

@Composable
internal fun rememberLiveTvSportsHomeRow(homeListState: LazyListState): LiveTvSportsHomeRow {
    val row = remember { LiveTvSportsHomeRow() }
    val follows by LiveTvSportsFollows.state.collectAsStateWithLifecycle()
    val isTabVisible by remember {
        LiveTvRepository.ensureLoaded()
        LiveTvRepository.uiState
    }.collectMappedAsState { it.showInNavigation }
    val isEnabled = isTabVisible && follows.showsOnHome && follows.teams.isNotEmpty()

    LaunchedEffect(isEnabled, follows) {
        row.isEnabled = isEnabled
        row.hideScores = follows.hideScores
        row.position = follows.homePosition
    }
    ScreenActivityEffect(isEnabled, follows.teams) { active ->
        if (!active) return@ScreenActivityEffect
        LiveTvSportsFollows.sync()
        if (!isEnabled) return@ScreenActivityEffect
        val teamKeys = follows.teamKeys
        launch {
            LiveTvSportsRepository.uiState.map { it.events }.distinctUntilChanged().collect { events ->
                val shown = withContext(Dispatchers.Default) {
                    liveTvSportsHomeEvents(events, teamKeys, Clock.System.now().toEpochMilliseconds())
                }
                val isAtTop = homeListState.firstVisibleItemIndex == 0 && homeListState.firstVisibleItemScrollOffset == 0
                if (row.events.isEmpty() && shown.isNotEmpty() && isAtTop) homeListState.requestScrollToItem(0)
                row.events = shown
            }
        }
        LiveTvSportsRepository.loadSchedules(follows.teams)
        while (true) {
            LiveTvSportsRepository.refreshFollowed(follows.teams)
            delay(HOME_REFRESH_MILLIS)
        }
    }
    return row
}

@Composable
internal fun LiveTvSportsHomeSection(row: LiveTvSportsHomeRow, sectionPadding: Dp, modifier: Modifier = Modifier) {
    val isOnArtworkColor = LocalDynamicArtworkBackgroundActive.current
    val tokens = MaterialTheme.nuvio
    val cardTokens = remember(tokens, isOnArtworkColor) { if (isOnArtworkColor) tokens.onArtworkColor() else tokens }
    NuvioShelfSection(
        title = stringResource(Res.string.live_tv_sports_hub_my_teams),
        entries = row.events,
        modifier = modifier,
        headerHorizontalPadding = sectionPadding,
        rowContentPadding = PaddingValues(horizontal = sectionPadding),
        key = { it.key },
        animatePlacement = true,
    ) { event ->
        CompositionLocalProvider(LocalNuvioThemeTokens provides cardTokens) {
            SportsGameCard(
                event = event,
                hideScores = row.hideScores,
                modifier = Modifier
                    .width(SportsGameCardWidth)
                    .heightIn(min = SportsGameCardHeight)
                    .then(if (isOnArtworkColor) Modifier.artworkColorCard() else Modifier.liveTvCardSegment()),
                onClick = { row.open(event) },
            )
        }
    }
}

private fun Modifier.artworkColorCard(): Modifier {
    val shape = RoundedCornerShape(NuvioTokens.Radius.card)
    return clip(shape)
        .background(LiveTvTileColor)
        .border(1.dp, Color.White.copy(alpha = 0.12f), shape)
}

private fun NuvioThemeTokens.onArtworkColor(): NuvioThemeTokens = copy(
    colors = colors.copy(
        textSecondary = Color.White.copy(alpha = 0.88f),
        textMuted = Color.White.copy(alpha = 0.78f),
    ),
)

@Composable
internal fun LiveTvSportsHomeSheet(row: LiveTvSportsHomeRow, actions: LiveTvSportsActions) {
    if (!row.hasOpenedEvent) return
    val isOpen = row.openEventState.value != null
    val liveTvState by LiveTvRepository.uiState.collectAsStateWithLifecycle()
    val sportsState by LiveTvSportsRepository.uiState.collectAsStateWithLifecycle()
    val nowMillis = rememberLiveTvEpgNowMillis()
    LaunchedEffect(isOpen) {
        if (!isOpen) return@LaunchedEffect
        LiveTvRepository.ensureChannelsLoaded()
        LiveTvSportsAddonRepository.refreshIfStale()
    }
    val hub = rememberLiveTvSportsHub(
        active = isOpen,
        state = sportsState,
        channels = liveTvState.channels,
        epgPrograms = liveTvState.epgPrograms,
        nowMillis = nowMillis,
        initialFilter = LIVE_TV_SPORTS_FILTER_MINE,
        openEventState = row.openEventState,
    )
    LiveTvSportsSheets(
        hub = hub,
        events = sportsState.events,
        nowMillis = nowMillis,
        onChannelClick = { channel ->
            LiveTvRepository.markChannelWatched(channel)
            actions.onChannelClick(channel)
        },
        onAddonEventClick = actions::openAddonEvent,
        onStreamsClick = actions.onStreamsClick,
        onStreamPlay = actions.onStreamPlay,
        onVodClick = actions.onVodClick,
    )
}

@Composable
internal fun SportsHomeRowSettings(follows: LiveTvSportsFollowState) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsSwitchRow(
            title = stringResource(Res.string.live_tv_sports_home_title),
            description = stringResource(Res.string.live_tv_sports_home_description),
            checked = follows.showsOnHome,
            isTablet = false,
            horizontalPadding = 20.dp,
            onCheckedChange = LiveTvSportsFollows::setShowsOnHome,
        )
        if (follows.showsOnHome) {
            LazyRow(
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
            ) {
                item {
                    LiveTvPanelFilterChip(
                        label = stringResource(Res.string.live_tv_sports_home_above),
                        selected = follows.homePosition == LiveTvSportsHomePosition.AboveContinueWatching,
                        onClick = { LiveTvSportsFollows.setHomePosition(LiveTvSportsHomePosition.AboveContinueWatching) },
                    )
                }
                item {
                    LiveTvPanelFilterChip(
                        label = stringResource(Res.string.live_tv_sports_home_below),
                        selected = follows.homePosition == LiveTvSportsHomePosition.BelowContinueWatching,
                        onClick = { LiveTvSportsFollows.setHomePosition(LiveTvSportsHomePosition.BelowContinueWatching) },
                    )
                }
            }
        }
    }
}
