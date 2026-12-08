package com.nuvio.app.features.plugins

import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tmdb.buildTmdbUrl
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal data class PluginTestTitle(
    val tmdbId: String,
    val isSeries: Boolean,
    val title: String,
    val year: String?,
    val posterUrl: String?,
) {
    val key: String get() = "${if (isSeries) "tv" else "movie"}:$tmdbId"
}

internal data class PluginTestEpisode(val season: Int, val episode: Int)

internal enum class PluginTestStatus(val rank: Int) {
    Timeout(0),
    Error(1),
    Empty(2),
    Ok(3),
    Running(4),
    Queued(5),
    Unsupported(6),
}

internal data class PluginTestRow(
    val scraper: PluginScraper,
    val providerName: String,
    val status: PluginTestStatus,
    val durationMs: Long? = null,
    val results: List<PluginRuntimeResult> = emptyList(),
    val error: String? = null,
)

internal object PluginTestRecentTitles {
    private const val MAX_TITLES = 6
    private val titles = mutableListOf<PluginTestTitle>()

    fun snapshot(): List<PluginTestTitle> = titles.toList()

    fun remember(title: PluginTestTitle) {
        titles.removeAll { it.key == title.key }
        titles.add(0, title)
        while (titles.size > MAX_TITLES) titles.removeAt(titles.lastIndex)
    }
}

internal fun List<PluginRuntimeResult>.bestQualityLabel(): String? =
    mapNotNull { result -> result.quality?.let(::qualityHeight) ?: qualityHeight(result.title) ?: result.name?.let(::qualityHeight) }
        .maxOrNull()
        ?.let { height -> if (height >= 2160) "2160p" else "${height}p" }

private val qualityPattern = Regex("""(?i)\b(2160|1440|1080|720|576|480|360)p\b|\b(4k|uhd)\b""")

private fun qualityHeight(text: String): Int? {
    val match = qualityPattern.find(text) ?: return null
    return match.groupValues[1].toIntOrNull() ?: 2160
}

internal object PluginTestTitleLookup {
    private val json = Json { ignoreUnknownKeys = true }
    private val imdbPattern = Regex("""^tt\d{5,}$""", RegexOption.IGNORE_CASE)
    private val tmdbPattern = Regex("""^(?:tmdb:)?(\d+)$""", RegexOption.IGNORE_CASE)

    suspend fun find(input: String): List<PluginTestTitle> = withContext(Dispatchers.Default) {
        val query = input.trim()
        if (query.isEmpty()) return@withContext emptyList()
        val apiKey = TmdbSettingsRepository.effectiveApiKey()
        when {
            imdbPattern.matches(query) -> findByImdb(query.lowercase(), apiKey)
            tmdbPattern.matches(query) -> findByTmdb(tmdbPattern.find(query)!!.groupValues[1], apiKey)
            else -> search(query, apiKey)
        }
    }

    suspend fun latestAiredEpisode(title: PluginTestTitle): PluginTestEpisode? = withContext(Dispatchers.Default) {
        if (!title.isSeries) return@withContext null
        val details = fetch<TmdbTvDetails>("tv/${title.tmdbId}", TmdbSettingsRepository.effectiveApiKey())
        val last = details?.lastEpisodeToAir ?: return@withContext null
        val season = last.seasonNumber?.takeIf { it > 0 } ?: return@withContext null
        val episode = last.episodeNumber?.takeIf { it > 0 } ?: return@withContext null
        PluginTestEpisode(season, episode)
    }

    private suspend fun search(query: String, apiKey: String): List<PluginTestTitle> {
        val response = fetch<TmdbSearchResponse>(
            endpoint = "search/multi",
            apiKey = apiKey,
            query = mapOf("query" to query.encodeURLParameter(), "include_adult" to "false"),
        ) ?: return emptyList()
        return response.results.mapNotNull { result ->
            when (result.mediaType) {
                "movie" -> result.toTitle(isSeries = false)
                "tv" -> result.toTitle(isSeries = true)
                else -> null
            }
        }.take(MAX_SEARCH_RESULTS)
    }

    private suspend fun findByImdb(imdbId: String, apiKey: String): List<PluginTestTitle> {
        val response = fetch<TmdbFindResponse>(
            endpoint = "find/$imdbId",
            apiKey = apiKey,
            query = mapOf("external_source" to "imdb_id"),
        ) ?: return emptyList()
        return response.movieResults.mapNotNull { it.toTitle(isSeries = false) } +
            response.tvResults.mapNotNull { it.toTitle(isSeries = true) }
    }

    private suspend fun findByTmdb(tmdbId: String, apiKey: String): List<PluginTestTitle> = coroutineScope {
        val movie = async { fetch<TmdbSearchResult>("movie/$tmdbId", apiKey)?.toTitle(isSeries = false) }
        val series = async { fetch<TmdbSearchResult>("tv/$tmdbId", apiKey)?.toTitle(isSeries = true) }
        listOfNotNull(movie.await(), series.await())
    }

    private suspend inline fun <reified T> fetch(
        endpoint: String,
        apiKey: String,
        query: Map<String, String> = emptyMap(),
    ): T? = try {
        json.decodeFromString<T>(httpGetText(buildTmdbUrl(endpoint = endpoint, apiKey = apiKey, query = query)))
    } catch (error: CancellationException) {
        throw error
    } catch (_: Throwable) {
        null
    }

    private fun TmdbSearchResult.toTitle(isSeries: Boolean): PluginTestTitle? {
        val name = (if (isSeries) name else title)?.takeIf { it.isNotBlank() } ?: title ?: name ?: return null
        val date = if (isSeries) firstAirDate else releaseDate
        return PluginTestTitle(
            tmdbId = id.toString(),
            isSeries = isSeries,
            title = name,
            year = date?.take(4)?.takeIf { it.length == 4 },
            posterUrl = posterPath?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w154$it" },
        )
    }

    private const val MAX_SEARCH_RESULTS = 12
}

@Serializable
private data class TmdbSearchResponse(
    val results: List<TmdbSearchResult> = emptyList(),
)

@Serializable
private data class TmdbSearchResult(
    val id: Long,
    @SerialName("media_type") val mediaType: String? = null,
    val title: String? = null,
    val name: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
)

@Serializable
private data class TmdbFindResponse(
    @SerialName("movie_results") val movieResults: List<TmdbSearchResult> = emptyList(),
    @SerialName("tv_results") val tvResults: List<TmdbSearchResult> = emptyList(),
)

@Serializable
private data class TmdbTvDetails(
    @SerialName("last_episode_to_air") val lastEpisodeToAir: TmdbEpisodeRef? = null,
)

@Serializable
private data class TmdbEpisodeRef(
    @SerialName("season_number") val seasonNumber: Int? = null,
    @SerialName("episode_number") val episodeNumber: Int? = null,
)
