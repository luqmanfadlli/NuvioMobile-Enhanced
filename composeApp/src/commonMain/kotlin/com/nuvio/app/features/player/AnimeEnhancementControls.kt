package com.nuvio.app.features.player

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.player_anime4k_badge_sharpen
import nuvio.composeapp.generated.resources.player_anime4k_badge_upscale
import nuvio.composeapp.generated.resources.player_anime4k_status_active
import nuvio.composeapp.generated.resources.player_anime4k_status_inactive
import nuvio.composeapp.generated.resources.player_anime4k_status_off
import nuvio.composeapp.generated.resources.player_anime4k_title
import nuvio.composeapp.generated.resources.player_anime_mode_a_desc
import nuvio.composeapp.generated.resources.player_anime_mode_aa_desc
import nuvio.composeapp.generated.resources.player_anime_mode_b_desc
import nuvio.composeapp.generated.resources.player_anime_mode_bb_desc
import nuvio.composeapp.generated.resources.player_anime_mode_c_desc
import nuvio.composeapp.generated.resources.player_anime_mode_ca_desc
import nuvio.composeapp.generated.resources.player_anime_mode_title
import nuvio.composeapp.generated.resources.player_anime_sharpen_mode_balanced
import nuvio.composeapp.generated.resources.player_anime_sharpen_mode_balanced_desc
import nuvio.composeapp.generated.resources.player_anime_sharpen_mode_desc
import nuvio.composeapp.generated.resources.player_anime_sharpen_mode_performance
import nuvio.composeapp.generated.resources.player_anime_sharpen_mode_performance_desc
import nuvio.composeapp.generated.resources.player_anime_sharpen_mode_quality
import nuvio.composeapp.generated.resources.player_anime_sharpen_mode_quality_desc
import nuvio.composeapp.generated.resources.player_anime_sharpen_mode_title
import nuvio.composeapp.generated.resources.settings_playback_anime_line_sharpen
import nuvio.composeapp.generated.resources.settings_playback_anime_line_sharpen_description
import nuvio.composeapp.generated.resources.settings_playback_anime_upscale
import nuvio.composeapp.generated.resources.settings_playback_anime_upscale_description
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min

@Composable
internal fun animeEnhancementSummary(status: AnimeEnhancementStatus): String {
    val parts = buildList {
        val mode = status.modeLabel?.takeIf { it.isNotBlank() }
        if (mode != null) add(mode)
        if (status.upscale) {
            add(
                stringResource(
                    Res.string.player_anime4k_badge_upscale,
                    min(status.sourceWidth, status.sourceHeight),
                    min(status.outputWidth, status.outputHeight),
                ),
            )
        }
        if (status.lineSharpen) add(stringResource(Res.string.player_anime4k_badge_sharpen))
    }
    return parts.joinToString(" • ")
}

@Composable
internal fun AnimeEnhancementBadge(
    status: AnimeEnhancementStatus?,
    modifier: Modifier = Modifier,
) {
    if (status == null) return
    val summary = animeEnhancementSummary(status)
    val badgeText = if (status.modeLabel.isNullOrBlank()) {
        "${stringResource(Res.string.player_anime4k_title)} • $summary"
    } else {
        summary
    }
    Text(
        text = badgeText,
        color = Color.White.copy(alpha = 0.92f),
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

internal fun animeModeDescriptionRes(mode: Int): StringResource = when (mode) {
    AnimeModeB -> Res.string.player_anime_mode_b_desc
    AnimeModeC -> Res.string.player_anime_mode_c_desc
    AnimeModeAA -> Res.string.player_anime_mode_aa_desc
    AnimeModeBB -> Res.string.player_anime_mode_bb_desc
    AnimeModeCA -> Res.string.player_anime_mode_ca_desc
    else -> Res.string.player_anime_mode_a_desc
}

internal fun animeTierDescriptionRes(tier: Int): StringResource = when (tier) {
    AnimeSharpenModePerformance -> Res.string.player_anime_sharpen_mode_performance_desc
    AnimeSharpenModeQuality -> Res.string.player_anime_sharpen_mode_quality_desc
    else -> Res.string.player_anime_sharpen_mode_balanced_desc
}

@Composable
internal fun AnimeModeAndTierSelector(
    selectedMode: Int,
    selectedTier: Int,
    showModes: Boolean,
    enabled: Boolean = true,
    onModeSelected: (Int) -> Unit = PlayerSettingsRepository::setAndroidAnimeMode,
    onTierSelected: (Int) -> Unit = PlayerSettingsRepository::setAndroidAnimeSharpenMode,
    modifier: Modifier = Modifier,
) {
    val modes = availableAnimeModes(selectedTier)
    val runningMode = if (showModes) effectiveAnimeMode(selectedMode, selectedTier) else null
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (runningMode != null) {
            Text(
                text = stringResource(Res.string.player_anime_mode_title),
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                modes.forEach { mode ->
                    FilterChip(
                        selected = runningMode == mode,
                        enabled = enabled,
                        onClick = { onModeSelected(mode) },
                        label = { Text(AnimeModeNames[mode]) },
                    )
                }
            }
            Text(
                text = stringResource(animeModeDescriptionRes(runningMode)),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        RoundedCornerShape(8.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )

            Spacer(Modifier.height(2.dp))
        }

        Text(
            text = stringResource(Res.string.player_anime_sharpen_mode_title),
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
        )
        Text(
            text = stringResource(Res.string.player_anime_sharpen_mode_desc),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(
                AnimeSharpenModePerformance to Res.string.player_anime_sharpen_mode_performance,
                AnimeSharpenModeBalanced to Res.string.player_anime_sharpen_mode_balanced,
                AnimeSharpenModeQuality to Res.string.player_anime_sharpen_mode_quality,
            ).forEach { (tier, label) ->
                FilterChip(
                    selected = selectedTier == tier,
                    enabled = enabled,
                    onClick = { onTierSelected(tier) },
                    label = { Text(stringResource(label)) },
                )
            }
        }
        Text(
            text = stringResource(animeTierDescriptionRes(selectedTier)),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            lineHeight = 17.sp,
        )
    }
}

@Composable
internal fun AnimeEnhancementPanel(
    visible: Boolean,
    settings: PlayerSettingsUiState,
    status: AnimeEnhancementStatus?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlayerSidePanel(
        visible = visible,
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
        ) {
            PlayerPanelHeader(
                title = stringResource(Res.string.player_anime4k_title),
            ) {
                PlayerDialogButton(
                    label = stringResource(Res.string.action_close),
                    onClick = onDismiss,
                )
            }

            Spacer(Modifier.height(8.dp))

            val enabled = settings.androidAnimeUpscaleEnabled || settings.androidAnimeLineSharpenEnabled
            Text(
                text = when {
                    status != null -> stringResource(Res.string.player_anime4k_status_active, animeEnhancementSummary(status))
                    enabled -> stringResource(Res.string.player_anime4k_status_inactive)
                    else -> stringResource(Res.string.player_anime4k_status_off)
                },
                color = if (status != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
            )

            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AnimeEnhancementToggleRow(
                    title = stringResource(Res.string.settings_playback_anime_upscale),
                    description = stringResource(Res.string.settings_playback_anime_upscale_description),
                    checked = settings.androidAnimeUpscaleEnabled,
                    onCheckedChange = PlayerSettingsRepository::setAndroidAnimeUpscaleEnabled,
                )
                AnimeEnhancementToggleRow(
                    title = stringResource(Res.string.settings_playback_anime_line_sharpen),
                    description = stringResource(Res.string.settings_playback_anime_line_sharpen_description),
                    checked = settings.androidAnimeLineSharpenEnabled,
                    onCheckedChange = PlayerSettingsRepository::setAndroidAnimeLineSharpenEnabled,
                )
                if (enabled) {
                    AnimeModeAndTierSelector(
                        selectedMode = settings.androidAnimeMode,
                        selectedTier = settings.androidAnimeSharpenMode,
                        showModes = settings.androidAnimeLineSharpenEnabled,
                    )
                }
            }
        }
    }
}

@Composable
private fun AnimeEnhancementToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
            Text(text = description, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
