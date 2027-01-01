package com.nuvio.app.features.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.autosync.AutoSyncAnalysisOutcome
import com.nuvio.app.features.autosync.AutoSyncSyncedSubtitle
import com.nuvio.app.features.autosync.AutoSyncTimelineTimeMapper
import com.nuvio.app.features.autosync.AutoSyncVia
import com.nuvio.app.features.autosync.AutomaticSubtitleSync
import com.nuvio.app.features.autosync.EmbeddedSubtitleTimelineLoader
import com.nuvio.app.features.autosync.autoSyncCpuDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

private const val SECOND_SUBTITLE_TICK_MS = 20L
private const val SECOND_SUBTITLE_POLL_MS = 100L
private const val SECOND_SUBTITLE_MATCH_WAIT_MS = 300L
private const val SHOWN_LINE_POLL_MS = 200L
private const val MAX_POSITION_GUESS_MS = 1_000L

private val PlayerScreenRuntime.mainSubtitleKey: String?
    get() = when {
        useCustomSubtitles -> selectedAddonSubtitle?.let { "addon:${it.url}" }
        serverSubtitleTracks.isNotEmpty() -> serverSubtitleTracks.firstOrNull { it.isSelected }?.let { "server:${it.id}" }
        else -> subtitleTracks.firstOrNull { it.index == selectedSubtitleIndex }?.let { "video:${it.id}" }
    }

private val PlayerScreenRuntime.secondSubtitleTracks: List<SubtitleTrack>
    get() = if (playerController?.supportsSecondSubtitleTrack != true || serverSubtitleTracks.isNotEmpty()) {
        emptyList()
    } else {
        subtitleTracks.filter {
            it.canBeSecondSubtitle() && "video:${it.id}" != mainSubtitleKey && !(useCustomSubtitles && it.isSelected)
        }
    }

private val PlayerScreenRuntime.secondAddonSubtitles: List<AddonSubtitle>
    get() = addonSubtitles.filter { "addon:${it.url}" != mainSubtitleKey }

private val PlayerScreenRuntime.activeSecondSubtitle: SecondSubtitle?
    get() {
        val main = mainSubtitleKey ?: return null
        return when (val second = secondSubtitle) {
            is SecondSubtitle.Addon -> second.takeIf { "addon:${it.subtitle.url}" != main }
            is SecondSubtitle.BuiltIn -> second.takeIf { chosen -> secondSubtitleTracks.any { it.id == chosen.trackId } }
            null -> null
        }
    }

internal val PlayerScreenRuntime.secondSubtitleUiState: SecondSubtitleUiState
    get() = SecondSubtitleUiState(
        selected = activeSecondSubtitle,
        status = secondSubtitleStatus,
        offsetMs = secondSubtitleOffsetMs,
        tracks = secondSubtitleTracks,
        addonSubtitles = secondAddonSubtitles,
        isAvailable = mainSubtitleKey != null,
        canBeStacked = isMainSubtitleText,
        style = subtitleStyle,
    )

private val PlayerScreenRuntime.isMainSubtitleText: Boolean
    get() = when {
        useCustomSubtitles -> selectedAddonSubtitle?.formatBadge == null
        hasBurnedInServerSubtitle -> false
        else -> subtitleTracks.firstOrNull { it.index == selectedSubtitleIndex }?.formatBadge == null
    }

internal val PlayerScreenRuntime.needsAppDrawnMainSubtitle: Boolean
    get() = subtitleStyle.secondStacked && isMainSubtitleText && activeSecondSubtitle != null

internal fun PlayerScreenRuntime.resetSecondSubtitle() {
    secondSubtitle = null
    secondSubtitleRestorePending = true
}

internal fun PlayerScreenRuntime.selectSecondSubtitleByUser(selection: SecondSubtitle?) {
    secondSubtitleRestorePending = false
    secondSubtitle = selection
    updateTrackPreference { current ->
        when (selection) {
            is SecondSubtitle.Addon -> current.copy(
                secondSubtitleType = PersistedSubtitleSelectionType.ADDON,
                secondSubtitleLanguage = selection.subtitle.language,
                secondSubtitleName = selection.subtitle.display,
                secondSubtitleAddonName = selection.subtitle.addonName,
                secondSubtitleUrl = selection.subtitle.url,
            )
            is SecondSubtitle.BuiltIn -> {
                val track = subtitleTracks.firstOrNull { it.id == selection.trackId }
                current.copy(
                    secondSubtitleType = PersistedSubtitleSelectionType.INTERNAL,
                    secondSubtitleLanguage = track?.language,
                    secondSubtitleName = track?.label,
                    secondSubtitleAddonName = null,
                    secondSubtitleUrl = null,
                )
            }
            null -> current.copy(
                secondSubtitleType = null,
                secondSubtitleLanguage = null,
                secondSubtitleName = null,
                secondSubtitleAddonName = null,
                secondSubtitleUrl = null,
            )
        }
    }
}

internal fun PlayerScreenRuntime.setSecondSubtitleOffset(offsetMs: Int) {
    secondSubtitleOffsetMs = offsetMs.coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS)
}

private fun PlayerScreenRuntime.restoreSecondSubtitle() {
    if (!secondSubtitleRestorePending || mainSubtitleKey == null || parentMetaId.isBlank()) return
    val preference = PlayerTrackPreferenceStorage.load(parentMetaId)
    if (preference?.secondSubtitleType == null) {
        secondSubtitleRestorePending = false
        return
    }
    secondSubtitle = findSecondSubtitle(
        preference = preference,
        addonSubtitles = secondAddonSubtitles,
        tracks = secondSubtitleTracks,
        isLoadingChoices = isLoadingAddonSubtitles || !hasScannedTextTracksOnce,
    ) ?: return
    secondSubtitleRestorePending = false
}

private fun PlayerScreenRuntime.currentSubtitlePositionMs(): Long {
    playerController?.livePositionMs()?.let { return it }
    val snapshot = playbackSnapshot
    if (!snapshot.isPlaying || snapshot.isLoading) return snapshot.positionMs
    val elapsedMs = playbackSnapshotMark?.elapsedNow()?.inWholeMilliseconds ?: 0L
    return snapshot.positionMs + (elapsedMs.coerceIn(0L, MAX_POSITION_GUESS_MS) * snapshot.playbackSpeed).toLong()
}

private fun PlayerScreenRuntime.subtitleFileHeaders(url: String): Map<String, String> =
    externalSubtitles.firstOrNull { it.url == url }?.headers.orEmpty()

private val PlayerScreenRuntime.subtitleReferenceSource: String?
    get() = (if (activeTorrentInfoHash != null) p2pResolvedSourceUrl else activePlaybackSourceUrl)
        ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }

private suspend fun PlayerScreenRuntime.matchSecondSubtitle(second: SecondSubtitleFile): List<SubtitleSyncCue>? =
    selectedAddonSubtitle.takeIf { useCustomSubtitles }
        ?.let { matchToMainFile(second, it) }
        ?: if (useCustomSubtitles) null else matchToVideoTrack(second)

private suspend fun PlayerScreenRuntime.matchToMainFile(
    second: SecondSubtitleFile,
    main: AddonSubtitle,
): List<SubtitleSyncCue>? {
    val file = mainSubtitleFile?.takeIf { it.url == main.url }
        ?: loadSecondSubtitleFile(main.url, subtitleFileHeaders(main.url), main.language)
        ?: return null
    mainSubtitleFile = file
    val retiming = mainSubtitleRetiming?.takeIf { it.url == main.url && it.applied }
    val applied = retiming?.takeIf { it.via == AutoSyncVia.EMBEDDED }?.let {
        AutomaticSubtitleSync.appliedTimeline(subtitleReferenceSource.orEmpty(), main.url)
    }
    return withContext(autoSyncCpuDispatcher) {
        val mapper = applied?.let(::AutoSyncTimelineTimeMapper)
        fun shown(cues: List<SubtitleSyncCue>) = mapper?.retime(cues) ?: retiming?.retime(cues) ?: cues
        val timeline = AutomaticSubtitleSync.alignToReference(shown(file.dialogue), second.dialogue)
            ?: return@withContext null
        snapToMainSubtitle(AutoSyncTimelineTimeMapper(timeline).retime(second.cues), shown(file.cues))
    }
}

private suspend fun PlayerScreenRuntime.matchToVideoTrack(second: SecondSubtitleFile): List<SubtitleSyncCue>? {
    val source = subtitleReferenceSource ?: return null
    val headers = sanitizePlaybackHeaders(activeSourceHeaders)
    val mainTrack = subtitleTracks.firstOrNull { it.index == selectedSubtitleIndex }
    var outcome: AutoSyncAnalysisOutcome? = null
    val timeline = AutomaticSubtitleSync.findTimelineRetime(
        sourceKey = source,
        sourceHeaders = headers,
        selectedSubtitleUrl = second.url,
        selectedSubtitleHeaders = subtitleFileHeaders(second.url),
        selectedSubtitleBodyDeferred = CompletableDeferred(second.body),
        preferredLanguage = mainTrack?.language,
        onAnalysisOutcome = { outcome = it },
        allowLiveReference = false,
    )?.timeline
    InAppLogger.info("SecondSubtitle", "Video timing matched=${timeline != null} outcome=${outcome ?: "none"}")
    if (timeline == null) return null
    val reference = EmbeddedSubtitleTimelineLoader.load(source, headers)?.tracks.orEmpty()
        .filter { track ->
            val language = mainTrack?.language
            language != null && SubtitleLanguageMatching.matchesLanguageCode(track.language, language)
        }
        .maxByOrNull { it.cues.size }
    return withContext(autoSyncCpuDispatcher) {
        val matched = AutoSyncTimelineTimeMapper(timeline).retime(second.cues)
        if (reference == null) matched else snapToMainSubtitle(matched, reference.cues, reference.estimatedEndStartsMs)
    }
}

private suspend fun PlayerScreenRuntime.followShownLines(second: SecondSubtitleFile, mainKey: String) {
    val controller = playerController ?: return
    if (shownMainLinesKey != mainKey) {
        shownMainLinesKey = mainKey
        shownMainLines = ShownLines()
    }
    val lines = shownMainLines
    var applied: LineTiming? = null
    var isFirstCheck = true
    while (true) {
        val startMs = controller.mainSubtitleStartMs()
        val isNewLine = startMs != null && lines.add(startMs)
        if ((isNewLine || isFirstCheck) && secondSubtitleOffsetMs == 0) {
            val matched = withContext(autoSyncCpuDispatcher) {
                matchShownLines(lines.recent, second.dialogue)?.let { timing ->
                    timing.takeUnless { it.isCloseTo(applied) }?.let { it to it.retime(second.cues) }
                }
            }
            if (matched != null && secondSubtitleOffsetMs == 0) {
                applied = matched.first
                secondSubtitleCues = fixSubtitleSyncCuesForDisplay(matched.second)
                secondSubtitleStatus = SecondSubtitleStatus.Matched
                InAppLogger.info(
                    "SecondSubtitle",
                    "Matched to shown lines shiftMs=${matched.first.shiftMs} scale=${matched.first.scale}",
                )
            }
        }
        isFirstCheck = false
        delay(SHOWN_LINE_POLL_MS)
    }
}

@Composable
internal fun PlayerScreenRuntime.BindSecondSubtitleEffects() {
    LaunchedEffect(Unit) {
        combine(AutoSyncSyncedSubtitle.status, AutoSyncSyncedSubtitle.details) { status, details -> status to details }
            .collect { (status, details) ->
                when {
                    details != null -> mainSubtitleRetiming = details
                    status != null || mainSubtitleRetiming?.via == AutoSyncVia.AUDIO -> mainSubtitleRetiming = null
                }
            }
    }

    LaunchedEffect(playerController) {
        if (secondSubtitle is SecondSubtitle.BuiltIn) resetSecondSubtitle()
    }

    val mainKey = mainSubtitleKey
    LaunchedEffect(
        playerController,
        mainKey,
        addonSubtitles,
        isLoadingAddonSubtitles,
        subtitleTracks,
        hasScannedTextTracksOnce,
        secondSubtitleRestorePending,
    ) {
        restoreSecondSubtitle()
    }

    val active = activeSecondSubtitle
    val trackId = (active as? SecondSubtitle.BuiltIn)?.trackId
    val trackIndex = subtitleTracks.firstOrNull { it.id == trackId }?.index ?: -1
    val trackDelayMs = if (useCustomSubtitles) 0 else subtitleDelayMs
    LaunchedEffect(playerController, trackIndex, trackDelayMs) {
        playerController?.selectSecondSubtitleTrack(trackIndex, trackDelayMs)
    }
    LaunchedEffect(playerController, trackId) {
        val controller = playerController
        if (trackId == null || controller == null) return@LaunchedEffect
        secondSubtitleStatus = SecondSubtitleStatus.None
        try {
            while (true) {
                secondSubtitleStack.text = controller.secondSubtitleText().trim()
                delay(SECOND_SUBTITLE_POLL_MS)
            }
        } finally {
            secondSubtitleStack.text = ""
        }
    }

    val addon = (active as? SecondSubtitle.Addon)?.subtitle
    LaunchedEffect(addon?.url) {
        secondSubtitleOffsetMs = 0
        secondSubtitleFile = null
        secondSubtitleCues = emptyList()
        if (addon == null) return@LaunchedEffect
        secondSubtitleStatus = SecondSubtitleStatus.Loading
        val file = loadSecondSubtitleFile(addon.url, subtitleFileHeaders(addon.url), addon.language)
        if (file == null) {
            secondSubtitleStatus = SecondSubtitleStatus.Unavailable
            return@LaunchedEffect
        }
        secondSubtitleCues = fixSubtitleSyncCuesForDisplay(file.cues)
        secondSubtitleFile = file
    }

    val file = secondSubtitleFile
    val retiming = mainSubtitleRetiming?.takeIf { useCustomSubtitles && mainKey == "addon:${it.url}" }
    LaunchedEffect(playerController, file, mainKey, retiming, activePlaybackSourceUrl, p2pResolvedSourceUrl) {
        if (file == null || mainKey == null) return@LaunchedEffect
        secondSubtitleStatus = SecondSubtitleStatus.Matching
        delay(SECOND_SUBTITLE_MATCH_WAIT_MS)
        val matched = try {
            matchSecondSubtitle(file)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        if (matched != null) secondSubtitleOffsetMs = 0
        secondSubtitleCues = fixSubtitleSyncCuesForDisplay(matched ?: file.cues)
        if (matched != null) {
            secondSubtitleStatus = SecondSubtitleStatus.Matched
        } else if (mainKey.startsWith("video:")) {
            secondSubtitleStatus = SecondSubtitleStatus.Learning
            followShownLines(file, mainKey)
        } else {
            secondSubtitleStatus = SecondSubtitleStatus.NotMatched
        }
    }

    val hidesSoundCues = subtitleStyle.stripSdh
    val cues = remember(secondSubtitleCues, hidesSoundCues) {
        if (hidesSoundCues) {
            secondSubtitleCues.mapNotNull { cue -> SubtitleSdhFilter.filter(cue.text)?.let { cue.copy(text = it) } }
        } else {
            secondSubtitleCues
        }
    }
    LaunchedEffect(cues) {
        if (cues.isEmpty()) return@LaunchedEffect
        try {
            while (true) {
                val positionMs = currentSubtitlePositionMs() - subtitleDelayMs - secondSubtitleOffsetMs
                secondSubtitleStack.text = shownSecondSubtitleText(cues, positionMs)
                delay(SECOND_SUBTITLE_TICK_MS)
            }
        } finally {
            secondSubtitleStack.text = ""
        }
    }
}

@Composable
internal fun PlayerScreenRuntime.SecondSubtitleOverlay(
    visible: Boolean,
    controlsVisible: Boolean,
    modifier: Modifier = Modifier,
) {
    val stack = secondSubtitleStack
    val isCasting by remember(this) { derivedStateOf { playbackSnapshot.castDeviceName != null } }
    val isShown = visible && !isCasting
    val isStacked = needsAppDrawnMainSubtitle && stack.isMainDrawn
    SideEffect { stack.isOn = isShown && isStacked }
    val drop by animateDpAsState(
        targetValue = if (controlsVisible) 56.dp else 0.dp,
        animationSpec = tween(durationMillis = 200),
        label = "secondSubtitleDrop",
    )
    if (!isShown || isStacked) return
    val text = stack.text
    val cues = remember(text) {
        StyledSubtitleCues(
            listOf(StyledSubtitleBlock(AnnotatedString(text), vertical = SubtitleVerticalPosition.TOP)),
        )
    }
    val mainStyle = subtitleStyle
    val style = remember(mainStyle) { mainStyle.forSecondSubtitle() }
    CompositionLocalProvider(LocalSecondSubtitleStack provides null) {
        StyledSubtitleOverlay(
            cues = cues,
            style = style,
            modifier = modifier.offset { IntOffset(0, drop.roundToPx()) },
        )
    }
}
