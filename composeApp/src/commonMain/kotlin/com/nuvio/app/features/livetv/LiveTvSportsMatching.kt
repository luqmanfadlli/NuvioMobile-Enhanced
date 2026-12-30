package com.nuvio.app.features.livetv

import kotlin.math.abs

private const val MINUTE = 60_000L
private const val HOUR = 60L * MINUTE

private val sportsNoiseTokens = setOf(
    "hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "h265", "h264", "1080p", "720p", "50fps", "60fps",
    "raw", "vip", "backup", "live", "tv",
)
private val teamNoiseTokens = setOf("fc", "cf", "sc", "ac", "afc", "bc", "club", "the")
private val repeatTokens = setOf(
    "highlights", "highlight", "replay", "replays", "classic", "classics", "rewind", "recap", "review", "preview",
    "ulangan", "cuplikan", "repetition", "wiederholung", "resumen", "rediffusion",
)
private val tokenAliases = mapOf(
    "utd" to listOf("united"),
    "psg" to listOf("paris", "saint", "germain"),
    "internazionale" to listOf("inter"),
    "nottm" to listOf("nottingham"),
    "atleti" to listOf("atletico", "madrid"),
)
private val foldedLetters = buildMap {
    fun fold(letters: String, base: String) = letters.forEach { put(it, base) }
    fold("àáâãäåāăą", "a")
    fold("çćčĉċ", "c")
    fold("ďđð", "d")
    fold("èéêëēĕėęě", "e")
    fold("ĝğġģ", "g")
    fold("ìíîïĩīĭįı", "i")
    fold("ł", "l")
    fold("ñńņň", "n")
    fold("òóôõöøōŏő", "o")
    fold("ŕř", "r")
    fold("śŝşšș", "s")
    fold("ţťț", "t")
    fold("ùúûüũūŭůűų", "u")
    fold("ýÿ", "y")
    fold("źżž", "z")
    fold("ß", "ss")
    fold("æ", "ae")
    fold("œ", "oe")
}

private fun sportsTokens(value: String): List<String> {
    val tokens = ArrayList<String>(8)
    val word = StringBuilder()
    fun flush() {
        if (word.isEmpty()) return
        val token = word.toString()
        word.clear()
        if (token in sportsNoiseTokens) return
        val expanded = tokenAliases[token]
        val first = expanded?.first() ?: token
        if ((first == "united" || first == "city") && tokens.lastOrNull() == "man") tokens[tokens.lastIndex] = "manchester"
        if (expanded != null) tokens += expanded else tokens += token
    }
    value.forEach { raw ->
        val char = raw.lowercaseChar()
        when {
            char in 'a'..'z' || char in '0'..'9' -> word.append(char)
            !char.isLetterOrDigit() -> flush()
            else -> word.append(foldedLetters[char] ?: char)
        }
    }
    flush()
    return tokens
}

internal fun normalizeSportsName(value: String): String = sportsTokens(value).joinToString(" ")

private fun padded(value: String): String = " $value "

private fun hasPhrase(paddedText: String, phrase: String): Boolean = paddedText.contains(" $phrase ")

internal fun sportsTeamKeys(vararg names: String?): List<String> = names
    .filterNotNull()
    .flatMap { name ->
        val tokens = sportsTokens(name)
        listOf(tokens.joinToString(" "), tokens.filterNot { it in teamNoiseTokens }.joinToString(" "))
    }
    .filter { it.length >= 3 }
    .distinct()

internal val LiveTvSportsCompetitor.matchKeys: List<String>
    get() = sportsTeamKeys(name, shortName, *aliases.toTypedArray())

enum class LiveTvSportsMatchReason { Guide, ChannelName, Broadcaster }

data class LiveTvSportsChannelMatch(
    val channel: LiveTvChannel,
    val reason: LiveTvSportsMatchReason,
    val program: LiveTvEpgProgram? = null,
)

internal class LiveTvSportsMatcher(
    private val channels: List<LiveTvChannel>,
    private val epgPrograms: Map<String, List<LiveTvEpgProgram>>,
) {
    private val names: List<String> = channels.map { padded(normalizeSportsName(it.name)) }
    private val channelsByToken: Map<String, List<Int>> = buildMap<String, MutableList<Int>> {
        names.forEachIndexed { index, name ->
            name.split(' ').forEach { token ->
                if (token.isEmpty()) return@forEach
                val list = getOrPut(token) { mutableListOf() }
                if (list.lastOrNull() != index) list += index
            }
        }
    }
    private val results = HashMap<String, List<LiveTvSportsChannelMatch>>()

    private val channelsById: Map<String, LiveTvChannel> = channels.associateBy { it.id }
    private val hasCatchup: Boolean = channels.any { it.catchup != null }

    fun matchCatchup(
        events: List<LiveTvSportsEvent>,
        airings: Map<String, List<SportsGuideAiring>>,
        nowMillis: Long,
        checkActive: () -> Unit = {},
    ): Map<String, List<LiveTvSportsChannelMatch>> {
        if (!hasCatchup) return emptyMap()
        val finished = events.filter { it.state == LiveTvSportsState.Finished }
        if (finished.isEmpty()) return emptyMap()
        val guide = matchGuide(finished, checkActive)
        return finished.associate { event ->
            checkActive()
            val fromGuide = rank(event, guide[event.matchSignature].orEmpty()) { index ->
                channels[index].catchup?.covers(event.startMillis, nowMillis) == true
            }
            val remembered = airings[event.key].orEmpty().mapNotNull { airing ->
                val channel = channelsById[airing.channelId] ?: return@mapNotNull null
                if (channel.catchup?.covers(airing.startMillis, nowMillis) != true) return@mapNotNull null
                LiveTvSportsChannelMatch(
                    channel = channel,
                    reason = LiveTvSportsMatchReason.Guide,
                    program = LiveTvEpgProgram(airing.title, airing.startMillis, airing.endMillis),
                )
            }
            event.key to (fromGuide.filter { it.program != null } + remembered + fromGuide)
                .distinctBy { it.channel.id }
                .take(MAX_CHANNELS)
        }.filterValues { it.isNotEmpty() }
    }

    fun match(events: List<LiveTvSportsEvent>, checkActive: () -> Unit = {}): Map<String, List<LiveTvSportsChannelMatch>> {
        val wanted = events.filter { it.state != LiveTvSportsState.Finished }.associateBy { it.matchSignature }
        val missing = wanted.filterKeys { it !in results }
        if (missing.isNotEmpty()) {
            val guide = matchGuide(missing.values.toList(), checkActive)
            missing.forEach { (signature, event) ->
                checkActive()
                results[signature] = rank(event, guide[signature].orEmpty())
            }
        }
        return wanted.values.associate { it.key to results[it.matchSignature].orEmpty() }
    }

    private fun candidates(phrase: String): List<Int> {
        val rarest = phrase.split(' ').minByOrNull { channelsByToken[it]?.size ?: 0 } ?: return emptyList()
        return channelsByToken[rarest].orEmpty().filter { hasPhrase(names[it], phrase) }
    }

    private fun rank(
        event: LiveTvSportsEvent,
        guide: Map<Int, LiveTvEpgProgram>,
        isEligible: (Int) -> Boolean = { true },
    ): List<LiveTvSportsChannelMatch> {
        val scores = HashMap<Int, Int>()
        fun score(index: Int, value: Int) {
            if (value > (scores[index] ?: 0)) scores[index] = value
        }
        guide.keys.forEach { score(it, 5) }
        if (event.competitors.size == 2) {
            val home = event.competitors[1].matchKeys
            event.competitors[0].matchKeys.flatMap(::candidates).distinct()
                .filter { index -> home.any { hasPhrase(names[index], it) } }
                .forEach { score(it, 4) }
        }
        event.broadcasts.map(::normalizeSportsName).filter { it.length >= 3 }.distinct().forEach { broadcaster ->
            candidates(broadcaster).forEach { index -> score(index, if (names[index] == padded(broadcaster)) 3 else 2) }
        }
        event.league.channelKeywords.map(::normalizeSportsName).forEach { keyword ->
            candidates(keyword).forEach { score(it, 1) }
        }
        return scores.entries
            .filter { isEligible(it.key) }
            .sortedWith(
                compareByDescending<Map.Entry<Int, Int>> { it.value }
                    .thenBy { channels[it.key].name.length }
                    .thenBy { it.key },
            )
            .take(MAX_CHANNELS)
            .map { (index, value) ->
                LiveTvSportsChannelMatch(
                    channel = channels[index],
                    reason = when (value) {
                        5 -> LiveTvSportsMatchReason.Guide
                        4, 1 -> LiveTvSportsMatchReason.ChannelName
                        else -> LiveTvSportsMatchReason.Broadcaster
                    },
                    program = guide[index],
                )
            }
    }

    private class GuideTarget(val event: LiveTvSportsEvent, val sides: List<List<String>>)

    private fun matchGuide(
        events: List<LiveTvSportsEvent>,
        checkActive: () -> Unit,
    ): Map<String, Map<Int, LiveTvEpgProgram>> {
        if (epgPrograms.isEmpty()) return emptyMap()
        val targets = HashMap<String, MutableList<GuideTarget>>()
        var from = Long.MAX_VALUE
        var until = Long.MIN_VALUE
        events.forEach { event ->
            val sides = when {
                event.competitors.size == 2 -> event.competitors.map { it.matchKeys }
                else -> listOf(event.league.channelKeywords.map(::normalizeSportsName))
            }
            if (sides.any { it.isEmpty() }) return@forEach
            val target = GuideTarget(event, sides)
            sides.first().mapTo(mutableSetOf()) { key -> key.split(' ').maxBy { it.length } }
                .forEach { token -> targets.getOrPut(token) { mutableListOf() } += target }
            from = minOf(from, event.startMillis)
            until = maxOf(until, event.startMillis)
        }
        if (targets.isEmpty()) return emptyMap()
        val texts = HashMap<String, List<String>>()
        val found = HashMap<String, MutableMap<Int, LiveTvEpgProgram>>()
        channels.forEachIndexed { index, channel ->
            if (index % 200 == 0) checkActive()
            epgPrograms[channel.id]?.forEach programs@{ program ->
                if (program.startMillis > until + AFTER_START || program.endMillis < from) return@programs
                if (program.endMillis - program.startMillis > MAX_PROGRAM) return@programs
                val description = program.description?.take(DESCRIPTION_LENGTH).orEmpty()
                val tokens = texts.getOrPut("${program.title}\n$description") {
                    val title = sportsTokens(program.title)
                    if (title.any { it in repeatTokens }) emptyList() else title + "|" + sportsTokens(description)
                }
                if (tokens.isEmpty()) return@programs
                var text: String? = null
                tokens.forEach { token ->
                    targets[token]?.forEach { target ->
                        val event = target.event
                        val covers = program.startMillis >= event.startMillis - BEFORE_START &&
                            program.startMillis <= event.startMillis + AFTER_START &&
                            program.endMillis > event.startMillis + MIN_OVERLAP
                        if (covers) {
                            val padded = text ?: padded(tokens.joinToString(" ")).also { text = it }
                            if (target.sides.all { side -> side.any { hasPhrase(padded, it) } }) {
                                found.getOrPut(event.matchSignature) { mutableMapOf() }.getOrPut(index) { program }
                            }
                        }
                    }
                }
            }
        }
        return found
    }

    private companion object {
        const val MAX_CHANNELS = 12
        const val DESCRIPTION_LENGTH = 160
        const val BEFORE_START = 90 * MINUTE
        const val AFTER_START = 45 * MINUTE
        const val MIN_OVERLAP = 20 * MINUTE
        const val MAX_PROGRAM = 10 * HOUR
    }
}

internal val LiveTvSportsEvent.matchSignature: String
    get() = "$key:$startMillis:${competitors.joinToString("|") { it.name }}"

internal class LiveTvSportsAddonMatcher(addonEvents: List<LiveTvSportsAddonEvent>) {
    private class Candidate(val event: LiveTvSportsAddonEvent, val sides: List<List<String>>)

    private val candidates = addonEvents.map { event -> Candidate(event, event.teams.take(2).map { sportsTeamKeys(it) }) }
        .filter { candidate -> candidate.sides.size == 2 && candidate.sides.all { it.isNotEmpty() } }

    fun match(events: List<LiveTvSportsEvent>, nowMillis: Long): Map<String, List<LiveTvSportsAddonEvent>> {
        if (candidates.isEmpty()) return emptyMap()
        return events.mapNotNull { event ->
            matchEvent(event, nowMillis).takeIf { it.isNotEmpty() }?.let { event.key to it }
        }.toMap()
    }

    private fun matchEvent(event: LiveTvSportsEvent, nowMillis: Long): List<LiveTvSportsAddonEvent> {
        if (event.competitors.size < 2) return emptyList()
        if (event.state != LiveTvSportsState.Live && abs(event.startMillis - nowMillis) > LISTING_WINDOW) return emptyList()
        val sides = event.competitors.map { it.matchKeys }
        val lastDay = if (event.canLastDays) maxOf(event.startMillis, nowMillis) else event.startMillis
        val listedTimes = event.startMillis - TIME_TOLERANCE..lastDay + TIME_TOLERANCE
        return candidates
            .filter { candidate ->
                val time = candidate.event.timeMillis
                (time == null || time in listedTimes) && sameTeams(sides, candidate.sides)
            }
            .map { it.event }
            .distinctBy { "${it.addonName}:${it.id}" }
            .take(MAX_ENTRIES)
    }

    private companion object {
        const val LISTING_WINDOW = 36 * HOUR
        const val TIME_TOLERANCE = 20 * HOUR
        const val MAX_ENTRIES = 12
    }
}

private val LiveTvSportsEvent.canLastDays: Boolean
    get() = league.category == LiveTvSportsCategory.Cricket && state == LiveTvSportsState.Live

private fun sameTeams(event: List<List<String>>, other: List<List<String>>): Boolean =
    (sameTeam(event[0], other[0]) && sameTeam(event[1], other[1])) ||
        (sameTeam(event[0], other[1]) && sameTeam(event[1], other[0]))

private fun sameTeam(a: List<String>, b: List<String>): Boolean = a.any { left ->
    b.any { right -> left == right || hasPhrase(padded(left), right) || hasPhrase(padded(right), left) }
}

internal fun isReplayOf(event: LiveTvSportsEvent, item: LiveTvSportsAddonEvent, nowMillis: Long): Boolean {
    val time = item.timeMillis
    val rightTime = when {
        time == null -> nowMillis - event.startMillis <= 10 * 24 * HOUR
        item.isDayOnly -> abs(time - event.startMillis) <= 30 * HOUR
        else -> abs(time - event.startMillis) <= 36 * HOUR
    }
    if (!rightTime) return false
    if (event.competitors.size == 2 && item.teams.size >= 2) {
        val teams = item.teams.take(2).map { sportsTeamKeys(it) }
        if (sameTeams(event.competitors.map { it.matchKeys }, teams)) return true
    }
    return titleNames(event, item.name)
}

internal fun titleNames(event: LiveTvSportsEvent, title: String): Boolean {
    val name = padded(normalizeSportsName(title))
    if (event.competitors.size == 2) {
        return event.competitors.all { competitor -> competitor.matchKeys.any { hasPhrase(name, it) } }
    }
    val words = sportsTokens(event.name).filter { it.length >= 4 }.distinct()
    if (words.size < 2) return false
    val hits = words.count { hasPhrase(name, it) }
    return hits >= 2 && hits * 10 >= words.size * 6
}

private val sportNames: List<Pair<String, LiveTvSportsCategory>> = listOf(
    "american football" to LiveTvSportsCategory.Football,
    "college football" to LiveTvSportsCategory.Football,
    "nfl" to LiveTvSportsCategory.Football,
    "ncaaf" to LiveTvSportsCategory.Football,
    "cfl" to LiveTvSportsCategory.Football,
    "aussie rules" to LiveTvSportsCategory.AustralianFootball,
    "afl" to LiveTvSportsCategory.AustralianFootball,
    "ice hockey" to LiveTvSportsCategory.Hockey,
    "hockey" to LiveTvSportsCategory.Hockey,
    "nhl" to LiveTvSportsCategory.Hockey,
    "premier league" to LiveTvSportsCategory.Soccer,
    "champions league" to LiveTvSportsCategory.Soccer,
    "europa league" to LiveTvSportsCategory.Soccer,
    "la liga" to LiveTvSportsCategory.Soccer,
    "serie a" to LiveTvSportsCategory.Soccer,
    "bundesliga" to LiveTvSportsCategory.Soccer,
    "ligue 1" to LiveTvSportsCategory.Soccer,
    "football" to LiveTvSportsCategory.Soccer,
    "soccer" to LiveTvSportsCategory.Soccer,
    "basketball" to LiveTvSportsCategory.Basketball,
    "nba" to LiveTvSportsCategory.Basketball,
    "wnba" to LiveTvSportsCategory.Basketball,
    "baseball" to LiveTvSportsCategory.Baseball,
    "mlb" to LiveTvSportsCategory.Baseball,
    "formula 1" to LiveTvSportsCategory.Racing,
    "motorsport" to LiveTvSportsCategory.Racing,
    "motorsports" to LiveTvSportsCategory.Racing,
    "racing" to LiveTvSportsCategory.Racing,
    "f1" to LiveTvSportsCategory.Racing,
    "motogp" to LiveTvSportsCategory.Racing,
    "nascar" to LiveTvSportsCategory.Racing,
    "tennis" to LiveTvSportsCategory.Tennis,
    "boxing" to LiveTvSportsCategory.Fighting,
    "mma" to LiveTvSportsCategory.Fighting,
    "ufc" to LiveTvSportsCategory.Fighting,
    "fighting" to LiveTvSportsCategory.Fighting,
    "fight" to LiveTvSportsCategory.Fighting,
    "golf" to LiveTvSportsCategory.Golf,
    "cricket" to LiveTvSportsCategory.Cricket,
    "rugby" to LiveTvSportsCategory.Rugby,
    "volleyball" to LiveTvSportsCategory.Volleyball,
    "lacrosse" to LiveTvSportsCategory.Lacrosse,
)

private fun sportsNamedIn(text: String): Set<LiveTvSportsCategory> {
    var rest = padded(normalizeSportsName(text))
    val found = mutableSetOf<LiveTvSportsCategory>()
    sportNames.forEach { (name, category) ->
        if (hasPhrase(rest, name)) {
            found += category
            rest = rest.replace(" $name ", " ")
        }
    }
    return found
}

private val leagueHints = listOf(
    "premier league", "champions league", "europa league", "la liga", "laliga", "serie a", "bundesliga", "ligue 1",
    "epl", "ucl", "uefa", "mls", "nfl", "ncaaf", "ncaab", "cfl", "nba", "wnba", "euroleague", "nhl", "mlb",
    "formula 1", "f1", "motogp", "nascar", "indycar", "atp", "wta", "ufc", "pga", "ipl", "nrl", "afl",
)

internal fun replayCatalogRank(catalog: LiveTvSportsAddonCatalog, event: LiveTvSportsEvent, daysAgo: Int): Int {
    val text = "${catalog.catalogId} ${catalog.catalogName}"
    val name = padded(normalizeSportsName(text))
    val sports = sportsNamedIn(text)
    if (sports.isNotEmpty() && event.league.category !in sports) return -1
    var rank = 10 + if (sports.isNotEmpty()) 4 else 0
    if (hasPhrase(name, normalizeSportsName(event.league.label))) {
        rank += 8
    } else if (leagueHints.any { hasPhrase(name, it) }) {
        rank -= 3
    }
    fun fits(wanted: IntRange, tolerated: IntRange = wanted): Boolean {
        if (daysAgo in wanted) rank += 3
        return daysAgo in tolerated
    }
    val fitsDay = when {
        hasPhrase(name, "today") -> fits(0..0, 0..1)
        hasPhrase(name, "yesterday") -> fits(1..1, 0..2)
        hasPhrase(name, "week") -> fits(0..7, 0..8)
        else -> true
    }
    return if (fitsDay) rank else -1
}

internal fun replayGenre(catalog: LiveTvSportsAddonCatalog, event: LiveTvSportsEvent): String? {
    val options = catalog.genres
    return options.firstOrNull { normalizeSportsName(it) == normalizeSportsName(event.league.label) }
        ?: options.firstOrNull { event.league.category in sportsNamedIn(it) }
        ?: options.firstOrNull { it.trim().equals("all", ignoreCase = true) }
}

private val monthNames = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
private val isoTime = Regex("""\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}(?::\d{2})?""")
private val writtenTime = Regex("""(\d{1,2})\s+([A-Za-z]{3})[a-z]*\s+(\d{4})\D{1,6}(\d{1,2}):(\d{2})\s*(?:UTC|GMT)(?![+\-\s]*\d)""")
private val dayFirst = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+([A-Za-z]{3})[a-z]*\.?,?\s+(\d{4})\b""")
private val monthFirst = Regex("""\b([A-Za-z]{3})[a-z]*\.?\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+(\d{4})\b""")
private val isoDate = Regex("""\b(\d{4}-\d{2}-\d{2})\b""")

private fun writtenDate(year: String, month: String, day: String, time: String): Long? {
    val index = monthNames.indexOf(month.lowercase())
    if (index < 0) return null
    val date = "$year-${(index + 1).toString().padStart(2, '0')}-${day.padStart(2, '0')}"
    return parseEspnDate("${date}T$time")
}

internal class SportsAddonTime(val millis: Long, val isDayOnly: Boolean)

internal fun parseSportsAddonTime(texts: List<String>): SportsAddonTime? {
    texts.forEach { text ->
        writtenTime.find(text)?.groupValues?.let { g ->
            writtenDate(g[3], g[2], g[1], "${g[4].padStart(2, '0')}:${g[5]}")?.let { return SportsAddonTime(it, false) }
        }
        isoTime.find(text)?.value?.let { value ->
            parseEspnDate(value.replace(' ', 'T'))?.let { return SportsAddonTime(it, false) }
        }
    }
    texts.forEach { text ->
        monthFirst.find(text)?.groupValues?.let { g ->
            writtenDate(g[3], g[1], g[2], "12:00")?.let { return SportsAddonTime(it, true) }
        }
        dayFirst.find(text)?.groupValues?.let { g ->
            writtenDate(g[3], g[2], g[1], "12:00")?.let { return SportsAddonTime(it, true) }
        }
        isoDate.find(text)?.value?.let { value ->
            parseEspnDate("${value}T12:00")?.let { return SportsAddonTime(it, true) }
        }
    }
    return null
}
