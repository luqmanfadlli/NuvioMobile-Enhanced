package com.nuvio.app.features.cloud

import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamProxyHeaders
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

const val CLOUD_ADDON_ID = "nuvio-cloud"

object CloudStreamSource {
    private val lock = SynchronizedObject()
    private val targets = mutableMapOf<String, Pair<String, String>>()

    private var focusedContentId: String? = null

    fun isCloudStream(stream: StreamItem): Boolean = stream.addonId == CLOUD_ADDON_ID

    fun focus(contentId: String) {
        focusedContentId = contentId
    }

    fun isFocused(videoId: String, parentMetaId: String?): Boolean {
        val focused = focusedContentId ?: return false
        if (focused.equals(contentIdOf(videoId, parentMetaId), ignoreCase = true)) return true
        focusedContentId = null
        return false
    }

    private fun contentIdOf(videoId: String, parentMetaId: String?): String {
        val raw = parentMetaId ?: videoId
        val head = raw.substringBefore(':')
        return if (head.equals("tmdb", ignoreCase = true)) "tmdb:" + raw.split(':').getOrNull(1).orEmpty() else head
    }

    fun group(
        type: String,
        videoId: String,
        parentMetaId: String?,
        season: Int?,
        episode: Int?,
        label: String,
    ): AddonStreamGroup? {
        CloudLibraryRepository.ensureLoaded()
        val state = CloudLibraryRepository.uiState.value
        if (!state.isEnabled || state.items.isEmpty()) return null
        CloudMetadataRepository.request(state.items)
        val contentId = contentIdOf(videoId, parentMetaId)
        val isSeries = !type.equals("movie", ignoreCase = true)
        val streams = state.items.asSequence()
            .flatMap { it.cloudTitleFiles().asSequence() }
            .filter { titleFile ->
                val parsed = titleFile.parsed ?: return@filter false
                val meta = CloudMetadataRepository.metaFor(parsed) ?: return@filter false
                val sameTitle = meta.imdbId.equals(contentId, ignoreCase = true) || meta.contentId.equals(contentId, ignoreCase = true) ||
                    "tmdb:${meta.tmdbId}".equals(contentId, ignoreCase = true)
                if (!sameTitle) return@filter false
                if (!isSeries) return@filter true
                parsed.episode == episode && (parsed.season ?: 1) == (season ?: 1)
            }
            .map { titleFile -> titleFile.toStream(label) }
            .toList()
        if (streams.isEmpty()) return null
        return AddonStreamGroup(
            addonName = label,
            addonId = CLOUD_ADDON_ID,
            streams = streams,
            isLoading = false,
        )
    }

    private fun CloudTitleFile.toStream(label: String): StreamItem {
        val stream = StreamItem(
            name = "$label · ${item.providerName}",
            description = file.name,
            addonName = label,
            addonId = CLOUD_ADDON_ID,
            behaviorHints = StreamBehaviorHints(
                videoSize = file.sizeBytes,
                filename = file.name,
            ),
        )
        synchronized(lock) { targets[stream.key()] = item.stableKey to file.stableKey }
        return stream
    }

    suspend fun resolve(stream: StreamItem): StreamItem? {
        val (itemKey, fileKey) = synchronized(lock) { targets[stream.key()] } ?: return null
        val item = CloudLibraryRepository.uiState.value.items.firstOrNull { it.stableKey == itemKey } ?: return null
        val file = item.files.firstOrNull { it.stableKey == fileKey } ?: return null
        val resolved = CloudLibraryRepository.resolvePlayback(item, file) as? CloudLibraryPlaybackResult.Success ?: return null
        return stream.copy(
            url = resolved.url,
            behaviorHints = stream.behaviorHints.copy(
                proxyHeaders = resolved.headers.takeIf { it.isNotEmpty() }?.let { StreamProxyHeaders(request = it) },
            ),
        )
    }

    private fun StreamItem.key(): String = "$name|$description"
}
