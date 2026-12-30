package com.nuvio.app.features.livetv

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class LiveTvSportsTableColumn(val key: String, val label: String)

data class LiveTvSportsTableRow(
    val id: String,
    val name: String,
    val logoUrl: String?,
    val position: Int,
    val values: Map<String, String>,
    val noteColor: Long? = null,
    val note: String? = null,
)

data class LiveTvSportsTableGroup(val name: String, val rows: List<LiveTvSportsTableRow>)

data class LiveTvSportsTable(
    val leagueId: String,
    val columns: List<LiveTvSportsTableColumn>,
    val groups: List<LiveTvSportsTableGroup>,
) {
    fun groupsOf(teamIds: Set<String>): List<LiveTvSportsTableGroup> =
        groups.filter { group -> group.rows.any { it.id in teamIds } }.ifEmpty { groups }
}

internal fun LiveTvSportsTableGroup.around(teamIds: Set<String>, reach: Int = 2): List<LiveTvSportsTableRow> {
    val followed = rows.indices.filter { rows[it].id in teamIds }
    if (followed.isEmpty()) return rows.take(reach * 2 + 1)
    val shown = followed.flatMap { index ->
        val first = (index - reach).coerceIn(0, (rows.size - reach * 2 - 1).coerceAtLeast(0))
        first..(first + reach * 2).coerceAtMost(rows.lastIndex)
    }.toSet()
    return rows.filterIndexed { index, _ -> index in shown }
}

internal fun followedTableLeagues(
    teams: List<LiveTvSportsTeam>,
    events: List<LiveTvSportsEvent>,
): Map<String, Set<String>> {
    val leagues = LinkedHashMap<String, MutableSet<String>>()
    fun add(leagueId: String, teamId: String) {
        if (liveTvSportsLeague(leagueId)?.hasTable == true) leagues.getOrPut(leagueId) { linkedSetOf() } += teamId
    }
    teams.forEach { add(it.leagueId, it.id) }
    val teamKeys = teams.mapTo(HashSet()) { it.key }
    events.forEach { event ->
        event.competitors.forEach { competitor ->
            val teamId = competitor.teamId
            if (teamId != null && event.teamKey(competitor) in teamKeys) add(event.league.id, teamId)
        }
    }
    return leagues
}

internal val LiveTvSportsLeague.hasDetails: Boolean
    get() = hasTeams

internal val LiveTvSportsLeague.hasTable: Boolean
    get() = hasTeams || feed == LiveTvSportsFeed.Racing

private const val RECORD_KEY = "record"
private val hiddenStats = setOf("rank", "rankChange", "clincher", "playoffSeed", "advanced", "qualified", "deductions", "overall", "for", "against")

internal fun parseEspnTable(root: JsonObject, league: LiveTvSportsLeague): LiveTvSportsTable? {
    val nodes = mutableListOf<JsonObject>()
    fun collect(node: JsonObject) {
        if (!node.child("standings")?.list("entries").isNullOrEmpty()) nodes += node
        node.list("children").forEach(::collect)
    }
    collect(root)
    if (nodes.isEmpty()) return null
    val used = if (nodes.first().child("standings")?.list("entries")?.first()?.child("athlete") != null) nodes.take(1) else nodes
    val statsByEntry = used.map { node -> node.child("standings")!!.list("entries").map { it to entryStats(it) } }
    val columns = tableColumns(statsByEntry.flatten().map { it.second }, statsByEntry.first().first().first)
    val groups = used.mapIndexed { index, node ->
        val rows = statsByEntry[index].mapNotNull { (entry, stats) -> tableRow(entry, stats) }
        LiveTvSportsTableGroup(
            name = node.text("name")?.takeUnless { used.size == 1 }.orEmpty(),
            rows = rankRows(rows),
        )
    }.filter { it.rows.isNotEmpty() }
    return LiveTvSportsTable(league.id, columns, groups).takeIf { groups.isNotEmpty() && columns.isNotEmpty() }
}

private fun entryStats(entry: JsonObject): Map<String, String> {
    val stats = LinkedHashMap<String, String>()
    entry.list("stats").forEach { stat ->
        val name = stat.text("name") ?: return@forEach
        val value = stat.text("displayValue") ?: return@forEach
        if (name !in stats) stats[name] = value
    }
    val wins = stats["wins"]
    val losses = stats["losses"]
    stats[RECORD_KEY] = stats["overall"]?.substringBefore(',') ?: if (wins != null && losses != null) "$wins-$losses" else ""
    return stats
}

private fun tableColumns(rows: List<Map<String, String>>, sample: JsonObject): List<LiveTvSportsTableColumn> {
    fun has(key: String) = rows.any { !it[key].isNullOrBlank() }
    fun pick(vararg columns: Pair<String, String>) = columns.filter { has(it.first) }.map { LiveTvSportsTableColumn(it.first, it.second) }
    return when {
        has("championshipPts") -> pick("wins" to "W", "championshipPts" to "PTS")
        has("points") && has("gamesPlayed") && has("ties") && !has("winPercent") -> pick(
            "gamesPlayed" to "P", "wins" to "W", "ties" to "D", "losses" to "L", "pointDifferential" to "GD", "points" to "PTS",
        )
        has("points") && has("gamesPlayed") && !has("winPercent") && (has("otLosses") || has("OTLosses")) -> pick(
            "gamesPlayed" to "GP", "wins" to "W", "losses" to "L", "otLosses" to "OTL", "OTLosses" to "OTL", "points" to "PTS",
        )
        has(RECORD_KEY) && (has("winPercent") || has("streak")) -> pick(
            RECORD_KEY to "W-L", "winPercent" to "PCT", "gamesBehind" to "GB", "streak" to "STRK",
        )
        else -> sample.list("stats").mapNotNull { stat ->
            val name = stat.text("name")?.takeIf { it !in hiddenStats && has(it) } ?: return@mapNotNull null
            val label = stat.text("abbreviation") ?: stat.text("shortDisplayName") ?: return@mapNotNull null
            LiveTvSportsTableColumn(name, label.uppercase().take(5))
        }.distinctBy { it.key }.take(6)
    }
}

private class PendingRow(val row: LiveTvSportsTableRow, val rank: Int?, val seed: Int?)

private fun tableRow(entry: JsonObject, stats: Map<String, String>): PendingRow? {
    val who = entry.child("team") ?: entry.child("athlete") ?: return null
    val id = who.text("id") ?: return null
    val note = entry.child("note")
    return PendingRow(
        row = LiveTvSportsTableRow(
            id = id,
            name = who.text("shortDisplayName") ?: who.text("displayName") ?: who.text("name") ?: return null,
            logoUrl = compactEspnLogo(who.list("logos").firstNotNullOfOrNull { it.text("href") } ?: who.child("flag")?.text("href")),
            position = 0,
            values = stats,
            noteColor = note?.text("color")?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { 0xFF000000L or it },
            note = note?.text("description"),
        ),
        rank = stats["rank"]?.toIntOrNull()?.takeIf { it > 0 },
        seed = stats["playoffSeed"]?.toIntOrNull()?.takeIf { it > 0 },
    )
}

private fun rankRows(rows: List<PendingRow>): List<LiveTvSportsTableRow> {
    val sorted = when {
        rows.all { it.rank != null } -> rows.sortedBy { it.rank }
        rows.all { it.seed != null } -> rows.sortedBy { it.seed }
        else -> rows
    }
    return sorted.mapIndexed { index, pending -> pending.row.copy(position = pending.rank ?: (index + 1)) }
}

private fun JsonObject.child(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.list(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

private fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
