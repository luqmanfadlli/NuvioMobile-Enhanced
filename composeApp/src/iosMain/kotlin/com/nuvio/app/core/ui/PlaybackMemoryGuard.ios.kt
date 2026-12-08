package com.nuvio.app.core.ui

import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.livetv.LiveTvRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.playback_low_memory_high_resolution
import nuvio.composeapp.generated.resources.playback_low_memory_high_resolution_critical
import org.jetbrains.compose.resources.getString

object PlaybackMemoryGuard {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @OptIn(kotlin.native.runtime.NativeRuntimeApi::class)
    fun onLowMemoryHighResolutionPlayback(availableMb: Int) {
        InAppLogger.warn("Player/Memory", "High-resolution playback with only ${availableMb} MB available")
        MetaDetailsRepository.trimCachedMetadata()
        LiveTvRepository.releaseLoadedDataIfUnused()
        SingletonImageLoader.get(PlatformContext.INSTANCE).memoryCache?.clear()
        kotlin.native.runtime.GC.collect()
        scope.launch {
            runCatching { getString(Res.string.playback_low_memory_high_resolution) }
                .getOrNull()
                ?.let { NuvioToastController.show(it, durationMillis = 4000L) }
        }
    }

    fun onHighResolutionPlaybackCritical() {
        InAppLogger.warn("Player/Memory", "High-resolution playback continues with critically low memory")
        scope.launch {
            runCatching { getString(Res.string.playback_low_memory_high_resolution_critical) }
                .getOrNull()
                ?.let { NuvioToastController.show(it, durationMillis = 6000L) }
        }
    }
}
