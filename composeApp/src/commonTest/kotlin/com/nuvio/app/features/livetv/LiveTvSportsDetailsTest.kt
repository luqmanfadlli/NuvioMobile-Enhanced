package com.nuvio.app.features.livetv

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvSportsDetailsTest {
    private val premierLeague = liveTvSportsLeagues.first { it.id == "eng.1" }
    private val nba = liveTvSportsLeagues.first { it.id == "nba" }

    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    private fun soccerEntry(id: Int, rank: Int) =
        """{"team":{"id":"$id","displayName":"Team $id"},"note":{"color":"#81D6AC","description":"Champions League"},
        "stats":[{"name":"gamesPlayed","displayValue":"3"},{"name":"wins","displayValue":"2"},{"name":"ties","displayValue":"0"},
        {"name":"losses","displayValue":"1"},{"name":"pointDifferential","displayValue":"+4"},{"name":"points","displayValue":"6"},
        {"name":"rank","displayValue":"$rank"}]}"""

    private fun soccerTable(size: Int) = json(
        """{"children":[{"name":"League","standings":{"entries":[${(size downTo 1).joinToString(",") { soccerEntry(it, it) }}]}}]}""",
    )

    @Test
    fun soccerTableIsSortedByRank() {
        val table = parseEspnTable(soccerTable(6), premierLeague)!!
        assertEquals(listOf("P", "W", "D", "L", "GD", "PTS"), table.columns.map { it.label })
        assertEquals((1..6).toList(), table.groups.single().rows.map { it.position })
        assertEquals(0xFF81D6ACL, table.groups.single().rows.first().noteColor)
    }

    @Test
    fun recordTableUsesTheSeed() {
        fun entry(id: Int, seed: Int) = """{"team":{"id":"$id","displayName":"Team $id"},"stats":[{"name":"wins","displayValue":"4"},
            {"name":"losses","displayValue":"2"},{"name":"winPercent","displayValue":".667"},{"name":"streak","displayValue":"W1"},
            {"name":"playoffSeed","displayValue":"$seed"}]}"""
        val root = json("""{"children":[{"name":"East","standings":{"entries":[${entry(1, 2)},${entry(2, 1)}]}},
            {"name":"West","standings":{"entries":[${entry(3, 1)}]}}]}""")
        val table = parseEspnTable(root, nba)!!
        assertEquals(listOf("W-L", "PCT", "STRK"), table.columns.map { it.label })
        assertEquals(listOf("2", "1"), table.groups.first().rows.map { it.id })
        assertEquals("4-2", table.groups.first().rows.first().values["record"])
        assertEquals(listOf("West"), table.groupsOf(setOf("3")).map { it.name })
        assertEquals(2, table.groupsOf(setOf("99")).size)
    }

    @Test
    fun missingTableIsNull() {
        assertNull(parseEspnTable(json("""{"fullViewLink":{"text":"Full Standings"}}"""), premierLeague))
    }

    @Test
    fun shortTableShowsTheTeamsAroundTheFollowedOne() {
        val group = parseEspnTable(soccerTable(20), premierLeague)!!.groups.single()
        assertEquals(listOf(8, 9, 10, 11, 12), group.around(setOf("10")).map { it.position })
        assertEquals(listOf(1, 2, 3, 4, 5), group.around(setOf("1")).map { it.position })
        assertEquals(listOf(16, 17, 18, 19, 20), group.around(setOf("20")).map { it.position })
    }

    @Test
    fun soccerDetailsKeepGoalsCardsAndRatios() {
        val root = json(
            """{"header":{"competitions":[{"competitors":[{"homeAway":"home","team":{"id":"1"}},{"homeAway":"away","team":{"id":"2"}}]}]},
            "boxscore":{"teams":[
            {"homeAway":"home","team":{"id":"1"},"statistics":[{"name":"possessionPct","displayValue":"40.2","label":"Possession"},
            {"name":"accuratePasses","displayValue":"80"},{"name":"totalPasses","displayValue":"100"},{"name":"passPct","displayValue":"0.8"}]},
            {"homeAway":"away","team":{"id":"2"},"statistics":[{"name":"possessionPct","displayValue":"59.8","label":"Possession"},
            {"name":"accuratePasses","displayValue":"90"},{"name":"totalPasses","displayValue":"100"},{"name":"passPct","displayValue":"0.9"}]}]},
            "keyEvents":[{"type":{"text":"Kickoff"},"scoringPlay":false},
            {"type":{"text":"Penalty - Scored"},"scoringPlay":true,"clock":{"displayValue":"24'"},"team":{"id":"2"},
            "participants":[{"athlete":{"displayName":"A. Player"}}]},
            {"type":{"text":"Red Card"},"scoringPlay":false,"clock":{"displayValue":"70'"},"team":{"id":"1"},
            "participants":[{"athlete":{"displayName":"B. Player"}}]}]}""",
        )
        val details = parseEspnDetails(root, premierLeague)
        assertEquals(listOf("A. Player (P)", "B. Player"), details.moments.map { it.title })
        assertEquals(listOf<Boolean?>(false, true), details.moments.map { it.isHome })
        val stats = details.stats.associateBy { it.key }
        assertEquals("60%", stats.getValue("possessionPct").away)
        assertEquals("80%", stats.getValue("passPct").home)
        assertTrue(stats.getValue("possessionPct").awayShare > 0.5f)
        assertTrue(details.forState(LiveTvSportsState.Upcoming).isEmpty)
    }

    @Test
    fun tablesCoverEveryCompetitionOfAFollowedTeam() {
        val championsLeague = liveTvSportsLeagues.first { it.id == "uefa.champions" }
        val team = LiveTvSportsTeam("359", "eng.1", "Arsenal", null)
        fun side(id: String) = LiveTvSportsCompetitor("Team $id", "Team $id", null, null, false, false, teamId = id)
        val event = LiveTvSportsEvent(
            id = "1",
            league = championsLeague,
            name = "Arsenal at Team 5",
            startMillis = 0L,
            state = LiveTvSportsState.Upcoming,
            statusDetail = "",
            competitors = listOf(side("359"), side("5")),
            broadcasts = emptyList(),
        )
        assertEquals(
            mapOf("eng.1" to setOf("359"), "uefa.champions" to setOf("359")),
            followedTableLeagues(listOf(team), listOf(event)),
        )
    }

    @Test
    fun periodScoresAreReadForBasketballOnly() {
        val root = json(
            """{"header":{"competitions":[{"competitors":[
            {"homeAway":"home","score":"50","team":{"id":"1"},"linescores":[{"displayValue":"26"},{"displayValue":"24"}]},
            {"homeAway":"away","score":"22","team":{"id":"2"},"linescores":[{"displayValue":"22"}]}]}]}}""",
        )
        val periods = parseEspnDetails(root, nba).periods!!
        assertEquals(listOf("26", "24"), periods.home)
        assertEquals(listOf("22", "–"), periods.away)
        assertEquals("50", periods.homeTotal)
        assertNull(parseEspnDetails(root, premierLeague).periods)
    }
}
