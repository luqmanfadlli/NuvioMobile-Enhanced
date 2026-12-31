package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveTvSportsHubTest {
    private val hour = 60L * 60L * 1000L
    private val day = 24L * hour
    private val start = 1_000L * day + 15L * hour

    private fun competitor(name: String, shortName: String, teamId: String, isHome: Boolean) =
        LiveTvSportsCompetitor(name, shortName, null, null, isHome, false, teamId)

    private fun game(
        id: String = "1",
        leagueId: String = "eng.1",
        state: LiveTvSportsState = LiveTvSportsState.Upcoming,
        startMillis: Long = start,
        broadcasts: List<String> = emptyList(),
    ) = LiveTvSportsEvent(
        id = id,
        league = liveTvSportsLeagues.first { it.id == leagueId },
        name = "Manchester United at Brighton",
        startMillis = startMillis,
        state = state,
        statusDetail = "",
        competitors = listOf(
            competitor("Manchester United", "Man United", "360", isHome = false),
            competitor("Brighton & Hove Albion", "Brighton", "331", isHome = true),
        ),
        broadcasts = broadcasts,
    )

    private fun channel(id: String, name: String) = LiveTvChannel(id, name, "https://example.com/$id")

    private fun replay(id: String, name: String, timeMillis: Long?, teams: List<String> = emptyList()) =
        LiveTvSportsAddonEvent("Addon", "sport", id, name, null, false, teams, timeMillis)

    @Test
    fun differentSpellingsOfATeamAreTheSame() {
        assertEquals("manchester united", normalizeSportsName("Man Utd FHD"))
        assertEquals("atletico madrid", normalizeSportsName("Atlético Madrid"))
    }

    @Test
    fun channelsAreFoundByGuideNameAndBroadcaster() {
        val channels = listOf(channel("a", "Peacock"), channel("b", "Sky Sports"), channel("c", "Man Utd v Brighton"), channel("d", "Movies"))
        val guide = mapOf(
            "b" to listOf(LiveTvEpgProgram("Premier League", start - hour / 4, start + 2 * hour, "Brighton v Man Utd")),
            "d" to listOf(LiveTvEpgProgram("Brighton v Man Utd Highlights", start, start + hour)),
        )
        val event = game(broadcasts = listOf("Peacock"))
        val matches = LiveTvSportsMatcher(channels, guide).match(listOf(event)).getValue(event.key)
        assertEquals(listOf("b", "c", "a"), matches.map { it.channel.id })
        assertEquals(LiveTvSportsMatchReason.Guide, matches.first().reason)
    }

    @Test
    fun replaysMustFitTheTeamsAndTheDate() {
        val event = game(state = LiveTvSportsState.Finished)
        val now = start + day
        assertTrue(isReplayOf(event, replay("1", "Brighton vs Man Utd", start + 3 * hour), now))
        assertFalse(isReplayOf(event, replay("2", "Brighton vs Man Utd", start - 30 * day), now))
        assertFalse(isReplayOf(event, replay("3", "Brighton vs Man City", start), now))
    }

    @Test
    fun calendarSkipsDaysWithoutGames() {
        val calendar = setOf("20260101", "20260103")
        assertTrue(calendarHasNoGames(calendar, listOf("20260102")))
        assertFalse(calendarHasNoGames(calendar, listOf("20260102", "20260103")))
        assertFalse(calendarHasNoGames(calendar, listOf("20260201")))
        assertFalse(calendarHasNoGames(null, listOf("20260102")))
    }

    @Test
    fun followedTeamsAppearInEveryCompetition() {
        val team = LiveTvSportsTeam("360", "eng.1", "Manchester United", null)
        val dayStart = 1_000L * day
        val events = listOf(game(), game(id = "2", leagueId = "uefa.champions", startMillis = start + 5 * day))
        fun page(filter: String) = buildLiveTvSportsPage(
            events,
            LiveTvSportsQuery(filter, dayStart, dayStart + day, dayStart, setOf(team.key), emptySet()),
        )
        assertEquals(listOf("day:0", "day:5"), page(LIVE_TV_SPORTS_FILTER_MINE).groups.map { it.key })
        assertEquals(listOf("mine", "league:eng.1"), page(LIVE_TV_SPORTS_FILTER_ALL).groups.map { it.key })
    }

    @Test
    fun homeRowShowsLiveThenRecentThenUpcomingGames() {
        val key = LiveTvSportsTeam("360", "eng.1", "Manchester United", null).key
        val now = start
        val events = listOf(
            game(id = "next", startMillis = now + day),
            game(id = "old", state = LiveTvSportsState.Finished, startMillis = now - 2 * day),
            game(id = "done", state = LiveTvSportsState.Finished, startMillis = now - 5 * hour),
            game(id = "live", state = LiveTvSportsState.Live, startMillis = now - hour),
            game(id = "far", startMillis = now + 20 * day),
        ) + (2..6).map { game(id = "later$it", startMillis = now + it * day) }
        val shown = liveTvSportsHomeEvents(events, setOf(key), now).map { it.id }
        assertEquals(listOf("live", "done", "next", "later2", "later3"), shown)
        assertEquals(emptyList(), liveTvSportsHomeEvents(events, emptySet(), now))
    }

    @Test
    fun homeRowRefreshesTheLeaguesOfNearbyGames() {
        val team = LiveTvSportsTeam("360", "eng.1", "Manchester United", null)
        val events = listOf(
            game(id = "cup", leagueId = "uefa.champions", startMillis = start + 5 * hour),
            game(id = "later", leagueId = "eng.fa", startMillis = start + 5 * day),
        )
        assertEquals(setOf("eng.1", "uefa.champions"), followedSportsLeagueIds(listOf(team), events, start))
    }
}
