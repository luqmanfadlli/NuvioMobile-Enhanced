package com.nuvio.app.features.livetv

import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamProxyHeaders
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private const val CHANNEL_ADDON_ID = "live-tv"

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
    addonId = CHANNEL_ADDON_ID,
    addonLogo = channel.logoUrl,
    streamType = channel.streamType,
    behaviorHints = StreamBehaviorHints(
        proxyHeaders = channel.headers.takeIf { it.isNotEmpty() }?.let { StreamProxyHeaders(request = it) },
    ),
)

class LiveTvSportsSession internal constructor(
    val event: LiveTvSportsEvent,
    private val items: List<LiveTvSportsAddonEvent>,
    streams: Map<String, LiveTvSportsStreams>,
    matches: List<LiveTvSportsChannelMatch>,
) {
    private val listed = streams.toMutableMap()

    val isReplay: Boolean = event.state == LiveTvSportsState.Finished

    private val channels = if (isReplay) emptyList() else matches.distinctBy { it.channel.id }

    val channelIds: Set<String> = matches.mapTo(mutableSetOf()) { it.channel.id }

    val hasMatchDetails: Boolean
        get() = event.league.hasDetails || event.league.hasTable

    val hasSources: Boolean
        get() = items.isNotEmpty() || channels.size > 1

    fun currentEvent(): LiveTvSportsEvent =
        LiveTvSportsRepository.uiState.value.events.firstOrNull { it.key == event.key } ?: event

    internal fun channel(id: String?): LiveTvChannel? = channels.firstOrNull { it.channel.id == id }?.channel

    internal fun channel(stream: StreamItem): LiveTvChannel? = stream
        .takeIf { it.addonId == CHANNEL_ADDON_ID }
        ?.let { picked ->
            channels.firstOrNull { it.channel.streamUrl == picked.url && it.channel.name == picked.name }?.channel
        }

    internal suspend fun load(
        forceRefresh: Boolean,
        channelsName: String,
        onChange: (List<AddonStreamGroup>, Boolean) -> Unit,
    ) = coroutineScope {
        val channelGroup = AddonStreamGroup(
            addonName = channelsName,
            addonId = CHANNEL_ADDON_ID,
            streams = channels.map { it.toStreamItem(channelsName) },
        ).takeIf { channels.isNotEmpty() }
        val pending = items.filter { forceRefresh || it.streamKey !in listed }
        val loading = pending.mapTo(mutableSetOf()) { it.streamKey }
        fun publish() = onChange(
            sportsSourceGroups(items, listed - loading, loading) + listOfNotNull(channelGroup),
            loading.isNotEmpty(),
        )
        publish()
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

    internal suspend fun withNewLink(stream: StreamItem): StreamItem? {
        val (item, streams) = find(stream) ?: return stream
        val playable = LiveTvSportsStreamRepository.playable(item, streams, stream)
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
