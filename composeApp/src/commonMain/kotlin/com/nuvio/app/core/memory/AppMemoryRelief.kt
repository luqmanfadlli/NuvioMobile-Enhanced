package com.nuvio.app.core.memory

import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.components.HomeHeroTrailerPlaybackController
import com.nuvio.app.features.livetv.LiveTvRepository

object AppMemoryRelief {
    private var platformRelease: (() -> Unit)? = null
    private var lastWarningRelief: TimeSource.Monotonic.ValueTimeMark? = null

    fun registerPlatformRelease(release: () -> Unit) {
        platformRelease = release
    }

    fun onMemoryWarning() {
        val last = lastWarningRelief
        if (last != null && last.elapsedNow() < WARNING_RELIEF_INTERVAL) return
        lastWarningRelief = TimeSource.Monotonic.markNow()
        AppMemoryDiagnostics.event("memory-warning-relief")
        MetaDetailsRepository.trimCachedMetadata()
        LiveTvRepository.releaseLoadedDataIfUnused()
        platformRelease?.invoke()
    }

    fun beforeSourceScraping() {
        AppMemoryDiagnostics.event("scrape-relief-before")
        HomeHeroTrailerPlaybackController.forceStop()
        MetaDetailsRepository.trimCachedMetadata()
        LiveTvRepository.releaseLoadedDataIfUnused()
        platformRelease?.invoke()
        AppMemoryDiagnostics.event("scrape-relief-after")
    }
}

private val WARNING_RELIEF_INTERVAL = 10.seconds
