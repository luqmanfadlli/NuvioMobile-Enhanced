package com.nuvio.app.features.livetv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.awaitNuvioBottomSheetRemoval
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.collections_tab_all
import nuvio.composeapp.generated.resources.live_tv_section_channels
import nuvio.composeapp.generated.resources.live_tv_sports_hub_addons
import nuvio.composeapp.generated.resources.live_tv_sports_hub_catchup
import nuvio.composeapp.generated.resources.live_tv_sports_hub_follow
import nuvio.composeapp.generated.resources.live_tv_sports_hub_following
import nuvio.composeapp.generated.resources.live_tv_sports_hub_highlights
import nuvio.composeapp.generated.resources.live_tv_sports_hub_no_replays
import nuvio.composeapp.generated.resources.live_tv_sports_hub_no_streams
import nuvio.composeapp.generated.resources.live_tv_sports_hub_open_details
import nuvio.composeapp.generated.resources.live_tv_sports_hub_play_best
import nuvio.composeapp.generated.resources.live_tv_sports_hub_reason_broadcaster
import nuvio.composeapp.generated.resources.live_tv_sports_hub_reason_guide
import nuvio.composeapp.generated.resources.live_tv_sports_hub_reason_name
import nuvio.composeapp.generated.resources.live_tv_sports_hub_replay_failed
import nuvio.composeapp.generated.resources.live_tv_sports_hub_show_all_streams
import nuvio.composeapp.generated.resources.live_tv_sports_hub_source_count
import nuvio.composeapp.generated.resources.live_tv_sports_hub_video_clip
import nuvio.composeapp.generated.resources.live_tv_sports_hub_video_condensed
import nuvio.composeapp.generated.resources.live_tv_sports_hub_video_full
import nuvio.composeapp.generated.resources.live_tv_sports_hub_video_recap
import nuvio.composeapp.generated.resources.live_tv_sports_no_channels
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private enum class SportsSourceFilter { All, Hd, Addons, Channels }

private const val STREAMS_SHOWN_PER_ADDON = 8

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
    val screenScope = rememberCoroutineScope()
    val event = remember(events, hub.openEventKey) { hub.openEventKey?.let { key -> events.firstOrNull { it.key == key } } }
    if (event != null) {
        SportsEventSheet(
            event = event,
            channels = hub.channelMatches[event.key].orEmpty(),
            addonEvents = hub.addonMatches[event.key].orEmpty(),
            follows = hub.follows,
            nowMillis = nowMillis,
            screenScope = screenScope,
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
    screenScope: CoroutineScope,
    onChannelClick: (LiveTvChannel) -> Unit,
    onAddonEventClick: (LiveTvSportsAddonEvent) -> Unit,
    onStreamsClick: (LiveTvSportsAddonEvent) -> Unit,
    onStreamPlay: (LiveTvSportsStreamPlayback) -> Unit,
    onVodClick: (LiveTvVodPlayback) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    val isFinished = event.state == LiveTvSportsState.Finished
    val tabs = remember(event.league) { event.league.sheetTabs() }
    var tab by remember(event.key) { mutableStateOf(tabs.first()) }
    var hasOpenedWatch by remember(event.key) { mutableStateOf(tab == LiveTvSportsSheetTab.Watch) }
    val searchesReplays = isFinished && hasOpenedWatch
    val replays by produceState<LiveTvSportsReplays?>(null, event.key, searchesReplays) {
        value = if (searchesReplays) LiveTvSportsAddonRepository.findReplays(event) else null
    }
    val videos by produceState<List<LiveTvSportsVideo>?>(null, event.key, searchesReplays) {
        value = if (searchesReplays) LiveTvSportsVideoRepository.find(event) else null
    }
    var openingId by remember { mutableStateOf<String?>(null) }
    fun dismissThen(action: () -> Unit) {
        screenScope.launch {
            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
            awaitNuvioBottomSheetRemoval()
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
                dismissThen { play(playback) }
            }
        }
    }

    val addonStreams = remember(event.key) { mutableStateMapOf<String, LiveTvSportsStreams>() }
    val addonItems = (addonEvents + replays?.events.orEmpty()).distinctBy { it.streamKey }
    LaunchedEffect(event.key, hasOpenedWatch, addonItems.map { it.streamKey }) {
        if (!hasOpenedWatch) return@LaunchedEffect
        addonItems.filter { it.streamKey !in addonStreams }.forEach { item ->
            launch { addonStreams[item.streamKey] = LiveTvSportsStreamRepository.streams(item) }
        }
    }
    fun rememberMatch(playbackId: String) = LiveTvSportsSessions.remember(
        playbackId,
        LiveTvSportsSession(event, addonItems, addonStreams.toMap(), channels.mapTo(mutableSetOf()) { it.channel.id }),
    )
    val playVod: (LiveTvVodPlayback) -> Unit = { playback ->
        rememberMatch(playback.id)
        onVodClick(playback)
    }
    val actions = SportsWatchActions(
        openingId = openingId,
        onPlay = { choice ->
            if (choice.stream.playsFromSportsHub) {
                open(
                    id = choice.id,
                    load = { LiveTvSportsStreamRepository.playable(choice.item, choice.listed, choice.stream) },
                    play = { playable ->
                        rememberMatch(choice.item.id)
                        if (playable.playableDirectUrl != null) {
                            onStreamPlay(LiveTvSportsStreamPlayback(choice.item, playable))
                        } else {
                            onStreamsClick(choice.item)
                        }
                    },
                )
            } else {
                dismissThen {
                    rememberMatch(choice.item.id)
                    onStreamsClick(choice.item)
                }
            }
        },
        onDetails = { item -> dismissThen { onAddonEventClick(item) } },
        onChannel = { match ->
            if (isFinished) {
                open(match.channel.id, { catchupPlayback(event, match) }, playVod)
            } else {
                dismissThen {
                    rememberMatch(match.channel.id)
                    onChannelClick(match.channel)
                }
            }
        },
        onVideo = { video -> open(video.id, { videoPlayback(video) }, playVod) },
    )

    NuvioModalBottomSheet(onDismissRequest = { dismissThen {} }, sheetState = sheetState) {
        SportsSheetHeader(
            event = event,
            follows = follows,
            nowMillis = nowMillis,
            isCompact = tab == LiveTvSportsSheetTab.Watch && tabs.size > 1,
        )
        if (tabs.size > 1) {
            SportsSheetTabs(
                tabs = tabs,
                selected = tab,
                onSelect = { selected ->
                    tab = selected
                    if (selected == LiveTvSportsSheetTab.Watch) hasOpenedWatch = true
                },
            )
        }
        when (tab) {
            LiveTvSportsSheetTab.Stats -> SportsStatsTab(event = event, hideScores = follows.hideScores)
            LiveTvSportsSheetTab.Table ->
                SportsTableTab(event = event, followedKeys = follows.teamKeys, hideScores = follows.hideScores)
            LiveTvSportsSheetTab.Watch -> SportsWatchTab(
                event = event,
                items = addonItems,
                streams = addonStreams,
                channels = channels,
                videos = videos.orEmpty(),
                isSearching = isFinished && (replays == null || videos == null),
                actions = actions,
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
internal fun SportsSheetHeader(
    event: LiveTvSportsEvent,
    follows: LiveTvSportsFollowState,
    nowMillis: Long,
    isCompact: Boolean,
) {
    val tokens = MaterialTheme.nuvio
    val status: @Composable () -> Unit = {
        if (event.state == LiveTvSportsState.Live) {
            SportsLiveStatus(event = event, hideScores = follows.hideScores)
        } else {
            Text(
                text = event.statusDetail.takeIf {
                    event.state == LiveTvSportsState.Finished && it.isNotBlank() && !follows.hideScores
                } ?: formatSportsStart(event.startMillis, nowMillis),
                style = MaterialTheme.typography.labelLarge,
                color = tokens.colors.textSecondary,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!isCompact) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = sportsLeagueLine(event),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.colors.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (event.broadcasts.isNotEmpty()) {
                    Text(
                        text = event.broadcasts.take(3).joinToString(", "),
                        modifier = Modifier.widthIn(max = 170.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.colors.textMuted,
                        textAlign = TextAlign.End,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (event.competitors.size == 2) {
            SportsMatchup(
                event = event,
                hideScores = follows.hideScores,
                logoSize = if (isCompact) 40.dp else 64.dp,
                isLarge = !isCompact,
                centerNote = status,
                belowTeam = if (isCompact) {
                    null
                } else {
                    { competitor -> SportsFollowButton(event, competitor, follows) }
                },
            )
        } else {
            Text(
                text = event.name,
                style = MaterialTheme.typography.titleMedium,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            status()
        }
    }
}

@Composable
private fun SportsFollowButton(event: LiveTvSportsEvent, competitor: LiveTvSportsCompetitor, follows: LiveTvSportsFollowState) {
    val tokens = MaterialTheme.nuvio
    val team = event.followableTeam(competitor) ?: return
    val isFollowed = event.teamKey(competitor)?.let { it in follows.teamKeys } == true
    val color = if (isFollowed) tokens.colors.warning else tokens.colors.textMuted
    Row(
        modifier = Modifier
            .clip(tokens.shapes.chip)
            .clickable { LiveTvSportsFollows.toggleTeam(team) }
            .heightIn(min = 40.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = if (isFollowed) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = stringResource(
                if (isFollowed) Res.string.live_tv_sports_hub_following else Res.string.live_tv_sports_hub_follow,
            ),
            style = MaterialTheme.typography.labelMedium,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

private class SportsWatchActions(
    val openingId: String?,
    val onPlay: (SportsStreamChoice) -> Unit,
    val onDetails: (LiveTvSportsAddonEvent) -> Unit,
    val onChannel: (LiveTvSportsChannelMatch) -> Unit,
    val onVideo: (LiveTvSportsVideo) -> Unit,
)

private class SportsAddonSources(
    val key: String,
    val title: String,
    val items: List<LiveTvSportsAddonEvent>,
    val choices: List<SportsStreamChoice>,
    val isLoading: Boolean,
    val isHighlights: Boolean,
)

private fun addonSources(
    items: List<LiveTvSportsAddonEvent>,
    streams: Map<String, LiveTvSportsStreams>,
): List<SportsAddonSources> = items
    .groupBy { it.isHighlights to it.manifestUrl.ifBlank { it.addonName } }
    .map { (group, addonItems) ->
        SportsAddonSources(
            key = "${group.first}:${group.second}",
            title = addonItems.first().addonName,
            items = addonItems,
            choices = sportsStreamChoices(addonItems, streams),
            isLoading = addonItems.any { it.streamKey !in streams },
            isHighlights = group.first,
        )
    }
    .sortedBy { it.isHighlights }

@Composable
private fun SportsWatchTab(
    event: LiveTvSportsEvent,
    items: List<LiveTvSportsAddonEvent>,
    streams: Map<String, LiveTvSportsStreams>,
    channels: List<LiveTvSportsChannelMatch>,
    videos: List<LiveTvSportsVideo>,
    isSearching: Boolean,
    actions: SportsWatchActions,
) {
    val isFinished = event.state == LiveTvSportsState.Finished
    val loadedStreams = streams.toMap()
    val sources = remember(items, loadedStreams) { addonSources(items, loadedStreams) }
    val choices = sources.flatMap { it.choices }
    val best = if (event.state == LiveTvSportsState.Upcoming) null else bestSportsStream(choices)
    val bestChannel = channels.firstOrNull { it.reason == LiveTvSportsMatchReason.Guide }
        .takeIf { best == null && !isFinished && event.state == LiveTvSportsState.Live }
    val hasHd = choices.any { isHd(it.quality) }
    var filter by remember(event.key) { mutableStateOf(SportsSourceFilter.All) }
    val toggled = remember(event.key) { mutableStateMapOf<String, Boolean>() }
    val filters = buildList {
        add(SportsSourceFilter.All)
        if (hasHd) add(SportsSourceFilter.Hd)
        if (items.isNotEmpty() && channels.isNotEmpty()) {
            add(SportsSourceFilter.Addons)
            add(SportsSourceFilter.Channels)
        }
    }
    val shownFilter = filter.takeIf { it in filters } ?: SportsSourceFilter.All

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (best != null) {
            SportsBestSource(
                details = listOfNotNull(
                    sportsStreamChannel(best.stream.name, best.stream.description) ?: best.provider,
                    best.quality,
                    best.item.addonName,
                ).joinToString(" · "),
                isOpening = actions.openingId == best.id,
                onClick = { actions.onPlay(best) },
            )
        } else if (bestChannel != null) {
            SportsBestSource(
                details = bestChannel.channel.name,
                isOpening = false,
                onClick = { actions.onChannel(bestChannel) },
            )
        }
        if (filters.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filters, key = { it.name }) { option ->
                    LiveTvPanelFilterChip(
                        label = when (option) {
                            SportsSourceFilter.All -> stringResource(Res.string.collections_tab_all)
                            SportsSourceFilter.Hd -> "1080p+"
                            SportsSourceFilter.Addons -> stringResource(Res.string.live_tv_sports_hub_addons)
                            SportsSourceFilter.Channels -> stringResource(Res.string.live_tv_section_channels)
                        },
                        selected = option == shownFilter,
                        onClick = { filter = option },
                    )
                }
            }
        }
        val shownSources = when (shownFilter) {
            SportsSourceFilter.Channels -> emptyList()
            SportsSourceFilter.Hd -> sources.filter { source -> source.choices.any { isHd(it.quality) } }
            else -> sources
        }
        val openKey = shownSources.firstOrNull { it.choices.isNotEmpty() || it.isLoading }?.key
        val shownVideos = videos.takeIf { shownFilter == SportsSourceFilter.All }.orEmpty()
        val (fullVideos, shortVideos) = shownVideos.partition { it.kind == LiveTvSportsVideoKind.Full }
        val (highlights, fullSources) = shownSources.partition { it.isHighlights }
        val card: @Composable (SportsAddonSources) -> Unit = { source ->
            key(source.key) {
                SportsAddonCard(
                    source = source,
                    onlyHd = shownFilter == SportsSourceFilter.Hd,
                    isExpanded = toggled[source.key] ?: (source.key == openKey),
                    onToggle = { expanded -> toggled[source.key] = expanded },
                    actions = actions,
                )
            }
        }
        fullSources.forEach { card(it) }
        if (channels.isNotEmpty() && (shownFilter == SportsSourceFilter.All || shownFilter == SportsSourceFilter.Channels)) {
            SportsSourceCard(title = stringResource(Res.string.live_tv_section_channels), count = channels.size) {
                channels.forEach { match -> SportsChannelRow(match, isFinished, actions) }
            }
        }
        if (fullVideos.isNotEmpty()) SportsVideoCard(Res.string.live_tv_sports_hub_video_full, fullVideos, actions)
        highlights.forEach { card(it) }
        if (shortVideos.isNotEmpty()) SportsVideoCard(Res.string.live_tv_sports_hub_highlights, shortVideos, actions)
        when {
            isSearching -> SportsLoading()
            items.isEmpty() && channels.isEmpty() && videos.isEmpty() -> SportsSheetNote(
                stringResource(
                    if (isFinished) Res.string.live_tv_sports_hub_no_replays else Res.string.live_tv_sports_no_channels,
                ),
            )
        }
    }
}

private fun isHd(quality: String?): Boolean = sportsQualityRank(quality) >= sportsQualityRank("1080p")

@Composable
private fun SportsBestSource(details: String, isOpening: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(tokens.shapes.compactCard)
            .background(tokens.colors.accent)
            .clickable(onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (isOpening) {
            CircularProgressIndicator(modifier = Modifier.size(26.dp), color = tokens.colors.onAccent, strokeWidth = 2.dp)
        } else {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = tokens.colors.onAccent,
                modifier = Modifier.size(28.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(Res.string.live_tv_sports_hub_play_best),
                style = MaterialTheme.typography.titleMedium,
                color = tokens.colors.onAccent,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = details,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.onAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SportsSourceCard(
    title: String,
    count: Int,
    isLoading: Boolean = false,
    isExpanded: Boolean = true,
    onToggle: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(tokens.shapes.compactCard)
            .background(tokens.colors.surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = onToggle != null, onClick = { onToggle?.invoke() })
                .heightIn(min = 50.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = tokens.colors.accent, strokeWidth = 2.dp)
            } else {
                Text(
                    text = pluralStringResource(Res.plurals.live_tv_sports_hub_source_count, count, count),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                )
            }
            if (onToggle != null) {
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = tokens.colors.textMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (isExpanded) content()
    }
}

@Composable
private fun SportsAddonCard(
    source: SportsAddonSources,
    onlyHd: Boolean,
    isExpanded: Boolean,
    onToggle: (Boolean) -> Unit,
    actions: SportsWatchActions,
) {
    val tokens = MaterialTheme.nuvio
    var showAll by remember { mutableStateOf(false) }
    val choices = remember(source, onlyHd) {
        if (onlyHd) source.choices.filter { isHd(it.quality) } else source.choices
    }
    val rows = remember(choices) { sportsStreamRows(choices) }
    SportsSourceCard(
        title = if (source.isHighlights) {
            "${source.title} · ${stringResource(Res.string.live_tv_sports_hub_highlights)}"
        } else {
            source.title
        },
        count = choices.size,
        isLoading = source.isLoading,
        isExpanded = isExpanded,
        onToggle = { onToggle(!isExpanded) },
    ) {
        val shown = if (showAll) rows else rows.take(STREAMS_SHOWN_PER_ADDON)
        shown.forEach { row -> key(row.choices.first().id) { SportsStreamRowView(row, actions) } }
        if (rows.size > shown.size) {
            SportsRowDivider()
            Text(
                text = stringResource(Res.string.live_tv_sports_hub_show_all_streams, choices.size),
                modifier = Modifier.fillMaxWidth().clickable { showAll = true }.padding(horizontal = 16.dp, vertical = 14.dp),
                style = MaterialTheme.typography.labelLarge,
                color = tokens.colors.accent,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        }
        if (rows.isEmpty() && !source.isLoading) {
            val withDetails = source.items.filter { it.opensDetails }
            if (withDetails.isEmpty()) {
                SportsSheetNote(stringResource(Res.string.live_tv_sports_hub_no_streams))
                Spacer(modifier = Modifier.height(8.dp))
            }
            withDetails.forEach { item ->
                SportsSourceRow(
                    title = item.name,
                    subtitle = stringResource(Res.string.live_tv_sports_hub_open_details),
                    onClick = { actions.onDetails(item) },
                )
            }
        }
    }
}

@Composable
private fun SportsStreamRowView(row: SportsStreamRow, actions: SportsWatchActions) {
    val best = row.choices.first()
    var showsChoices by remember { mutableStateOf(false) }
    SportsSourceRow(
        title = row.title,
        subtitle = row.details.orEmpty(),
        badge = row.quality,
        maxLines = if (row.choices.size > 1) 1 else 2,
        isOpening = actions.openingId == best.id,
        onClick = { actions.onPlay(best) },
        onLongClick = if (best.item.opensDetails) {
            { actions.onDetails(best.item) }
        } else {
            null
        },
        otherCount = row.choices.size - 1,
        showsOthers = showsChoices,
        onOthersClick = { showsChoices = !showsChoices },
    )
    if (showsChoices) {
        row.choices.drop(1).forEach { choice ->
            SportsSourceRow(
                title = choice.provider ?: row.title,
                subtitle = "",
                badge = choice.quality,
                isNested = true,
                isOpening = actions.openingId == choice.id,
                onClick = { actions.onPlay(choice) },
            )
        }
    }
}

@Composable
private fun SportsChannelRow(match: LiveTvSportsChannelMatch, isFinished: Boolean, actions: SportsWatchActions) {
    SportsSourceRow(
        title = match.channel.name,
        subtitle = listOfNotNull(
            if (isFinished) stringResource(Res.string.live_tv_sports_hub_catchup) else null,
            sportsMatchReason(match),
            match.channel.playlistName,
        ).joinToString(" · "),
        logoUrl = match.channel.logoUrl,
        fallback = Icons.Rounded.Tv,
        isOpening = actions.openingId == match.channel.id,
        onClick = { actions.onChannel(match) },
    )
}

@Composable
private fun SportsVideoCard(title: StringResource, videos: List<LiveTvSportsVideo>, actions: SportsWatchActions) {
    SportsSourceCard(title = stringResource(title), count = videos.size) {
        videos.forEach { video ->
            SportsVideoRow(video, isOpening = actions.openingId == video.id, onClick = { actions.onVideo(video) })
        }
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
private fun SportsRowDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.nuvio.colors.borderSubtle))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SportsSourceRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    logoUrl: String? = null,
    fallback: ImageVector? = null,
    isOpening: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    maxLines: Int = 1,
    badge: String? = null,
    isNested: Boolean = false,
    otherCount: Int = 0,
    showsOthers: Boolean = false,
    onOthersClick: () -> Unit = {},
) {
    val tokens = MaterialTheme.nuvio
    SportsRowDivider()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .heightIn(min = if (isNested) 48.dp else 58.dp)
            .padding(start = if (isNested) 32.dp else 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (fallback != null) SportsLogo(url = logoUrl, size = 32.dp, fallback = fallback)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = if (isNested) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                color = tokens.colors.textPrimary,
                fontWeight = if (isNested) FontWeight.Normal else FontWeight.SemiBold,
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
        if (otherCount > 0) {
            Text(
                text = if (showsOthers) "–" else "+$otherCount",
                modifier = Modifier
                    .clip(tokens.shapes.chip)
                    .background(tokens.colors.overlaySelected)
                    .clickable(onClick = onOthersClick)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textPrimary,
                maxLines = 1,
            )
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
            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = tokens.colors.accent, strokeWidth = 2.dp)
        } else {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = tokens.colors.accent,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
