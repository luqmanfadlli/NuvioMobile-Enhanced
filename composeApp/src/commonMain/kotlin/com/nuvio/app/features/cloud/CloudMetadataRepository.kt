package com.nuvio.app.features.cloud

import com.nuvio.app.core.storage.AppFileCache
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tmdb.buildTmdbUrl
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

@Serializable
data class CloudTitleMeta(
    val tmdbId: Int = 0,
    val imdbId: String? = null,
    val type: String = "movie",
    val name: String = "",
    val poster: String? = null,
    val background: String? = null,
    val year: Int? = null,
    val genreIds: List<Int>? = null,
    val checkedAtMs: Long = 0,
    val manual: Boolean = false,
) {
    val found: Boolean
        get() = tmdbId > 0

    val contentId: String
        get() = imdbId?.takeIf { it.startsWith("tt") } ?: "tmdb:$tmdbId"
}

internal data class CloudTitleFile(
    val item: CloudLibraryItem,
    val file: CloudLibraryFile,
    val parsed: CloudParsedTitle?,
)

internal fun CloudLibraryItem.cloudTitleFiles(): List<CloudTitleFile> {
    val files = playableFiles
    return files.map { file ->
        val parsed = parseCloudTitleCached(file.name)
            ?.let { fromFile ->
                if (files.size > 1 && !fromFile.isSeries) parseCloudTitleCached(name) ?: fromFile else fromFile
            }
            ?: parseCloudTitleCached(name)
        CloudTitleFile(item = this, file = file, parsed = parsed)
    }
}

object CloudMetadataRepository {
    private const val CachePath = "cloud_library/title_metadata.json"
    private const val RetryNotFoundMs = 3L * 24 * 60 * 60 * 1000
    private const val MaxSearchResults = 12
    private const val FlushBatchSize = 24
    private const val FlushIntervalMs = 1500L
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = MapSerializer(String.serializer(), CloudTitleMeta.serializer())
    private const val GenreCachePath = "cloud_library/tmdb_genres.json"
    private val genreSerializer = MapSerializer(Int.serializer(), String.serializer())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private val inFlight = mutableSetOf<String>()
    private val _metas = MutableStateFlow<Map<String, CloudTitleMeta>>(emptyMap())
    val metas: StateFlow<Map<String, CloudTitleMeta>> = _metas.asStateFlow()
    private var loaded = false
    private val _genreNames = MutableStateFlow<Map<Int, String>>(emptyMap())
    val genreNames: StateFlow<Map<Int, String>> = _genreNames.asStateFlow()
    private var genreNamesRequested = false
    private val genreBackfillInFlight = mutableSetOf<String>()

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val restored = runCatching {
            AppFileCache.read(CachePath)?.takeIf { it.isNotBlank() }?.let { json.decodeFromString(serializer, it) }
        }.getOrNull().orEmpty()
        _metas.update { restored + it }
    }

    internal fun metaFor(parsed: CloudParsedTitle?): CloudTitleMeta? {
        ensureLoaded()
        return parsed?.let { _metas.value[it.lookupKey] }?.takeIf { it.found }
    }

    fun request(items: List<CloudLibraryItem>) {
        ensureLoaded()
        val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        val wanted = items.asSequence()
            .flatMap { it.cloudTitleFiles().asSequence() }
            .mapNotNull { it.parsed }
            .distinctBy { it.lookupKey }
            .filter { parsed ->
                val cached = _metas.value[parsed.lookupKey]
                cached == null || (!cached.found && !cached.manual && now - cached.checkedAtMs > RetryNotFoundMs)
            }
            .toList()
        if (wanted.isEmpty()) return
        scope.launch {
            val pending = lock.withLock { wanted.filter { inFlight.add(it.lookupKey) } }
            try {
                val batch = mutableMapOf<String, CloudTitleMeta>()
                var lastFlushMs = kotlin.time.Clock.System.now().toEpochMilliseconds()
                pending.forEach { parsed ->
                    val meta = try {
                        lookup(parsed)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    } ?: CloudTitleMeta(checkedAtMs = kotlin.time.Clock.System.now().toEpochMilliseconds())
                    batch[parsed.lookupKey] = meta
                    val nowMs = kotlin.time.Clock.System.now().toEpochMilliseconds()
                    if (batch.size >= FlushBatchSize || nowMs - lastFlushMs >= FlushIntervalMs) {
                        publish(batch)
                        batch.clear()
                        lastFlushMs = nowMs
                    }
                }
                publish(batch)
                persist()
            } finally {
                lock.withLock { inFlight.removeAll(pending.map { it.lookupKey }.toSet()) }
            }
        }
    }

    fun requestGenres(items: List<CloudLibraryItem>) {
        ensureLoaded()
        if (!genreNamesRequested) {
            genreNamesRequested = true
            scope.launch { loadGenreNames() }
        }
        val current = _metas.value
        val missing = items.asSequence()
            .flatMap { it.cloudTitleFiles().asSequence() }
            .mapNotNull { it.parsed?.lookupKey }
            .distinct()
            .mapNotNull { key -> current[key]?.takeIf { it.found && it.genreIds == null }?.let { key to it } }
            .groupBy({ (_, meta) -> "${meta.type}:${meta.tmdbId}" }, { (key, _) -> key })
        if (missing.isEmpty()) return
        scope.launch {
            val pending = lock.withLock { missing.keys.filter { genreBackfillInFlight.add(it) } }
            try {
                pending.chunked(FlushBatchSize).forEach { chunk ->
                    val resolved = chunk.mapNotNull { titleKey ->
                        val endpoint = if (titleKey.startsWith("series:")) "tv" else "movie"
                        val tmdbId = titleKey.substringAfter(':')
                        val genres = try {
                            fetch<TmdbGenres>("$endpoint/$tmdbId")?.genres
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            null
                        } ?: return@mapNotNull null
                        rememberGenreNames(genres)
                        titleKey to genres.map { it.id }
                    }.toMap()
                    if (resolved.isNotEmpty()) {
                        _metas.update { metas ->
                            metas + resolved.flatMap { (titleKey, ids) ->
                                missing[titleKey].orEmpty().mapNotNull { key ->
                                    metas[key]
                                        ?.takeIf { "${it.type}:${it.tmdbId}" == titleKey }
                                        ?.let { key to it.copy(genreIds = ids) }
                                }
                            }
                        }
                    }
                }
                persist()
            } finally {
                lock.withLock { genreBackfillInFlight.removeAll(pending.toSet()) }
            }
        }
    }

    private suspend fun loadGenreNames() {
        runCatching {
            AppFileCache.read(GenreCachePath)?.takeIf { it.isNotBlank() }
                ?.let { json.decodeFromString(genreSerializer, it) }
        }.getOrNull()?.let { cached -> _genreNames.update { cached + it } }
        listOf("genre/movie/list", "genre/tv/list").forEach { endpoint ->
            val genres = runCatching { fetch<TmdbGenres>(endpoint)?.genres }.getOrNull() ?: return@forEach
            rememberGenreNames(genres)
        }
        runCatching { AppFileCache.write(GenreCachePath, json.encodeToString(genreSerializer, _genreNames.value)) }
    }

    private fun rememberGenreNames(genres: List<TmdbGenre>) {
        val named = genres.mapNotNull { genre -> genre.name?.takeIf { it.isNotBlank() }?.let { genre.id to it } }
        if (named.isNotEmpty()) _genreNames.update { it + named }
    }

    private fun publish(batch: Map<String, CloudTitleMeta>) {
        if (batch.isEmpty()) return
        _metas.update { current -> current + batch.filterKeys { current[it]?.manual != true } }
    }

    suspend fun search(query: String, series: Boolean): List<CloudTitleMeta> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return if (series) {
            search<TvSearch>("search/tv", trimmed, null)?.results.orEmpty().take(MaxSearchResults).map { result ->
                CloudTitleMeta(
                    tmdbId = result.id,
                    type = "series",
                    name = result.name ?: trimmed,
                    poster = result.posterPath?.let(::posterUrl),
                    background = result.backdropPath?.let(::backdropUrl),
                    year = result.firstAirDate?.take(4)?.toIntOrNull(),
                genreIds = result.genreIds.orEmpty(),
                )
            }
        } else {
            search<MovieSearch>("search/movie", trimmed, null)?.results.orEmpty().take(MaxSearchResults).map { result ->
                CloudTitleMeta(
                    tmdbId = result.id,
                    type = "movie",
                    name = result.title ?: trimmed,
                    poster = result.posterPath?.let(::posterUrl),
                    background = result.backdropPath?.let(::backdropUrl),
                    year = result.releaseDate?.take(4)?.toIntOrNull(),
                genreIds = result.genreIds.orEmpty(),
                )
            }
        }
    }

    suspend fun override(lookupKeys: Collection<String>, chosen: CloudTitleMeta?) {
        ensureLoaded()
        val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        val meta = chosen?.copy(checkedAtMs = now, manual = true) ?: CloudTitleMeta(checkedAtMs = now, manual = true)
        _metas.update { current -> current + lookupKeys.associateWith { meta } }
        persist()
        if (chosen == null || chosen.imdbId != null) return
        val endpoint = if (chosen.type == "series") "tv" else "movie"
        val imdb = runCatching { fetch<ExternalIds>("$endpoint/${chosen.tmdbId}/external_ids")?.imdbId }.getOrNull() ?: return
        _metas.update { current ->
            current + lookupKeys.filter { current[it] == meta }.associateWith { meta.copy(imdbId = imdb) }
        }
        persist()
    }

    fun resetMatch(lookupKeys: Collection<String>) {
        ensureLoaded()
        _metas.update { current -> current - lookupKeys.toSet() }
        persist()
    }

    private fun persist() {
        runCatching { AppFileCache.write(CachePath, json.encodeToString(serializer, _metas.value)) }
    }

    private suspend fun lookup(parsed: CloudParsedTitle): CloudTitleMeta? {
        val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        return if (parsed.isSeries) {
            val result = search<TvSearch>("search/tv", parsed.title, parsed.year?.let { "first_air_date_year" to it.toString() })
                ?.results?.firstOrNull() ?: return null
            val imdb = fetch<ExternalIds>("tv/${result.id}/external_ids")?.imdbId
            CloudTitleMeta(
                tmdbId = result.id,
                imdbId = imdb,
                type = "series",
                name = result.name ?: parsed.title,
                poster = result.posterPath?.let(::posterUrl),
                background = result.backdropPath?.let(::backdropUrl),
                year = result.firstAirDate?.take(4)?.toIntOrNull(),
                genreIds = result.genreIds.orEmpty(),
                checkedAtMs = now,
            )
        } else {
            val result = search<MovieSearch>("search/movie", parsed.title, parsed.year?.let { "year" to it.toString() })
                ?.results?.firstOrNull()
                ?: parsed.year?.let { search<MovieSearch>("search/movie", parsed.title, null)?.results?.firstOrNull() }
                ?: return null
            val imdb = fetch<ExternalIds>("movie/${result.id}/external_ids")?.imdbId
            CloudTitleMeta(
                tmdbId = result.id,
                imdbId = imdb,
                type = "movie",
                name = result.title ?: parsed.title,
                poster = result.posterPath?.let(::posterUrl),
                background = result.backdropPath?.let(::backdropUrl),
                year = result.releaseDate?.take(4)?.toIntOrNull(),
                genreIds = result.genreIds.orEmpty(),
                checkedAtMs = now,
            )
        }
    }

    private suspend inline fun <reified T> search(endpoint: String, query: String, extra: Pair<String, String>?): T? =
        fetch(endpoint, buildMap {
            put("query", query.encodeURLParameter())
            put("include_adult", "false")
            extra?.let { put(it.first, it.second) }
        })

    private suspend inline fun <reified T> fetch(endpoint: String, query: Map<String, String> = emptyMap()): T? {
        val url = buildTmdbUrl(endpoint, TmdbSettingsRepository.effectiveApiKey(), query)
        return json.decodeFromString<T>(httpGetText(url))
    }

    private fun posterUrl(path: String) = "https://image.tmdb.org/t/p/w342$path"
    private fun backdropUrl(path: String) = "https://image.tmdb.org/t/p/w780$path"

    @Serializable
    private data class MovieSearch(val results: List<MovieResult>? = null)

    @Serializable
    private data class MovieResult(
        val id: Int,
        val title: String? = null,
        @SerialName("poster_path") val posterPath: String? = null,
        @SerialName("backdrop_path") val backdropPath: String? = null,
        @SerialName("release_date") val releaseDate: String? = null,
        @SerialName("genre_ids") val genreIds: List<Int>? = null,
    )

    @Serializable
    private data class TvSearch(val results: List<TvResult>? = null)

    @Serializable
    private data class TvResult(
        val id: Int,
        val name: String? = null,
        @SerialName("poster_path") val posterPath: String? = null,
        @SerialName("backdrop_path") val backdropPath: String? = null,
        @SerialName("first_air_date") val firstAirDate: String? = null,
        @SerialName("genre_ids") val genreIds: List<Int>? = null,
    )

    @Serializable
    private data class ExternalIds(@SerialName("imdb_id") val imdbId: String? = null)

    @Serializable
    private data class TmdbGenre(val id: Int, val name: String? = null)

    @Serializable
    private data class TmdbGenres(val genres: List<TmdbGenre>? = null)
}
