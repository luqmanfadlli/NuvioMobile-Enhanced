package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

@Composable
internal fun PlayerScreenRuntime.BindNightModeEffects() {
    val nightMode = playerSettingsUiState.nightMode
    LaunchedEffect(playerController, nightMode) {
        playerController?.setNightMode(nightMode)
    }
}

internal fun PlayerScreenRuntime.setNightMode(mode: NightMode) {
    PlayerSettingsRepository.setNightMode(mode)
    playerController?.setNightMode(mode)
}
