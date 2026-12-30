package com.nuvio.app.features.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.ui.glass.ambientLiquidGlass
import com.nuvio.app.core.ui.nuvio
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_sleep_timer
import nuvio.composeapp.generated.resources.player_sleep_timer_end_of_episode
import nuvio.composeapp.generated.resources.player_sleep_timer_minutes
import nuvio.composeapp.generated.resources.player_sleep_timer_minutes_left
import nuvio.composeapp.generated.resources.player_sleep_timer_off
import org.jetbrains.compose.resources.stringResource

internal val PlayerSleepTimerMinuteOptions: List<Int> = listOf(15, 30, 45, 60, 90)

internal sealed interface PlayerSleepTimer {
    data class After(val minutes: Int) : PlayerSleepTimer
    data object EndOfEpisode : PlayerSleepTimer
}

internal data class PlayerSleepTimerControl(
    val timer: PlayerSleepTimer?,
    val minutesLeft: Int?,
    val pickerVisible: Boolean,
    val endOfEpisodeAvailable: Boolean,
    val onClick: () -> Unit,
    val onSelected: (PlayerSleepTimer?) -> Unit,
    val onDismiss: () -> Unit,
)

internal fun remainingSleepTimerMinutes(remaining: Duration): Int =
    ((remaining.inWholeMilliseconds.coerceAtLeast(0L) + 59_999L) / 60_000L).toInt()

internal fun sleepTimerAfterEpisodeSwitch(
    timer: PlayerSleepTimer?,
    previousEpisodeFinished: Boolean,
): PlayerSleepTimer? = timer.takeUnless { it == PlayerSleepTimer.EndOfEpisode && previousEpisodeFinished }

internal fun PlayerScreenRuntime.setSleepTimer(timer: PlayerSleepTimer?) {
    sleepTimerJob?.cancel()
    sleepTimerJob = null
    sleepTimer = timer
    sleepTimerMinutesLeft = null
    InAppLogger.info("Player/SleepTimer", "set timer=${timer ?: "off"}")
    when (timer) {
        null -> Unit
        PlayerSleepTimer.EndOfEpisode -> if (nextEpisodeAutoPlayAutomatic) cancelNextEpisodeAutoPlay()
        is PlayerSleepTimer.After -> {
            val deadline = TimeSource.Monotonic.markNow() + timer.minutes.minutes
            sleepTimerMinutesLeft = timer.minutes
            sleepTimerJob = scope.launch {
                while (true) {
                    val remaining = -deadline.elapsedNow()
                    if (remaining <= Duration.ZERO) break
                    sleepTimerMinutesLeft = remainingSleepTimerMinutes(remaining)
                    delay(minOf(remaining, 1.seconds))
                }
                sleepTimerJob = null
                onSleepTimerElapsed()
            }
        }
    }
}

private fun PlayerScreenRuntime.onSleepTimerElapsed() {
    InAppLogger.info("Player/SleepTimer", "elapsed, pausing playback")
    sleepTimer = null
    sleepTimerMinutesLeft = null
    cancelNextEpisodeAutoPlay()
    setPlaybackPlaying(false)
    flushWatchProgress()
}

internal fun PlayerScreenRuntime.onSleepTimerEpisodeSwitch() {
    showSleepTimerPanel = false
    val next = sleepTimerAfterEpisodeSwitch(
        timer = sleepTimer,
        previousEpisodeFinished = showNextEpisodeCard || playbackSnapshot.isEnded,
    )
    if (next != sleepTimer) setSleepTimer(next)
}

internal fun PlayerScreenRuntime.sleepTimerControl(): PlayerSleepTimerControl = PlayerSleepTimerControl(
    timer = sleepTimer,
    minutesLeft = sleepTimerMinutesLeft,
    pickerVisible = showSleepTimerPanel,
    endOfEpisodeAvailable = isSeries,
    onClick = {
        showSleepTimerPanel = !showSleepTimerPanel
        controlsActivityTick += 1
    },
    onSelected = { timer ->
        setSleepTimer(timer)
        showSleepTimerPanel = false
        controlsActivityTick += 1
    },
    onDismiss = {
        showSleepTimerPanel = false
        controlsActivityTick += 1
    },
)

@Composable
internal fun sleepTimerLabel(control: PlayerSleepTimerControl): String = when (control.timer) {
    null -> stringResource(Res.string.player_sleep_timer)
    PlayerSleepTimer.EndOfEpisode -> stringResource(Res.string.player_sleep_timer_end_of_episode)
    is PlayerSleepTimer.After ->
        stringResource(Res.string.player_sleep_timer_minutes_left, control.minutesLeft ?: control.timer.minutes)
}

@Composable
internal fun sleepTimerTint(control: PlayerSleepTimerControl): Color =
    if (control.timer != null) MaterialTheme.nuvio.colors.accent else Color.White

@Composable
internal fun PlayerSleepTimerPopup(control: PlayerSleepTimerControl) {
    if (!control.pickerVisible) return
    val gapPx = with(LocalDensity.current) { 8.dp.roundToPx() }
    val positionProvider = remember(gapPx) { AboveAnchorPositionProvider(gapPx) }
    val shape = RoundedCornerShape(14.dp)

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = control.onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier = Modifier
                .width(172.dp)
                .clip(shape)
                .ambientLiquidGlass(
                    shape = shape,
                    tint = Color.Black.copy(alpha = 0.45f),
                    fallback = Color.Black.copy(alpha = 0.6f),
                    blurRadius = 16.dp,
                    refractionHeight = 10.dp,
                    refractionAmount = 18.dp,
                )
                .verticalScroll(rememberScrollState())
                .padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (control.timer is PlayerSleepTimer.After) {
                    sleepTimerLabel(control)
                } else {
                    stringResource(Res.string.player_sleep_timer)
                },
                color = Color.White.copy(alpha = 0.7f),
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            )
            SleepTimerOption(
                label = stringResource(Res.string.player_sleep_timer_off),
                selected = control.timer == null,
                onClick = { control.onSelected(null) },
            )
            PlayerSleepTimerMinuteOptions.forEach { minutes ->
                val option = PlayerSleepTimer.After(minutes)
                SleepTimerOption(
                    label = stringResource(Res.string.player_sleep_timer_minutes, minutes),
                    selected = control.timer == option,
                    onClick = { control.onSelected(option) },
                )
            }
            if (control.endOfEpisodeAvailable) {
                SleepTimerOption(
                    label = stringResource(Res.string.player_sleep_timer_end_of_episode),
                    selected = control.timer == PlayerSleepTimer.EndOfEpisode,
                    onClick = { control.onSelected(PlayerSleepTimer.EndOfEpisode) },
                )
            }
        }
    }
}

@Composable
private fun SleepTimerOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (selected) MaterialTheme.nuvio.colors.accent else Color.White,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Color.White.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
    )
}
