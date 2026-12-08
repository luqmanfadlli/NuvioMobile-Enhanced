package com.nuvio.app.features.player.seekpreview

import platform.Foundation.NSProcessInfo
import platform.Foundation.lowPowerModeEnabled
import platform.Foundation.thermalState
import platform.UIKit.UIDevice
import platform.UIKit.UIDeviceBatteryState

// NSProcessInfoThermalState: 0 nominal, 1 fair, 2 serious, 3 critical.
internal actual fun seekPreviewThermalLevel(): Int = NSProcessInfo.processInfo.thermalState.value.toInt()

// Battery level is only reported once monitoring is switched on (it stays on; it costs nothing).
private val batteryMonitoring: Boolean by lazy {
    UIDevice.currentDevice.batteryMonitoringEnabled = true
    true
}

internal actual fun seekPreviewBatteryLow(): Boolean {
    if (!batteryMonitoring) return false
    val device = UIDevice.currentDevice
    val level = device.batteryLevel // 0.0-1.0, or -1 when unknown
    if (level < 0f) return false
    val state = device.batteryState
    val charging = state == UIDeviceBatteryState.UIDeviceBatteryStateCharging ||
        state == UIDeviceBatteryState.UIDeviceBatteryStateFull
    return level < 0.2f && !charging
}

internal actual fun seekPreviewLowPowerMode(): Boolean = NSProcessInfo.processInfo.lowPowerModeEnabled
