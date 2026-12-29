package com.nuvio.app.features.livetv

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.fetchAddonResponseText
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamParser
import com.nuvio.app.features.streams.YouTubeStreamResolver
import com.nuvio.app.features.streams.streamAddonInstanceId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock

data class LiveTvSportsStreams(
    val streams: List<StreamItem>,
    val fetchedAtMillis: Long,
)

data class LiveTvSportsStreamPlayback(
    val event: LiveTvSportsAddonEvent,
    val stream: StreamItem,
)

internal val LiveTvSportsAddonEvent.streamKey: String
    get() = "$manifestUrl|$type|$id"

internal val StreamItem.playsFromSportsHub: Boolean
    get() = youTubeIdToResolve != null || (playableDirectUrl != null && serverTarget == null && clientResolve == null && !isUsenet)

private val supportEntry = Regex("support us|donat|ko-?fi|patreon|buy (?:me|us) a coffee", RegexOption.IGNORE_CASE)
private val qualityWords = Regex("\\b(4k|uhd|2160p?|1440p|1080p?|fhd|720p?|576p|540p|480p|360p)\\b", RegexOption.IGNORE_CASE)

internal fun sportsStreamQuality(text: String): String? = when (val word = qualityWords.find(text)?.value?.lowercase()) {
    null -> null
    "4k", "uhd", "2160", "2160p" -> "4K"
    "fhd", "1080" -> "1080p"
    "720" -> "720p"
    else -> word
}

private fun String?.lines(): List<String> = orEmpty().lineSequence().map(String::trim).filter(String::isNotBlank).toList()

internal class SportsStreamLabel(val title: String, val details: String?, val quality: String?)

internal fun sportsStreamLabel(name: String?, description: String?, fallback: String): SportsStreamLabel {
    val nameLines = name.lines()
    val detailLines = description.lines().filter { it !in nameLines }
    val title = nameLines.joinToString(" · ").ifBlank { detailLines.firstOrNull() ?: fallback }
    val details = (if (nameLines.isEmpty()) detailLines.drop(1) else detailLines).take(3).joinToString(" · ")
    return SportsStreamLabel(title, details.takeIf { it.isNotBlank() }, sportsStreamQuality("${name.orEmpty()} ${description.orEmpty()}"))
}

internal fun <T> sameStream(before: List<T>, picked: T, after: List<T>, label: (T) -> String): T? {
    val wanted = label(picked)
    val position = before.filter { label(it) == wanted }.indexOf(picked).coerceAtLeast(0)
    val same = after.filter { label(it) == wanted }
    return same.getOrNull(position) ?: same.firstOrNull() ?: after.getOrNull(before.indexOf(picked)).takeIf { before.size == after.size }
}

object LiveTvSportsStreamRepository {
    private const val LOG_TAG = "LiveTvSports"
    private const val FRESH_MILLIS = 90_000L
    private const val TIMEOUT_MILLIS = 25_000L
    private const val MAX_KEPT = 60
    private val permits = Semaphore(4)
    private val kept = mutableMapOf<String, LiveTvSportsStreams>()

    suspend fun streams(event: LiveTvSportsAddonEvent, forceRefresh: Boolean = false): LiveTvSportsStreams {
        if (!forceRefresh) kept[event.streamKey]?.takeIf(::isFresh)?.let { return it }
        val streams = permits.withPermit { fetch(event, forceRefresh) }
        val result = LiveTvSportsStreams(streams.orEmpty(), nowMillis())
        if (streams != null) {
            if (kept.size >= MAX_KEPT) kept.clear()
            kept[event.streamKey] = result
        }
        return result
    }

    suspend fun playable(event: LiveTvSportsAddonEvent, listed: LiveTvSportsStreams, stream: StreamItem): StreamItem? {
        val current = if (isFresh(listed)) {
            stream
        } else {
            sameStream(listed.streams, stream, streams(event, forceRefresh = true).streams) { "${it.name}\n${it.description}" }
        } ?: return null
        return YouTubeStreamResolver.Default.resolve(current)
    }

    private fun isFresh(streams: LiveTvSportsStreams): Boolean = nowMillis() - streams.fetchedAtMillis < FRESH_MILLIS

    private suspend fun fetch(event: LiveTvSportsAddonEvent, forceRefresh: Boolean): List<StreamItem>? {
        val addon = AddonRepository.uiState.value.addons.firstOrNull { it.manifestUrl == event.manifestUrl } ?: return null
        val manifest = addon.manifest ?: return null
        return try {
            withContext(Dispatchers.Default) {
                val url = buildAddonResourceUrl(manifest.transportUrl, "stream", event.type, event.id)
                val payload = withTimeoutOrNull(TIMEOUT_MILLIS) { fetchAddonResponseText(url, forceRefresh) }
                    ?: error("timed out")
                StreamParser.parse(payload, event.addonName, addon.streamAddonInstanceId(manifest.id), manifest.logoUrl)
                    .filter { it.hasPlayableSource && !supportEntry.containsMatchIn("${it.name} ${it.description}") }
                    .distinctBy { it.url ?: it.infoHash ?: it.externalUrl ?: it.ytId ?: it.nzbUrl ?: it }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            InAppLogger.warn(LOG_TAG, "streams of ${event.addonName} failed: ${error.message ?: error::class.simpleName}")
            null
        }
    }

    private fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()
}
