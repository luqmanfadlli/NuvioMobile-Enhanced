package com.nuvio.app.features.cloud

import com.nuvio.app.features.debrid.DebridProvider
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridServiceCredential
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal class WebDavCloudLibraryProviderApi : CloudLibraryProviderApi {
    override val provider: DebridProvider = DebridProvider(
        id = "webdav",
        displayName = "WebDAV",
        shortName = "WebDAV",
        visibleInUi = false,
        capabilities = setOf(DebridProviderCapability.CloudLibrary),
    )

    override fun handles(providerId: String): Boolean = isWebDavProviderId(providerId)

    override suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>> =
        Result.failure(IllegalStateException("WebDAV needs its connection"))

    override suspend fun listItems(credential: DebridServiceCredential): Result<List<CloudLibraryItem>> {
        val connection = WebDavRepository.connection(credential.provider.id)
            ?: return Result.failure(IllegalStateException("WebDAV connection not found"))
        return runCatching { crawl(connection) }
    }

    override suspend fun resolvePlayback(
        apiKey: String,
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult {
        val connection = WebDavRepository.connection(item.providerId)
            ?: return CloudLibraryPlaybackResult.MissingCredentials
        val url = file.id?.takeIf { it.isNotBlank() } ?: return CloudLibraryPlaybackResult.NotPlayable
        return CloudLibraryPlaybackResult.Success(
            url = url,
            filename = file.name,
            videoSizeBytes = file.sizeBytes,
            headers = connection.authorizationHeader,
        )
    }

    private suspend fun crawl(connection: WebDavConnection): List<CloudLibraryItem> = coroutineScope {
        val permits = Semaphore(MaxConcurrentRequests)
        val items = mutableListOf<CloudLibraryItem>()
        val seenVideos = mutableSetOf<String>()
        var level = listOf(connection.url to 0)
        var requests = 0
        while (level.isNotEmpty() && requests < MaxRequests) {
            val batch = level.take(MaxRequests - requests)
            requests += batch.size
            val listed = batch.map { (folderUrl, depth) ->
                async {
                    permits.withPermit {
                        val entries = runCatching { WebDavClient.list(connection, folderUrl) }
                            .getOrElse { error -> if (depth == 0) throw error else emptyList() }
                        Triple(folderUrl, depth, entries)
                    }
                }
            }.awaitAll()
            val next = mutableListOf<Pair<String, Int>>()
            for ((folderUrl, depth, entries) in listed) {
                val videos = entries
                    .filter { !it.isCollection && it.isVideo() }
                    .filter { seenVideos.add(it.identity()) }
                if (depth == 0) {
                    videos.forEach { video -> items += singleFileItem(connection, video) }
                } else if (videos.isNotEmpty()) {
                    items += folderItem(connection, folderUrl, videos)
                }
                if (depth < MaxDepth) {
                    entries.filter { it.isCollection }.forEach { next += it.url to depth + 1 }
                }
            }
            level = next
        }
        items
    }

    private fun singleFileItem(connection: WebDavConnection, video: WebDavEntry): CloudLibraryItem =
        CloudLibraryItem(
            providerId = connection.providerId,
            providerName = connection.name,
            id = video.url.hashCode().toUInt().toString(36),
            type = CloudLibraryItemType.File,
            name = video.name,
            sizeBytes = video.sizeBytes,
            files = listOf(video.toFile()),
            addedAtEpochMs = video.addedAtEpochMs,
        )

    private fun folderItem(connection: WebDavConnection, folderUrl: String, videos: List<WebDavEntry>): CloudLibraryItem =
        CloudLibraryItem(
            providerId = connection.providerId,
            providerName = connection.name,
            id = folderUrl.trimEnd('/').hashCode().toUInt().toString(36),
            type = CloudLibraryItemType.File,
            name = WebDavClient.percentDecode(folderUrl.trimEnd('/').substringAfterLast('/'))
                .takeUnless { folderName -> videos.size == 1 && folderName.all(Char::isDigit) }
                ?: videos.first().name,
            sizeBytes = videos.mapNotNull { it.sizeBytes }.takeIf { it.isNotEmpty() }?.sum(),
            files = videos.sortedBy { it.name.lowercase() }.map { it.toFile() },
            addedAtEpochMs = videos.mapNotNull { it.addedAtEpochMs }.maxOrNull(),
        )

    private fun WebDavEntry.identity(): String = "${name.lowercase()}|${sizeBytes ?: url}"

    private fun WebDavEntry.toFile(): CloudLibraryFile =
        CloudLibraryFile(
            id = url,
            name = name,
            sizeBytes = sizeBytes,
            mimeType = contentType,
            playable = true,
        )

    private fun WebDavEntry.isVideo(): Boolean {
        if (contentType?.startsWith("video/", ignoreCase = true) == true) return true
        return name.substringAfterLast('.', "").lowercase() in VideoExtensions
    }

    private companion object {
        const val MaxDepth = 4
        const val MaxRequests = 400
        const val MaxConcurrentRequests = 6
        val VideoExtensions = setOf(
            "mkv", "mp4", "m4v", "avi", "mov", "wmv", "webm", "ts", "m2ts", "mts", "mpg", "mpeg", "flv", "ogv", "3gp",
        )
    }
}
