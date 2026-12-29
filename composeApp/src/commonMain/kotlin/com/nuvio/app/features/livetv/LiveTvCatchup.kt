package com.nuvio.app.features.livetv

import kotlinx.serialization.Serializable

@Serializable
data class LiveTvCatchup(
    val type: String,
    val days: Int,
    val source: String? = null,
    val correctionHours: Double = 0.0,
    val timeZoneId: String? = null,
) {
    fun covers(startMillis: Long, nowMillis: Long): Boolean =
        startMillis < nowMillis && nowMillis - startMillis <= days.coerceAtLeast(1) * DAY_MILLIS

    private companion object {
        const val DAY_MILLIS = 24L * 60L * 60L * 1000L
    }
}

internal data class CatchupClock(val year: Int, val month: Int, val day: Int, val hour: Int, val minute: Int, val second: Int)

internal fun parseM3uCatchup(attribute: (String) -> String?): LiveTvCatchup? {
    val type = (attribute("catchup") ?: attribute("catchup-type"))?.trim()?.lowercase()?.takeIf { it.isNotBlank() && it != "none" }
    val days = (attribute("catchup-days") ?: attribute("tvg-rec") ?: attribute("timeshift"))?.trim()?.toIntOrNull() ?: 0
    if (type == null && days <= 0) return null
    return LiveTvCatchup(
        type = type ?: "default",
        days = days.takeIf { it > 0 } ?: 1,
        source = attribute("catchup-source")?.takeIf { it.isNotBlank() },
        correctionHours = attribute("catchup-correction")?.replace(',', '.')?.toDoubleOrNull() ?: 0.0,
    )
}

private val xtreamLink = Regex("""^(https?://[^?#\s]+?)/(?:live/)?([^/]+)/([^/]+)/(\d+)(\.[a-z0-9]+)?(\?.*)?$""", RegexOption.IGNORE_CASE)
private val flussonicLink = Regex("""^(https?://[^/]+)/(.*)/([^/?]*)(\?.*)?$""")
private val formattedToken = Regex("""\$?\{(utc|start|utcend|end|lutc|now|timestamp):([^}]+)\}""")
private val dividedToken = Regex("""\$?\{(duration|offset):(\d+)\}""")

internal class XtreamLogin(val serverUrl: String, val username: String, val password: String)

internal fun xtreamLoginOf(streamUrl: String): XtreamLogin? = xtreamLink.find(streamUrl)?.let { match ->
    XtreamLogin(match.groupValues[1], match.groupValues[2], match.groupValues[3])
}

internal fun usesXtreamCatchup(streamUrl: String, catchup: LiveTvCatchup): Boolean =
    xtreamLink.matches(streamUrl) && (catchup.source == null || catchup.source.contains("timeshift", ignoreCase = true))

internal fun buildCatchupUrl(
    streamUrl: String,
    catchup: LiveTvCatchup,
    startMillis: Long,
    endMillis: Long,
    nowMillis: Long,
    clockAt: (epochSeconds: Long, zoneId: String?) -> CatchupClock,
): String? {
    val correction = (catchup.correctionHours * 3600).toLong()
    val start = startMillis / 1000 + correction
    val end = endMillis / 1000 + correction
    val now = nowMillis / 1000
    val duration = (end - start).coerceAtLeast(60)
    fun xtream(): String? {
        val match = xtreamLink.find(streamUrl) ?: return null
        val (host, user, password, id) = match.destructured
        val extension = match.groupValues[5].ifEmpty { ".ts" }
        val time = clockAt(start, catchup.timeZoneId)
        val stamp = "${time.year}-${time.month.pad()}-${time.day.pad()}:${time.hour.pad()}-${time.minute.pad()}"
        return "$host/timeshift/$user/$password/${(duration + 59) / 60}/$stamp/$id$extension${match.groupValues[6]}"
    }
    fun shift(): String = "$streamUrl${if ('?' in streamUrl) '&' else '?'}utc=$start&lutc=$now"
    fun filled(template: String): String = fillCatchupTemplate(template, start, end, now, duration, catchup.timeZoneId, clockAt)
    val source = catchup.source
    return when (catchup.type) {
        "append" -> source?.let { streamUrl + filled(it) }
        "shift", "timeshift" -> if (source == null) xtream() ?: shift() else shift()
        "flussonic", "flussonic-hls", "flussonic-ts", "fs" -> flussonic(streamUrl, start, duration)
        "xc", "xtream" -> xtream()
        else -> when {
            source == null -> xtream() ?: shift()
            source.startsWith("http", ignoreCase = true) -> filled(source)
            else -> streamUrl + filled(source)
        }
    }
}

private fun flussonic(url: String, start: Long, duration: Long): String? {
    val (host, stream, file, query) = flussonicLink.find(url)?.destructured ?: return null
    if (file.isNotEmpty() && !file.endsWith(".m3u8")) return "$host/$stream/timeshift_abs-$start.ts$query"
    return "$host/$stream/${file.removeSuffix(".m3u8").ifEmpty { "index" }}-$start-$duration.m3u8$query"
}

private fun fillCatchupTemplate(
    template: String,
    start: Long,
    end: Long,
    now: Long,
    duration: Long,
    zoneId: String?,
    clockAt: (Long, String?) -> CatchupClock,
): String {
    val isXtream = template.contains("timeshift", ignoreCase = true)
    val formatZone = if (isXtream && zoneId != null) zoneId else "UTC"
    var filled = formattedToken.replace(template) { match ->
        val time = when (match.groupValues[1]) {
            "utcend", "end" -> end
            "lutc", "now", "timestamp" -> now
            else -> start
        }
        val clock = clockAt(time, formatZone)
        match.groupValues[2].map { letter -> clock.part(letter) ?: letter.toString() }.joinToString("")
    }
    filled = dividedToken.replace(filled) { match ->
        val value = if (match.groupValues[1] == "duration") duration else now - start
        (value / (match.groupValues[2].toLongOrNull()?.coerceAtLeast(1) ?: 1)).toString()
    }
    mapOf(
        "utc" to start,
        "start" to start,
        "utcend" to end,
        "end" to end,
        "lutc" to now,
        "now" to now,
        "timestamp" to now,
        "duration" to duration,
        "offset" to now - start,
    ).forEach { (key, value) ->
        filled = filled.replace("\${$key}", value.toString()).replace("{$key}", value.toString())
    }
    val local = clockAt(start, zoneId)
    "YmdHMS".forEach { letter -> filled = filled.replace("{$letter}", local.part(letter).orEmpty()) }
    return filled
}

private fun CatchupClock.part(letter: Char): String? = when (letter) {
    'Y' -> year.toString()
    'm' -> month.pad()
    'd' -> day.pad()
    'H' -> hour.pad()
    'M' -> minute.pad()
    'S' -> second.pad()
    else -> null
}

private fun Int.pad(): String = toString().padStart(2, '0')
