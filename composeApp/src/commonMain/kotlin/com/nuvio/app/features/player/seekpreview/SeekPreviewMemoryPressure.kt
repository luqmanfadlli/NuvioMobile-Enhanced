package com.nuvio.app.features.player.seekpreview

import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

internal object SeekPreviewMemoryPressure {
    private val PauseAfterWarning = 60.seconds

    @Volatile
    private var lastWarning: TimeSource.Monotonic.ValueTimeMark? = null

    fun onMemoryWarning() {
        lastWarning = TimeSource.Monotonic.markNow()
    }

    fun isActive(): Boolean = lastWarning?.let { it.elapsedNow() < PauseAfterWarning } == true
}
