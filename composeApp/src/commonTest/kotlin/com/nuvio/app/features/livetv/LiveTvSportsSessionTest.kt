package com.nuvio.app.features.livetv

import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveTvSportsSessionTest {
    private fun item(addon: String, id: String, name: String = "A vs B", isHighlights: Boolean = false) = LiveTvSportsAddonEvent(
        addonName = addon,
        type = "sport",
        id = id,
        name = name,
        poster = null,
        landscape = false,
        teams = emptyList(),
        isHighlights = isHighlights,
        manifestUrl = "https://$addon/manifest.json",
    )

    private fun streams(addon: String, vararg names: String) = LiveTvSportsStreams(
        names.map { StreamItem(name = it, url = "https://$addon/$it", addonName = addon, addonId = addon) },
        fetchedAtMillis = 0L,
    )

    @Test
    fun everyAnsweredAddonIsListed() {
        val items = listOf(item("one", "1"), item("two", "2"), item("three", "3"), item("four", "4"))
        val groups = sportsSourceGroups(
            items,
            mapOf(items[0].streamKey to streams("one", "HD", "SD"), items[1].streamKey to streams("two", "4K"), items[2].streamKey to streams("three")),
            loading = setOf(items[3].streamKey),
        )
        assertEquals(listOf("one", "two", "four"), groups.map { it.addonName })
        assertEquals(listOf(2, 1, 0), groups.map { it.streams.size })
        assertEquals(listOf(false, false, true), groups.map { it.isLoading })
    }

    @Test
    fun differentReplaysOfOneAddonStayApartAndHighlightsComeLast() {
        val short = item("one", "1", "A vs B highlights", isHighlights = true)
        val full = item("one", "2", "A vs B full")
        val copy = item("one", "3", "A vs B full")
        val groups = sportsSourceGroups(
            listOf(short, full, copy),
            mapOf(short.streamKey to streams("one", "S"), full.streamKey to streams("one", "HD"), copy.streamKey to streams("one", "SD")),
        )
        assertEquals(listOf("one · A vs B full", "one · A vs B highlights"), groups.map { it.addonName })
        assertEquals(listOf("HD", "SD"), groups.first().streams.map { it.name })
        assertTrue(groups.map { it.addonId }.distinct().size == 2)
    }

    private fun match(id: String, reason: LiveTvSportsMatchReason = LiveTvSportsMatchReason.Guide) =
        LiveTvSportsChannelMatch(LiveTvChannel(id = id, name = id, streamUrl = "https://tv/$id", headers = mapOf("User-Agent" to "x")), reason)

    @Test
    fun nextSourceHasSimilarQualityAndPrefersAnotherAddon() {
        val items = listOf(item("one", "1"), item("two", "2"), item("one", "3", isHighlights = true))
        val sources = sportsSources(
            items,
            mapOf(
                items[0].streamKey to streams("one", "A 1080p", "B 1080p", "C 480p"),
                items[1].streamKey to streams("two", "D 1080p", "E 4K"),
                items[2].streamKey to streams("one", "S 1080p"),
            ),
            listOf(match("espn"), match("maybe", LiveTvSportsMatchReason.Broadcaster)),
        )
        val tried = mutableSetOf(sources.first().key)
        val order = generateSequence {
            nextSportsSource(sources, sources.first(), tried)?.also { tried += it.key }
        }.map { it.stream.name }.toList()
        assertEquals(listOf("D 1080p", "B 1080p", "E 4K", "C 480p", "espn", "maybe"), order)
    }

    @Test
    fun aFailedChannelIsReplacedByAnotherChannelFirst() {
        val addon = item("one", "1")
        val sources = sportsSources(listOf(addon), mapOf(addon.streamKey to streams("one", "HD")), listOf(match("a"), match("b")))
        val failed = sources.first { it.channel?.channel?.id == "a" }
        assertEquals("b", nextSportsSource(sources, failed, setOf(failed.key))?.stream?.name)
    }

    @Test
    fun equalStreamsOfOneAddonHaveTheirOwnKey() {
        val addon = item("one", "1")
        val sources = sportsSources(listOf(addon), mapOf(addon.streamKey to streams("one", "HD", "HD")), emptyList())
        assertEquals(2, sources.map { it.key }.distinct().size)
    }

    @Test
    fun aChannelKeepsItsHeadersAsStream() {
        val stream = match("espn").toStreamItem("Channels")
        assertEquals("https://tv/espn", stream.url)
        assertEquals(mapOf("User-Agent" to "x"), stream.behaviorHints.proxyHeaders?.request)
    }

    private fun replaySession() = LiveTvSportsSession(
        event = LiveTvSportsEvent(
            "1", liveTvSportsLeagues.first(), "A vs B", 0L, LiveTvSportsState.Finished, "FT", emptyList(), emptyList(),
        ),
        items = emptyList(),
        streams = emptyMap(),
        matches = emptyList(),
        videos = listOf(
            LiveTvSportsVideo("youtube:1", "A vs B highlights", "League", LiveTvSportsVideoKind.Highlights, "9:58", youTubeId = "abc"),
            LiveTvSportsVideo("espn:2", "A beats B", "ESPN", LiveTvSportsVideoKind.Clip, url = "https://espn/2.m3u8"),
        ),
    )

    @Test
    fun videosOfAReplayAreListed() = runTest {
        var groups = emptyList<AddonStreamGroup>()
        replaySession().load(forceRefresh = false, channelsName = "Channels", videosName = "Highlights") { found, _ -> groups = found }
        assertEquals(listOf("Highlights"), groups.map { it.addonName })
        assertEquals(listOf("abc", null), groups.single().streams.map { it.ytId })
        assertEquals(listOf(null, "https://espn/2.m3u8"), groups.single().streams.map { it.url })
        assertEquals("YouTube · League · 9:58", groups.single().streams.first().description)
    }

    @Test
    fun theReplayGoesOnWhereItWasLeftForHighlights() {
        val session = replaySession()
        assertTrue(session.isHighlights("https://yt/1", "live-tv", "A vs B highlights", null))
        assertEquals(0L, session.positionAfterSwitch(fromHighlights = false, toHighlights = true, reachedMs = 90_000L))
        assertEquals(0L, session.positionAfterSwitch(fromHighlights = true, toHighlights = true, reachedMs = 5_000L))
        assertEquals(90_000L, session.positionAfterSwitch(fromHighlights = true, toHighlights = false, reachedMs = 5_000L))
    }
}
