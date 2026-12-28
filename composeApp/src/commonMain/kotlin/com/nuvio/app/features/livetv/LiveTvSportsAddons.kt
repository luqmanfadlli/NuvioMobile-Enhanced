package com.nuvio.app.features.livetv

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.storage.AppFileCache
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.catalog.buildCatalogUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.time.Clock

data class LiveTvSportsAddonCatalog(
    val manifestUrl: String,
    val addonName: String,
    val type: String,
    val catalogId: String,
    val catalogName: String,
) {
    val key: String
        get() = "$manifestUrl|$type|$catalogId"
}

data class LiveTvSportsAddonEvent(
    val addonName: String,
    val type: String,
    val id: String,
    val name: String,
    val poster: String?,
    val landscape: Boolean,
    val teams: List<String>,
)

data class LiveTvSportsAddonSource(
    val manifestUrl: String,
    val name: String,
    val catalogs: List<LiveTvSportsAddonCatalog>,
    val enabled: Boolean,
)

data class LiveTvSportsAddonUiState(
    val sources: List<LiveTvSportsAddonSource> = emptyList(),
    val events: List<LiveTvSportsAddonEvent> = emptyList(),
    val isLoading: Boolean = false,
)

private const val MaxSportsCatalogsPerAddon = 100
private val sportsCatalogHint = Regex("live|event|sport|match|game|fixture", RegexOption.IGNORE_CASE)

private val sportsOnlyCatalogTypes = setOf("sport", "sports", "event", "events")
private val channelCatalogTypes = setOf("tv", "channel", "channels")

internal fun isSportsSourceCatalogType(type: String): Boolean =
    type.trim().lowercase().let { it in sportsOnlyCatalogTypes || it in channelCatalogTypes }

private fun LiveTvSportsAddonCatalog.looksLikeSports(): Boolean =
    type.trim().lowercase() in sportsOnlyCatalogTypes ||
        sportsCatalogHint.containsMatchIn(catalogId) ||
        sportsCatalogHint.containsMatchIn(catalogName)

internal fun sportsAddonSource(
    manifestUrl: String,
    name: String,
    catalogs: List<LiveTvSportsAddonCatalog>,
    overrides: Map<String, Boolean>,
): LiveTvSportsAddonSource = LiveTvSportsAddonSource(
    manifestUrl = manifestUrl,
    name = name,
    catalogs = catalogs.sortedByDescending { it.looksLikeSports() }.take(MaxSportsCatalogsPerAddon),
    enabled = overrides[manifestUrl] ?: catalogs.any { overrides[it.key] ?: it.looksLikeSports() },
)

object LiveTvSportsAddonRepository {
    private const val SettingsPath = "live_tv/sports_addon_sources.json"
    private const val RefreshIntervalMs = 10L * 60L * 1000L
    private const val EmptyCatalogIntervalMs = 60L * 60L * 1000L
    private const val CatalogTimeoutMs = 20_000L
    private val json = Json { ignoreUnknownKeys = true }
    private val overridesSerializer = MapSerializer(String.serializer(), Boolean.serializer())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fetchPermits = Semaphore(4)
    private val _uiState = MutableStateFlow(LiveTvSportsAddonUiState())
    val uiState: StateFlow<LiveTvSportsAddonUiState> = _uiState.asStateFlow()
    private val loadedCatalogs = MutableStateFlow<Map<String, LoadedCatalog>>(emptyMap())
    private var overrides: Map<String, Boolean>? = null
    private var refreshJob: Job? = null
    private var refreshingKeys: Set<String> = emptySet()

    private class LoadedCatalog(val events: List<LiveTvSportsAddonEvent>, val staleAtMs: Long)

    private fun overrides(): Map<String, Boolean> = overrides ?: runCatching {
        AppFileCache.read(SettingsPath)?.takeIf { it.isNotBlank() }?.let { json.decodeFromString(overridesSerializer, it) }
    }.getOrNull().orEmpty().also { overrides = it }

    fun syncSources() {
        val current = overrides()
        val sources = AddonRepository.uiState.value.addons.mapNotNull { addon ->
            sportsCatalogsOf(addon).takeIf { it.isNotEmpty() }?.let { catalogs ->
                sportsAddonSource(addon.manifestUrl, addon.displayTitle, catalogs, current)
            }
        }
        _uiState.update { it.copy(sources = sources) }
        publishEvents()
    }

    fun setEnabled(source: LiveTvSportsAddonSource, enabled: Boolean) {
        val updated = overrides().filterKeys { !it.startsWith("${source.manifestUrl}|") } + (source.manifestUrl to enabled)
        overrides = updated
        runCatching { AppFileCache.write(SettingsPath, json.encodeToString(overridesSerializer, updated)) }
        syncSources()
    }

    fun refreshIfStale() = refresh(force = false)

    fun refresh(force: Boolean = true) {
        syncSources()
        val sources = _uiState.value.sources
        val knownKeys = sources.flatMap { it.catalogs }.mapTo(mutableSetOf()) { it.key }
        loadedCatalogs.update { loaded -> loaded.filterKeys { it in knownKeys } }
        val selected = sources.filter { it.enabled }.flatMap { it.catalogs }
        val keys = selected.mapTo(mutableSetOf()) { it.key }
        if (refreshJob?.isActive == true && keys == refreshingKeys) return
        val now = Clock.System.now().toEpochMilliseconds()
        val pending = selected.filter { catalog ->
            force || (loadedCatalogs.value[catalog.key]?.staleAtMs ?: 0L) <= now
        }
        refreshJob?.cancel()
        refreshingKeys = keys
        _uiState.update { it.copy(isLoading = pending.isNotEmpty()) }
        if (pending.isEmpty()) return
        refreshJob = scope.launch {
            val (likely, others) = pending.partition { it.looksLikeSports() }
            listOf(likely, others).filter { it.isNotEmpty() }.forEach { batch ->
                batch.map { catalog -> async { loadCatalog(catalog) } }.awaitAll()
                publishEvents()
            }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    private fun publishEvents() {
        _uiState.update { state ->
            val loaded = loadedCatalogs.value
            val events = state.sources.filter { it.enabled }
                .flatMap { it.catalogs }
                .flatMap { loaded[it.key]?.events.orEmpty() }
                .distinctBy { "${it.type}:${it.id}" }
            if (events == state.events) state else state.copy(events = events)
        }
    }

    private suspend fun loadCatalog(catalog: LiveTvSportsAddonCatalog) {
        val events = fetchCatalog(catalog)
        val interval = if (events != null && events.isEmpty()) EmptyCatalogIntervalMs else RefreshIntervalMs
        val staleAtMs = Clock.System.now().toEpochMilliseconds() + interval
        loadedCatalogs.update { loaded ->
            loaded + (catalog.key to LoadedCatalog(events ?: loaded[catalog.key]?.events.orEmpty(), staleAtMs))
        }
    }

    private suspend fun fetchCatalog(catalog: LiveTvSportsAddonCatalog): List<LiveTvSportsAddonEvent>? =
        fetchPermits.withPermit {
            try {
                val url = buildCatalogUrl(catalog.manifestUrl, catalog.type, catalog.catalogId, null, null, null)
                val payload = withTimeoutOrNull(CatalogTimeoutMs) { httpGetText(url) } ?: return@withPermit null
                parseSportsAddonCatalog(payload, catalog)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                InAppLogger.warn("LiveTvSports", "Addon catalog ${catalog.addonName}/${catalog.catalogId} failed: ${error.message}")
                null
            }
        }

    private fun sportsCatalogsOf(addon: ManagedAddon): List<LiveTvSportsAddonCatalog> {
        val manifest = addon.manifest ?: return emptyList()
        if (!addon.isActive) return emptyList()
        return manifest.catalogs
            .filter { catalog ->
                isSportsSourceCatalogType(catalog.type) &&
                    catalog.extra.none { it.isRequired } &&
                    manifest.resources.any { it.name == "meta" && (it.types.isEmpty() || catalog.type in it.types) }
            }
            .map { catalog ->
                LiveTvSportsAddonCatalog(
                    manifestUrl = addon.manifestUrl,
                    addonName = addon.displayTitle,
                    type = catalog.type,
                    catalogId = catalog.id,
                    catalogName = catalog.name.ifBlank { catalog.id },
                )
            }
    }
}

private val addonJson = Json { ignoreUnknownKeys = true }
private val leadingNoise = Regex("^[^\\p{L}\\p{N}]*(?:live\\s*(?:now)?\\s*[:|\\-–]\\s*)?", RegexOption.IGNORE_CASE)
private val versusSplit = Regex("\\s+(?:vs\\.?|v\\.?|@|x)\\s+", RegexOption.IGNORE_CASE)

internal fun parseSportsAddonCatalog(payload: String, catalog: LiveTvSportsAddonCatalog): List<LiveTvSportsAddonEvent> {
    val root = addonJson.parseToJsonElement(payload) as? JsonObject ?: return emptyList()
    val metas = root["metas"] as? JsonArray ?: return emptyList()
    return metas.mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        val id = item.text("id") ?: return@mapNotNull null
        val name = item.text("name") ?: item.text("title") ?: return@mapNotNull null
        val poster = item.text("poster") ?: item.text("background")
        val teams = sportsAddonTeams(item, name, poster)
        if (teams.size < 2) return@mapNotNull null
        LiveTvSportsAddonEvent(
            addonName = catalog.addonName,
            type = item.text("type") ?: catalog.type,
            id = id,
            name = name.replace(leadingNoise, "").trim().ifBlank { name },
            poster = item.text("landscapePoster") ?: poster,
            landscape = item.text("posterShape").equals("landscape", ignoreCase = true) || item.text("landscapePoster") != null,
            teams = teams,
        )
    }
}

private fun sportsAddonTeams(item: JsonObject, name: String, poster: String?): List<String> {
    val cast = (item["cast"] as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank) }
    if (cast.size >= 2) return cast.take(2)
    val fieldTeams = listOfNotNull(item.teamName("team1"), item.teamName("team2"))
    if (fieldTeams.size == 2) return fieldTeams
    val posterTeams = poster?.let { url ->
        listOfNotNull(queryParam(url, "teamA"), queryParam(url, "teamB"))
    }.orEmpty()
    if (posterTeams.size == 2) return posterTeams
    val parts = name.replace(leadingNoise, "").split(versusSplit).map { it.trim() }.filter { it.isNotBlank() }
    return if (parts.size == 2) parts else emptyList()
}

private fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)

private fun JsonObject.teamName(key: String): String? = when (val value = this[key]) {
    is JsonObject -> value.text("name")
    is JsonPrimitive -> value.contentOrNull?.trim()?.takeIf(String::isNotBlank)
    else -> null
}

private fun queryParam(url: String, name: String): String? {
    val query = url.substringAfter('?', "").takeIf { it.isNotBlank() } ?: return null
    return query.split('&').firstNotNullOfOrNull { part ->
        val key = part.substringBefore('=')
        if (key != name) return@firstNotNullOfOrNull null
        decodeQueryValue(part.substringAfter('=', "")).trim().takeIf(String::isNotBlank)
    }
}

private fun decodeQueryValue(value: String): String {
    val bytes = ArrayList<Byte>(value.length)
    var index = 0
    while (index < value.length) {
        val char = value[index]
        when {
            char == '+' -> { bytes += ' '.code.toByte(); index += 1 }
            char == '%' && index + 2 <= value.lastIndex -> {
                val decoded = value.substring(index + 1, index + 3).toIntOrNull(16)
                if (decoded != null) {
                    bytes += decoded.toByte()
                    index += 3
                } else {
                    bytes += char.code.toByte()
                    index += 1
                }
            }
            else -> {
                char.toString().encodeToByteArray().forEach { bytes += it }
                index += 1
            }
        }
    }
    return bytes.toByteArray().decodeToString()
}

private val teamNoiseTokens = setOf("fc", "cf", "sc", "ac", "afc", "bc", "club", "the")

private fun normalizeTeamName(value: String): String =
    normalizeSportsName(value).split(' ').filter { it.isNotBlank() && it !in teamNoiseTokens }.joinToString(" ")

private fun teamKeysMatch(a: String, b: String): Boolean {
    if (a.length < 3 || b.length < 3) return a == b && a.isNotBlank()
    if (a == b) return true
    return " $a ".contains(" $b ") || " $b ".contains(" $a ")
}

private fun LiveTvSportsCompetitor.matches(team: String): Boolean {
    val key = normalizeTeamName(team)
    if (key.isBlank()) return false
    return listOf(name, shortName).map(::normalizeTeamName).any { teamKeysMatch(it, key) }
}

internal fun matchSportsAddonEvents(
    event: LiveTvSportsEvent,
    addonEvents: List<LiveTvSportsAddonEvent>,
): List<LiveTvSportsAddonEvent> {
    if (event.competitors.size < 2) return emptyList()
    val (first, second) = event.competitors
    return addonEvents
        .filter { candidate ->
            val (teamA, teamB) = candidate.teams
            (first.matches(teamA) && second.matches(teamB)) || (first.matches(teamB) && second.matches(teamA))
        }
        .distinctBy { it.addonName }
}
