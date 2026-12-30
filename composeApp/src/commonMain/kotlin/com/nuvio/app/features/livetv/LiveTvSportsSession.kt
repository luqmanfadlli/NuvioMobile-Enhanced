package com.nuvio.app.features.livetv

import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamProxyHeaders
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val LIVE_TV_ADDON_ID = "live-tv"
private const val VIDEO_GROUP_ID = "sports-videos"

internal fun sportsSourceGroups(
    items: List<LiveTvSportsAddonEvent>,
    streams: Map<String, LiveTvSportsStreams>,
    loading: Set<String> = emptySet(),
): List<AddonStreamGroup> = items
    .groupBy { it.manifestUrl.ifBlank { it.addonName } }
    .values
    .flatMapIndexed { addonIndex, addonItems ->
        val byName = addonItems.groupBy { it.name }
        byName.entries.mapIndexed { index, (name, sameItems) ->
            val addonName = sameItems.first().addonName
            sameItems.all { it.isHighlights } to AddonStreamGroup(
                addonName = if (byName.size == 1) addonName else "$addonName · $name",
                addonId = "sports:$addonIndex:$index",
                streams = sameItems.flatMap { streams[it.streamKey]?.streams.orEmpty() },
                isLoading = sameItems.any { it.streamKey in loading },
            )
        }
    }
    .filter { (_, group) -> group.isLoading || group.streams.isNotEmpty() }
    .sortedBy { (isHighlights, _) -> isHighlights }
    .map { (_, group) -> group }

internal fun LiveTvSportsChannelMatch.toStreamItem(addonName: String): StreamItem = StreamItem(
    name = channel.name,
    description = channel.group,
    url = channel.streamUrl,
    addonName = addonName,
    addonId = LIVE_TV_ADDON_ID,
    addonLogo = channel.logoUrl,
    streamType = channel.streamType,
    behaviorHints = StreamBehaviorHints(
        proxyHeaders = channel.headers.takeIf { it.isNotEmpty() }?.let { StreamProxyHeaders(request = it) },
    ),
)

internal fun LiveTvSportsVideo.toStreamItem(addonName: String): StreamItem = StreamItem(
    name = title,
    description = listOfNotNull("YouTube".takeIf { youTubeId != null }, provider, duration).distinct().joinToString(" · "),
    url = url.takeIf { youTubeId == null },
    ytId = youTubeId,
    addonName = addonName,
    addonId = LIVE_TV_ADDON_ID,
)

internal class LiveTvSportsSource(
    val key: String,
    val stream: StreamItem,
    val provider: String,
    val isHighlights: Boolean = false,
    val channel: LiveTvSportsChannelMatch? = null,
) {
    val quality: Int = sportsQualityRank(sportsStreamQuality("${stream.name.orEmpty()} ${stream.description.orEmpty()}"))
}

internal fun sportsSources(
    items: List<LiveTvSportsAddonEvent>,
    streams: Map<String, LiveTvSportsStreams>,
    channels: List<LiveTvSportsChannelMatch>,
): List<LiveTvSportsSource> = items.flatMap { item ->
    val seen = mutableMapOf<String, Int>()
    streams[item.streamKey]?.streams.orEmpty().map { stream ->
        val label = "${item.streamKey}|${stream.name}|${stream.description}"
        val position = seen[label] ?: 0
        seen[label] = position + 1
        LiveTvSportsSource("$label|$position", stream, item.manifestUrl.ifBlank { item.addonName }, item.isHighlights)
    }
} + channels.map { match ->
    LiveTvSportsSource("channel|${match.channel.id}", match.toStreamItem(""), match.channel.playlistId.orEmpty(), channel = match)
}

internal fun nextSportsSource(
    sources: List<LiveTvSportsSource>,
    current: LiveTvSportsSource?,
    triedKeys: Set<String>,
): LiveTvSportsSource? {
    val prefersChannels = current?.channel != null
    val quality = current?.quality ?: sportsQualityRank("1080p")
    return sources
        .filter { it.key !in triedKeys && !it.isHighlights && (it.channel != null || it.stream.playsFromSportsHub) }
        .minWithOrNull(
            compareBy<LiveTvSportsSource> { source ->
                when {
                    source.channel?.reason == LiveTvSportsMatchReason.Broadcaster -> 2
                    (source.channel != null) == prefersChannels -> 0
                    else -> 1
                }
            }
                .thenBy { abs(it.quality - quality) }
                .thenByDescending { it.quality }
                .thenBy { it.provider == current?.provider },
        )
}

class LiveTvSportsSession internal constructor(
    val event: LiveTvSportsEvent,
    private val items: List<LiveTvSportsAddonEvent>,
    streams: Map<String, LiveTvSportsStreams>,
    matches: List<LiveTvSportsChannelMatch>,
    private var videos: List<LiveTvSportsVideo>? = null,
) {
    private val listed = streams.toMutableMap()

    val isReplay: Boolean = event.state == LiveTvSportsState.Finished

    private val channels = if (isReplay) emptyList() else matches.distinctBy { it.channel.id }

    val channelIds: Set<String> = matches.mapTo(mutableSetOf()) { it.channel.id }

    val hasMatchDetails: Boolean
        get() = event.league.hasDetails || event.league.hasTable

    val hasSources: Boolean
        get() = items.isNotEmpty() || channels.size > 1 || !videos.isNullOrEmpty()

    private var leftReplayAtMs: Long? = null

    internal fun positionAfterSwitch(fromHighlights: Boolean, toHighlights: Boolean, reachedMs: Long?): Long? = when {
        !isReplay -> 0L
        toHighlights -> {
            if (!fromHighlights) leftReplayAtMs = reachedMs
            0L
        }
        fromHighlights -> leftReplayAtMs ?: 0L
        else -> reachedMs
    }

    internal fun isHighlights(url: String, addonId: String?, title: String?, subtitle: String?): Boolean {
        if (addonId == LIVE_TV_ADDON_ID) {
            return videos.orEmpty().any { it.title == title && it.kind != LiveTvSportsVideoKind.Full }
        }
        return source(url, addonId, videoId = null, title, subtitle)?.isHighlights == true
    }

    fun currentEvent(): LiveTvSportsEvent =
        LiveTvSportsRepository.uiState.value.events.firstOrNull { it.key == event.key } ?: event

    internal fun channel(id: String?): LiveTvChannel? = channels.firstOrNull { it.channel.id == id }?.channel

    internal fun channel(stream: StreamItem): LiveTvChannel? = stream
        .takeIf { it.addonId == LIVE_TV_ADDON_ID }
        ?.let { picked ->
            channels.firstOrNull { it.channel.streamUrl == picked.url && it.channel.name == picked.name }?.channel
        }

    internal fun source(url: String, addonId: String?, videoId: String?, title: String?, subtitle: String?): LiveTvSportsSource? {
        val sources = sportsSources(items, listed, channels)
        if (addonId == null || addonId == LIVE_TV_ADDON_ID) return sources.firstOrNull { it.channel != null && it.channel.channel.id == videoId }
        val fromAddons = sources.filter { it.channel == null }
        return fromAddons.firstOrNull { it.stream.url == url }
            ?: fromAddons.firstOrNull {
                it.stream.addonId == addonId && it.stream.streamLabel == title && it.stream.streamSubtitle == subtitle
            }
    }

    internal fun nextSource(current: LiveTvSportsSource?, triedKeys: Set<String>): LiveTvSportsSource? =
        nextSportsSource(sportsSources(items, listed, channels), current, triedKeys)

    internal suspend fun loadMissing() = load(forceRefresh = false, channelsName = "", videosName = "") { _, _ -> }

    internal suspend fun load(
        forceRefresh: Boolean,
        channelsName: String,
        videosName: String,
        onChange: (List<AddonStreamGroup>, Boolean) -> Unit,
    ) = coroutineScope {
        val channelGroup = AddonStreamGroup(
            addonName = channelsName,
            addonId = LIVE_TV_ADDON_ID,
            streams = channels.map { it.toStreamItem(channelsName) },
        ).takeIf { channels.isNotEmpty() }
        val pending = items.filter { forceRefresh || it.streamKey !in listed }
        val loading = pending.mapTo(mutableSetOf()) { it.streamKey }
        var isLoadingVideos = isReplay && (forceRefresh || videos == null)
        fun videoGroup() = AddonStreamGroup(
            addonName = videosName,
            addonId = VIDEO_GROUP_ID,
            streams = videos.orEmpty().map { it.toStreamItem(videosName) },
            isLoading = isLoadingVideos,
        ).takeIf { it.isLoading || it.streams.isNotEmpty() }
        fun publish() = onChange(
            sportsSourceGroups(items, listed - loading, loading) + listOfNotNull(channelGroup, videoGroup()),
            loading.isNotEmpty() || isLoadingVideos,
        )
        publish()
        if (isLoadingVideos) {
            launch {
                val found = LiveTvSportsVideoRepository.find(event)
                if (found.isNotEmpty() || videos == null) videos = found
                isLoadingVideos = false
                publish()
            }
        }
        pending.forEach { item ->
            launch {
                val found = LiveTvSportsStreamRepository.streams(item, forceRefresh)
                if (found.streams.isNotEmpty() || item.streamKey !in listed) listed[item.streamKey] = found
                loading -= item.streamKey
                publish()
            }
        }
    }

    internal fun needsNewLink(stream: StreamItem): Boolean {
        val (_, streams) = find(stream) ?: return false
        return stream.playsFromSportsHub && !LiveTvSportsStreamRepository.isFresh(streams)
    }

    internal suspend fun withNewLink(stream: StreamItem, isDead: Boolean = false): StreamItem? {
        val (item, streams) = find(stream) ?: return stream
        val known = if (isDead) streams.copy(fetchedAtMillis = 0L) else streams
        val playable = LiveTvSportsStreamRepository.playable(item, known, stream)
        if (playable != null) listed[item.streamKey] = LiveTvSportsStreamRepository.streams(item)
        return playable
    }

    private fun find(stream: StreamItem): Pair<LiveTvSportsAddonEvent, LiveTvSportsStreams>? =
        items.firstNotNullOfOrNull { item -> listed[item.streamKey]?.takeIf { stream in it.streams }?.let { item to it } }
}

object LiveTvSportsSessions {
    private const val MAX_KEPT = 6
    private val sessions = LinkedHashMap<String, LiveTvSportsSession>()

    internal fun remember(playbackId: String, session: LiveTvSportsSession) {
        sessions.remove(playbackId)
        sessions[playbackId] = session
        while (sessions.size > MAX_KEPT) sessions.remove(sessions.keys.first())
    }

    internal fun forget(playbackId: String) {
        sessions.remove(playbackId)
    }

    fun find(playbackId: String?): LiveTvSportsSession? = playbackId?.let(sessions::get)
}
