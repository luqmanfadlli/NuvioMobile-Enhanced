package com.nuvio.app.features.livetv

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.addons.httpPostJsonWithHeaders
import com.nuvio.app.features.streams.YouTubeStreamResolver
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Clock

object LiveTvSportsVideoRepository {
    private class Found(val videos: List<LiveTvSportsVideo>, val fetchedAtMillis: Long)

    private const val LOG_TAG = "LiveTvSports"
    private const val YOUTUBE_SEARCH = "https://www.youtube.com/youtubei/v1/search?prettyPrint=false"
    private const val YOUTUBE_CLIENT_VERSION = "2.20261201.00.00"
    private const val VIDEOS_THIS_WEEK = "EgQIAxAB"
    private const val VIDEOS_ANY_TIME = "EgIQAQ=="
    private const val WEEK_FILTER_MILLIS = 6L * 24L * 60L * 60L * 1000L
    private const val MAX_AGE_MILLIS = 10L * 60L * 1000L
    private const val MAX_KEPT = 30
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val kept = mutableMapOf<String, Found>()

    suspend fun find(event: LiveTvSportsEvent): List<LiveTvSportsVideo> {
        val now = Clock.System.now().toEpochMilliseconds()
        kept[event.key]?.takeIf { now - it.fetchedAtMillis < MAX_AGE_MILLIS }?.let { return it.videos }
        val videos = withContext(Dispatchers.Default) {
            val espn = async { espnVideos(event) }
            val youTube = async { attempt("YouTube search") { searchYouTube(event, now) } }
            (espn.await() + youTube.await()).sortedBy { it.kind }
        }
        if (kept.size >= MAX_KEPT) kept.clear()
        if (videos.isNotEmpty()) kept[event.key] = Found(videos, now)
        return videos
    }

    suspend fun playableUrl(video: LiveTvSportsVideo): String? {
        val youTubeId = video.youTubeId ?: return video.url
        return attemptOrNull("YouTube video") {
            TrailerPlaybackResolver.resolveSingleUrlFromYouTubeUrl(YouTubeStreamResolver.watchUrl(youTubeId))
        }?.takeIf { it.isNotBlank() }
    }

    private suspend fun espnVideos(event: LiveTvSportsEvent): List<LiveTvSportsVideo> =
        if (event.league.hasDetails) LiveTvSportsDetailsRepository.details(event).getOrNull()?.videos.orEmpty() else emptyList()

    private suspend fun searchYouTube(event: LiveTvSportsEvent, nowMillis: Long): List<LiveTvSportsVideo> {
        if (!AppFeaturePolicy.youTubeTrailerPlaybackEnabled) return emptyList()
        val isRecent = nowMillis - event.startMillis < WEEK_FILTER_MILLIS
        val videos = searchYouTube(event, nowMillis, if (isRecent) VIDEOS_THIS_WEEK else VIDEOS_ANY_TIME)
        return if (videos.isEmpty() && isRecent) searchYouTube(event, nowMillis, VIDEOS_ANY_TIME) else videos
    }

    private suspend fun searchYouTube(event: LiveTvSportsEvent, nowMillis: Long, params: String): List<LiveTvSportsVideo> {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB")
                    put("clientVersion", YOUTUBE_CLIENT_VERSION)
                    put("hl", "en")
                    put("gl", "US")
                }
            }
            put("query", youTubeSearchQuery(event))
            put("params", params)
        }
        val headers = mapOf(
            "Origin" to "https://www.youtube.com",
            "User-Agent" to USER_AGENT,
            "Accept-Language" to "en-US,en;q=0.9",
            "X-YouTube-Client-Name" to "1",
            "X-YouTube-Client-Version" to YOUTUBE_CLIENT_VERSION,
        )
        val root = json.parseToJsonElement(httpPostJsonWithHeaders(YOUTUBE_SEARCH, body.toString(), headers))
        val videos = parseYouTubeVideos(root, event, nowMillis)
        InAppLogger.info(LOG_TAG, "YouTube search: ${countYouTubeVideos(root)} results, ${videos.size} kept")
        return videos
    }

    private suspend fun attempt(label: String, load: suspend () -> List<LiveTvSportsVideo>): List<LiveTvSportsVideo> =
        attemptOrNull(label, load).orEmpty()

    private suspend fun <T> attemptOrNull(label: String, load: suspend () -> T?): T? = try {
        load()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        InAppLogger.warn(LOG_TAG, "$label failed: ${error.message ?: error::class.simpleName}")
        null
    }
}
