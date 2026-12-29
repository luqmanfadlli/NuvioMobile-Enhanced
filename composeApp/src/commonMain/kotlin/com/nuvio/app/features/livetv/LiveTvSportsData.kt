package com.nuvio.app.features.livetv

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

enum class LiveTvSportsCategory {
    Soccer,
    Football,
    Basketball,
    Baseball,
    Cricket,
    Fighting,
    Hockey,
    Tennis,
    Racing,
    Rugby,
    Golf,
    Volleyball,
    AustralianFootball,
    Lacrosse,
}

enum class LiveTvSportsFeed { Matches, Tennis, Racing, Cricket, MotoGp }

data class LiveTvSportsLeague(
    val id: String,
    val label: String,
    val path: String,
    val category: LiveTvSportsCategory,
    val feed: LiveTvSportsFeed = LiveTvSportsFeed.Matches,
    val query: String = "",
    val channelKeywords: List<String> = emptyList(),
)

private fun soccer(id: String, label: String) =
    LiveTvSportsLeague(id, label, "soccer/$id", LiveTvSportsCategory.Soccer)

private fun espn(
    sport: String,
    slug: String,
    label: String,
    category: LiveTvSportsCategory,
    feed: LiveTvSportsFeed = LiveTvSportsFeed.Matches,
    query: String = "",
    channelKeywords: List<String> = emptyList(),
    id: String = slug,
) = LiveTvSportsLeague(id, label, "$sport/$slug", category, feed, query, channelKeywords)

internal val liveTvSportsLeagues: List<LiveTvSportsLeague> = listOf(
    soccer("eng.1", "Premier League"),
    soccer("esp.1", "LaLiga"),
    soccer("ita.1", "Serie A"),
    soccer("ger.1", "Bundesliga"),
    soccer("fra.1", "Ligue 1"),
    soccer("uefa.champions", "Champions League"),
    soccer("uefa.europa", "Europa League"),
    soccer("uefa.europa.conf", "Conference League"),
    soccer("idn.1", "Super League Indonesia"),
    soccer("fifa.world", "FIFA World Cup"),
    espn("football", "nfl", "NFL", LiveTvSportsCategory.Football),
    espn("basketball", "nba", "NBA", LiveTvSportsCategory.Basketball),
    espn("baseball", "mlb", "MLB", LiveTvSportsCategory.Baseball),
    espn("hockey", "nhl", "NHL", LiveTvSportsCategory.Hockey),
    espn("mma", "ufc", "UFC", LiveTvSportsCategory.Fighting, channelKeywords = listOf("ufc")),
    espn("racing", "f1", "Formula 1", LiveTvSportsCategory.Racing, LiveTvSportsFeed.Racing, channelKeywords = listOf("f1", "formula 1")),
    LiveTvSportsLeague(
        id = "motogp",
        label = "MotoGP",
        path = "",
        category = LiveTvSportsCategory.Racing,
        feed = LiveTvSportsFeed.MotoGp,
        channelKeywords = listOf("motogp", "moto gp"),
    ),
    espn("tennis", "atp", "ATP", LiveTvSportsCategory.Tennis, LiveTvSportsFeed.Tennis),
    espn("tennis", "wta", "WTA", LiveTvSportsCategory.Tennis, LiveTvSportsFeed.Tennis),
    LiveTvSportsLeague("cricket", "Cricket", "cricket", LiveTvSportsCategory.Cricket, LiveTvSportsFeed.Cricket),
    soccer("eng.2", "EFL Championship"),
    soccer("eng.fa", "FA Cup"),
    soccer("eng.league_cup", "Carabao Cup"),
    soccer("eng.w.1", "Women's Super League"),
    soccer("esp.2", "LaLiga 2"),
    soccer("esp.copa_del_rey", "Copa del Rey"),
    soccer("esp.super_cup", "Supercopa de España"),
    soccer("ita.2", "Serie B"),
    soccer("ita.coppa_italia", "Coppa Italia"),
    soccer("ita.super_cup", "Supercoppa Italiana"),
    soccer("ger.2", "2. Bundesliga"),
    soccer("ger.dfb_pokal", "DFB-Pokal"),
    soccer("fra.coupe_de_france", "Coupe de France"),
    soccer("ned.1", "Eredivisie"),
    soccer("por.1", "Primeira Liga"),
    soccer("bel.1", "Belgian Pro League"),
    soccer("sco.1", "Scottish Premiership"),
    soccer("tur.1", "Süper Lig"),
    soccer("ksa.1", "Saudi Pro League"),
    soccer("usa.1", "MLS"),
    soccer("mex.1", "Liga MX"),
    soccer("bra.1", "Brasileirão"),
    soccer("arg.1", "Liga Profesional Argentina"),
    soccer("jpn.1", "J1 League"),
    soccer("aus.1", "A-League"),
    soccer("ind.1", "Indian Super League"),
    soccer("tha.1", "Thai League 1"),
    soccer("mys.1", "Malaysia Super League"),
    soccer("uefa.super_cup", "UEFA Super Cup"),
    soccer("uefa.nations", "UEFA Nations League"),
    soccer("uefa.euro", "UEFA Euro"),
    soccer("uefa.euroq", "Euro Qualifying"),
    soccer("uefa.wchampions", "Women's Champions League"),
    soccer("fifa.cwc", "FIFA Club World Cup"),
    soccer("fifa.wwc", "FIFA Women's World Cup"),
    soccer("fifa.worldq.uefa", "World Cup Qualifying: UEFA"),
    soccer("fifa.worldq.afc", "World Cup Qualifying: AFC"),
    soccer("fifa.worldq.conmebol", "World Cup Qualifying: CONMEBOL"),
    soccer("fifa.friendly", "International Friendlies"),
    soccer("conmebol.libertadores", "Copa Libertadores"),
    soccer("conmebol.sudamericana", "Copa Sudamericana"),
    soccer("conmebol.america", "Copa América"),
    soccer("concacaf.champions", "CONCACAF Champions Cup"),
    soccer("afc.champions", "AFC Champions League Elite"),
    soccer("afc.cup", "AFC Champions League Two"),
    soccer("afc.asian.cup", "AFC Asian Cup"),
    soccer("caf.nations", "Africa Cup of Nations"),
    espn("football", "college-football", "NCAA Football", LiveTvSportsCategory.Football, query = "&groups=80"),
    espn("football", "ufl", "UFL", LiveTvSportsCategory.Football),
    espn("football", "cfl", "CFL", LiveTvSportsCategory.Football),
    espn("basketball", "mens-college-basketball", "NCAA Men's Basketball", LiveTvSportsCategory.Basketball),
    espn("basketball", "womens-college-basketball", "NCAA Women's Basketball", LiveTvSportsCategory.Basketball),
    espn("basketball", "wnba", "WNBA", LiveTvSportsCategory.Basketball),
    espn("basketball", "nba-development", "NBA G League", LiveTvSportsCategory.Basketball),
    espn("basketball", "nbl", "NBL Australia", LiveTvSportsCategory.Basketball),
    espn("basketball", "fiba", "FIBA World Cup", LiveTvSportsCategory.Basketball),
    espn("baseball", "college-baseball", "NCAA Baseball", LiveTvSportsCategory.Baseball),
    espn("baseball", "caribbean-series", "Caribbean Series", LiveTvSportsCategory.Baseball),
    espn("baseball", "dominican-winter-league", "Dominican Winter League", LiveTvSportsCategory.Baseball),
    espn("hockey", "mens-college-hockey", "NCAA Men's Hockey", LiveTvSportsCategory.Hockey),
    espn("hockey", "pwhl", "PWHL", LiveTvSportsCategory.Hockey),
    espn("mma", "pfl", "PFL", LiveTvSportsCategory.Fighting, channelKeywords = listOf("pfl")),
    espn("racing", "nascar-premier", "NASCAR Cup", LiveTvSportsCategory.Racing, LiveTvSportsFeed.Racing, channelKeywords = listOf("nascar")),
    espn("racing", "nascar-secondary", "NASCAR O'Reilly Series", LiveTvSportsCategory.Racing, LiveTvSportsFeed.Racing, channelKeywords = listOf("nascar")),
    espn("racing", "nascar-truck", "NASCAR Trucks", LiveTvSportsCategory.Racing, LiveTvSportsFeed.Racing, channelKeywords = listOf("nascar")),
    espn("racing", "irl", "IndyCar", LiveTvSportsCategory.Racing, LiveTvSportsFeed.Racing, channelKeywords = listOf("indycar")),
    espn("rugby", "180659", "Six Nations", LiveTvSportsCategory.Rugby, id = "rugby.six_nations"),
    espn("rugby", "244293", "The Rugby Championship", LiveTvSportsCategory.Rugby, id = "rugby.championship"),
    espn("rugby", "164205", "Rugby World Cup", LiveTvSportsCategory.Rugby, id = "rugby.world_cup"),
    espn("rugby", "271937", "Rugby Champions Cup", LiveTvSportsCategory.Rugby, id = "rugby.champions_cup"),
    espn("rugby", "267979", "Premiership Rugby", LiveTvSportsCategory.Rugby, id = "rugby.premiership"),
    espn("rugby", "270557", "United Rugby Championship", LiveTvSportsCategory.Rugby, id = "rugby.urc"),
    espn("rugby", "270559", "Top 14", LiveTvSportsCategory.Rugby, id = "rugby.top14"),
    espn("rugby", "242041", "Super Rugby Pacific", LiveTvSportsCategory.Rugby, id = "rugby.super_rugby"),
    espn("rugby", "289262", "Major League Rugby", LiveTvSportsCategory.Rugby, id = "rugby.mlr"),
    espn("rugby-league", "3", "NRL", LiveTvSportsCategory.Rugby, id = "nrl"),
    espn("golf", "pga", "PGA Tour", LiveTvSportsCategory.Golf),
    espn("golf", "lpga", "LPGA", LiveTvSportsCategory.Golf),
    espn("golf", "eur", "DP World Tour", LiveTvSportsCategory.Golf),
    espn("golf", "liv", "LIV Golf", LiveTvSportsCategory.Golf),
    espn("volleyball", "womens-college-volleyball", "NCAA Women's Volleyball", LiveTvSportsCategory.Volleyball),
    espn("volleyball", "mens-college-volleyball", "NCAA Men's Volleyball", LiveTvSportsCategory.Volleyball),
    espn("australian-football", "afl", "AFL", LiveTvSportsCategory.AustralianFootball),
    espn("lacrosse", "pll", "PLL", LiveTvSportsCategory.Lacrosse),
    espn("lacrosse", "nll", "NLL", LiveTvSportsCategory.Lacrosse),
)

internal const val LiveTvSportsPriorityLeagues = 20

enum class LiveTvSportsState { Upcoming, Live, Finished }

data class LiveTvSportsCompetitor(
    val name: String,
    val shortName: String,
    val logoUrl: String?,
    val score: String?,
    val isHome: Boolean,
    val isWinner: Boolean,
    val teamId: String? = null,
    val aliases: List<String> = emptyList(),
)

data class LiveTvSportsEvent(
    val id: String,
    val league: LiveTvSportsLeague,
    val name: String,
    val startMillis: Long,
    val state: LiveTvSportsState,
    val statusDetail: String,
    val competitors: List<LiveTvSportsCompetitor>,
    val broadcasts: List<String>,
    val competition: String? = null,
) {
    val key: String
        get() = "${league.id}:$id"
}

data class LiveTvSportsUiState(
    val isLoading: Boolean = false,
    val hasLoaded: Boolean = false,
    val errorMessage: String? = null,
    val isLoadingDay: Boolean = false,
    val events: List<LiveTvSportsEvent> = emptyList(),
)

private const val MINUTE_MILLIS = 60_000L

internal fun liveTvSportsMaxAgeMillis(
    league: LiveTvSportsLeague,
    events: List<LiveTvSportsEvent>,
    failed: Boolean,
): Long = when {
    failed -> 5 * MINUTE_MILLIS
    events.any { it.state == LiveTvSportsState.Live } ->
        if (league.feed == LiveTvSportsFeed.Tennis || league.category == LiveTvSportsCategory.Golf) 5 * MINUTE_MILLIS else MINUTE_MILLIS
    events.isNotEmpty() -> 5 * MINUTE_MILLIS
    else -> 60 * MINUTE_MILLIS
}

internal fun parseEspnCalendar(root: JsonObject): Set<String>? {
    val league = root.arr("leagues").objects().firstOrNull() ?: return null
    if (league.str("calendarType") != "day" || league.str("calendarIsWhitelist") != "true") return null
    return league.arr("calendar")
        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.take(10)?.replace("-", "")?.takeIf { day -> day.length == 8 } }
        .toSet()
        .takeIf { it.isNotEmpty() }
}

internal fun calendarHasNoGames(calendar: Set<String>?, days: List<String>): Boolean {
    if (calendar.isNullOrEmpty() || days.isEmpty()) return false
    return days.none { it in calendar } && days.first() >= calendar.min() && days.last() <= calendar.max()
}

internal fun parseEspnSchedule(root: JsonObject, league: LiveTvSportsLeague): List<LiveTvSportsEvent> =
    root.arr("events").objects().mapNotNull { event ->
        runCatching {
            val game = event.arr("competitions").objects().firstOrNull()
            val source = event.obj("league") ?: game?.obj("league")
            parseEspnEvent(event, scheduleLeague(source, league), null)
        }.getOrNull()
    }

private fun scheduleLeague(source: JsonObject?, league: LiveTvSportsLeague): LiveTvSportsLeague {
    val slug = source?.str("slug") ?: return league
    val sport = league.path.substringBefore('/')
    val path = "$sport/$slug"
    return liveTvSportsLeagues.firstOrNull { it.path == path }
        ?: LiveTvSportsLeague(slug, source.str("name") ?: source.str("shortName") ?: league.label, path, league.category, league.feed)
}

data class LiveTvSportsTeam(
    val id: String,
    val leagueId: String,
    val name: String,
    val logoUrl: String?,
) {
    val key: String
        get() = liveTvSportsTeamKey(leagueId, id)
}

private val leaguesById = liveTvSportsLeagues.associateBy { it.id }

internal fun liveTvSportsLeague(id: String): LiveTvSportsLeague? = leaguesById[id]

internal val LiveTvSportsLeague.hasTeams: Boolean
    get() = path.contains('/') && feed == LiveTvSportsFeed.Matches &&
        category != LiveTvSportsCategory.Fighting && category != LiveTvSportsCategory.Golf

internal fun liveTvSportsTeamKey(leagueId: String, teamId: String): String {
    val league = leaguesById[leagueId]
    val shared = league?.category == LiveTvSportsCategory.Soccer || league?.path?.startsWith("rugby/") == true
    return "${if (shared) league.path.substringBefore('/') else leagueId}:$teamId"
}

internal fun LiveTvSportsEvent.teamKey(competitor: LiveTvSportsCompetitor): String? {
    val teamId = competitor.teamId ?: return null
    val sport = league.path.substringBefore('/')
    return if (sport == "soccer" || sport == "rugby") "$sport:$teamId" else liveTvSportsTeamKey(league.id, teamId)
}

internal fun parseEspnTeams(root: JsonObject, league: LiveTvSportsLeague): List<LiveTvSportsTeam> =
    root.arr("sports").objects()
        .flatMap { it.arr("leagues").objects() }
        .flatMap { it.arr("teams").objects() }
        .mapNotNull { entry ->
            val team = entry.obj("team") ?: return@mapNotNull null
            val id = team.str("id") ?: return@mapNotNull null
            val name = team.str("displayName") ?: team.str("name") ?: return@mapNotNull null
            LiveTvSportsTeam(id, league.id, name, compactEspnLogo(team.str("logo") ?: team.defaultLogo()))
        }
        .distinctBy { it.id }
        .sortedBy { it.name.lowercase() }

private fun JsonObject.defaultLogo(): String? = arr("logos").objects().firstNotNullOfOrNull { it.str("href") }

private const val ESPN_IMAGE_HOST = "https://a.espncdn.com/"

internal fun compactEspnLogo(url: String?): String? {
    if (url == null || !url.startsWith(ESPN_IMAGE_HOST + "i/")) return url
    val path = url.removePrefix(ESPN_IMAGE_HOST).substringBefore('?')
    return "${ESPN_IMAGE_HOST}combiner/i?img=/$path&w=96&h=96"
}

internal fun parseEspnScoreboard(root: JsonObject, league: LiveTvSportsLeague): List<LiveTvSportsEvent> {
    if (league.feed == LiveTvSportsFeed.Cricket) {
        return cricketSeries(root).flatMap { (series, events) -> parseEspnEvents(events, league, series) }
    }
    return parseEspnEvents(root.arr("events").objects(), league, null)
}

private fun parseEspnEvents(raw: List<JsonObject>, league: LiveTvSportsLeague, series: String?): List<LiveTvSportsEvent> {
    val candidates = raw.filter { it.str("id") != null }
    var firstFailure: String? = null
    val parsed = candidates.map { event ->
        runCatching {
            when (league.feed) {
                LiveTvSportsFeed.Tennis -> parseTennisMatches(event, league)
                LiveTvSportsFeed.Racing -> parseRaceSessions(event, league)
                else -> listOf(parseEspnEvent(event, league, series))
            }
        }.onFailure { if (firstFailure == null) firstFailure = it.message ?: it::class.simpleName }.getOrNull()
    }
    if (candidates.isNotEmpty() && parsed.all { it == null }) {
        error("0 of ${candidates.size} events readable${firstFailure?.let { " ($it)" }.orEmpty()}")
    }
    return parsed.filterNotNull().flatten()
}

private fun cricketSeries(node: JsonObject): List<Pair<String?, List<JsonObject>>> {
    val events = node.arr("events").objects()
    if (events.isNotEmpty()) {
        val name = node.arr("leagues").objects().firstOrNull()?.str("name") ?: node.str("name")
        return listOf(name to events)
    }
    return listOf("scores", "sports", "leagues").flatMap { key -> node.arr(key).objects().flatMap(::cricketSeries) }
}

private fun parseEspnEvent(event: JsonObject, league: LiveTvSportsLeague, series: String?): LiveTvSportsEvent {
    val competitions = event.arr("competitions").objects()
    val fighting = league.category == LiveTvSportsCategory.Fighting
    val competition = if (fighting) competitions.lastOrNull() else competitions.firstOrNull()
    val status = event.obj("status") ?: event.obj("fullStatus") ?: competition?.obj("status")
    val competitors = parseCompetitors(competition ?: event, league)
    return LiveTvSportsEvent(
        id = event.str("id") ?: error("missing id"),
        league = league,
        name = event.str("name") ?: event.str("shortName") ?: competitors.joinToString(" vs ") { it.name },
        startMillis = event.startMillis(),
        state = espnState(status, event.str("status")),
        statusDetail = espnStatusDetail(status),
        competitors = competitors,
        broadcasts = parseBroadcasts(competitions.ifEmpty { listOf(event) }),
        competition = series ?: event.str("name").takeIf { fighting },
    )
}

private fun parseTennisMatches(event: JsonObject, league: LiveTvSportsLeague): List<LiveTvSportsEvent> {
    val draw = if (league.id == "wta") "womens-singles" else "mens-singles"
    return event.arr("groupings").objects()
        .filter { it.obj("grouping")?.str("slug") == draw }
        .flatMap { it.arr("competitions").objects() }
        .mapNotNull { match ->
            val id = match.str("id") ?: return@mapNotNull null
            val competitors = parseCompetitors(match, league)
            if (competitors.size != 2 || competitors.any { it.name.equals("TBD", ignoreCase = true) }) return@mapNotNull null
            val status = match.obj("status")
            LiveTvSportsEvent(
                id = id,
                league = league,
                name = competitors.joinToString(" vs ") { it.name },
                startMillis = match.startMillis(),
                state = espnState(status, null),
                statusDetail = espnStatusDetail(status),
                competitors = competitors,
                broadcasts = parseBroadcasts(listOf(match)),
                competition = event.str("name"),
            )
        }
}

private val raceSessionNames = mapOf("qual" to "Qualifying", "ss" to "Sprint Qualifying", "sr" to "Sprint")

private fun parseRaceSessions(event: JsonObject, league: LiveTvSportsLeague): List<LiveTvSportsEvent> {
    val eventName = event.str("name") ?: event.str("shortName") ?: league.label
    return event.arr("competitions").objects().mapNotNull { session ->
        val id = session.str("id") ?: return@mapNotNull null
        val status = session.obj("status") ?: event.obj("status")
        val state = espnState(status, null)
        val label = session.obj("type")?.str("abbreviation")?.let { raceSessionNames[it.lowercase()] ?: it }
        val leader = session.arr("competitors").objects()
            .firstOrNull { it.str("order") == "1" }
            ?.obj("athlete")
            ?.let { it.str("shortName") ?: it.str("displayName") }
        LiveTvSportsEvent(
            id = id,
            league = league,
            name = listOfNotNull(eventName, label).joinToString(" – "),
            startMillis = session.startMillis(),
            state = state,
            statusDetail = if (state == LiveTvSportsState.Finished && leader != null) "P1 $leader" else espnStatusDetail(status),
            competitors = emptyList(),
            broadcasts = parseBroadcasts(listOf(session)),
        )
    }
}

private fun parseCompetitors(competition: JsonObject, league: LiveTvSportsLeague): List<LiveTvSportsCompetitor> {
    val parsed = competition.arr("competitors").objects().mapNotNull { item ->
        val team = item.obj("team")
        val athlete = item.obj("athlete")
        val name = team?.str("displayName") ?: athlete?.str("displayName") ?: item.str("displayName") ?: item.str("name")
            ?: return@mapNotNull null
        LiveTvSportsCompetitor(
            name = name,
            shortName = team?.str("shortDisplayName") ?: athlete?.str("shortName") ?: name,
            logoUrl = compactEspnLogo(
                team?.str("logo") ?: team?.defaultLogo() ?: athlete?.obj("flag")?.str("href") ?: item.str("logo"),
            ),
            score = when (league.feed) {
                LiveTvSportsFeed.Tennis -> item.arr("linescores").objects()
                    .takeIf { it.isNotEmpty() }
                    ?.count { it.str("winner") == "true" }
                    ?.toString()
                LiveTvSportsFeed.Cricket -> item.str("score")?.substringBefore(" (")
                else -> item.str("score") ?: item.obj("score")?.str("displayValue")
            },
            isHome = item.str("homeAway") == "home",
            isWinner = item.str("winner") == "true",
            teamId = team?.str("id"),
            aliases = listOfNotNull(
                team?.str("name"),
                athlete?.str("displayName")?.substringAfterLast(' ')?.takeIf { it.length >= 4 },
            ),
        )
    }
    return if (parsed.size == 2) parsed.sortedBy { if (it.isHome) 1 else 0 } else emptyList()
}

private fun parseBroadcasts(competitions: List<JsonObject>): List<String> = buildList {
    competitions.forEach { competition ->
        competition.arr("broadcasts").objects().forEach { broadcast ->
            broadcast.arr("names").forEach { name -> (name as? JsonPrimitive)?.contentOrNull?.let(::add) }
            broadcast.str("shortName")?.let(::add)
        }
        competition.arr("geoBroadcasts").objects().forEach { it.obj("media")?.str("shortName")?.let(::add) }
        competition.str("broadcast")?.split('/')?.let(::addAll)
    }
}.map(String::trim).filter(String::isNotBlank).distinctBy(String::lowercase)

private fun espnState(status: JsonObject?, plain: String?): LiveTvSportsState =
    when (status?.obj("type")?.str("state") ?: status?.str("state") ?: plain) {
        "in" -> LiveTvSportsState.Live
        "post" -> LiveTvSportsState.Finished
        else -> LiveTvSportsState.Upcoming
    }

private fun espnStatusDetail(status: JsonObject?): String {
    val type = status?.obj("type")
    return type?.str("shortDetail") ?: type?.str("detail") ?: type?.str("description").orEmpty()
}

private fun JsonObject.startMillis(): Long {
    val raw = str("date") ?: str("startDate")
    return raw?.let(::parseEspnDate) ?: error("unreadable date: $raw")
}

private val espnDateRegex = Regex("""(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?""")

internal fun parseEspnDate(value: String): Long? {
    val match = espnDateRegex.find(value) ?: return null
    val g = match.groupValues
    val year = g[1].toInt()
    val month = g[2].toInt()
    val day = g[3].toInt()
    val hour = g[4].toInt()
    val minute = g[5].toInt()
    val second = g.getOrNull(6)?.toIntOrNull() ?: 0
    val y = if (month <= 2) year - 1 else year
    val era = (if (y >= 0) y else y - 399) / 400
    val yoe = y - era * 400
    val mp = if (month > 2) month - 3 else month + 9
    val doy = (153 * mp + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    val days = era * 146097L + doe - 719468L
    return ((days * 24 + hour) * 60 + minute) * 60_000L + second * 1000L
}

internal data class MotoGpEvent(val id: String, val name: String, val firstDay: String, val lastDay: String, val zoneId: String)

internal fun parseMotoGpSeasonId(root: JsonElement): String? =
    (root as? JsonArray).orEmpty().toList().objects().firstOrNull { it.str("current") == "true" }?.str("id")

internal fun parseMotoGpEvents(root: JsonElement): List<MotoGpEvent> =
    (root as? JsonArray).orEmpty().toList().objects().mapNotNull { event ->
        if (event.str("test") == "true") return@mapNotNull null
        val id = event.str("id") ?: return@mapNotNull null
        val firstDay = event.str("date_start")?.take(10) ?: return@mapNotNull null
        val lastDay = event.str("date_end")?.take(10) ?: firstDay
        val circuit = event.obj("circuit")
        MotoGpEvent(
            id = id,
            name = event.str("sponsored_name") ?: event.str("name") ?: "MotoGP",
            firstDay = firstDay,
            lastDay = lastDay,
            zoneId = motoGpZone(
                country = event.obj("country")?.str("iso"),
                place = listOfNotNull(circuit?.str("place"), circuit?.str("name")).joinToString(" "),
            ),
        )
    }

private val motoGpZones = mapOf(
    "TH" to "Asia/Bangkok",
    "BR" to "America/Sao_Paulo",
    "US" to "America/Chicago",
    "AR" to "America/Argentina/Buenos_Aires",
    "QA" to "Asia/Qatar",
    "GB" to "Europe/London",
    "PT" to "Europe/Lisbon",
    "JP" to "Asia/Tokyo",
    "ID" to "Asia/Makassar",
    "MY" to "Asia/Kuala_Lumpur",
    "AU" to "Australia/Melbourne",
    "IN" to "Asia/Kolkata",
    "KZ" to "Asia/Almaty",
)

private fun motoGpZone(country: String?, place: String): String = when {
    place.contains("Adelaide", ignoreCase = true) -> "Australia/Adelaide"
    else -> motoGpZones[country?.uppercase()] ?: "Europe/Madrid"
}

internal fun parseMotoGpCategoryId(root: JsonElement): String? =
    (root as? JsonArray).orEmpty().toList().objects()
        .firstOrNull { it.str("name")?.startsWith("MotoGP", ignoreCase = true) == true }
        ?.str("id")

private val motoGpSessionNames = mapOf(
    "FP" to "Practice",
    "PR" to "Practice",
    "Q" to "Qualifying",
    "SPR" to "Sprint",
    "WUP" to "Warm Up",
    "RAC" to "Race",
)

internal fun parseMotoGpSessions(
    root: JsonElement,
    event: MotoGpEvent,
    league: LiveTvSportsLeague,
    nowMillis: Long,
    toEpochMillis: (localDateTime: String, zoneId: String) -> Long?,
): List<LiveTvSportsEvent> = (root as? JsonArray).orEmpty().toList().objects().mapNotNull { session ->
    val id = session.str("id") ?: return@mapNotNull null
    val type = session.str("type") ?: return@mapNotNull null
    val localDateTime = session.str("date")?.take(19)?.takeIf { it.length == 19 } ?: return@mapNotNull null
    val startMillis = toEpochMillis(localDateTime, event.zoneId) ?: return@mapNotNull null
    val durationMillis = if (type == "RAC" || type == "PR") 70 * MINUTE_MILLIS else 45 * MINUTE_MILLIS
    val label = listOfNotNull(motoGpSessionNames[type] ?: type, session.str("number")).joinToString(" ")
    LiveTvSportsEvent(
        id = id,
        league = league,
        name = "${event.name} – $label",
        startMillis = startMillis,
        state = when {
            session.str("status") == "FINISHED" || nowMillis >= startMillis + durationMillis -> LiveTvSportsState.Finished
            nowMillis >= startMillis -> LiveTvSportsState.Live
            else -> LiveTvSportsState.Upcoming
        },
        statusDetail = "",
        competitors = emptyList(),
        broadcasts = emptyList(),
    )
}

private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
private fun JsonObject.obj(key: String) = this[key] as? JsonObject
private fun JsonObject.arr(key: String): List<JsonElement> = (this[key] as? JsonArray)?.toList().orEmpty()
private fun List<JsonElement>.objects(): List<JsonObject> = mapNotNull { it as? JsonObject }
