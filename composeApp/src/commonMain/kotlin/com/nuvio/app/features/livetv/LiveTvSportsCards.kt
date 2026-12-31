package com.nuvio.app.features.livetv

import com.nuvio.app.core.ui.nuvioScreenSideBleed
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.format.formatDateSkeleton
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.calendar.rememberDateText
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_sports_hub_game_count
import nuvio.composeapp.generated.resources.live_tv_sports_hub_live_now
import nuvio.composeapp.generated.resources.live_tv_sports_hub_my_teams
import nuvio.composeapp.generated.resources.live_tv_sports_hub_replay
import nuvio.composeapp.generated.resources.live_tv_sports_hub_score_at
import nuvio.composeapp.generated.resources.live_tv_sports_hub_see_all
import nuvio.composeapp.generated.resources.live_tv_sports_hub_today
import nuvio.composeapp.generated.resources.live_tv_sports_hub_tomorrow
import nuvio.composeapp.generated.resources.live_tv_sports_hub_watch
import nuvio.composeapp.generated.resources.live_tv_sports_hub_yesterday
import nuvio.composeapp.generated.resources.live_tv_sports_live_badge
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

internal val SportsLiveColor = Color(0xFFFF5A5F)
internal val SportsGameCardWidth = 296.dp
internal val SportsGameCardHeight = 122.dp
private val SportsDivider = 1.dp

@Composable
internal fun sportsDayLabel(offset: Int): String = when (offset) {
    -1 -> stringResource(Res.string.live_tv_sports_hub_yesterday)
    0 -> stringResource(Res.string.live_tv_sports_hub_today)
    1 -> stringResource(Res.string.live_tv_sports_hub_tomorrow)
    else -> rememberDateText(liveTvSportsToday() + offset, "EEEMMMd")
}

@Composable
private fun sportsStartLabel(startMillis: Long): String {
    val time = formatLiveTvEpgTime(startMillis)
    val day = Instant.fromEpochMilliseconds(startMillis).toLocalDateTime(TimeZone.currentSystemDefault()).date.toEpochDays().toLong()
    val offset = (day - liveTvSportsToday()).toInt()
    return if (offset == 0) time else "${sportsDayLabel(offset)} · $time"
}

@Composable
internal fun SportsDayStrip(selected: Int, onSelect: (Int) -> Unit) {
    val today = liveTvSportsToday()
    LazyRow(
        state = rememberLazyListState(initialFirstVisibleItemIndex = (selected + LIVE_TV_SPORTS_DAYS_BACK - 1).coerceAtLeast(0)),
        modifier = Modifier.nuvioScreenSideBleed().fillMaxWidth().padding(bottom = 8.dp),
        contentPadding = PaddingValues(horizontal = LiveTvScreenHorizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items((-LIVE_TV_SPORTS_DAYS_BACK..LIVE_TV_SPORTS_DAYS_AHEAD).toList(), key = { it }) { offset ->
            SportsDayCell(
                name = if (offset == 0) {
                    stringResource(Res.string.live_tv_sports_hub_today)
                } else {
                    rememberDateText(today + offset, "EEE")
                },
                number = rememberDateText(today + offset, "d"),
                isSelected = selected == offset,
                onClick = { onSelect(offset) },
            )
        }
    }
}

@Composable
private fun SportsDayCell(name: String, number: String, isSelected: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val color = if (isSelected) tokens.colors.onAccent else tokens.colors.textPrimary
    Column(
        modifier = Modifier
            .widthIn(min = 50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (isSelected) tokens.colors.accent else tokens.colors.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = name, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
        Text(
            text = number,
            style = MaterialTheme.typography.titleMedium,
            color = color,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
internal fun SportsLiveRow(
    events: List<LiveTvSportsEvent>,
    total: Int,
    hideScores: Boolean,
    onEventClick: (LiveTvSportsEvent) -> Unit,
    onSeeAll: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(modifier = Modifier.fillMaxWidth().liveTvCardSegment().padding(bottom = 12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.live_tv_sports_hub_live_now),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(Res.string.live_tv_sports_hub_see_all, total),
                modifier = Modifier
                    .clip(tokens.shapes.compactCard)
                    .clickable(onClick = onSeeAll)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge,
                color = tokens.colors.accent,
                fontWeight = FontWeight.SemiBold,
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(events, key = { it.key }) { event ->
                SportsGameCard(
                    event = event,
                    hideScores = hideScores,
                    modifier = Modifier
                        .width(SportsGameCardWidth)
                        .heightIn(min = SportsGameCardHeight)
                        .clip(RoundedCornerShape(16.dp))
                        .background(LiveTvTileColor),
                    onClick = { onEventClick(event) },
                )
            }
        }
    }
}

@Composable
internal fun SportsGameCard(event: LiveTvSportsEvent, hideScores: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = event.league.label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (event.state == LiveTvSportsState.Live) {
                SportsLiveStatus(event = event, hideScores = hideScores, modifier = Modifier.widthIn(max = 130.dp))
            } else {
                val isFinished = event.state == LiveTvSportsState.Finished
                Text(
                    text = event.statusDetail.takeIf { isFinished && it.isNotBlank() && !hideScores } ?: sportsStartLabel(event.startMillis),
                    modifier = Modifier.widthIn(max = 170.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isFinished) tokens.colors.textMuted else tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (event.competitors.size == 2) {
            SportsMatchup(event = event, hideScores = hideScores, logoSize = 40.dp)
        } else {
            Text(
                text = event.name,
                style = MaterialTheme.typography.titleSmall,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val SHORT_SCORE_LENGTH = 3

@Composable
internal fun SportsMatchup(
    event: LiveTvSportsEvent,
    hideScores: Boolean,
    logoSize: Dp,
    isLarge: Boolean = false,
    centerNote: (@Composable () -> Unit)? = null,
    belowTeam: (@Composable (LiveTvSportsCompetitor) -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    val (left, right) = event.competitors
    val showsScores = event.state != LiveTvSportsState.Upcoming && !hideScores &&
        !left.score.isNullOrBlank() && !right.score.isNullOrBlank()
    val isShort = maxOf(left.score.orEmpty().length, right.score.orEmpty().length) <= SHORT_SCORE_LENGTH
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        SportsMatchupTeam(left, logoSize, isLarge, showsScores && !isShort, Modifier.weight(1f), belowTeam)
        Column(
            modifier = Modifier.widthIn(max = 170.dp).padding(start = 6.dp, end = 6.dp, top = if (isLarge) 10.dp else 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (showsScores && isShort) "${left.score} – ${right.score}" else "vs",
                style = when {
                    !showsScores || !isShort -> MaterialTheme.typography.titleMedium
                    isLarge -> MaterialTheme.typography.headlineLarge
                    else -> MaterialTheme.typography.titleLarge
                },
                color = if (showsScores && isShort) tokens.colors.textPrimary else tokens.colors.textMuted,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            centerNote?.invoke()
        }
        SportsMatchupTeam(right, logoSize, isLarge, showsScores && !isShort, Modifier.weight(1f), belowTeam)
    }
}

@Composable
private fun SportsMatchupTeam(
    competitor: LiveTvSportsCompetitor,
    logoSize: Dp,
    isLarge: Boolean,
    showsScore: Boolean,
    modifier: Modifier,
    below: (@Composable (LiveTvSportsCompetitor) -> Unit)?,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        SportsLogo(url = competitor.logoUrl, size = logoSize)
        Text(
            text = competitor.shortName.ifBlank { competitor.name },
            style = if (isLarge) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
            color = if (isLarge) tokens.colors.textPrimary else tokens.colors.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = if (isLarge) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (showsScore) {
            Text(
                text = competitor.score.orEmpty(),
                style = MaterialTheme.typography.labelLarge,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
        below?.invoke(competitor)
    }
}

@Composable
internal fun SportsLiveStatus(event: LiveTvSportsEvent, hideScores: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val outdatedAt = event.outdatedAtMillis?.takeIf { !hideScores }
        val dotColor = if (event.outdatedAtMillis == null) SportsLiveColor else MaterialTheme.nuvio.colors.textMuted
        Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
        Text(
            text = if (outdatedAt != null) {
                stringResource(Res.string.live_tv_sports_hub_score_at, formatSportsStart(outdatedAt, outdatedAt))
            } else {
                event.statusDetail.takeIf { it.isNotBlank() && !hideScores } ?: stringResource(Res.string.live_tv_sports_live_badge)
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.nuvio.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SportsGroupHeader(group: LiveTvSportsGroup, isExpanded: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val title = when (val title = group.title) {
        LiveTvSportsGroupTitle.MyTeams -> stringResource(Res.string.live_tv_sports_hub_my_teams)
        is LiveTvSportsGroupTitle.League -> title.league.label
        is LiveTvSportsGroupTitle.Day -> sportsDayLabel(title.offset)
    }
    val league = (group.title as? LiveTvSportsGroupTitle.League)?.league
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .liveTvCardSegment(isLast = !isExpanded)
            .clickable(onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(start = 12.dp, end = if (league != null) 4.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = tokens.colors.textMuted,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            color = tokens.colors.textPrimary,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (group.liveCount > 0) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(SportsLiveColor))
            Text(
                text = "${stringResource(Res.string.live_tv_sports_live_badge)} ${group.liveCount}",
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
        Text(
            text = pluralStringResource(Res.plurals.live_tv_sports_hub_game_count, group.events.size, group.events.size),
            style = MaterialTheme.typography.labelMedium,
            color = tokens.colors.textMuted,
            maxLines = 1,
        )
        if (league != null) {
            IconButton(onClick = { LiveTvSportsFollows.toggleLeague(league.id) }) { FollowIcon(isFollowed = group.isFollowed) }
        }
    }
}

@Composable
internal fun SportsEventRow(
    event: LiveTvSportsEvent,
    hasSources: Boolean,
    followedKeys: Set<String>,
    showLeague: Boolean,
    hideScores: Boolean,
    isLast: Boolean,
    nowMillis: Long,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liveTvCardSegment(isFirst = false, isLast = isLast)
            .clickable(onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().height(SportsDivider).background(tokens.colors.borderSubtle))
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                val note = if (showLeague) sportsLeagueLine(event) else event.competition.orEmpty()
                if (note.isNotBlank()) {
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(Modifier.width(SportsDivider).height(44.dp).background(tokens.colors.borderSubtle))
            SportsRowStatus(event = event, hasSources = hasSources, hideScores = hideScores, nowMillis = nowMillis)
        }
    }
}

@Composable
private fun SportsRowStatus(event: LiveTvSportsEvent, hasSources: Boolean, hideScores: Boolean, nowMillis: Long) {
    val tokens = MaterialTheme.nuvio
    val isFinished = event.state == LiveTvSportsState.Finished
    Column(
        modifier = Modifier.width(84.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (event.state == LiveTvSportsState.Live) {
            SportsLiveStatus(event = event, hideScores = hideScores)
        } else {
            Text(
                text = event.statusDetail.takeIf { isFinished && it.isNotBlank() && !hideScores }
                    ?: formatSportsStart(event.startMillis, nowMillis),
                style = MaterialTheme.typography.labelMedium,
                color = if (isFinished) tokens.colors.textMuted else tokens.colors.textPrimary,
                fontWeight = if (isFinished) FontWeight.Normal else FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hasSources || isFinished) {
            val color = if (hasSources) tokens.colors.accent else tokens.colors.textMuted
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(
                    imageVector = if (isFinished) Icons.Rounded.Replay else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = stringResource(if (isFinished) Res.string.live_tv_sports_hub_replay else Res.string.live_tv_sports_hub_watch),
                    style = MaterialTheme.typography.labelMedium,
                    color = color,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

internal fun sportsLeagueLine(event: LiveTvSportsEvent): String =
    listOfNotNull(event.league.label, event.competition).joinToString(" · ")

internal fun formatSportsStart(
    startMillis: Long,
    nowMillis: Long,
    localeTag: String = Locale.current.toLanguageTag(),
): String {
    val zone = TimeZone.currentSystemDefault()
    val start = Instant.fromEpochMilliseconds(startMillis).toLocalDateTime(zone)
    val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(zone).date
    val time = formatLiveTvEpgTime(startMillis)
    if (start.date == today) return time
    return "${formatDateSkeleton(start.date.toString(), localeTag, "Md")} $time"
}

@Composable
private fun SportsCompetitorRow(
    event: LiveTvSportsEvent,
    competitor: LiveTvSportsCompetitor,
    isFollowed: Boolean,
    hideScores: Boolean,
) {
    val tokens = MaterialTheme.nuvio
    val isLoser = !hideScores && event.state == LiveTvSportsState.Finished &&
        !competitor.isWinner && event.competitors.any { it.isWinner }
    val textColor = if (isLoser) tokens.colors.textMuted else tokens.colors.textPrimary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        SportsLogo(url = competitor.logoUrl, size = 24.dp)
        Text(
            text = competitor.name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = textColor,
            fontWeight = if (competitor.isWinner && !hideScores) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (isFollowed) {
            Icon(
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
                maxLines = 1,
            )
        }
    }
}
