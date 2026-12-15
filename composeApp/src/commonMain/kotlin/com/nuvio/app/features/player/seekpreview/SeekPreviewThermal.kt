package com.nuvio.app.features.player.seekpreview

/**
 * How warm the phone is, for pacing the seek-bar pictures.
 * 0 normal, 1 warm ("fair"), 2 hot ("serious"), 3 very hot ("critical").
 */
internal expect fun seekPreviewThermalLevel(): Int

internal fun thermalName(level: Int): String = when (level) {
    0 -> "normal"
    1 -> "warm"
    2 -> "hot"
    3 -> "very hot"
    else -> "unknown"
}

/** True when the battery is below 20% and not charging (the background pictures pause). */
internal expect fun seekPreviewBatteryLow(): Boolean

/** True when Low Power Mode is on (the background pictures pause). */
internal expect fun seekPreviewLowPowerMode(): Boolean

/**
 * True on Wi-Fi or a cable connection (Low Data Mode counts as mobile data). Unlike the downloads
 * check, a Wi-Fi network that iOS marks "expensive" still counts: iOS does that on some ordinary home
 * broadband lines, and the background pictures would then never run there.
 */
internal expect fun seekPreviewOnWifiOrCable(): Boolean
