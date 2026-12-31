package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvSportsUpdatesTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val now = 1_000 * hour
    private val league = liveTvSportsLeagues.first()

    private fun game(state: LiveTvSportsState, start: Long, of: LiveTvSportsLeague = league) = LiveTvSportsEvent(
        id = "$start",
        league = of,
        name = "A vs B",
        startMillis = start,
        state = state,
        statusDetail = "45'",
        competitors = listOf(LiveTvSportsCompetitor("A", "A", null, "1", isHome = true, isWinner = false, teamId = "7")),
        broadcasts = listOf("ESPN"),
    )

    private fun wait(vararg games: LiveTvSportsEvent, failures: Int = 0) =
        liveTvSportsNextCheckMillis(league, games.toList(), now, failures) - now

    @Test
    fun checksFollowTheGames() {
        assertEquals(12 * hour, wait())
        assertEquals(3 * hour, wait(game(LiveTvSportsState.Finished, now - 5 * hour)))
        assertEquals(minute, wait(game(LiveTvSportsState.Live, now - hour), game(LiveTvSportsState.Finished, now - 5 * hour)))
        assertEquals(hour, wait(game(LiveTvSportsState.Upcoming, now + 9 * hour)))
        assertEquals(21 * minute, wait(game(LiveTvSportsState.Upcoming, now + 20 * minute)))
        assertEquals(5 * minute, wait(game(LiveTvSportsState.Upcoming, now - 10 * minute)))
        assertEquals(3 * hour, wait(game(LiveTvSportsState.Upcoming, now - 10 * hour)))
    }

    @Test
    fun failuresWaitLonger() {
        assertEquals(listOf(5L, 10L, 20L, 40L, 60L, 60L), (1..6).map { wait(failures = it) / minute })
    }

    @Test
    fun limitsPauseLongerEachTime() {
        val first = LiveTvSportsPause().after(429, null, now)
        assertEquals(now + 5 * minute, first.untilMillis)
        assertEquals(first, first.after(429, null, now + 1))
        assertEquals(first, first.after(200, null, now + 1))
        val later = first.untilMillis + minute
        val second = first.after(200, null, later).after(429, null, later)
        assertEquals(later + 15 * minute, second.untilMillis)
        assertEquals(LiveTvSportsPause(), second.after(200, null, second.untilMillis + hour))
        assertEquals(now + 2 * hour, LiveTvSportsPause().after(429, 7200, now).untilMillis)
    }

    @Test
    fun oneRefusalDoesNotPause() {
        val twice = LiveTvSportsPause().after(403, null, now).after(403, null, now)
        assertFalse(twice.isActive(now))
        assertFalse(twice.after(200, null, now).after(403, null, now).isActive(now))
        assertTrue(twice.after(403, null, now).isActive(now))
    }

    @Test
    fun savedScoresComeBack() {
        val other = LiveTvSportsLeague("xyz.cup", "Cup", "soccer/xyz.cup", LiveTvSportsCategory.Soccer)
        val live = game(LiveTvSportsState.Live, now - hour)
        val snapshot = LiveTvSportsSnapshot(
            feeds = mapOf(league.id to LiveTvSportsLoaded(listOf(live), now, day = 41, calendar = setOf("20261229"))),
            days = mapOf(44L to LiveTvSportsLoaded(listOf(game(LiveTvSportsState.Upcoming, now + 72 * hour)), now)),
            schedules = mapOf("t" to LiveTvSportsLoaded(listOf(game(LiveTvSportsState.Finished, now - 48 * hour, other)), now)),
            pause = LiveTvSportsPause(now + hour, 1),
        )
        val back = decodeLiveTvSportsSnapshot(encodeLiveTvSportsSnapshot(snapshot), now + 20 * minute)
        val feed = back.feeds.getValue(league.id)
        assertEquals(listOf(live), feed.events)
        assertEquals(41L, feed.day)
        assertEquals(setOf("20261229"), feed.calendar)
        assertEquals("Cup", back.schedules.getValue("t").events.single().league.label)
        assertEquals(1, back.days.getValue(44L).events.size)
        assertEquals(snapshot.pause, back.pause)
        assertNull(feed.shownEvents(now + 5 * minute).single().outdatedAtMillis)
        assertEquals(now, feed.shownEvents(now + 20 * minute).single().outdatedAtMillis)
        assertTrue(feed.shownEvents(now + 13 * hour).isEmpty())
        assertTrue(decodeLiveTvSportsSnapshot(encodeLiveTvSportsSnapshot(snapshot), now + 30 * hour).days.isEmpty())
    }

    @Test
    fun aRefusedConnectionIsNotCalledALimit() {
        val refused = LiveTvSportsPause().after(403, null, now).after(403, null, now).after(403, null, now)
        assertTrue(refused.isActive(now) && refused.isRefused)
        assertEquals(false, LiveTvSportsPause().after(429, null, now).isRefused)
    }

    @Test
    fun leaguesThatFailedAreTriedAgainAfterARestart() {
        val failed = LiveTvSportsLoaded(emptyList(), now, day = 42, failures = 5, error = "HTTP 403")
        val back = decodeLiveTvSportsSnapshot(encodeLiveTvSportsSnapshot(LiveTvSportsSnapshot(mapOf(league.id to failed))), now + minute)
        val feed = back.feeds.getValue(league.id)
        assertTrue(liveTvSportsNextCheckMillis(league, feed.events, feed.fetchedAtMillis, feed.failures) <= now)
    }
}
