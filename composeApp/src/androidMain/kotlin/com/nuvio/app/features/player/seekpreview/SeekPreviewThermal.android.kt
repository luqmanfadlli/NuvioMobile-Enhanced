package com.nuvio.app.features.player.seekpreview

// Seek-bar whole-movie pictures are iOS-only for now; Android never runs them.
internal actual fun seekPreviewThermalLevel(): Int = 0

internal actual fun seekPreviewBatteryLow(): Boolean = false

internal actual fun seekPreviewLowPowerMode(): Boolean = false

internal actual fun seekPreviewOnWifiOrCable(): Boolean =
    com.nuvio.app.features.downloads.DownloadNetworkGuard.isOnWifi()
