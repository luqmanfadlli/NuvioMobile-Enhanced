package com.nuvio.app.features.livetv

import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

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

class LiveTvSportsSession internal constructor(
    val event: LiveTvSportsEvent,
    private val items: List<LiveTvSportsAddonEvent>,
    streams: Map<String, LiveTvSportsStreams>,
    val channelIds: Set<String>,
) {
    private val listed = streams.toMutableMap()

    val hasMatchDetails: Boolean
        get() = event.league.hasDetails || event.league.hasTable

    val hasAddonSources: Boolean
        get() = items.isNotEmpty()

    fun currentEvent(): LiveTvSportsEvent =
        LiveTvSportsRepository.uiState.value.events.firstOrNull { it.key == event.key } ?: event

    internal suspend fun load(forceRefresh: Boolean, onChange: (List<AddonStreamGroup>, Boolean) -> Unit) = coroutineScope {
        val pending = items.filter { forceRefresh || it.streamKey !in listed }
        val loading = pending.mapTo(mutableSetOf()) { it.streamKey }
        fun publish() = onChange(sportsSourceGroups(items, listed - loading, loading), loading.isNotEmpty())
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
