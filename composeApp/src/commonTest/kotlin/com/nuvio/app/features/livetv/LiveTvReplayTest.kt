package com.nuvio.app.features.livetv

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvReplayTest {
    private val hour = 60L * 60L * 1000L
    private val start = 1_798_464_600_000L
    private val now = start + 20 * hour

    private fun competitor(name: String, shortName: String) = LiveTvSportsCompetitor(name, shortName, null, null, false, false)

    private val event = LiveTvSportsEvent(
        id = "1",
        league = liveTvSportsLeagues.first { it.id == "eng.1" },
        name = "Crystal Palace at Arsenal",
        startMillis = start,
        state = LiveTvSportsState.Finished,
        statusDetail = "FT",
        competitors = listOf(competitor("Crystal Palace", "Crystal Palace"), competitor("Arsenal", "Arsenal")),
        broadcasts = listOf("Peacock"),
    )

    private fun catalog(name: String) = LiveTvSportsAddonCatalog("url", "Addon", "sport", name, name, isReplay = true)

    @Test
    fun replayCatalogsOfTheLeagueAndDayComeFirst() {
        fun rank(name: String) = replayCatalogRank(catalog(name), event, daysAgo = 1)
        assertTrue(rank("Premier League Replays") > rank("Football Replays"))
        assertTrue(rank("Football Yesterday Replays") > rank("Football Replays"))
        assertTrue(rank("Football Replays") > rank("La Liga Replays"))
        assertEquals(-1, rank("NBA Replays"))
    }

    @Test
    fun replayIsFoundByTitleWhenTheCastIsSomethingElse() {
        val item = LiveTvSportsAddonEvent(
            "Addon", "sport", "1", "Premier League: Arsenal v Crystal Palace Full Match", null, false, listOf("Peter Drury", "Ally McCoist"),
        )
        assertTrue(isReplayOf(event, item, now))
    }

    @Test
    fun youTubeKeepsVerifiedVideosOfThisGame() {
        fun video(id: String, title: String, age: String, badge: String = "BADGE_STYLE_TYPE_VERIFIED") =
            """{"videoRenderer":{"videoId":"$id","title":{"runs":[{"text":"$title"}]},"ownerText":{"runs":[{"text":"Arsenal"}]},
                "publishedTimeText":{"simpleText":"$age"},"lengthText":{"simpleText":"10:02"},
                "ownerBadges":[{"metadataBadgeRenderer":{"style":"$badge"}}]}}"""
        val root = Json.parseToJsonElement(
            """{"contents":[${video("aaaaaaaaaaa", "HIGHLIGHTS | Arsenal vs Crystal Palace (2-0)", "15 hours ago")},
                ${video("bbbbbbbbbbb", "Arsenal vs Crystal Palace Preview", "15 hours ago")},
                ${video("ccccccccccc", "Arsenal vs Crystal Palace Highlights", "2 years ago")},
                ${video("ddddddddddd", "Arsenal vs Crystal Palace Highlights", "3 hours ago", "NONE")},
                ${video("eeeeeeeeeee", "Arsenal vs Chelsea Highlights", "3 hours ago")}]}""",
        )
        val videos = parseYouTubeVideos(root, event, now)
        assertEquals(listOf("aaaaaaaaaaa"), videos.map { it.youTubeId })
        assertEquals("10:02", videos.single().duration)
    }

    @Test
    fun espnListsHighlightsBeforeClips() {
        val root = Json.parseToJsonElement(
            """{"videos":[{"id":1,"headline":"Saka scores","duration":31,"links":{"source":{"href":"https://a/1.mp4"}}},
                {"id":2,"headline":"Arsenal 2-0 Crystal Palace","tracking":{"coverageType":"Final Game Highlight"},
                "links":{"source":{"HLS":{"href":"https://a/2.m3u8"},"href":"https://a/2.mp4"}}}]}""",
        ).jsonObject
        assertEquals(listOf("https://a/2.m3u8", "https://a/1.mp4"), parseEspnVideos(root).map { it.url })
    }

    private fun catchupUrl(streamUrl: String, catchup: LiveTvCatchup): String? =
        buildCatchupUrl(streamUrl, catchup, 1_000_000L, 1_000_000L + 2 * hour, 9_000_000L) { seconds, zone ->
            CatchupClock(2026, 12, 28, if (zone == "Europe/London") 12 else 19, 30, (seconds % 60).toInt())
        }

    @Test
    fun catchupLinksFollowTheProvider() {
        assertEquals(
            "http://host:80/timeshift/user/pass/120/2026-12-28:12-30/55.ts",
            catchupUrl("http://host:80/live/user/pass/55.ts", LiveTvCatchup("xtream", 7, timeZoneId = "Europe/London")),
        )
        assertEquals(
            "https://host/ch/index-1000-7200.m3u8?token=1",
            catchupUrl("https://host/ch/index.m3u8?token=1", LiveTvCatchup("flussonic", 3)),
        )
        assertEquals(
            "https://host/ch.m3u8?utc=1000&lutc=9000",
            catchupUrl("https://host/ch.m3u8", LiveTvCatchup("append", 3, source = "?utc={utc}&lutc={lutc}")),
        )
        assertEquals(
            "https://host/archive?from=20261228193040&len=2",
            catchupUrl("https://host/ch.m3u8", LiveTvCatchup("default", 3, source = "https://host/archive?from=\${start:YmdHMS}&len={duration:3600}")),
        )
    }

    @Test
    fun playlistAttributesDescribeCatchup() {
        val attributes = mapOf("catchup" to "shift", "catchup-days" to "5")
        assertEquals(LiveTvCatchup("shift", 5), parseM3uCatchup(attributes::get))
        assertNull(parseM3uCatchup { null })
    }

    @Test
    fun finishedGamesListChannelsWithCatchup() {
        val channels = listOf(
            LiveTvChannel("a", "Peacock", "u", catchup = LiveTvCatchup("xtream", 7)),
            LiveTvChannel("b", "Peacock HD", "u"),
            LiveTvChannel("c", "Sky Sports", "u", catchup = LiveTvCatchup("xtream", 7)),
            LiveTvChannel("d", "TNT Sports", "u", catchup = LiveTvCatchup("xtream", 7)),
        )
        val airings = mapOf(event.key to listOf(SportsGuideAiring("c", "Arsenal v Crystal Palace", start, start + 2 * hour)))
        val matches = LiveTvSportsMatcher(channels, emptyMap()).matchCatchup(listOf(event), airings, now)
        assertEquals(listOf("c", "a"), matches.getValue(event.key).map { it.channel.id })
    }
}
