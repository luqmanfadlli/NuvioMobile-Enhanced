package com.nuvio.app.features.player.seekpreview

import com.nuvio.app.core.logging.InAppLogger
import platform.Foundation.NSProcessInfo
import platform.Network.nw_interface_type_cellular
import platform.Network.nw_interface_type_wifi
import platform.Network.nw_interface_type_wired
import platform.Network.nw_path_get_status
import platform.Network.nw_path_is_constrained
import platform.Network.nw_path_is_expensive
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_status_satisfied
import platform.Network.nw_path_uses_interface_type
import platform.darwin.dispatch_get_main_queue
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

internal actual fun seekPreviewOnWifiOrCable(): Boolean = SeekPreviewNetwork.onWifiOrCable

private object SeekPreviewNetwork {
    // Not Wi-Fi until the monitor's first update, which arrives right after it starts.
    var onWifiOrCable = false
        private set
    private var lastNote: String? = null

    private val monitor = nw_path_monitor_create().also { monitor ->
        nw_path_monitor_set_update_handler(monitor) { path ->
            val connected = nw_path_get_status(path) == nw_path_status_satisfied
            val wifi = nw_path_uses_interface_type(path, nw_interface_type_wifi)
            val wired = nw_path_uses_interface_type(path, nw_interface_type_wired)
            val cellular = nw_path_uses_interface_type(path, nw_interface_type_cellular)
            val expensive = nw_path_is_expensive(path)
            val lowData = nw_path_is_constrained(path)
            onWifiOrCable = connected && !lowData && (wifi || wired || !expensive)
            val note = "network: ${if (connected) "connected" else "not connected"}, Wi-Fi ${yes(wifi)}, " +
                "cable ${yes(wired)}, mobile ${yes(cellular)}, expensive ${yes(expensive)}, " +
                "Low Data Mode ${yes(lowData)} -> ${if (onWifiOrCable) "Wi-Fi" else "mobile data"}"
            if (note != lastNote) {
                lastNote = note
                InAppLogger.info("Player/SeekPreview/Full", note)
            }
        }
        nw_path_monitor_set_queue(monitor, dispatch_get_main_queue())
        nw_path_monitor_start(monitor)
    }

    private fun yes(value: Boolean) = if (value) "yes" else "no"

    init {
        monitor // started on first use
    }
}
