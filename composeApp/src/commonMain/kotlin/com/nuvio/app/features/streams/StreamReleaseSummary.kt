package com.nuvio.app.features.streams

internal data class StreamReleaseSummary(
    val releaseName: String?,
    val details: String,
)

internal fun StreamItem.releaseSummary(sizeBytes: Long?): StreamReleaseSummary {
    val info = SmartStreamQuality.cached(this)
    val name = releaseName()
    val details = listOfNotNull(
        info.resolution?.label,
        info.hdr?.label,
        info.codec?.takeIf { it != SmartCodec.OTHER }?.label,
        compactAudioLabel(info.audio),
        info.source?.label,
        name?.let(::releaseGroupOf),
        (sizeBytes ?: info.sizeBytes)?.takeIf { it > 0 }?.let(::formatSmartSize),
        addonName.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    return StreamReleaseSummary(releaseName = name, details = details)
}

private fun StreamItem.releaseName(): String? =
    behaviorHints.filename?.trim()?.takeIf { it.isNotEmpty() }
        ?: streamSubtitle?.lineSequence()?.map { it.trim() }?.firstOrNull { it.looksLikeReleaseName() }

private fun String.looksLikeReleaseName(): Boolean =
    length >= 8 && !contains(' ') && count { it == '.' } >= 2

private fun compactAudioLabel(audio: Set<SmartAudio>): String? = when {
    SmartAudio.ATMOS in audio -> "Atmos"
    SmartAudio.DTS_TRUEHD in audio -> "DTS/TrueHD"
    SmartAudio.DOLBY_DIGITAL in audio -> "DD+"
    SmartAudio.STEREO in audio -> "2.0"
    else -> null
}

private val videoExtension = Regex("\\.(mkv|mp4|avi|ts|m2ts|webm|mov)$", RegexOption.IGNORE_CASE)
private val leadingGroup = Regex("^\\[([^\\]]{2,24})]")
private val trailingGroup = Regex("-([A-Za-z0-9]{2,20})(\\[[^\\]]*])?$")
private val notGroups = setOf(
    "dl", "rip", "web", "x264", "x265", "h264", "h265", "hevc", "avc", "av1",
    "1080p", "2160p", "720p", "480p", "hdr", "dv", "remux", "bluray", "sdr",
)

internal fun releaseGroupOf(releaseName: String): String? {
    val name = releaseName.trim().replace(videoExtension, "")
    leadingGroup.find(name)?.groupValues?.get(1)?.trim()?.let { return it }
    val group = trailingGroup.find(name)?.groupValues?.get(1) ?: return null
    return group.takeUnless { it.lowercase() in notGroups }
}
