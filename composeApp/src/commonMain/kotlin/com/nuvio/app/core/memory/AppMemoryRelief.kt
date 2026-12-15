package com.nuvio.app.core.memory

import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.components.HomeHeroTrailerPlaybackController
import com.nuvio.app.features.player.seekpreview.SeekPreviewMemoryPressure
import com.nuvio.app.features.streams.StreamSearchSessions
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

object AppMemoryRelief {
    private var platformRelease: (() -> Unit)? = null
    private var lastWarningRelief: TimeSource.Monotonic.ValueTimeMark? = null

    fun registerPlatformRelease(release: () -> Unit) {
        platformRelease = release
    }

    fun onMemoryWarning() {
        SeekPreviewMemoryPressure.onMemoryWarning()
        val last = lastWarningRelief
        if (last != null && last.elapsedNow() < WARNING_RELIEF_INTERVAL) return
        lastWarningRelief = TimeSource.Monotonic.markNow()
        MetaDetailsRepository.trimCachedMetadata()
        StreamSearchSessions.releaseIdleSessions()
        platformRelease?.invoke()
    }

    fun beforePlayback() {
        MetaDetailsRepository.trimCachedMetadata()
        StreamSearchSessions.releaseIdleSessions()
    }

    fun beforeSourceScraping() {
        HomeHeroTrailerPlaybackController.forceStop()
        MetaDetailsRepository.trimCachedMetadata()
        platformRelease?.invoke()
    }
}

private val WARNING_RELIEF_INTERVAL = 10.seconds
