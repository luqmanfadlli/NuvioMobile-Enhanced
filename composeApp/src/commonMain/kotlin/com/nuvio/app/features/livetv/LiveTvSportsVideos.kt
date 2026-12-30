package com.nuvio.app.features.livetv

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

enum class LiveTvSportsVideoKind { Full, Condensed, Recap, Highlights, Clip }

data class LiveTvSportsVideo(
    val id: String,
    val title: String,
    val provider: String,
    val kind: LiveTvSportsVideoKind,
    val duration: String? = null,
    val url: String? = null,
    val youTubeId: String? = null,
)

private const val HOUR = 60L * 60L * 1000L
private const val DAY = 24L * HOUR
private const val MAX_ESPN_VIDEOS = 8
private const val MAX_YOUTUBE_VIDEOS = 8

internal fun parseEspnVideos(root: JsonObject): List<LiveTvSportsVideo> =
    (root["videos"] as? JsonArray).orEmpty().mapNotNull { element ->
        val video = element as? JsonObject ?: return@mapNotNull null
        val title = video.text("headline") ?: return@mapNotNull null
        val source = video.child("links")?.child("source")
        val url = listOfNotNull(source?.child("HLS")?.text("href"), source?.child("HD")?.text("href"), source?.text("href"))
            .firstOrNull { it.startsWith("https://") }
            ?: return@mapNotNull null
        val coverage = video.child("tracking")?.text("coverageType").orEmpty()
        LiveTvSportsVideo(
            id = "espn:${video.text("id") ?: url}",
            title = title,
            provider = "ESPN",
            kind = when {
                title.contains("condensed", ignoreCase = true) -> LiveTvSportsVideoKind.Condensed
                title.contains("recap", ignoreCase = true) -> LiveTvSportsVideoKind.Recap
                title.contains("highlights", ignoreCase = true) || coverage.contains("Game Highlight", ignoreCase = true) ->
                    LiveTvSportsVideoKind.Highlights
                else -> LiveTvSportsVideoKind.Clip
            },
            duration = video.text("duration")?.toIntOrNull()?.takeIf { it > 0 }
                ?.let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" },
            url = url,
        )
    }.distinctBy { it.id }.sortedBy { it.kind }.take(MAX_ESPN_VIDEOS)

internal fun youTubeSearchQuery(event: LiveTvSportsEvent): String {
    val subject = if (event.competitors.size == 2) event.competitors.joinToString(" vs ") { it.name } else event.name.replace(" – ", " ")
    return "$subject highlights"
}

private val fullWords = Regex("full (?:match|game|race|fight|event|replay)|(?:match|game|race) replay", RegexOption.IGNORE_CASE)
private val wantedWords = Regex("highlight|recap|condensed|full (?:match|game|race|fight|event|replay)|replay|all (?:the )?goals", RegexOption.IGNORE_CASE)
private val unwantedWords = Regex(
    "preview|prediction|predict|watch ?along|reaction|podcast|gameplay|simulation|press conference|line ?ups?|training|" +
        "\\b(?:fifa|efootball|pes|2k\\d\\d|ea fc|fc ?2\\d|madden|esports?)\\b",
    RegexOption.IGNORE_CASE,
)
private val titleYear = Regex("\\b(20\\d{2})\\b")
private val publishedAge = Regex("(\\d+)\\s+(minute|hour|day|week|month|year)s?\\s+ago", RegexOption.IGNORE_CASE)

internal fun publishedRange(text: String, nowMillis: Long): LongRange? {
    val match = publishedAge.find(text) ?: return null
    val unit = when (match.groupValues[2].lowercase()) {
        "minute" -> HOUR / 60
        "hour" -> HOUR
        "day" -> DAY
        "week" -> 7 * DAY
        "month" -> 30 * DAY
        else -> 365 * DAY
    }
    val count = match.groupValues[1].toLong()
    return (nowMillis - (count + 1) * unit)..(nowMillis - count * unit)
}

internal fun parseYouTubeVideos(root: JsonElement, event: LiveTvSportsEvent, nowMillis: Long): List<LiveTvSportsVideo> {
    val renderers = mutableListOf<JsonObject>()
    collectVideoRenderers(root, renderers)
    return renderers.mapNotNull { video ->
        val id = video.text("videoId")?.takeIf { it.length == 11 } ?: return@mapNotNull null
        val title = video.label("title") ?: return@mapNotNull null
        if (!wantedWords.containsMatchIn(title) || unwantedWords.containsMatchIn(title)) return@mapNotNull null
        if (!isVerified(video) || !titleNames(event, title)) return@mapNotNull null
        val published = video.label("publishedTimeText")?.let { publishedRange(it, nowMillis) } ?: return@mapNotNull null
        if (published.last < event.startMillis || published.first > event.startMillis + 4 * DAY) return@mapNotNull null
        val eventYear = (parseableYear(event.startMillis) - 1)..parseableYear(event.startMillis) + 1
        if (titleYear.findAll(title).any { it.value.toInt() !in eventYear }) return@mapNotNull null
        LiveTvSportsVideo(
            id = "youtube:$id",
            title = title,
            provider = video.label("ownerText") ?: video.label("longBylineText") ?: "YouTube",
            kind = when {
                title.contains("highlight", ignoreCase = true) -> LiveTvSportsVideoKind.Highlights
                title.contains("condensed", ignoreCase = true) -> LiveTvSportsVideoKind.Condensed
                fullWords.containsMatchIn(title) -> LiveTvSportsVideoKind.Full
                title.contains("recap", ignoreCase = true) -> LiveTvSportsVideoKind.Recap
                else -> LiveTvSportsVideoKind.Highlights
            },
            duration = video.label("lengthText"),
            youTubeId = id,
        )
    }.distinctBy { it.id }.sortedBy { it.kind }.take(MAX_YOUTUBE_VIDEOS)
}

internal fun countYouTubeVideos(root: JsonElement): Int =
    mutableListOf<JsonObject>().also { collectVideoRenderers(root, it) }.size

private fun parseableYear(millis: Long): Int = 1970 + (millis / (365.2425 * DAY)).toInt()

private fun collectVideoRenderers(element: JsonElement, into: MutableList<JsonObject>) {
    when (element) {
        is JsonObject -> element.forEach { (key, value) ->
            if (key == "videoRenderer" && value is JsonObject) into += value else collectVideoRenderers(value, into)
        }
        is JsonArray -> element.forEach { collectVideoRenderers(it, into) }
        else -> Unit
    }
}

private fun isVerified(video: JsonObject): Boolean =
    (video["ownerBadges"] as? JsonArray).orEmpty().any { badge ->
        (badge as? JsonObject)?.child("metadataBadgeRenderer")?.text("style").orEmpty().contains("VERIFIED")
    }

private fun JsonObject.child(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)

private fun JsonObject.label(key: String): String? {
    val label = child(key) ?: return null
    return label.text("simpleText")
        ?: (label["runs"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("text") as? JsonPrimitive }
            .joinToString("") { it.contentOrNull.orEmpty() }
            .trim()
            .takeIf(String::isNotBlank)
}
