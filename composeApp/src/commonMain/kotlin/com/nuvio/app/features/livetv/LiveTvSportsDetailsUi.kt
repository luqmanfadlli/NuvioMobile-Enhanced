package com.nuvio.app.features.livetv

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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_sports_hub_attendance
import nuvio.composeapp.generated.resources.live_tv_sports_hub_details_failed
import nuvio.composeapp.generated.resources.live_tv_sports_hub_form
import nuvio.composeapp.generated.resources.live_tv_sports_hub_goal
import nuvio.composeapp.generated.resources.live_tv_sports_hub_key_players
import nuvio.composeapp.generated.resources.live_tv_sports_hub_lineups
import nuvio.composeapp.generated.resources.live_tv_sports_hub_no_stats
import nuvio.composeapp.generated.resources.live_tv_sports_hub_no_table
import nuvio.composeapp.generated.resources.live_tv_sports_hub_red_card
import nuvio.composeapp.generated.resources.live_tv_sports_hub_referee
import nuvio.composeapp.generated.resources.live_tv_sports_hub_spoiler
import nuvio.composeapp.generated.resources.live_tv_sports_hub_stat_corners
import nuvio.composeapp.generated.resources.live_tv_sports_hub_stat_fouls
import nuvio.composeapp.generated.resources.live_tv_sports_hub_stat_offsides
import nuvio.composeapp.generated.resources.live_tv_sports_hub_stat_on_target
import nuvio.composeapp.generated.resources.live_tv_sports_hub_stat_passes
import nuvio.composeapp.generated.resources.live_tv_sports_hub_stat_possession
import nuvio.composeapp.generated.resources.live_tv_sports_hub_stat_red
import nuvio.composeapp.generated.resources.live_tv_sports_hub_stat_saves
import nuvio.composeapp.generated.resources.live_tv_sports_hub_stat_shots
import nuvio.composeapp.generated.resources.live_tv_sports_hub_stat_yellow
import nuvio.composeapp.generated.resources.live_tv_sports_hub_stats
import nuvio.composeapp.generated.resources.live_tv_sports_hub_substitutes
import nuvio.composeapp.generated.resources.live_tv_sports_hub_substitution
import nuvio.composeapp.generated.resources.live_tv_sports_hub_table
import nuvio.composeapp.generated.resources.live_tv_sports_hub_team_stats
import nuvio.composeapp.generated.resources.live_tv_sports_hub_timeline
import nuvio.composeapp.generated.resources.live_tv_sports_hub_venue
import nuvio.composeapp.generated.resources.live_tv_sports_hub_watch
import nuvio.composeapp.generated.resources.live_tv_sports_hub_yellow_card
import org.jetbrains.compose.resources.stringResource

internal enum class LiveTvSportsSheetTab { Stats, Table, Watch }

internal fun LiveTvSportsLeague.sheetTabs(): List<LiveTvSportsSheetTab> = buildList {
    if (hasDetails) add(LiveTvSportsSheetTab.Stats)
    if (hasTable) add(LiveTvSportsSheetTab.Table)
    add(LiveTvSportsSheetTab.Watch)
}

private const val LIVE_REFRESH_MILLIS = 60_000L
private val winColor = Color(0xFF43A047)
private val lossColor = Color(0xFFE53935)
private val yellowCardColor = Color(0xFFFBC02D)

@Composable
internal fun SportsSheetTabs(
    tabs: List<LiveTvSportsSheetTab>,
    selected: LiveTvSportsSheetTab,
    onSelect: (LiveTvSportsSheetTab) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(tokens.colors.surface)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tabs.forEach { tab ->
            val isSelected = tab == selected
            val isWatchCall = tab == LiveTvSportsSheetTab.Watch && !isSelected
            val color = when {
                isWatchCall -> tokens.colors.onAccent
                isSelected -> tokens.colors.textPrimary
                else -> tokens.colors.textSecondary
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        when {
                            isWatchCall -> tokens.colors.accent
                            isSelected -> tokens.colors.overlaySelected
                            else -> Color.Transparent
                        },
                    )
                    .clickable { onSelect(tab) }
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            ) {
                if (isWatchCall) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = stringResource(
                        when (tab) {
                            LiveTvSportsSheetTab.Watch -> Res.string.live_tv_sports_hub_watch
                            LiveTvSportsSheetTab.Stats -> Res.string.live_tv_sports_hub_stats
                            LiveTvSportsSheetTab.Table -> Res.string.live_tv_sports_hub_table
                        },
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = color,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SportsPeriodTable(event: LiveTvSportsEvent, periods: LiveTvSportsPeriods) {
    val tokens = MaterialTheme.nuvio
    val width = if (periods.away.size > 5) 20.dp else 32.dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(tokens.shapes.compactCard)
            .background(tokens.colors.surface)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row {
            Box(Modifier.weight(1f))
            periods.away.indices.forEach { index ->
                SportsTableCell((index + 1).toString(), width, tokens.colors.textMuted, FontWeight.Medium)
            }
            SportsTableCell("T", 38.dp, tokens.colors.textMuted, FontWeight.Medium)
        }
        event.competitors.forEach { competitor ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = competitor.shortName.ifBlank { competitor.name },
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                (if (competitor.isHome) periods.home else periods.away).forEach { score ->
                    SportsTableCell(score, width, tokens.colors.textSecondary, FontWeight.Normal)
                }
                SportsTableCell(
                    text = if (competitor.isHome) periods.homeTotal else periods.awayTotal,
                    width = 38.dp,
                    color = tokens.colors.textPrimary,
                    weight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun SportsTapNote(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.nuvio.colors.accent,
    )
}

@Composable
internal fun SportsStatsTab(event: LiveTvSportsEvent, hideScores: Boolean) {
    var isRevealed by remember(event.key) { mutableStateOf(false) }
    var result by remember(event.key) { mutableStateOf<Result<LiveTvSportsDetails>?>(null) }
    var attempt by remember(event.key) { mutableStateOf(0) }
    val isHidden = hideScores && !isRevealed && event.state != LiveTvSportsState.Upcoming
    LaunchedEffect(event.key, event.state, attempt, isHidden) {
        if (isHidden) return@LaunchedEffect
        result = LiveTvSportsDetailsRepository.details(event)
        while (event.state == LiveTvSportsState.Live) {
            delay(LIVE_REFRESH_MILLIS)
            result = LiveTvSportsDetailsRepository.details(event)
        }
    }
    val current = result
    val details = current?.getOrNull()?.forState(event.state)
    when {
        isHidden -> SportsTapNote(stringResource(Res.string.live_tv_sports_hub_spoiler)) { isRevealed = true }
        current == null -> SportsLoading()
        details == null -> SportsTapNote(stringResource(Res.string.live_tv_sports_hub_details_failed)) {
            result = null
            attempt++
        }
        details.isEmpty -> SportsSheetNote(stringResource(Res.string.live_tv_sports_hub_no_stats))
        else -> SportsDetailsContent(event, details)
    }
}

@Composable
private fun SportsDetailsContent(event: LiveTvSportsEvent, details: LiveTvSportsDetails) {
    val tokens = MaterialTheme.nuvio
    if (details.periods != null) SportsPeriodTable(event, details.periods)
    if (details.moments.isNotEmpty()) {
        SportsSheetSection(stringResource(Res.string.live_tv_sports_hub_timeline))
        details.moments.forEach { moment -> SportsMomentRow(event, moment) }
    }
    if (details.stats.isNotEmpty()) {
        SportsSheetSection(stringResource(Res.string.live_tv_sports_hub_team_stats))
        SportsSidesHeader(event)
        details.stats.forEach { stat -> SportsStatRow(stat) }
    }
    if (details.leaders.isNotEmpty()) {
        SportsSheetSection(stringResource(Res.string.live_tv_sports_hub_key_players))
        if (details.stats.isEmpty()) SportsSidesHeader(event)
        details.leaders.forEach { row -> SportsLeaderRow(row) }
    }
    if (details.lineups.isNotEmpty()) {
        SportsSheetSection(stringResource(Res.string.live_tv_sports_hub_lineups))
        SportsLineups(event, details.lineups)
    }
    if (details.awayForm.isNotEmpty() || details.homeForm.isNotEmpty()) {
        SportsSheetSection(stringResource(Res.string.live_tv_sports_hub_form))
        event.competitors.forEach { competitor ->
            val form = if (competitor.isHome) details.homeForm else details.awayForm
            if (form.isNotEmpty()) SportsFormRow(competitor, form)
        }
    }
    if (details.venue != null) {
        SportsSheetSection(stringResource(Res.string.live_tv_sports_hub_venue))
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(details.venue, style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textPrimary)
            listOfNotNull(
                details.attendance?.let { stringResource(Res.string.live_tv_sports_hub_attendance, it) },
                details.referee?.let { stringResource(Res.string.live_tv_sports_hub_referee, it) },
            ).forEach { line ->
                Text(line, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted)
            }
        }
    }
}

@Composable
private fun SportsSidesHeader(event: LiveTvSportsEvent) {
    val sides = event.competitors.takeIf { it.size == 2 } ?: return
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SportsLogo(url = sides[0].logoUrl, size = 22.dp)
        SportsSideName(sides[0].shortName, TextAlign.Start, Modifier.weight(1f))
        SportsSideName(sides[1].shortName, TextAlign.End, Modifier.weight(1f))
        SportsLogo(url = sides[1].logoUrl, size = 22.dp)
    }
}

@Composable
private fun SportsSideName(name: String, align: TextAlign, modifier: Modifier) {
    Text(
        text = name,
        modifier = modifier,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.nuvio.colors.textPrimary,
        fontWeight = FontWeight.SemiBold,
        textAlign = align,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SportsMomentRow(event: LiveTvSportsEvent, moment: LiveTvSportsMoment) {
    val tokens = MaterialTheme.nuvio
    val logo = moment.isHome?.let { isHome -> event.competitors.firstOrNull { it.isHome == isHome }?.logoUrl }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = moment.clock,
            modifier = Modifier.width(58.dp),
            style = MaterialTheme.typography.labelMedium,
            color = tokens.colors.textMuted,
            maxLines = 2,
        )
        val (icon, label, tint) = when (moment.kind) {
            LiveTvSportsMomentKind.Score ->
                Triple(Icons.Rounded.EmojiEvents, Res.string.live_tv_sports_hub_goal, tokens.colors.accent)
            LiveTvSportsMomentKind.YellowCard ->
                Triple(Icons.Rounded.Style, Res.string.live_tv_sports_hub_yellow_card, yellowCardColor)
            LiveTvSportsMomentKind.RedCard ->
                Triple(Icons.Rounded.Style, Res.string.live_tv_sports_hub_red_card, lossColor)
            LiveTvSportsMomentKind.Substitution ->
                Triple(Icons.Rounded.SwapVert, Res.string.live_tv_sports_hub_substitution, tokens.colors.textMuted)
        }
        Icon(imageVector = icon, contentDescription = stringResource(label), tint = tint, modifier = Modifier.size(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = moment.title,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textPrimary,
                fontWeight = if (moment.kind == LiveTvSportsMomentKind.Score) FontWeight.SemiBold else FontWeight.Normal,
            )
            if (moment.subtitle != null) {
                Text(moment.subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted)
            }
        }
        if (moment.isHome != null) SportsLogo(url = logo, size = 22.dp)
    }
}

@Composable
private fun sportsStatLabel(stat: LiveTvSportsStat): String = when (stat.key) {
    "possessionPct", "possession", "possessionTime" -> stringResource(Res.string.live_tv_sports_hub_stat_possession)
    "totalShots", "shotsTotal" -> stringResource(Res.string.live_tv_sports_hub_stat_shots)
    "shotsOnTarget" -> stringResource(Res.string.live_tv_sports_hub_stat_on_target)
    "wonCorners" -> stringResource(Res.string.live_tv_sports_hub_stat_corners)
    "passPct" -> stringResource(Res.string.live_tv_sports_hub_stat_passes)
    "foulsCommitted" -> stringResource(Res.string.live_tv_sports_hub_stat_fouls)
    "offsides" -> stringResource(Res.string.live_tv_sports_hub_stat_offsides)
    "saves" -> stringResource(Res.string.live_tv_sports_hub_stat_saves)
    "yellowCards" -> stringResource(Res.string.live_tv_sports_hub_stat_yellow)
    "redCards" -> stringResource(Res.string.live_tv_sports_hub_stat_red)
    else -> stat.label
}

@Composable
private fun SportsStatRow(stat: LiveTvSportsStat) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SportsStatValue(stat.away, isAhead = stat.awayShare > 0.5f, align = TextAlign.Start)
            Text(
                text = sportsStatLabel(stat),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            SportsStatValue(stat.home, isAhead = stat.awayShare < 0.5f, align = TextAlign.End)
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val away = stat.awayShare.coerceIn(0.02f, 0.98f)
            SportsStatBar(Modifier.weight(away), isAhead = stat.awayShare > 0.5f)
            SportsStatBar(Modifier.weight(1f - away), isAhead = stat.awayShare < 0.5f)
        }
    }
}

@Composable
private fun SportsStatBar(modifier: Modifier, isAhead: Boolean) {
    val tokens = MaterialTheme.nuvio
    Box(modifier.height(4.dp).background(if (isAhead) tokens.colors.accent else tokens.colors.textMuted.copy(alpha = 0.35f)))
}

@Composable
private fun SportsStatValue(value: String, isAhead: Boolean, align: TextAlign) {
    Text(
        text = value,
        modifier = Modifier.width(64.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.nuvio.colors.textPrimary,
        fontWeight = if (isAhead) FontWeight.Bold else FontWeight.Normal,
        textAlign = align,
        maxLines = 1,
    )
}

@Composable
private fun SportsLeaderRow(row: LiveTvSportsLeaderRow) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = row.label,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textMuted,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SportsLeaderCell(row.away, TextAlign.Start, Modifier.weight(1f))
            SportsLeaderCell(row.home, TextAlign.End, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SportsLeaderCell(leader: LiveTvSportsLeader?, align: TextAlign, modifier: Modifier) {
    val tokens = MaterialTheme.nuvio
    Column(modifier) {
        Text(
            text = leader?.name ?: "–",
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.textPrimary,
            textAlign = align,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (leader != null) {
            Text(
                text = leader.value,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textSecondary,
                textAlign = align,
            )
        }
    }
}

@Composable
private fun SportsLineups(event: LiveTvSportsEvent, lineups: List<LiveTvSportsLineup>) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        lineups.forEach { lineup ->
            val team = event.competitors.firstOrNull { it.isHome == lineup.isHome }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = listOfNotNull(team?.shortName, lineup.formation).joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                lineup.starters.forEach { player ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = player.number.orEmpty(),
                            modifier = Modifier.width(22.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.colors.textMuted,
                            textAlign = TextAlign.End,
                        )
                        Text(
                            text = player.name,
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (lineup.substitutes.isNotEmpty()) {
                    Text(
                        text = stringResource(
                            Res.string.live_tv_sports_hub_substitutes,
                            lineup.substitutes.joinToString(", ") { it.name },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun SportsFormRow(competitor: LiveTvSportsCompetitor, form: List<String>) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SportsLogo(url = competitor.logoUrl, size = 22.dp)
        Text(
            text = competitor.shortName,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        form.forEach { outcome ->
            Text(
                text = outcome,
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(
                        when (outcome) {
                            "W" -> winColor
                            "L" -> lossColor
                            else -> Color(0xFF757575)
                        },
                    )
                    .padding(top = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun SportsTableTab(event: LiveTvSportsEvent, followedKeys: Set<String>, hideScores: Boolean) {
    val league = remember(event.league.id) { liveTvSportsLeague(event.league.id) ?: event.league }
    var isRevealed by remember(event.key) { mutableStateOf(false) }
    var result by remember(league.id) { mutableStateOf<Result<LiveTvSportsTable?>?>(null) }
    var attempt by remember(league.id) { mutableStateOf(0) }
    val isHidden = hideScores && !isRevealed
    LaunchedEffect(league.id, attempt, isHidden) {
        if (!isHidden) result = LiveTvSportsDetailsRepository.table(league)
    }
    val current = result
    val table = current?.getOrNull()
    when {
        isHidden -> SportsTapNote(stringResource(Res.string.live_tv_sports_hub_spoiler)) { isRevealed = true }
        current == null -> SportsLoading()
        current.isFailure -> SportsTapNote(stringResource(Res.string.live_tv_sports_hub_details_failed)) {
            result = null
            attempt++
        }
        table == null -> SportsSheetNote(stringResource(Res.string.live_tv_sports_hub_no_table))
        else -> {
            val teamIds = remember(event) { event.competitors.mapNotNull { it.teamId }.toSet() }
            val followedIds = remember(event, followedKeys) {
                event.competitors.filter { event.teamKey(it) in followedKeys }.mapNotNull { it.teamId }.toSet()
            }
            val groups = remember(table, teamIds) { table.groupsOf(teamIds) }
            Column(modifier = Modifier.padding(horizontal = 12.dp)) {
                groups.forEach { group ->
                    if (group.name.isNotBlank()) SportsTableGroupName(group.name)
                    SportsTable(table, group, group.rows, highlighted = teamIds, followed = followedIds, showNotes = true)
                }
            }
        }
    }
}

@Composable
private fun SportsTableGroupName(name: String) {
    Text(
        text = name,
        modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.nuvio.colors.textSecondary,
        fontWeight = FontWeight.SemiBold,
    )
}

private fun columnWidth(column: LiveTvSportsTableColumn, rows: List<LiveTvSportsTableRow>): Dp {
    val longest = maxOf(column.label.length, rows.maxOfOrNull { it.values[column.key].orEmpty().length } ?: 0)
    return (longest * 8 + 8).coerceIn(24, 72).dp
}

@Composable
private fun SportsTable(
    table: LiveTvSportsTable,
    group: LiveTvSportsTableGroup,
    rows: List<LiveTvSportsTableRow>,
    highlighted: Set<String>,
    followed: Set<String>,
    showNotes: Boolean,
) {
    val tokens = MaterialTheme.nuvio
    val widths = remember(table, group) { table.columns.map { columnWidth(it, group.rows) } }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            Box(Modifier.weight(1f))
            table.columns.forEachIndexed { index, column ->
                SportsTableCell(column.label, widths[index], tokens.colors.textMuted, FontWeight.Medium)
            }
        }
        rows.forEach { row ->
            val isHighlighted = row.id in highlighted
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isHighlighted) tokens.colors.accent.copy(alpha = 0.16f) else Color.Transparent)
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .width(3.dp)
                        .height(18.dp)
                        .clip(CircleShape)
                        .background(row.noteColor?.let { Color(it) } ?: Color.Transparent),
                )
                Text(
                    text = row.position.toString(),
                    modifier = Modifier.width(26.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
                SportsLogo(url = row.logoUrl, size = 20.dp)
                Text(
                    text = if (row.id in followed) "${row.name} ★" else row.name,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textPrimary,
                    fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                table.columns.forEachIndexed { index, column ->
                    val isLast = index == table.columns.lastIndex
                    SportsTableCell(
                        text = row.values[column.key].orEmpty(),
                        width = widths[index],
                        color = if (isLast) tokens.colors.textPrimary else tokens.colors.textSecondary,
                        weight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
        if (showNotes) SportsTableNotes(group)
    }
}

@Composable
private fun SportsTableCell(text: String, width: Dp, color: Color, weight: FontWeight) {
    Text(
        text = text,
        modifier = Modifier.width(width),
        style = MaterialTheme.typography.bodySmall,
        color = color,
        fontWeight = weight,
        textAlign = TextAlign.Center,
        maxLines = 1,
    )
}

@Composable
private fun SportsTableNotes(group: LiveTvSportsTableGroup) {
    val notes = remember(group) {
        group.rows.mapNotNull { row -> row.note?.let { note -> row.noteColor?.let { it to note } } }.distinct()
    }
    Column(
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        notes.forEach { (color, note) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(color)))
                Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.nuvio.colors.textMuted)
            }
        }
    }
}

internal fun LazyListScope.liveTvSportsFollowedTables(hub: LiveTvSportsHub) {
    val leagues = hub.tableLeagues.keys.filter { leagueId ->
        val result = hub.tables[leagueId]
        result == null || result.isFailure || result.getOrNull() != null
    }
    if (leagues.isEmpty()) {
        item(key = "sports-tables-empty") { SportsSheetNote(stringResource(Res.string.live_tv_sports_hub_no_table)) }
    }
    items(leagues, key = { "sports-table:$it" }, contentType = { "sports-table" }) { leagueId ->
        SportsFollowedTable(
            title = liveTvSportsLeague(leagueId)?.label.orEmpty(),
            result = hub.tables[leagueId],
            teamIds = hub.tableLeagues[leagueId].orEmpty(),
            isFull = leagueId in hub.fullTables,
            onToggle = { hub.toggleTable(leagueId) },
            onRetry = {
                hub.tables -= leagueId
                hub.tableRetries++
            },
        )
    }
}

@Composable
private fun SportsFollowedTable(
    title: String,
    result: Result<LiveTvSportsTable?>?,
    teamIds: Set<String>,
    isFull: Boolean,
    onToggle: () -> Unit,
    onRetry: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val table = result?.getOrNull()
    val groups = remember(table, teamIds) { table?.groupsOf(teamIds).orEmpty() }
    Column(modifier = Modifier.fillMaxWidth()) {
        LiveTvGroupHeader(title = title, count = groups.sumOf { it.rows.size }, isExpanded = isFull, onClick = onToggle)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(tokens.shapes.compactCard)
                .background(tokens.colors.surface)
                .padding(vertical = 6.dp),
        ) {
            when {
                result == null -> SportsLoading()
                table == null -> SportsTapNote(stringResource(Res.string.live_tv_sports_hub_details_failed), onRetry)
                else -> groups.forEach { group ->
                    if (group.name.isNotBlank()) SportsTableGroupName(group.name)
                    SportsTable(
                        table = table,
                        group = group,
                        rows = if (isFull) group.rows else remember(group, teamIds) { group.around(teamIds) },
                        highlighted = teamIds,
                        followed = emptySet(),
                        showNotes = isFull,
                    )
                }
            }
        }
    }
}
