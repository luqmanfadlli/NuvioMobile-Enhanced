package com.nuvio.app.features.livetv

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveTvSportsDataTest {
    private fun league(id: String) = liveTvSportsLeagues.first { it.id == id }

    private fun parse(id: String, text: String) =
        parseEspnScoreboard(Json.parseToJsonElement(text).jsonObject, league(id))

    @Test
    fun leagueIdsAreUnique() {
        assertEquals(liveTvSportsLeagues.size, liveTvSportsLeagues.map { it.id }.toSet().size)
    }

    @Test
    fun emptyScoreboardHasNoEvents() {
        assertTrue(parse("eng.1", """{"events":[]}""").isEmpty())
    }

    @Test
    fun tennisKeepsTheSinglesDrawAndCountsSets() {
        val match = """"date":"2026-08-25T15:05Z","status":{"type":{"state":"in","shortDetail":"3rd"}}"""
        val events = parse(
            "atp",
            """{"events":[{"id":"1","name":"Open","date":"2026-08-24T04:00Z","groupings":[
                {"grouping":{"slug":"mens-singles"},"competitions":[
                  {"id":"10",$match,"competitors":[
                    {"athlete":{"displayName":"A One"},"linescores":[{"value":6,"winner":true},{"value":3,"winner":false}]},
                    {"athlete":{"displayName":"B Two"},"linescores":[{"value":4,"winner":false},{"value":6,"winner":true}]}]},
                  {"id":"11",$match,"competitors":[{"athlete":{"displayName":"TBD"}},{"athlete":{"displayName":"TBD"}}]}]},
                {"grouping":{"slug":"womens-singles"},"competitions":[
                  {"id":"12",$match,"competitors":[{"athlete":{"displayName":"C"}},{"athlete":{"displayName":"D"}}]}]}]}]}""",
        )
        assertEquals(listOf("10"), events.map { it.id })
        assertEquals("Open", events.single().competition)
        assertEquals(listOf<String?>("1", "1"), events.single().competitors.map { it.score })
        assertEquals(LiveTvSportsState.Live, events.single().state)
    }

    @Test
    fun raceWeekendBecomesOneEventPerSession() {
        val events = parse(
            "f1",
            """{"events":[{"id":"1","name":"Grand Prix","date":"2026-12-04T09:30Z","competitions":[
                {"id":"10","date":"2026-12-05T14:00Z","type":{"abbreviation":"Qual"},"broadcast":"ESPN/Apple TV"},
                {"id":"11","date":"2026-12-06T13:00Z","type":{"abbreviation":"Race"}}]}]}""",
        )
        assertEquals(listOf("Grand Prix – Qualifying", "Grand Prix – Race"), events.map { it.name })
        assertEquals(listOf("ESPN", "Apple TV"), events.first().broadcasts)
    }

    @Test
    fun cricketReadsEverySeries() {
        val events = parse(
            "cricket",
            """{"scores":[{"leagues":[{"name":"Premier League"}],"events":[{"id":"1","date":"2026-05-31T14:00Z",
                "status":{"type":{"state":"post"}},"competitions":[{"competitors":[
                {"homeAway":"home","team":{"displayName":"Home"},"score":"161/5 (18/20 ov, target 156)"},
                {"homeAway":"away","team":{"displayName":"Away"},"score":"155/8"}]}]}]}]}""",
        )
        assertEquals("Premier League", events.single().competition)
        assertEquals(listOf<String?>("155/8", "161/5"), events.single().competitors.map { it.score })
    }

    @Test
    fun motoGpSessionsUseTheCircuitTimeZone() {
        val event = MotoGpEvent("e", "Grand Prix", "2026-02-27", "2026-03-01", "Asia/Bangkok")
        val sessions = parseMotoGpSessions(
            root = Json.parseToJsonElement("""[{"id":"1","type":"RAC","date":"2026-03-01T15:00:00+00:00","status":"NOT-STARTED"}]"""),
            event = event,
            league = league("motogp"),
            nowMillis = 1_000L,
            toEpochMillis = { local, zone -> if (local == "2026-03-01T15:00:00" && zone == "Asia/Bangkok") 5_000L else null },
        )
        assertEquals("Grand Prix – Race", sessions.single().name)
        assertEquals(5_000L, sessions.single().startMillis)
        assertEquals(LiveTvSportsState.Upcoming, sessions.single().state)
    }
}
