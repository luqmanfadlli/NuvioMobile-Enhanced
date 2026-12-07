package com.nuvio.app.core.memory

import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.components.HomeHeroTrailerPlaybackController
import com.nuvio.app.features.livetv.LiveTvRepository

object AppMemoryRelief {
    private var platformRelease: (() -> Unit)? = null

    fun registerPlatformRelease(release: () -> Unit) {
        platformRelease = release
    }

    fun onMemoryWarning() {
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
