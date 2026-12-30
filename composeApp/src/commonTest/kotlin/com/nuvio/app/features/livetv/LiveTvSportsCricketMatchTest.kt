package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals

class LiveTvSportsCricketMatchTest {
    private val firstDay = parseEspnDate("2026-12-25T23:30Z")!!
    private val fifthDay = "2026-12-29T23:30:00.000Z"
    private val noonOnFifthDay = parseEspnDate("2026-12-30T05:00Z")!!

    private fun game(leagueId: String, state: LiveTvSportsState) = LiveTvSportsEvent(
        id = "1",
        league = liveTvSportsLeagues.first { it.id == leagueId },
        name = "Australia v New Zealand",
        startMillis = firstDay,
        state = state,
        statusDetail = "",
        competitors = listOf("New Zealand" to false, "Australia" to true).map { (name, isHome) ->
            LiveTvSportsCompetitor(name, name, null, null, isHome, isWinner = false, teamId = name)
        },
        broadcasts = emptyList(),
    )

    private fun listed(released: String) = parseSportsAddonCatalog(
        """{"metas":[{"id":"nuvio_sport_1","type":"tv","name":"🔴 LIVE: Australia vs New Zealand",
            "releaseInfo":"LIVE","description":"Status: LIVE NOW","released":"$released",
            "cast":["Australia","New Zealand"]}]}""",
        LiveTvSportsAddonCatalog("url", "Nuvio Live Sports", "tv", "nuvio_sports_live", "Live Now"),
    )

    private fun matches(event: LiveTvSportsEvent, released: String): Int =
        LiveTvSportsAddonMatcher(listed(released)).match(listOf(event), noonOnFifthDay)[event.key].orEmpty().size

    @Test
    fun aTestMatchIsFoundOnItsLastDay() {
        assertEquals(1, matches(game("cricket", LiveTvSportsState.Live), fifthDay))
        assertEquals(1, matches(game("cricket", LiveTvSportsState.Live), "2026-12-25T23:30:00.000Z"))
    }

    @Test
    fun theNextTestMatchIsNotTheSameGame() {
        assertEquals(0, matches(game("cricket", LiveTvSportsState.Live), "2027-01-03T23:30:00.000Z"))
    }

    @Test
    fun otherSportsStillNeedTheSameDay() {
        assertEquals(0, matches(game("nba", LiveTvSportsState.Live), fifthDay))
    }
}
