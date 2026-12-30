package com.nuvio.app.features.updater

import com.nuvio.app.core.build.AppFeaturePolicy
import platform.Foundation.NSUserDefaults

private const val IgnoredTagKey = "nuvio_updater_ignored_tag"
private const val UpdateChannelKey = "nuvio_updater_channel"
private const val WhatsNewCacheKey = "nuvio_whats_new_cache"

actual object AppUpdaterPlatform {
    actual val isSupported: Boolean = AppFeaturePolicy.inAppUpdaterEnabled
    actual val isDebugBuild: Boolean = false
    actual val packageExtension: String = "ipa"
    actual val installsFromShareSheet: Boolean = true

    private val defaults: NSUserDefaults
        get() = NSUserDefaults.standardUserDefaults

    private fun store(key: String, value: String?) {
        if (value == null) defaults.removeObjectForKey(key) else defaults.setObject(value, forKey = key)
    }

    actual fun getSupportedAbis(): List<String> = emptyList()

    actual fun getIgnoredTag(): String? = defaults.stringForKey(IgnoredTagKey)

    actual fun setIgnoredTag(tag: String?) = store(IgnoredTagKey, tag)

    actual fun getUpdateChannel(): String? = defaults.stringForKey(UpdateChannelKey)

    actual fun setUpdateChannel(channel: String) = store(UpdateChannelKey, channel)

    actual fun getWhatsNewCache(): String? = defaults.stringForKey(WhatsNewCacheKey)

    actual fun setWhatsNewCache(payload: String?) = store(WhatsNewCacheKey, payload)

    actual fun deleteDownloadedApk(path: String) = IosUpdateDownloads.delete(path)

    actual fun retainDownloadedUpdate(update: AppUpdate?): String? = IosUpdateDownloads.retain(update)

    actual suspend fun downloadApk(
        assetUrl: String,
        assetName: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Result<String> = IosUpdateDownloads.download(assetUrl, assetName, onProgress)

    actual fun canRequestPackageInstalls(): Boolean = true

    actual fun openUnknownSourcesSettings() = Unit

    actual fun installDownloadedApk(path: String): Result<Unit> = IosUpdateDownloads.share(path)
}
