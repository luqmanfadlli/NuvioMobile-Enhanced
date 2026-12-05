package com.nuvio.app.features.streams

import com.nuvio.app.features.debrid.DebridStreamFacts
import com.nuvio.app.features.debrid.DebridStreamMetadata
import com.nuvio.app.features.debrid.DebridStreamPreferences
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.downloads.DownloadPreferredResolution
import com.nuvio.app.features.downloads.isSupportedDownloadUrl
import com.nuvio.app.features.downloads.isDownloadableDirectUrl

internal data class StreamSelectionResult(
    val stream: StreamItem,
    val facts: DebridStreamFacts,
    val sizeBytes: Long?,
)

/**
 * Picks and ranks download-capable sources for each episode of a batch download.
 *
 * When [DownloadPreferredResolution.FOLLOW_ADDON_ORDER] is selected, strictly preserves
 * incoming installed-addon and AIOStreams top-to-bottom rank order.
 * When a resolution cap (720p / 1080p / 2160p) is configured, prefers streams at or below the
 * cap in incoming top-to-bottom order, then smallest higher resolution, then unknown resolution.
 * If [preferredBingeGroup] is provided, matching streams are promoted first within that ranking.
 */
internal object StreamSourcePrefillSelector {

    private const val MIN_VALID_FILE_SIZE_BYTES = 10_000_000L
    private const val MAX_VALID_FILE_SIZE_BYTES = 250_000_000_000L
    const val MAX_FALLBACK_MIRRORS = 4

    private val topOrderFirst = compareBy<Candidate> { it.index }

    /** Debrid links count as eligible because they are resolved when the download is queued. */
    fun selectForBatch(
        streams: List<StreamItem>,
        preferredResolution: DownloadPreferredResolution = DownloadPreferredResolution.DEFAULT,
        preferredBingeGroup: String? = null,
    ): StreamSelectionResult? =
        rankForBatch(
            streams = streams,
            preferredResolution = preferredResolution,
            preferredBingeGroup = preferredBingeGroup,
        ).firstOrNull()

    fun rankForBatch(
        streams: List<StreamItem>,
        preferredResolution: DownloadPreferredResolution = DownloadPreferredResolution.DEFAULT,
        preferredBingeGroup: String? = null,
    ): List<StreamSelectionResult> {
        val candidates = streams
            .filter(::isDownloadCapable)
            .mapIndexed { index, stream ->
                Candidate(
                    index = index,
                    stream = stream,
                    facts = DebridStreamMetadata.facts(stream, DebridStreamPreferences()),
                    size = sizeBytes(stream),
                )
            }
        if (candidates.isEmpty()) return emptyList()

        val preferred = preferredResolution.resolution
        val targetBinge = preferredBingeGroup?.trim()?.takeIf { it.isNotEmpty() }

        val baseOrdered = if (preferred <= 0) {
            candidates.sortedWith(topOrderFirst)
        } else {
            val atOrBelow = candidates.filter { it.resolution in 1..preferred }.sortedWith(topOrderFirst)
            val above = candidates.filter { it.resolution > preferred }
                .sortedWith(compareBy<Candidate> { it.resolution }.then(topOrderFirst))
            val unknown = candidates.filter { it.resolution <= 0 }.sortedWith(topOrderFirst)
            atOrBelow + above + unknown
        }
        val ordered = if (targetBinge != null) {
            val (bingeMatches, others) = baseOrdered.partition {
                it.stream.behaviorHints.bingeGroup?.trim() == targetBinge
            }
            bingeMatches + others
        } else {
            baseOrdered
        }

        return ordered.map { candidate ->
            StreamSelectionResult(
                stream = candidate.stream,
                facts = candidate.facts,
                sizeBytes = candidate.size,
            )
        }
    }

    internal fun isDownloadCapable(stream: StreamItem): Boolean {
        return isDownloadableDirectUrl(stream.playableDirectUrl) ||
            DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream)
    }

    private data class Candidate(
        val index: Int,
        val stream: StreamItem,
        val facts: DebridStreamFacts,
        val size: Long?,
    ) {
        val resolution: Int get() = facts.resolution.value
    }

    private fun isPlausibleFileSize(size: Long): Boolean =
        size in MIN_VALID_FILE_SIZE_BYTES..MAX_VALID_FILE_SIZE_BYTES

    fun sizeBytes(stream: StreamItem): Long? =
        stream.clientResolve?.stream?.raw?.size?.takeIf(::isPlausibleFileSize)
            ?: stream.behaviorHints.videoSize?.takeIf(::isPlausibleFileSize)
}

fun StreamItem.isResolverDependent(): Boolean =
    isDirectDebridStream || needsLocalDebridResolve
