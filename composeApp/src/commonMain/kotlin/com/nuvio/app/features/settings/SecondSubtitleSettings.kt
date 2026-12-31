package com.nuvio.app.features.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.player.SecondSubtitleOutlineColor
import com.nuvio.app.features.player.SecondSubtitleTextColor
import com.nuvio.app.features.player.SecondSubtitleTextSwatches
import com.nuvio.app.features.player.StyledSubtitleText
import com.nuvio.app.features.player.SubtitleColorSwatches
import com.nuvio.app.features.player.SubtitleStyleState
import com.nuvio.app.features.player.forSecondSubtitle
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private enum class SecondSubtitleColorTarget { Text, Outline }

@Composable
internal fun SecondSubtitleSettings(
    style: SubtitleStyleState,
    isTablet: Boolean,
    enabled: Boolean,
    onStyleChanged: (SubtitleStyleState) -> Unit,
) {
    var colorTarget by remember { mutableStateOf<SecondSubtitleColorTarget?>(null) }
    val secondStyle = style.forSecondSubtitle()
    val followsMain = style.secondTextColor == null && style.secondOutlineColor == null
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.fillMaxWidth().background(
                Brush.linearGradient(listOf(Color(0xFF182A35), Color(0xFF53646B), Color(0xFF1C2934))),
                RoundedCornerShape(16.dp),
            ).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(Res.string.subtitle_preview),
                color = Color.White.copy(alpha = 0.7f),
                style = MaterialTheme.typography.labelMedium,
            )
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(if (style.secondStacked) 0.dp else 28.dp),
            ) {
                val main = stringResource(Res.string.subtitle_preview_text) to style
                val second = stringResource(Res.string.subtitle_second_preview_text) to secondStyle
                (if (style.secondStacked) listOf(main, second) else listOf(second, main)).forEach { (text, textStyle) ->
                    StyledSubtitleText(text, textStyle)
                }
            }
        }
        Text(
            stringResource(Res.string.subtitle_second_settings_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingsGroup(isTablet) {
            SettingsSwitchRow(
                title = stringResource(Res.string.subtitle_second_stacked),
                description = stringResource(Res.string.subtitle_second_stacked_description),
                checked = style.secondStacked,
                enabled = enabled,
                isTablet = isTablet,
                onCheckedChange = { onStyleChanged(style.copy(secondStacked = it)) },
            )
            SettingsGroupDivider(isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.subtitle_second_match_main),
                checked = followsMain,
                enabled = enabled,
                isTablet = isTablet,
                onCheckedChange = { follows ->
                    onStyleChanged(
                        style.copy(
                            secondTextColor = SecondSubtitleTextColor.takeUnless { follows },
                            secondOutlineColor = SecondSubtitleOutlineColor.takeUnless { follows },
                        ),
                    )
                },
            )
            if (!followsMain) {
                SettingsGroupDivider(isTablet)
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_playback_subtitle_text_color),
                    description = subtitleColorLabel(secondStyle.textColor.copy(alpha = 1f)),
                    enabled = enabled,
                    isTablet = isTablet,
                    onClick = { colorTarget = SecondSubtitleColorTarget.Text },
                )
                if (style.outlineEnabled) {
                    SettingsGroupDivider(isTablet)
                    SettingsNavigationRow(
                        title = stringResource(Res.string.settings_playback_subtitle_outline_color),
                        description = subtitleColorLabel(secondStyle.outlineColor),
                        enabled = enabled,
                        isTablet = isTablet,
                        onClick = { colorTarget = SecondSubtitleColorTarget.Outline },
                    )
                }
            }
        }
    }
    colorTarget?.let { target ->
        val isText = target == SecondSubtitleColorTarget.Text
        SubtitleColorDialog(
            title = stringResource(
                if (isText) {
                    Res.string.settings_playback_subtitle_text_color
                } else {
                    Res.string.settings_playback_subtitle_outline_color
                },
            ),
            colors = if (isText) SecondSubtitleTextSwatches else SubtitleColorSwatches,
            selectedColor = (if (isText) secondStyle.textColor else secondStyle.outlineColor).copy(alpha = 1f),
            onColorSelected = {
                onStyleChanged(if (isText) style.copy(secondTextColor = it) else style.copy(secondOutlineColor = it))
                colorTarget = null
            },
            onDismiss = { colorTarget = null },
        )
    }
}
