package com.nuvio.app.core.ui

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import com.nuvio.app.core.memory.AppMemoryRelief
import com.nuvio.app.features.details.MetaDetailsRepository
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidReceiveMemoryWarningNotification
import platform.UIKit.UIDevice
import platform.UIKit.UIUserInterfaceIdiomPhone

/**
 * Coil's default memory cache on iOS is a share of the device's physical RAM (well over 1 GB on
 * 8 GB iPhones). Images alone kept the app at 1.1-1.4 GB, leaving too little headroom under the
 * ~2.3 GB jetsam limit for a 4K HDR/DV player. Cap it and give memory back on warnings.
 */
private const val IosImageMemoryCacheDuringPlaybackBytes = 64L * 1024 * 1024

private val isPhone: Boolean by lazy {
    UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPhone
}

private const val MegaByte = 1024L * 1024
private const val GigaByte = 1024L * MegaByte

private val imageMemoryCacheBytes: Long by lazy {
    val physicalMemory = NSProcessInfo.processInfo.physicalMemory.toLong()
    if (isPhone) {
        when {
            physicalMemory <= 4 * GigaByte -> 96 * MegaByte
            physicalMemory <= 6 * GigaByte -> 128 * MegaByte
            else -> 160 * MegaByte
        }
    } else {
        when {
            physicalMemory <= 4 * GigaByte -> 128 * MegaByte
            physicalMemory <= 8 * GigaByte -> 192 * MegaByte
            else -> 256 * MegaByte
        }
    }
}

private var memoryWarningObserverInstalled = false

private var configuredMemoryCache: MemoryCache? = null

internal fun imageMemoryCacheSizeBytes(): Long? = configuredMemoryCache?.size

internal actual fun ImageLoader.Builder.configurePlatformImageLoader(): ImageLoader.Builder {
    installMemoryWarningObserver()
    return memoryCache {
        MemoryCache.Builder()
            .maxSizeBytes(imageMemoryCacheBytes)
            .build()
            .also { configuredMemoryCache = it }
    }
}

internal actual val platformProvidesImageLoader: Boolean = false

private fun installMemoryWarningObserver() {
    if (memoryWarningObserverInstalled) return
    memoryWarningObserverInstalled = true
    AppMemoryRelief.registerPlatformRelease(::releaseImageAndKotlinMemory)
    NSNotificationCenter.defaultCenter.addObserverForName(
        name = UIApplicationDidReceiveMemoryWarningNotification,
        `object` = null,
        queue = NSOperationQueue.mainQueue,
    ) { _ ->
        AppMemoryRelief.onMemoryWarning()
    }
}

@OptIn(kotlin.native.runtime.NativeRuntimeApi::class)
private fun releaseImageAndKotlinMemory() {
    SingletonImageLoader.get(PlatformContext.INSTANCE).memoryCache?.clear()
    kotlin.native.runtime.GC.collect()
}

/**
 * Called when a player starts: decoded posters/backdrops are cheap to reload afterwards, and a
 * full Kotlin GC returns garbage the scheduler has not collected yet (the Kotlin heap, VM tag 246,
 * held 380-490 MB before playback in the memory logs).
 */
@OptIn(kotlin.native.runtime.NativeRuntimeApi::class)
fun trimImageMemoryForPlayback() {
    AppMemoryRelief.beforePlayback()
    val memoryCache = SingletonImageLoader.get(PlatformContext.INSTANCE).memoryCache
    if (isPhone) memoryCache?.clear() else memoryCache?.trimToSize(IosImageMemoryCacheDuringPlaybackBytes)
    suspendAnimatedImagesForPlayback()
    kotlin.native.runtime.GC.collect()
    if (isPhone) kotlin.native.runtime.GC.collect()
}

/** After a player is gone its Kotlin-side state (snapshots, track lists, bridges) is garbage. */
@OptIn(kotlin.native.runtime.NativeRuntimeApi::class)
fun collectAfterPlayback() {
    kotlin.native.runtime.GC.collect()
    platform.darwin.dispatch_after(
        platform.darwin.dispatch_time(platform.darwin.DISPATCH_TIME_NOW, 600_000_000L),
        platform.darwin.dispatch_get_main_queue(),
    ) {
        kotlin.native.runtime.GC.collect()
        resumeAnimatedImagesAfterPlayback()
    }
}
