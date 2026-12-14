package com.nuvio.app.features.cloud

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

internal data class CloudParsedTitle(
    val title: String,
    val year: Int?,
    val season: Int?,
    val episode: Int?,
    val isSeries: Boolean,
) {
    val lookupKey: String
        get() = "${if (isSeries) "tv" else "movie"}|${title.lowercase()}|${if (isSeries) "" else year ?: ""}"
}

private val extensionRegex = Regex("\\.(mkv|mp4|m4v|avi|mov|wmv|webm|ts|m2ts|mts|mpg|mpeg|flv|ogv|3gp)$", RegexOption.IGNORE_CASE)
private val leadingTagRegex = Regex("^(\\s*[\\[(][^\\])]*[\\])]\\s*)+")
private val episodeRegex = Regex("(?<![a-z0-9])s(\\d{1,2})[ ._-]?e(\\d{1,4})(?![0-9])", RegexOption.IGNORE_CASE)
private val crossEpisodeRegex = Regex("(?<![a-z0-9])(\\d{1,2})x(\\d{2,3})(?![0-9])", RegexOption.IGNORE_CASE)
private val seasonRegex = Regex("(?<![a-z0-9])(?:s(\\d{1,2})(?![0-9e])|season[ ._-]?(\\d{1,2}))", RegexOption.IGNORE_CASE)
private val animeEpisodeRegex = Regex("[ ._-]-[ ._-](\\d{1,4})(?:v\\d)?(?=[ ._\\[(-]|$)")
private val yearRegex = Regex("(?<![0-9])(19[2-9]\\d|20[0-4]\\d)(?![0-9])")
private val stopRegex = Regex(
    "(?<![a-z0-9])(2160p|1080p|720p|576p|480p|4k|uhd|web[ ._-]?dl|webrip|web|bluray|blu[ ._-]?ray|bdrip|brrip|remux|hdtv|dvdrip|x26[45]|h[ ._]?26[45]|hevc|avc|hdr|dv|repack|proper|multi|complete|extended|imax|amzn|nf|dsnp|hmax|atvp)(?![a-z0-9])",
    RegexOption.IGNORE_CASE,
)

internal fun parseCloudTitle(rawName: String): CloudParsedTitle? {
    var name = rawName.substringAfterLast('/').replace(extensionRegex, "")
    name = name.replace(leadingTagRegex, "")
    val episodeMatch = episodeRegex.find(name) ?: crossEpisodeRegex.find(name)
    val seasonMatch = if (episodeMatch == null) seasonRegex.find(name) else null
    val animeMatch = if (episodeMatch == null && seasonMatch == null) animeEpisodeRegex.find(name) else null
    val yearMatch = yearRegex.findAll(name).firstOrNull { it.range.first > 0 }
    val stopMatch = stopRegex.find(name)
    val cut = listOfNotNull(
        episodeMatch?.range?.first,
        seasonMatch?.range?.first,
        animeMatch?.range?.first,
        yearMatch?.range?.first,
        stopMatch?.range?.first,
    ).filter { it > 0 }.minOrNull() ?: name.length
    val title = name.substring(0, cut)
        .replace(Regex("[._]+"), " ")
        .replace(Regex("[\\[\\](){}]"), " ")
        .replace(Regex("\\s+-\\s*$"), "")
        .replace(Regex("\\s+"), " ")
        .trim(' ', '-')
    if (title.length < 2) return null
    val season = episodeMatch?.groupValues?.get(1)?.toIntOrNull()
        ?: seasonMatch?.let { (it.groupValues[1].ifBlank { it.groupValues[2] }).toIntOrNull() }
        ?: animeMatch?.let { 1 }
    val episode = episodeMatch?.groupValues?.get(2)?.toIntOrNull()
        ?: animeMatch?.groupValues?.get(1)?.toIntOrNull()
    return CloudParsedTitle(
        title = title,
        year = yearMatch?.value?.toIntOrNull(),
        season = season,
        episode = episode,
        isSeries = season != null || episode != null,
    )
}

private const val ParseCacheLimit = 4096
private val parseCacheLock = SynchronizedObject()
private val parseCache = HashMap<String, Result<CloudParsedTitle?>>()

internal fun parseCloudTitleCached(rawName: String): CloudParsedTitle? {
    synchronized(parseCacheLock) { parseCache[rawName] }?.let { return it.getOrNull() }
    val parsed = parseCloudTitle(rawName)
    synchronized(parseCacheLock) {
        if (parseCache.size >= ParseCacheLimit) parseCache.clear()
        parseCache[rawName] = Result.success(parsed)
    }
    return parsed
}
