package com.nuvio.app.features.player

internal object PlayerNightMode {
    const val MPV_FILTER_LABEL = "@nuvio_night"

    fun mpvFilter(level: NightMode): String {
        val makeup = when (level) {
            NightMode.OFF -> "1"
            NightMode.LIGHT -> "2.0"
            NightMode.MEDIUM -> "3.16"
            NightMode.STRONG -> "5.62"
        }
        return "$MPV_FILTER_LABEL:lavfi=[" +
            "aresample=ochl=stereo:clev=1.0:slev=0.707," +
            "acompressor=threshold=0.063:ratio=6:attack=5:release=300:makeup=$makeup:detection=rms," +
            "alimiter=limit=0.94:attack=1:release=150:level=0" +
            "]"
    }
}

internal val PlayerSettingsUiState.nightModeActive: Boolean
    get() = nightModeButtonEnabled && nightModeEnabled

internal val PlayerSettingsUiState.nightModeStrength: NightMode
    get() = nightMode.takeUnless { it == NightMode.OFF } ?: NightMode.MEDIUM

internal val PlayerSettingsUiState.effectiveNightMode: NightMode
    get() = if (nightModeActive) nightModeStrength else NightMode.OFF
