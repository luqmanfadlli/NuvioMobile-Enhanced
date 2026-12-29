package com.nuvio.app.features.livetv

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.time.Clock

object LiveTvSportsDetailsRepository {
    private class Kept<T>(val value: T, val fetchedAtMillis: Long)

    private const val LOG_TAG = "LiveTvSports"
    private const val DETAILS_BASE = "https://site.api.espn.com/apis/site/v2/sports"
    private const val TABLE_BASE = "https://site.api.espn.com/apis/v2/sports"
    private const val LIVE_MAX_AGE_MILLIS = 45_000L
    private const val MAX_AGE_MILLIS = 15L * 60L * 1000L
    private const val MAX_KEPT = 16

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val headers = mapOf("Accept" to "application/json")
    private val gate = Mutex()
    private val locks = mutableMapOf<String, Mutex>()
    private val details = LinkedHashMap<String, Kept<LiveTvSportsDetails>>()
    private val tables = LinkedHashMap<String, Kept<LiveTvSportsTable?>>()

    suspend fun details(event: LiveTvSportsEvent): Result<LiveTvSportsDetails> {
        val key = "${event.key}:${event.state}"
        val maxAge = if (event.state == LiveTvSportsState.Live) LIVE_MAX_AGE_MILLIS else MAX_AGE_MILLIS
        return load(details, key, maxAge, "details of ${event.key}") {
            parseEspnDetails(fetch("$DETAILS_BASE/${event.league.path}/summary?event=${event.id}"), event.league)
        }
    }

    suspend fun table(league: LiveTvSportsLeague): Result<LiveTvSportsTable?> =
        load(tables, league.id, MAX_AGE_MILLIS, "table of ${league.id}") {
            parseEspnTable(fetch("$TABLE_BASE/${league.path}/standings"), league)
        }

    private suspend fun <T> load(
        kept: LinkedHashMap<String, Kept<T>>,
        key: String,
        maxAgeMillis: Long,
        label: String,
        read: suspend () -> T,
    ): Result<T> = gate.withLock { locks.getOrPut(label) { Mutex() } }.withLock {
        val now = Clock.System.now().toEpochMilliseconds()
        val previous = gate.withLock { kept[key] }
        if (previous != null && now - previous.fetchedAtMillis < maxAgeMillis) return@withLock Result.success(previous.value)
        try {
            val value = withContext(Dispatchers.Default) { read() }
            gate.withLock {
                kept.remove(key)
                kept[key] = Kept(value, now)
                while (kept.size > MAX_KEPT) kept.remove(kept.keys.first())
            }
            Result.success(value)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            InAppLogger.warn(LOG_TAG, "$label failed: ${error.message ?: error::class.simpleName}")
            if (previous != null) Result.success(previous.value) else Result.failure(error)
        }
    }

    private suspend fun fetch(url: String): JsonObject =
        json.parseToJsonElement(httpGetTextWithHeaders(url, headers)) as? JsonObject ?: error("unexpected response")
}
