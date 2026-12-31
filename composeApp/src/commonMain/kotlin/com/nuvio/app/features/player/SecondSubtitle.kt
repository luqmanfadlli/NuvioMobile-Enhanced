package com.nuvio.app.features.player

import com.nuvio.app.features.autosync.AutoSyncDetails
import com.nuvio.app.features.autosync.AutoSyncSdhCueFilter
import com.nuvio.app.features.autosync.AutoSyncSubtitleCueParser
import com.nuvio.app.features.autosync.AutoSyncTimelineRetimer
import com.nuvio.app.features.autosync.AutomaticSubtitleSync
import com.nuvio.app.features.autosync.SubtitleCharsetDetector
import com.nuvio.app.features.autosync.SubtitleTimeMapping
import com.nuvio.app.features.autosync.autoSyncCpuDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlin.math.roundToLong

private const val MAX_SHOWN_CUES = 3
private const val LOOK_BACK_CUES = 40
private val assDrawing = Regex("""^m\s+-?\d+(\.\d+)?\s+-?\d+(\.\d+)?\s+[lbmnsc]\b.*""", RegexOption.DOT_MATCHES_ALL)

internal sealed interface SecondSubtitle {
    data class BuiltIn(val trackId: String) : SecondSubtitle
    data class Addon(val subtitle: AddonSubtitle) : SecondSubtitle
}

internal enum class SecondSubtitleStatus { None, Loading, Matching, Matched, Learning, NotMatched, Unavailable }

internal data class SecondSubtitleUiState(
    val selected: SecondSubtitle? = null,
    val status: SecondSubtitleStatus = SecondSubtitleStatus.None,
    val offsetMs: Int = 0,
    val tracks: List<SubtitleTrack> = emptyList(),
    val addonSubtitles: List<AddonSubtitle> = emptyList(),
    val isAvailable: Boolean = false,
    val canBeStacked: Boolean = true,
    val style: SubtitleStyleState = SubtitleStyleState.DEFAULT,
)

internal class SecondSubtitleFile(val url: String, val body: String, val cues: List<SubtitleSyncCue>) {
    val dialogue: List<SubtitleSyncCue> = AutoSyncSdhCueFilter.dialogueCues(cues)
}

internal expect fun readLocalSubtitleBytes(url: String): ByteArray?

internal suspend fun loadSecondSubtitleFile(
    url: String,
    headers: Map<String, String>,
    language: String?,
): SecondSubtitleFile? = try {
    val body = if (url.startsWith("file:", ignoreCase = true)) {
        withContext(autoSyncCpuDispatcher) {
            readLocalSubtitleBytes(url)?.let { SubtitleCharsetDetector.decode(it, languageHint = language) }
        }
    } else {
        AutomaticSubtitleSync.downloadSubtitleBody(url, headers, language)
    }
    body?.let {
        withContext(autoSyncCpuDispatcher) {
            val cues = AutoSyncTimelineRetimer.normalizeExternalTimeline(AutoSyncSubtitleCueParser.parse(it, url))
                .filterNot { cue -> assDrawing.matches(cue.text) }
            SecondSubtitleFile(url, it, cues).takeIf { cues.isNotEmpty() }
        }
    }
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    null
}

internal fun AutoSyncDetails.retime(cues: List<SubtitleSyncCue>): List<SubtitleSyncCue> {
    if (!applied) return cues
    fun map(timeMs: Long): Long {
        val segment = segments.lastOrNull { timeMs * it.scale + it.shiftMs >= it.fromMediaMs } ?: segments.first()
        return (timeMs * segment.scale + segment.shiftMs).roundToLong().coerceAtLeast(0L)
    }
    return cues.map { it.copy(startTimeMs = map(it.startTimeMs), endTimeMs = map(it.endTimeMs)) }
}

internal fun SubtitleTimeMapping.retime(cues: List<SubtitleSyncCue>): List<SubtitleSyncCue> =
    cues.map { cue ->
        val start = mapStartMs(cue.startTimeMs)
        cue.copy(startTimeMs = start, endTimeMs = maxOf(mapEndMs(cue.endTimeMs), start + 1L))
    }.sortedBy { it.startTimeMs }

internal fun shownSecondSubtitleText(cues: List<SubtitleSyncCue>, positionMs: Long): String {
    var low = 0
    var high = cues.size
    while (low < high) {
        val middle = (low + high) ushr 1
        if (cues[middle].startTimeMs <= positionMs) low = middle + 1 else high = middle
    }
    return cues.subList((low - LOOK_BACK_CUES).coerceAtLeast(0), low)
        .filter { positionMs < it.endTimeMs }
        .map { it.text }
        .distinct()
        .takeLast(MAX_SHOWN_CUES)
        .joinToString("\n")
}

internal fun SubtitleTrack.canBeSecondSubtitle(): Boolean =
    formatBadge == null || formatBadge == SubtitleFormatBadge.ASS

internal fun findSecondSubtitle(
    preference: PersistedPlayerTrackPreference,
    addonSubtitles: List<AddonSubtitle>,
    tracks: List<SubtitleTrack>,
    isLoadingChoices: Boolean,
): SecondSubtitle? {
    val language = preference.secondSubtitleLanguage?.takeIf { it.isNotBlank() } ?: return null
    val addon = findPersistedAddonSubtitle(
        addonSubtitles,
        PersistedPlayerTrackPreference(
            subtitleLanguage = language,
            subtitleName = preference.secondSubtitleName,
            addonSubtitleUrl = preference.secondSubtitleUrl,
            addonSubtitleAddonName = preference.secondSubtitleAddonName,
        ),
    )
    val track = tracks.filter { subtitleTrackMatchesLanguage(it, language) }
        .sortedWith(compareBy({ it.isForced }, { !it.label.equals(preference.secondSubtitleName, ignoreCase = true) }))
        .firstOrNull()
        ?.takeIf { !it.isForced || it.label.equals(preference.secondSubtitleName, ignoreCase = true) }
    val fromAddon = addon?.let { SecondSubtitle.Addon(it) }
    val fromVideo = track?.let { SecondSubtitle.BuiltIn(it.id) }
    if (preference.secondSubtitleType == PersistedSubtitleSelectionType.INTERNAL) {
        return fromVideo ?: fromAddon.takeUnless { isLoadingChoices }
    }
    val isExactAddon = addon != null && (
        addon.url == preference.secondSubtitleUrl ||
            preference.secondSubtitleAddonName.isNullOrBlank() ||
            addon.addonName.equals(preference.secondSubtitleAddonName, ignoreCase = true)
        )
    if (isLoadingChoices && !isExactAddon) return null
    return fromAddon ?: fromVideo
}
