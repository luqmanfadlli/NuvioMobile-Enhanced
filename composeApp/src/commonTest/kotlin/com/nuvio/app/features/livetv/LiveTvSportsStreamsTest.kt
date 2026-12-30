package com.nuvio.app.features.livetv

import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LiveTvSportsStreamsTest {
    @Test
    fun labelsReadNameDescriptionAndQuality() {
        val label = sportsStreamLabel("SportsHub\nFHD", "Sky Sports Main Event\n🇬🇧 English", "Arsenal vs Chelsea")
        assertEquals("SportsHub · FHD", label.title)
        assertEquals("Sky Sports Main Event · 🇬🇧 English", label.details)
        assertEquals("1080p", label.quality)
        assertEquals("Arsenal vs Chelsea", sportsStreamLabel(null, null, "Arsenal vs Chelsea").title)
        assertNull(sportsStreamQuality("Channel 720 Sports Arena 4Kids").takeIf { it == "4K" })
    }

    @Test
    fun aReloadedListKeepsThePickedStream() {
        val before = listOf("A" to 1, "B" to 2, "A" to 3)
        val after = listOf("B" to 20, "A" to 10, "A" to 30)
        assertEquals("A" to 30, sameStream(before, "A" to 3, after) { it.first })
        assertEquals("B" to 20, sameStream(before, "B" to 2, after) { it.first })
        assertNull(sameStream(before, "B" to 2, listOf("C" to 1)) { it.first })
    }

    private val item = LiveTvSportsAddonEvent(
        id = "game",
        type = "events",
        name = "Nuggets vs Timberwolves",
        addonName = "CNCVerse Bridge · Live TV",
        poster = null,
        landscape = false,
        teams = emptyList(),
    )

    private fun choices(vararg streams: Pair<String, String>): List<SportsStreamChoice> {
        val listed = LiveTvSportsStreams(
            streams.mapIndexed { index, (name, description) ->
                StreamItem(name = name, description = description, url = "https://example.com/$index", addonName = "", addonId = "")
            },
            0L,
        )
        return listed.streams.indices.map { SportsStreamChoice(item, listed, it) }
    }

    private val livXow = "\uD83C\uDFACLivXowProvider \uD83D\uDE2E Auto • CNCVerse Bridge"
    private val skTech = "\uD83C\uDFACSKTechProvider \uD83D\uDE2E Auto • CNCVerse Bridge"

    private fun details(channel: String) = "\u2705 Buffer-free · auto quality\n\uD83C\uDF7F Nuggets vs Timberwolves\n\uD83C\uDFF7\uFE0F $channel"

    @Test
    fun streamsOfOneChannelShareARow() {
        val rows = sportsStreamRows(
            choices(
                skTech to details("SKY TOP EVENT AQ"),
                livXow to details("SKY TOP EVENT FHD"),
                livXow to details("NOVA SPORTS FHD"),
            ),
        )
        assertEquals(listOf("SKY TOP EVENT", "NOVA SPORTS"), rows.map { it.title })
        assertEquals("LivXow Auto, SKTech Auto", rows.first().details)
        assertEquals("1080p", rows.first().quality)
        assertEquals(2, rows.first().choices.size)
    }

    @Test
    fun streamsWithoutAChannelKeepTheirOwnName() {
        val rows = sportsStreamRows(choices("Server 1" to "English", "Server 1" to "English", "Server 2 4K" to ""))
        assertEquals(listOf("Server 1", "Server 1", "Server 2 4K"), rows.map { it.title })
        assertEquals("English", rows.first().details)
    }

    @Test
    fun theBestStreamHasTheHighestQuality() {
        val found = choices("Server 1 720p" to "", "Server 2 1080p" to "", "Server 3" to "")
        assertEquals("1080p", found.maxByOrNull { sportsQualityRank(it.quality) }?.quality)
    }

    @Test
    fun watchIsTheLastTab() {
        fun tabs(id: String) = liveTvSportsLeagues.first { it.id == id }.sheetTabs()
        assertEquals(listOf(LiveTvSportsSheetTab.Stats, LiveTvSportsSheetTab.Table, LiveTvSportsSheetTab.Watch), tabs("nba"))
        assertEquals(listOf(LiveTvSportsSheetTab.Table, LiveTvSportsSheetTab.Watch), tabs("f1"))
        assertEquals(listOf(LiveTvSportsSheetTab.Watch), tabs("atp"))
    }

    @Test
    fun theLiveRowIsNotFilledByOneLeague() {
        fun event(id: Int, league: String) = LiveTvSportsEvent(
            id = "$id",
            league = liveTvSportsLeagues.first { it.id == league },
            name = "Game $id",
            startMillis = 10L,
            state = LiveTvSportsState.Live,
            statusDetail = "",
            competitors = emptyList(),
            broadcasts = emptyList(),
        )
        val events = (1..9).map { event(it, "eng.1") } + event(10, "nba")
        val query = LiveTvSportsQuery(LIVE_TV_SPORTS_FILTER_ALL, 0L, 100L, 0L, emptySet(), setOf("nba"))
        val page = buildLiveTvSportsPage(events, query)
        assertEquals(listOf("nba", "eng.1", "eng.1", "eng.1"), page.liveRow.map { it.league.id })
        assertEquals(10, page.liveCount)
    }
}
