package com.nuvio.app.features.livetv

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.roundToInt

enum class LiveTvSportsMomentKind { Score, YellowCard, RedCard, Substitution }

data class LiveTvSportsMoment(
    val clock: String,
    val kind: LiveTvSportsMomentKind,
    val title: String,
    val subtitle: String?,
    val isHome: Boolean?,
)

data class LiveTvSportsStat(
    val key: String,
    val label: String,
    val away: String,
    val home: String,
    val awayShare: Float,
)

data class LiveTvSportsLeader(val name: String, val value: String)

data class LiveTvSportsLeaderRow(val label: String, val away: LiveTvSportsLeader?, val home: LiveTvSportsLeader?)

data class LiveTvSportsPlayer(val number: String?, val name: String)

data class LiveTvSportsLineup(
    val isHome: Boolean,
    val formation: String?,
    val starters: List<LiveTvSportsPlayer>,
    val substitutes: List<LiveTvSportsPlayer>,
)

data class LiveTvSportsPeriods(val away: List<String>, val home: List<String>, val awayTotal: String, val homeTotal: String)

data class LiveTvSportsDetails(
    val periods: LiveTvSportsPeriods? = null,
    val moments: List<LiveTvSportsMoment> = emptyList(),
    val stats: List<LiveTvSportsStat> = emptyList(),
    val leaders: List<LiveTvSportsLeaderRow> = emptyList(),
    val lineups: List<LiveTvSportsLineup> = emptyList(),
    val awayForm: List<String> = emptyList(),
    val homeForm: List<String> = emptyList(),
    val venue: String? = null,
    val attendance: String? = null,
    val referee: String? = null,
    val videos: List<LiveTvSportsVideo> = emptyList(),
) {
    val isEmpty: Boolean
        get() = periods == null && moments.isEmpty() && stats.isEmpty() && leaders.isEmpty() && lineups.isEmpty() &&
            awayForm.isEmpty() && homeForm.isEmpty() && venue == null

    fun forState(state: LiveTvSportsState): LiveTvSportsDetails =
        if (state == LiveTvSportsState.Upcoming) copy(periods = null, moments = emptyList(), stats = emptyList()) else this
}

private const val MAX_STATS = 10
private const val MAX_LEADERS = 5
private const val MAX_MOMENTS = 40

private val statOrder = mapOf(
    LiveTvSportsCategory.Soccer to listOf(
        "possessionPct", "totalShots", "shotsOnTarget", "wonCorners", "passPct", "foulsCommitted", "offsides", "saves", "yellowCards", "redCards",
    ),
    LiveTvSportsCategory.Basketball to listOf(
        "fieldGoalPct", "threePointFieldGoalPct", "freeThrowPct", "totalRebounds", "assists", "steals", "blocks", "turnovers", "pointsInPaint", "fastBreakPoints",
    ),
    LiveTvSportsCategory.Football to listOf(
        "totalYards", "netPassingYards", "rushingYards", "firstDowns", "thirdDownEff", "turnovers", "totalPenaltiesYards", "possessionTime",
    ),
    LiveTvSportsCategory.Hockey to listOf(
        "shotsTotal", "powerPlayGoals", "powerPlayOpportunities", "faceoffPercent", "hits", "blockedShots", "takeaways", "giveaways", "penaltyMinutes",
    ),
    LiveTvSportsCategory.Baseball to listOf(
        "hits", "runs", "homeRuns", "RBIs", "strikeouts", "walks", "stolenBases", "runnersLeftOnBase", "avg", "errors",
    ),
    LiveTvSportsCategory.Rugby to listOf(
        "possession", "territory", "metres", "carries", "cleanBreaks", "defendersBeaten", "tackles", "missedTackles", "turnoversConceded", "penaltiesConceded",
    ),
    LiveTvSportsCategory.AustralianFootball to listOf(
        "disposals", "kicks", "handballs", "marks", "tackles", "inside50s", "hitouts", "clearances",
    ),
)

internal fun parseEspnDetails(root: JsonObject, league: LiveTvSportsLeague): LiveTvSportsDetails {
    val sides = GameSides.of(root)
    fun <T> part(read: () -> List<T>): List<T> = runCatching(read).getOrDefault(emptyList())
    val info = root.child("gameInfo")
    val forms = part { root.list("lastFiveGames").map { it to form(it) } }
    fun formOf(id: String?): List<String> = forms.firstOrNull { it.first.child("team")?.text("id") == id }?.second.orEmpty()
    return LiveTvSportsDetails(
        periods = runCatching { periods(root, league.category) }.getOrNull(),
        moments = part { moments(root, league, sides) },
        stats = part { stats(root, league.category, sides) },
        leaders = part { leaders(root, sides) },
        lineups = if (league.category == LiveTvSportsCategory.Soccer) part { lineups(root) } else emptyList(),
        awayForm = formOf(sides.awayId),
        homeForm = formOf(sides.homeId),
        venue = info?.child("venue")?.let { venue ->
            listOfNotNull(venue.text("fullName"), venue.child("address")?.text("city")).joinToString(", ").takeIf { it.isNotBlank() }
        },
        attendance = info?.text("attendance")?.toIntOrNull()?.takeIf { it > 0 }?.toString()
            ?.reversed()?.chunked(3)?.joinToString(".")?.reversed(),
        referee = info?.list("officials")?.firstOrNull { it.child("position")?.text("name") == "Referee" }?.text("displayName"),
        videos = part { parseEspnVideos(root) },
    )
}

private val periodCategories = setOf(
    LiveTvSportsCategory.Basketball,
    LiveTvSportsCategory.Football,
    LiveTvSportsCategory.Hockey,
    LiveTvSportsCategory.Baseball,
    LiveTvSportsCategory.AustralianFootball,
)

private fun periods(root: JsonObject, category: LiveTvSportsCategory): LiveTvSportsPeriods? {
    if (category !in periodCategories) return null
    val teams = root.child("header")?.list("competitions")?.firstOrNull()?.list("competitors").orEmpty()
    val home = teams.firstOrNull { it.text("homeAway") == "home" } ?: return null
    val away = teams.firstOrNull { it.text("homeAway") == "away" } ?: return null
    fun scores(team: JsonObject) = team.list("linescores").map { it.text("displayValue") ?: "–" }
    val homeScores = scores(home)
    val awayScores = scores(away)
    val count = maxOf(homeScores.size, awayScores.size)
    if (count == 0) return null
    return LiveTvSportsPeriods(
        away = List(count) { awayScores.getOrNull(it) ?: "–" },
        home = List(count) { homeScores.getOrNull(it) ?: "–" },
        awayTotal = away.text("score") ?: "–",
        homeTotal = home.text("score") ?: "–",
    )
}

private class GameSides(val homeId: String?, val awayId: String?) {
    fun isHome(teamId: String?): Boolean? = when (teamId) {
        null -> null
        homeId -> true
        awayId -> false
        else -> null
    }

    companion object {
        fun of(root: JsonObject): GameSides {
            val header = root.child("header")?.list("competitions")?.firstOrNull()?.list("competitors").orEmpty()
            val teams = header.ifEmpty { root.child("boxscore")?.list("teams").orEmpty() }
            fun id(side: String) = teams.firstOrNull { it.text("homeAway") == side }?.let { it.child("team")?.text("id") ?: it.text("id") }
            return GameSides(id("home"), id("away"))
        }
    }
}

private fun moments(root: JsonObject, league: LiveTvSportsLeague, sides: GameSides): List<LiveTvSportsMoment> = when (league.category) {
    LiveTvSportsCategory.Soccer -> root.list("keyEvents").mapNotNull { soccerMoment(it, sides) }
    LiveTvSportsCategory.Basketball, LiveTvSportsCategory.Volleyball -> emptyList()
    else -> root.list("scoringPlays").ifEmpty { root.list("plays").filter { it.text("scoringPlay") == "true" } }
        .filterNot { it.text("text").orEmpty().startsWith("Pitch ") }
        .mapNotNull { scoringMoment(it, league.category, sides) }
}.takeLast(MAX_MOMENTS)

private fun soccerMoment(event: JsonObject, sides: GameSides): LiveTvSportsMoment? {
    val type = event.child("type")?.text("text").orEmpty()
    val kind = when {
        event.text("scoringPlay") == "true" -> LiveTvSportsMomentKind.Score
        type.contains("Red", ignoreCase = true) -> LiveTvSportsMomentKind.RedCard
        type == "Yellow Card" -> LiveTvSportsMomentKind.YellowCard
        type == "Substitution" -> LiveTvSportsMomentKind.Substitution
        else -> return null
    }
    if (event.text("shootout") == "true") return null
    val players = event.list("participants").mapNotNull { it.child("athlete")?.text("displayName") }
    val name = players.firstOrNull() ?: event.text("shortText") ?: return null
    val suffix = when {
        kind != LiveTvSportsMomentKind.Score -> ""
        type.contains("Own", ignoreCase = true) -> " (OG)"
        type.contains("Penalty", ignoreCase = true) -> " (P)"
        else -> ""
    }
    return LiveTvSportsMoment(
        clock = event.child("clock")?.text("displayValue").orEmpty(),
        kind = kind,
        title = name + suffix,
        subtitle = players.getOrNull(1).takeIf { kind == LiveTvSportsMomentKind.Score || kind == LiveTvSportsMomentKind.Substitution },
        isHome = sides.isHome(event.child("team")?.text("id")),
    )
}

private fun scoringMoment(play: JsonObject, category: LiveTvSportsCategory, sides: GameSides): LiveTvSportsMoment? {
    val text = play.text("text") ?: return null
    val period = play.child("period")
    val number = period?.text("number")
    val periodLabel = when {
        category == LiveTvSportsCategory.Football && number != null -> if (number.toInt() > 4) "OT" else "Q$number"
        category == LiveTvSportsCategory.Baseball && number != null -> "${if (period.text("type") == "Top") "▲" else "▼"}$number"
        else -> period?.text("displayValue") ?: number.orEmpty()
    }
    val score = listOf(play.text("awayScore"), play.text("homeScore")).takeIf { null !in it }?.joinToString("–")
    return LiveTvSportsMoment(
        clock = listOfNotNull(
            periodLabel.takeIf { it.isNotBlank() },
            play.child("clock")?.text("displayValue")?.takeIf { category != LiveTvSportsCategory.Baseball },
        ).joinToString(" "),
        kind = LiveTvSportsMomentKind.Score,
        title = text,
        subtitle = score,
        isHome = sides.isHome(play.child("team")?.text("id")),
    )
}

private fun stats(root: JsonObject, category: LiveTvSportsCategory, sides: GameSides): List<LiveTvSportsStat> {
    val teams = root.child("boxscore")?.list("teams").orEmpty()
    if (teams.size != 2) return emptyList()
    val home = teams.firstOrNull { it.text("homeAway") == "home" || it.child("team")?.text("id") == sides.homeId } ?: teams[1]
    val away = teams.first { it !== home }
    val homeStats = flatStats(home, category)
    val awayStats = flatStats(away, category)
    val shared = homeStats.keys.filter { it in awayStats }
    val preferred = statOrder[category].orEmpty().filter { it in shared }
    val keys = if (preferred.size >= 4) preferred else (preferred + shared).distinct()
    return keys.take(MAX_STATS).map { key ->
        val homeValue = homeStats.getValue(key)
        val awayValue = awayStats.getValue(key)
        val homeNumber = statNumber(homeValue.second)
        val awayNumber = statNumber(awayValue.second)
        val sum = homeNumber + awayNumber
        LiveTvSportsStat(
            key = key,
            label = homeValue.first,
            away = awayValue.second,
            home = homeValue.second,
            awayShare = if (sum > 0) (awayNumber / sum).toFloat().coerceIn(0f, 1f) else 0.5f,
        )
    }
}

private fun flatStats(team: JsonObject, category: LiveTvSportsCategory): Map<String, Pair<String, String>> {
    val stats = LinkedHashMap<String, Pair<String, String>>()
    team.list("statistics").flatMap { stat -> stat.list("stats").ifEmpty { listOf(stat) } }.forEach { stat ->
        val name = stat.text("name") ?: return@forEach
        val value = stat.text("displayValue") ?: return@forEach
        if (name !in stats) stats[name] = (stat.text("label") ?: stat.text("displayName") ?: name) to value
    }
    if (category == LiveTvSportsCategory.Soccer) {
        val accurate = stats["accuratePasses"]?.second?.toDoubleOrNull()
        val total = stats["totalPasses"]?.second?.toDoubleOrNull()
        if (accurate != null && total != null && total > 0) {
            stats["passPct"] = "Pass Accuracy" to "${(accurate / total * 100).roundToInt()}%"
        } else {
            stats.remove("passPct")
        }
        stats["possessionPct"]?.let { stats["possessionPct"] = it.first to "${it.second.toDoubleOrNull()?.roundToInt() ?: it.second}%" }
    }
    if (category == LiveTvSportsCategory.Rugby) {
        listOf("possession", "territory").forEach { key ->
            val value = stats[key] ?: return@forEach
            val share = value.second.toDoubleOrNull() ?: return@forEach
            if (share > 0) stats[key] = value.first to "${(share * 100).roundToInt()}%" else stats.remove(key)
        }
    }
    if (category == LiveTvSportsCategory.Basketball || category == LiveTvSportsCategory.Hockey) {
        stats.filterKeys { it.endsWith("Pct") || it.endsWith("Percent") }.forEach { (key, value) ->
            if (!value.second.endsWith("%")) stats[key] = value.first to "${value.second}%"
        }
    }
    return stats
}

private val numberPattern = Regex("""\d+(?:\.\d+)?""")

private fun statNumber(value: String): Double {
    val numbers = numberPattern.findAll(value).map { it.value.toDouble() }.toList()
    val first = numbers.firstOrNull() ?: return 0.0
    val second = numbers.getOrNull(1) ?: return first
    return when {
        ':' in value -> first * 60 + second
        ('-' in value || '/' in value) && second > 0 && first <= second -> first / second
        else -> first
    }
}

private fun leaders(root: JsonObject, sides: GameSides): List<LiveTvSportsLeaderRow> {
    val byTeam = root.list("leaders").associate { team ->
        team.child("team")?.text("id") to team.list("leaders").mapNotNull { category ->
            val top = category.list("leaders").firstOrNull() ?: return@mapNotNull null
            val name = top.child("athlete")?.let { it.text("shortName") ?: it.text("displayName") } ?: return@mapNotNull null
            val value = top.text("displayValue") ?: return@mapNotNull null
            (category.text("displayName") ?: return@mapNotNull null) to LiveTvSportsLeader(name, value)
        }.toMap(LinkedHashMap())
    }
    val away = byTeam[sides.awayId].orEmpty()
    val home = byTeam[sides.homeId].orEmpty()
    return (away.keys + home.keys).take(MAX_LEADERS).map { LiveTvSportsLeaderRow(it, away[it], home[it]) }
}

private fun lineups(root: JsonObject): List<LiveTvSportsLineup> = root.list("rosters").mapNotNull { team ->
    val players = team.list("roster")
    fun read(filter: (JsonObject) -> Boolean) = players.filter(filter).mapNotNull { player ->
        val athlete = player.child("athlete") ?: return@mapNotNull null
        LiveTvSportsPlayer(player.text("jersey"), athlete.text("displayName") ?: return@mapNotNull null)
    }
    val starters = read { it.text("starter") == "true" }
    if (starters.isEmpty()) return@mapNotNull null
    LiveTvSportsLineup(
        isHome = team.text("homeAway") == "home",
        formation = team.text("formation"),
        starters = starters,
        substitutes = read { it.text("starter") != "true" && it.text("subbedIn") == "true" },
    )
}.sortedBy { it.isHome }

private fun form(team: JsonObject): List<String> = team.list("events")
    .sortedBy { it.text("gameDate").orEmpty() }
    .mapNotNull { it.text("gameResult")?.take(1)?.uppercase() }
    .takeLast(5)

private fun JsonObject.child(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.list(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

private fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
