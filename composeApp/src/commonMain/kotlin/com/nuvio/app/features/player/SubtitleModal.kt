package com.nuvio.app.features.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.nuvio.app.features.autosync.AutoSyncStatusIndicator
import com.nuvio.app.features.autosync.AutoSyncedChip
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.addon_title
import nuvio.composeapp.generated.resources.compose_player_built_in
import nuvio.composeapp.generated.resources.compose_player_no_subtitles_found
import nuvio.composeapp.generated.resources.compose_player_languages
import nuvio.composeapp.generated.resources.compose_player_none
import nuvio.composeapp.generated.resources.compose_player_outline_color
import nuvio.composeapp.generated.resources.compose_player_reset
import nuvio.composeapp.generated.resources.compose_player_style
import nuvio.composeapp.generated.resources.compose_player_subtitles
import nuvio.composeapp.generated.resources.settings_playback_option_forced
import nuvio.composeapp.generated.resources.subtitle_language_unknown
import nuvio.composeapp.generated.resources.settings_playback_subtitle_strip_sdh
import nuvio.composeapp.generated.resources.settings_playback_subtitle_text_color
import nuvio.composeapp.generated.resources.subtitle_second_below
import nuvio.composeapp.generated.resources.subtitle_second_default_colors
import nuvio.composeapp.generated.resources.subtitle_second_match_main
import nuvio.composeapp.generated.resources.subtitle_second_options
import nuvio.composeapp.generated.resources.subtitle_second_position
import nuvio.composeapp.generated.resources.subtitle_second_strip_sdh_note
import nuvio.composeapp.generated.resources.subtitle_second_top
import nuvio.composeapp.generated.resources.subtitle_second_top_only
import nuvio.composeapp.generated.resources.subtitle_second_learning
import nuvio.composeapp.generated.resources.subtitle_second_loading
import nuvio.composeapp.generated.resources.subtitle_second_matched
import nuvio.composeapp.generated.resources.subtitle_second_matching
import nuvio.composeapp.generated.resources.subtitle_second_not_matched
import nuvio.composeapp.generated.resources.subtitle_second_timing
import nuvio.composeapp.generated.resources.subtitle_second_unavailable
import nuvio.composeapp.generated.resources.subtitle_second_video_timing
import nuvio.composeapp.generated.resources.subtitle_slot_main
import nuvio.composeapp.generated.resources.subtitle_slot_second
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SubtitleModal(
    visible: Boolean,
    subtitleTracks: List<SubtitleTrack>,
    selectedSubtitleIndex: Int,
    addonSubtitles: List<AddonSubtitle>,
    selectedAddonSubtitleId: String?,
    isLoadingAddonSubtitles: Boolean,
    preferredSubtitleLanguage: String,
    secondaryPreferredSubtitleLanguage: String?,
    subtitleStyle: SubtitleStyleState,
    subtitleDelayMs: Int,
    selectedAddonSubtitle: AddonSubtitle?,
    subtitleAutoSyncState: SubtitleAutoSyncUiState,
    onBuiltInTrackSelected: (Int) -> Unit,
    onAddonSubtitleSelected: (AddonSubtitle) -> Unit,
    onAddonSubtitleLongPress: (AddonSubtitle) -> Unit,
    onStyleChanged: (SubtitleStyleState) -> Unit,
    onSubtitleDelayChanged: (Int) -> Unit,
    onSubtitleDelayReset: () -> Unit,
    onSyncByEarClick: () -> Unit,
    onAutoSyncCapture: () -> Unit,
    onAutoSyncCueSelected: (SubtitleSyncCue) -> Unit,
    onAutoSyncReload: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    supportsAssStyleCustomization: Boolean = false,
    secondSubtitle: SecondSubtitleUiState = SecondSubtitleUiState(),
    onSecondSubtitleSelected: (SecondSubtitle?) -> Unit = {},
    onSecondSubtitleOffsetChanged: (Int) -> Unit = {},
    onSecondSubtitleStyleChanged: (SubtitleStyleState) -> Unit = {},
) {
    var secondTabOpen by remember(visible) { mutableStateOf(false) }
    val isSecond = secondTabOpen && secondSubtitle.isAvailable
    val mainTracks = subtitleTracks
    val mainAddonSubtitles = addonSubtitles
    val mainAddonSubtitle = selectedAddonSubtitle ?: addonSubtitles.findSelectedAddon(selectedAddonSubtitleId)
    val secondOptionId = when (val second = secondSubtitle.selected) {
        is SecondSubtitle.Addon -> SubtitleSelectionOption.Addon(second.subtitle).id
        is SecondSubtitle.BuiltIn -> mainTracks.firstOrNull { it.id == second.trackId }
            ?.let { SubtitleSelectionOption.BuiltIn(it).id }
        null -> null
    }
    val subtitleTracks = remember(isSecond, mainTracks, secondSubtitle.tracks) {
        if (isSecond) secondSubtitle.tracks.map { it.copy(isSelected = false) } else mainTracks
    }
    val addonSubtitles = if (isSecond) secondSubtitle.addonSubtitles else mainAddonSubtitles
    val selectedSubtitleIndex = if (isSecond) {
        val trackId = (secondSubtitle.selected as? SecondSubtitle.BuiltIn)?.trackId
        subtitleTracks.firstOrNull { it.id == trackId }?.index ?: -1
    } else {
        selectedSubtitleIndex
    }
    val effectiveSelectedAddonSubtitle = if (isSecond) {
        (secondSubtitle.selected as? SecondSubtitle.Addon)?.subtitle
    } else {
        mainAddonSubtitle
    }
    val playbackLanguageKey = selectedSubtitleLanguageKey(
        subtitleTracks = subtitleTracks,
        selectedSubtitleIndex = selectedSubtitleIndex,
        selectedAddonSubtitle = effectiveSelectedAddonSubtitle,
    )
    val playbackOptionId = selectedSubtitleOptionId(
        subtitleTracks = subtitleTracks,
        selectedSubtitleIndex = selectedSubtitleIndex,
        selectedAddonSubtitle = effectiveSelectedAddonSubtitle,
    )
    val preferredLanguages = remember(preferredSubtitleLanguage, secondaryPreferredSubtitleLanguage) {
        preferredSubtitleTargets(preferredSubtitleLanguage, secondaryPreferredSubtitleLanguage)
    }
    val filtersToPreferredLanguages = !isSecond && subtitleStyle.showOnlyPreferredLanguages &&
        preferredLanguages.isNotEmpty()
    val subtitleStructureKey = subtitleTracksStructureKey(subtitleTracks)
    val addonStructureKey = addonSubtitlesStructureKey(addonSubtitles)
    val languageItems = remember(
        subtitleStructureKey,
        addonStructureKey,
        preferredLanguages,
        filtersToPreferredLanguages,
        playbackLanguageKey,
    ) {
        buildSubtitleLanguageItems(
            subtitleTracks = subtitleTracks,
            addonSubtitles = addonSubtitles,
            preferredLanguages = preferredLanguages,
            showOnlyPreferredLanguages = filtersToPreferredLanguages,
            selectedLanguageKey = playbackLanguageKey,
        )
    }
    var activeLanguageKey by remember(visible, isSecond) {
        mutableStateOf(
            playbackLanguageKey.takeIf { key -> languageItems.any { it.key == key } }
                ?: languageItems.firstOrNull { it.key != SubtitleOffLanguageKey }?.key
                ?: SubtitleOffLanguageKey,
        )
    }
    var pendingOptionId by remember(visible, isSecond) { mutableStateOf<String?>(playbackOptionId) }
    val options = remember(activeLanguageKey, subtitleStructureKey, addonStructureKey) {
        buildSubtitleSelectionOptions(activeLanguageKey, subtitleTracks, addonSubtitles)
    }
    val keyedOptions = remember(options) { options.withDuplicateSafeLazyKeys { it.id } }
    val selectedOptionId = pendingOptionId ?: playbackOptionId
    val languageListState = rememberLazyListState()
    val optionsListState = rememberLazyListState()
    val styleVisible = activeLanguageKey != SubtitleOffLanguageKey &&
        selectedOptionId != null && options.any { it.id == selectedOptionId }

    LaunchedEffect(visible, isSecond) {
        if (!visible) return@LaunchedEffect
        val languageIndex = languageItems.indexOfFirst { it.key == activeLanguageKey }
        if (languageIndex >= 0) {
            languageListState.scrollItemIntoViewIfNeeded(languageIndex)
        }
        val optionId = selectedOptionId ?: return@LaunchedEffect
        val optionIndex = options.indexOfFirst { it.id == optionId }
        if (optionIndex >= 0) {
            optionsListState.scrollItemIntoViewIfNeeded(optionIndex)
        }
    }

    LaunchedEffect(languageItems) {
        if (languageItems.none { it.key == activeLanguageKey }) {
            activeLanguageKey = playbackLanguageKey.takeIf { key -> languageItems.any { it.key == key } }
                ?: languageItems.firstOrNull { it.key != SubtitleOffLanguageKey }?.key
                ?: SubtitleOffLanguageKey
        }
    }

    LaunchedEffect(playbackLanguageKey, playbackOptionId) {
        if (playbackOptionId != null || playbackLanguageKey == SubtitleOffLanguageKey) {
            activeLanguageKey = playbackLanguageKey
            pendingOptionId = playbackOptionId
        }
    }

    PlayerOverlayScaffold(
        visible = visible,
        onDismiss = onDismiss,
        modifier = modifier,
        contentPadding = PaddingValues(start = 52.dp, end = 52.dp, top = 36.dp, bottom = 76.dp),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val railMaxHeight = (maxHeight - 72.dp).coerceAtLeast(120.dp)

            Column(
                modifier = Modifier.align(Alignment.TopStart),
                verticalArrangement = Arrangement.Top,
            ) {
                Row(
                    modifier = Modifier.padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(Res.string.compose_player_subtitles),
                        color = Color.White,
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    if (secondSubtitle.isAvailable) {
                        SubtitleSegments(
                            options = listOf(
                                false to Res.string.subtitle_slot_main,
                                true to Res.string.subtitle_slot_second,
                            ),
                            selected = isSecond,
                            onSelected = { secondTabOpen = it },
                        )
                    }
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    SubtitleRail(
                        title = stringResource(Res.string.compose_player_languages),
                        width = 200.dp,
                    ) {
                        LazyColumn(
                            state = languageListState,
                            modifier = Modifier.heightIn(max = railMaxHeight),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            contentPadding = PaddingValues(vertical = 8.dp),
                        ) {
                            items(languageItems, key = { it.key }) { item ->
                                SubtitleLanguageRow(
                                    item = item,
                                    selected = item.key == activeLanguageKey,
                                    onClick = {
                                        activeLanguageKey = item.key
                                        val availableOptions = buildSubtitleSelectionOptions(
                                            item.key,
                                            subtitleTracks,
                                            addonSubtitles,
                                        )
                                        pendingOptionId = playbackOptionId?.takeIf { id ->
                                            availableOptions.any { it.id == id }
                                        }
                                        if (item.key == SubtitleOffLanguageKey) {
                                            if (isSecond) onSecondSubtitleSelected(null) else onBuiltInTrackSelected(-1)
                                        }
                                    },
                                )
                            }
                        }
                    }

                    SubtitleRail(
                        title = stringResource(Res.string.compose_player_subtitles),
                        width = 300.dp,
                    ) {
                        when {
                            options.isEmpty() -> {
                                when (
                                    subtitleOptionsRailEmptyContent(
                                        selectedLanguageKey = activeLanguageKey,
                                        hasAvailableLanguages = languageItems.size > 1,
                                        isLoadingAddonSubtitles = isLoadingAddonSubtitles,
                                    )
                                ) {
                                    SubtitleOptionsRailEmptyContent.NONE -> {
                                        SubtitleRailEmptyState(
                                            text = stringResource(Res.string.compose_player_none),
                                        )
                                    }

                                    SubtitleOptionsRailEmptyContent.LOADING -> {
                                        PlayerModalLoading(modifier = Modifier.padding(vertical = 24.dp))
                                    }

                                    SubtitleOptionsRailEmptyContent.NO_SUBTITLES -> {
                                        SubtitleRailEmptyState(
                                            text = stringResource(Res.string.compose_player_no_subtitles_found),
                                        )
                                    }
                                }
                            }

                            else -> {
                                LazyColumn(
                                    state = optionsListState,
                                    modifier = Modifier.heightIn(max = railMaxHeight),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    contentPadding = PaddingValues(vertical = 8.dp),
                                ) {
                                    items(keyedOptions, key = { it.lazyKey }) { keyedOption ->
                                        val option = keyedOption.value
                                        SubtitleOptionRow(
                                            option = option,
                                            selected = option.id == selectedOptionId,
                                            slotNumber = when {
                                                secondOptionId == null -> null
                                                isSecond -> 2.takeIf { option.id == selectedOptionId }
                                                option.id == selectedOptionId -> 1
                                                option.id == secondOptionId -> 2
                                                else -> null
                                            },
                                            onLongClick = (option as? SubtitleSelectionOption.Addon)
                                                ?.takeIf { !isSecond && option.id == selectedOptionId }
                                                ?.let { addon -> { onAddonSubtitleLongPress(addon.subtitle) } },
                                            onClick = {
                                                pendingOptionId = option.id
                                                when (option) {
                                                    is SubtitleSelectionOption.BuiltIn -> {
                                                        if (isSecond) {
                                                            onSecondSubtitleSelected(SecondSubtitle.BuiltIn(option.track.id))
                                                        } else {
                                                            onBuiltInTrackSelected(option.track.index)
                                                        }
                                                    }

                                                    is SubtitleSelectionOption.Addon -> {
                                                        if (isSecond) {
                                                            onSecondSubtitleSelected(SecondSubtitle.Addon(option.subtitle))
                                                        } else {
                                                            onAddonSubtitleSelected(option.subtitle)
                                                        }
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isSecond && secondSubtitle.selected != null) {
                        SubtitleRail(
                            title = stringResource(Res.string.subtitle_second_options),
                            width = 280.dp,
                        ) {
                            Column(
                                modifier = Modifier
                                    .heightIn(max = railMaxHeight)
                                    .verticalScroll(rememberScrollState())
                                    .padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                SecondSubtitleStylePanel(
                                    style = secondSubtitle.style,
                                    canBeStacked = secondSubtitle.canBeStacked,
                                    onStyleChanged = onSecondSubtitleStyleChanged,
                                )
                                SecondSubtitleTimingPanel(secondSubtitle, onSecondSubtitleOffsetChanged)
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = styleVisible && !isSecond,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        SubtitleRail(
                            title = stringResource(Res.string.compose_player_style),
                            width = 280.dp,
                        ) {
                            Column(
                                modifier = Modifier
                                    .heightIn(max = railMaxHeight)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                SubtitleStylePanel(
                                    style = subtitleStyle,
                                    subtitleDelayMs = subtitleDelayMs,
                                    selectedAddonSubtitle = effectiveSelectedAddonSubtitle,
                                    subtitleAutoSyncState = subtitleAutoSyncState,
                                    isCompact = railMaxHeight < 420.dp,
                                    showHeader = false,
                                    supportsAssStyleCustomization = supportsAssStyleCustomization,
                                    onStyleChanged = onStyleChanged,
                                    onSubtitleDelayChanged = onSubtitleDelayChanged,
                                    onSubtitleDelayReset = onSubtitleDelayReset,
                                    onSyncByEarClick = onSyncByEarClick,
                                    onAutoSyncCapture = onAutoSyncCapture,
                                    onAutoSyncCueSelected = onAutoSyncCueSelected,
                                    onAutoSyncReload = onAutoSyncReload,
                                )
                            }
                        }
                    }
                }
            }

            AutoSyncStatusIndicator(
                subtitleUrl = effectiveSelectedAddonSubtitle?.url?.takeUnless { isSecond },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(y = 40.dp),
            )
        }
    }
}

@Composable
private fun SubtitleRail(
    title: String,
    width: Dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = MaterialTheme.nuvio

    Column(
        modifier = Modifier.width(width),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            color = tokens.colors.textMuted,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        content()
    }
}

@Composable
private fun SubtitleLanguageRow(
    item: SubtitleLanguageItem,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val label = when (item.key) {
        SubtitleOffLanguageKey -> stringResource(Res.string.compose_player_none)
        SubtitleUnknownLanguageKey -> stringResource(Res.string.subtitle_language_unknown)
        else -> languageLabelForCode(item.key)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) tokens.colors.accent else Color.Transparent)
            .clickableIncludingFlingStop(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f, fill = false),
            color = if (selected) tokens.colors.onAccent else Color.White,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (item.count > 0) {
            Text(
                text = item.count.toString(),
                modifier = Modifier
                    .padding(start = 6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (selected) Color.White.copy(alpha = 0.18f)
                        else tokens.colors.accent.copy(alpha = 0.85f),
                    )
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                color = tokens.colors.onAccent,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun SubtitleOptionRow(
    option: SubtitleSelectionOption,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    slotNumber: Int? = null,
) {
    val tokens = MaterialTheme.nuvio
    val sourceLabel: String
    val title: String
    val metadata: String?
    val formatBadge: SubtitleFormatBadge?

    when (option) {
        is SubtitleSelectionOption.BuiltIn -> {
            formatBadge = option.track.formatBadge
            sourceLabel = stringResource(Res.string.compose_player_built_in)
            title = localizedTrackDisplayName(
                option.track.label,
                option.track.language,
                option.track.index,
            )
            metadata = if (option.track.isForced) {
                stringResource(Res.string.settings_playback_option_forced)
            } else {
                null
            }
        }

        is SubtitleSelectionOption.Addon -> {
            formatBadge = option.subtitle.formatBadge
            sourceLabel = option.subtitle.addonName ?: stringResource(Res.string.addon_title)
            title = option.subtitle.title ?: languageLabelForCode(option.subtitle.language)
            metadata = (option.subtitle.label ?: option.subtitle.display).takeIf { it.isNotBlank() && it != title }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) tokens.colors.accent else Color.Transparent)
            .clickableIncludingFlingStop(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SubtitleSourceChip(
                    label = sourceLabel,
                    selected = selected,
                    modifier = Modifier.weight(1f, fill = false),
                )
                slotNumber?.let { SubtitleFormatChip(label = it.toString(), selected = selected) }
                (option as? SubtitleSelectionOption.Addon)?.let {
                    AutoSyncedChip(it.subtitle.url, selected) // AutoSync hook
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f, fill = false),
                    color = if (selected) tokens.colors.onAccent else Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                formatBadge?.let {
                    SubtitleFormatChip(label = it.label, selected = selected)
                }
            }
            metadata?.let {
                Text(
                    text = it,
                    color = if (selected) tokens.colors.onAccent.copy(alpha = 0.72f) else tokens.colors.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = tokens.colors.onAccent,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .size(20.dp),
            )
        }
    }
}

@Composable
private fun SubtitleSourceChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val shape = RoundedCornerShape(999.dp)

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                if (selected) tokens.colors.onAccent.copy(alpha = 0.14f)
                else Color.White.copy(alpha = 0.08f),
            )
            .then(
                if (selected) {
                    Modifier.border(1.dp, tokens.colors.onAccent.copy(alpha = 0.22f), shape)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            color = if (selected) tokens.colors.onAccent.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.78f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SubtitleFormatChip(
    label: String,
    selected: Boolean,
) {
    val tokens = MaterialTheme.nuvio

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (selected) tokens.colors.onAccent.copy(alpha = 0.14f)
                else Color.White.copy(alpha = 0.08f),
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            color = if (selected) tokens.colors.onAccent.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.78f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun SubtitleSegments(
    options: List<Pair<Boolean, StringResource>>,
    selected: Boolean,
    onSelected: (Boolean) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.08f))
            .padding(3.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Text(
                text = stringResource(label),
                modifier = Modifier
                    .clip(shape)
                    .background(if (isSelected) tokens.colors.accent else Color.Transparent)
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelected(value) })
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                color = if (isSelected) tokens.colors.onAccent else Color.White.copy(alpha = 0.78f),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SecondSubtitleStylePanel(
    style: SubtitleStyleState,
    canBeStacked: Boolean,
    onStyleChanged: (SubtitleStyleState) -> Unit,
) {
    SubtitleStyleSection(title = stringResource(Res.string.subtitle_second_position)) {
        SubtitleSegments(
            options = listOf(
                true to Res.string.subtitle_second_below,
                false to Res.string.subtitle_second_top,
            ),
            selected = style.secondStacked,
            onSelected = { onStyleChanged(style.copy(secondStacked = it)) },
        )
        if (style.secondStacked && !canBeStacked) {
            SubtitleHelperText(stringResource(Res.string.subtitle_second_top_only))
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(Res.string.settings_playback_subtitle_strip_sdh),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
            )
            SubtitleHelperText(stringResource(Res.string.subtitle_second_strip_sdh_note))
        }
        Switch(checked = style.stripSdh, onCheckedChange = { onStyleChanged(style.copy(stripSdh = it)) })
    }
    val shown = style.forSecondSubtitle()
    SubtitleColorControl(
        title = stringResource(Res.string.settings_playback_subtitle_text_color),
        color = shown.textColor,
        swatches = SecondSubtitleTextSwatches,
    ) { onStyleChanged(style.copy(secondTextColor = it)) }
    if (style.outlineEnabled) {
        SubtitleColorControl(
            title = stringResource(Res.string.compose_player_outline_color),
            color = shown.outlineColor,
        ) { onStyleChanged(style.copy(secondOutlineColor = it)) }
    }
    val followsMain = style.secondTextColor == null && style.secondOutlineColor == null
    SubtitleTextAction(
        label = stringResource(
            if (followsMain) Res.string.subtitle_second_default_colors else Res.string.subtitle_second_match_main,
        ),
        onClick = {
            onStyleChanged(
                style.copy(
                    secondTextColor = SecondSubtitleTextColor.takeIf { followsMain },
                    secondOutlineColor = SecondSubtitleOutlineColor.takeIf { followsMain },
                ),
            )
        },
    )
}

@Composable
private fun SecondSubtitleTimingPanel(state: SecondSubtitleUiState, onOffsetChanged: (Int) -> Unit) {
    val message = if (state.selected is SecondSubtitle.BuiltIn) {
        Res.string.subtitle_second_video_timing
    } else {
        when (state.status) {
            SecondSubtitleStatus.None, SecondSubtitleStatus.Loading -> Res.string.subtitle_second_loading
            SecondSubtitleStatus.Matching -> Res.string.subtitle_second_matching
            SecondSubtitleStatus.Matched -> Res.string.subtitle_second_matched
            SecondSubtitleStatus.Learning -> Res.string.subtitle_second_learning
            SecondSubtitleStatus.NotMatched -> Res.string.subtitle_second_not_matched
            SecondSubtitleStatus.Unavailable -> Res.string.subtitle_second_unavailable
        }
    }
    SubtitleStyleSection(title = stringResource(Res.string.subtitle_second_timing)) {
        SubtitleHelperText(stringResource(message))
        val canBeAdjusted = state.status == SecondSubtitleStatus.NotMatched || state.status == SecondSubtitleStatus.Learning
        if (state.selected is SecondSubtitle.Addon && canBeAdjusted) {
            SubtitleStyleStepper(
                value = formatSubtitleDelay(state.offsetMs),
                onDecrease = { onOffsetChanged(state.offsetMs - SUBTITLE_DELAY_STEP_MS) },
                onIncrease = { onOffsetChanged(state.offsetMs + SUBTITLE_DELAY_STEP_MS) },
            )
            SubtitleTextAction(
                label = stringResource(Res.string.compose_player_reset),
                onClick = { onOffsetChanged(0) },
            )
        }
    }
}

@Composable
private fun SubtitleRailEmptyState(text: String) {
    Text(
        text = text,
        color = MaterialTheme.nuvio.colors.textMuted,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 10.dp),
    )
}

private suspend fun LazyListState.scrollItemIntoViewIfNeeded(targetIndex: Int) {
    if (targetIndex < 0) return
    if (layoutInfo.visibleItemsInfo.any { it.index == targetIndex }) return
    scrollToItem(targetIndex)
}
