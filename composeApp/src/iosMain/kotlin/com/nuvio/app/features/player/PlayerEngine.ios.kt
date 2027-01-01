package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.interop.UIKitViewController
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.touchlab.kermit.Logger
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.ui.collectAfterPlayback
import com.nuvio.app.core.ui.trimImageMemoryForPlayback
import com.nuvio.app.features.autosync.AutoSyncMpvCoordinator
import com.nuvio.app.features.autosync.AutoSyncMpvEngineController
import com.nuvio.app.features.audiosync.AudioSyncNativeRegistry
import com.nuvio.app.features.audiosync.createIosAudioSyncFallback
import com.nuvio.app.features.autosync.IosAutoSyncMpvPlatform
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_play
import nuvio.composeapp.generated.resources.player_error_mpv_unavailable
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private const val TAG = "NuvioiOSPlayer"

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun PlatformPlayerSurface(
    sourceUrl: String,
    sourceAudioUrl: String?,
    sourceHeaders: Map<String, String>,
    sourceResponseHeaders: Map<String, String>,
    clearKeys: String?,
    externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
    streamType: String?,
    useYoutubeChunkedPlayback: Boolean,
    modifier: Modifier,
    playWhenReady: Boolean,
    initialPositionMs: Long?,
    initialProgressFraction: Float?,
    initialPositionRequestKey: String?,
    resizeMode: PlayerResizeMode,
    playbackEngine: AndroidPlaybackEngine?,
    animeContent: Boolean,
    useNativeController: Boolean,
    discPlaybackEnabled: Boolean,
    liveStream: Boolean,
    controlsVisible: Boolean,
    onInitialPositionHandled: (key: String, handled: Boolean) -> Unit,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
    onError: (String?) -> Unit,
) {
    sanitizePlaybackResponseHeaders(sourceResponseHeaders)
    val latestOnControllerReady = rememberUpdatedState(onControllerReady)
    val latestOnSnapshot = rememberUpdatedState(onSnapshot)
    val latestOnError = rememberUpdatedState(onError)
    val density = LocalDensity.current
    PlayerSettingsRepository.ensureLoaded()
    val playerSettings by PlayerSettingsRepository.uiState.collectAsStateWithLifecycle()
    val latestPlayerSettings = rememberUpdatedState(playerSettings)
    val experimentalSinglePrimaryPictureInPictureEnabled =
        IosExperimentalPictureInPictureSettingsStorage.loadSinglePrimaryRendererEnabled()
    var subtitleText by remember { mutableStateOf("") }
    LaunchedEffect(sourceUrl) { subtitleText = "" }
    var subtitleStyle by remember { mutableStateOf(SubtitleStyleState.DEFAULT) }
    var drawsSubtitleText by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { trimImageMemoryForPlayback() }
    DisposableEffect(Unit) { onDispose { collectAfterPlayback() } }
    val bridge = remember {
        NuvioPlayerBridgeFactory.create()
    }

    if (bridge == null) {
        LaunchedEffect(Unit) {
            InAppLogger.error("Player/iOS", "MPV bridge unavailable")
            latestOnError.value(getString(Res.string.player_error_mpv_unavailable))
        }
        return
    }

    bridge.setExperimentalSinglePrimaryPictureInPictureEnabled(experimentalSinglePrimaryPictureInPictureEnabled)

    val latestAnimeContent = rememberUpdatedState(animeContent)

    val effectiveAnimePreset = when {
        playerSettings.animePresetIndex in 1..3 -> playerSettings.animePresetIndex
        playerSettings.androidAnimeUpscaleEnabled || playerSettings.androidAnimeLineSharpenEnabled -> 1
        else -> 0
    }
    var animeChainFlags by remember { mutableStateOf<Pair<Boolean, Boolean>?>(null) }
    val latestAnimeChainFlags = rememberUpdatedState(animeChainFlags)
    var surfaceSize by remember { mutableStateOf(IntSize.Zero) }
    val latestSurfaceSize = rememberUpdatedState(surfaceSize)
    var highResolutionSource by remember { mutableStateOf(false) }
    val appliedAnimePreset = IosAnimeShaders.presetForSource(effectiveAnimePreset, highResolutionSource)

    LaunchedEffect(
        bridge,
        animeContent,
        appliedAnimePreset,
        playerSettings.animeAllMedia,
    ) {
        val active = appliedAnimePreset > 0 && (animeContent || playerSettings.animeAllMedia)
        val paths = if (active) IosAnimeShaders.shaderPaths(appliedAnimePreset) else emptyList()
        bridge.setAnimeShaderPaths(paths)
        animeChainFlags = if (paths.isNotEmpty()) {
            IosAnimeShaders.chainFlags(appliedAnimePreset)
        } else {
            null
        }
    }

    val motionSmoothingActive = playerSettings.iosInterpolationEnabled &&
        (playerSettings.iosInterpolationAllMedia || animeContent)
    LaunchedEffect(bridge, motionSmoothingActive) {
        bridge.setMotionInterpolation(motionSmoothingActive)
    }

    val controller = remember(bridge) {
        object : PlayerEngineController, PlayerSystemControlSource {
            private var lastAppliedVolume: Float? = null
            private var lastLoggedAudioTracks: String? = null

            override fun networkSpeedBytesPerSecond(): Long? =
                bridge.networkSpeedBytesPerSecond().takeIf { it >= 0L }

            override val keepsPlaybackInBackground: Boolean
                get() = bridge.getKeepsPlaybackInBackground()

            override val supportsNightMode: Boolean
                get() = bridge.isNightModeSupported()

            override fun setSystemControlHandler(handler: PlayerSystemControlHandler?) {
                bridge.setSystemControlHandler(handler)
            }

            override fun play() {
                InAppLogger.debug("Player/iOS", "control play positionMs=${bridge.getPositionMs()}")
                bridge.play()
            }

            override fun pause() {
                InAppLogger.debug("Player/iOS", "control pause positionMs=${bridge.getPositionMs()}")
                bridge.pause()
            }

            override fun seekTo(positionMs: Long) {
                val targetMs = positionMs.coerceAtLeast(0L)
                InAppLogger.info("Player/iOS", "control seekTo fromMs=${bridge.getPositionMs()} targetMs=$targetMs")
                bridge.seekTo(targetMs)
            }

            override fun seekBy(offsetMs: Long) {
                val currentMs = bridge.getPositionMs().coerceAtLeast(0L)
                val targetMs = (currentMs + offsetMs).coerceAtLeast(0L)
                InAppLogger.info("Player/iOS", "control seekBy offsetMs=$offsetMs fromMs=$currentMs targetMs=$targetMs")
                bridge.seekBy(offsetMs)
            }

            override fun retry() {
                InAppLogger.info("Player/iOS", "control retry positionMs=${bridge.getPositionMs()}")
                bridge.retry()
            }

            override fun updateNowPlayingMetadata(info: PlayerNowPlayingInfo) {
                runCatching {
                    bridge.updateNowPlayingMetadata(
                        title = info.title,
                        subtitle = info.subtitle,
                        artworkUrl = info.artworkUrl,
                    )
                }.onFailure { error ->
                    Logger.w(TAG, error) { "Failed to update iOS Now Playing metadata" }
                }
            }

            override fun clearNowPlayingInfo() {
                runCatching {
                    bridge.clearNowPlayingInfo()
                }.onFailure { error ->
                    Logger.w(TAG, error) { "Failed to clear iOS Now Playing metadata" }
                }
            }

            override fun isPictureInPictureSupported(): Boolean = bridge.isPictureInPictureSupported()

            override fun startPictureInPicture() {
                bridge.startPictureInPicture()
            }

            override fun setVideoZoom(scale: Float) {
                bridge.setVideoZoom(scale.toDouble())
            }

            override fun releaseForExit() {
                bridge.releaseForExit()
            }

            override fun configureIosVideoOutput(settings: PlayerSettingsUiState) {
                bridge.applyIosVideoOutputSettings(
                    settings,
                    interpolation = settings.iosInterpolationEnabled &&
                        (settings.iosInterpolationAllMedia || latestAnimeContent.value),
                )
            }

            override fun setPlaybackSpeed(speed: Float) {
                InAppLogger.info("Player/iOS", "control speed=$speed")
                bridge.setPlaybackSpeed(speed)
            }

            override fun currentPlayerVolume(): PlayerAudioLevel {
                val current = bridge.getVolume().coerceIn(0f, 2f)
                return PlayerAudioLevel(
                    fraction = current,
                    isMuted = current <= 0.001f,
                )
            }

            override fun setPlayerVolume(level: Float): PlayerAudioLevel {
                val target = level.coerceIn(0f, 2f)
                if (target != lastAppliedVolume) {
                    lastAppliedVolume = target
                    bridge.setVolume(target)
                }
                return PlayerAudioLevel(
                    fraction = target,
                    isMuted = target <= 0.001f,
                )
            }

            override fun setMuted(muted: Boolean) {
                InAppLogger.debug("Player/iOS", "control muted=$muted")
                bridge.setMuted(muted)
            }

            private var cachedAudioTracks: List<AudioTrack>? = null
            private var cachedAudioGeneration = Long.MIN_VALUE

            override fun getAudioTracks(): List<AudioTrack> {
                val generation = bridge.getTracksGeneration()
                cachedAudioTracks?.let { if (generation == cachedAudioGeneration && generation >= 0) return it }
                val count = bridge.getAudioTrackCount()
                val tracks = (0 until count).map { i ->
                    AudioTrack(
                        index = bridge.getAudioTrackIndex(i),
                        id = bridge.getAudioTrackId(i),
                        label = bridge.getAudioTrackLabel(i),
                        language = bridge.getAudioTrackLang(i),
                        isSelected = bridge.isAudioTrackSelected(i),
                    )
                }
                val tracksLog =
                    "getAudioTracks count=${tracks.size} selected=${tracks.firstOrNull { it.isSelected }?.index ?: -1}"
                if (tracksLog != lastLoggedAudioTracks) {
                    lastLoggedAudioTracks = tracksLog
                    InAppLogger.debug("Player/iOS", tracksLog)
                }
                cachedAudioTracks = tracks
                cachedAudioGeneration = generation
                return tracks
            }

            override fun getSubtitleTracks(): List<SubtitleTrack> {
                val count = bridge.getSubtitleTrackCount()
                val tracks = (0 until count).map { i ->
                    val trackId = bridge.getSubtitleTrackId(i)
                    val trackLabel = bridge.getSubtitleTrackLabel(i)
                    val trackLanguage = bridge.getSubtitleTrackLang(i)
                    SubtitleTrack(
                        index = bridge.getSubtitleTrackIndex(i),
                        id = trackId,
                        label = trackLabel,
                        language = trackLanguage,
                        isSelected = bridge.isSubtitleTrackSelected(i),
                        isForced = inferForcedSubtitleTrack(
                            label = trackLabel,
                            language = trackLanguage,
                            trackId = trackId,
                        ),
                        formatBadge = subtitleFormatBadgeForCodec(bridge.getSubtitleTrackCodec(i)),
                    )
                }
                Logger.d(TAG) { "getSubtitleTracks: found ${tracks.size} tracks" }
                InAppLogger.debug("Player/iOS", "getSubtitleTracks count=${tracks.size}")
                return tracks
            }

            override fun selectAudioTrack(index: Int) {
                // Convert from logical track index to mpv track id
                val count = bridge.getAudioTrackCount()
                InAppLogger.info("Player/iOS", "select audio track index=$index available=$count")
                if (count <= 0) {
                    InAppLogger.warn("Player/iOS", "select audio track ignored: no audio tracks")
                    return
                }

                val trackId = (0 until count)
                    .firstNotNullOfOrNull { at ->
                        if (bridge.getAudioTrackIndex(at) == index) {
                            bridge.getAudioTrackId(at).toIntOrNull()
                        } else {
                            null
                        }
                    }
                    ?: if (index in 0 until count) {
                        bridge.getAudioTrackId(index).toIntOrNull() ?: (index + 1)
                    } else {
                        null
                    }

                if (trackId != null) {
                    InAppLogger.debug("Player/iOS", "select audio track mpvId=$trackId")
                    bridge.selectAudioTrack(trackId)
                } else {
                    InAppLogger.warn("Player/iOS", "select audio track failed to resolve index=$index")
                }
            }

            override fun applyAudioLanguagePreferences(languages: List<String>) {
                bridge.applyAudioLanguagePreferences(languages)
            }

            override suspend fun getMediaInfo(): PlayerMediaInfo =
                mpvMediaInfo { name -> bridge.getProperty(name).ifBlank { null } }

            override suspend fun getChapters(): List<PlayerChapter> =
                mpvChapters { name -> bridge.getProperty(name).ifBlank { null } }

            override fun selectSubtitleTrack(index: Int) {
                InAppLogger.info("Player/iOS", "select subtitle track index=$index")
                if (index < 0) {
                    bridge.selectSubtitleTrack(-1) // disable
                } else {
                    val count = bridge.getSubtitleTrackCount()
                    if (count <= 0) {
                        InAppLogger.warn("Player/iOS", "select subtitle track ignored: no subtitle tracks")
                        return
                    }

                    val trackId = (0 until count)
                        .firstNotNullOfOrNull { at ->
                            if (bridge.getSubtitleTrackIndex(at) == index) {
                                bridge.getSubtitleTrackId(at).toIntOrNull()
                            } else {
                                null
                            }
                        }
                        ?: if (index in 0 until count) {
                            bridge.getSubtitleTrackId(index).toIntOrNull() ?: (index + 1)
                        } else {
                            null
                        }

                    if (trackId != null) {
                        InAppLogger.debug("Player/iOS", "select subtitle track mpvId=$trackId")
                        bridge.selectSubtitleTrack(trackId)
                    } else {
                        InAppLogger.warn("Player/iOS", "select subtitle track failed to resolve index=$index")
                    }
                }
            }

            override fun setSubtitleUri(url: String) {
                Logger.d(TAG) { "setSubtitleUri: $url" }
                InAppLogger.info("Player/iOS", "setSubtitleUri url=${InAppLogger.redactUrl(url)}")
                bridge.setSubtitleUrl(url)
            }

            override fun clearExternalSubtitle() {
                InAppLogger.info("Player/iOS", "clear external subtitle")
                bridge.clearExternalSubtitle()
            }

            override fun clearExternalSubtitleAndSelect(trackIndex: Int) {
                InAppLogger.info("Player/iOS", "clear external subtitle and select builtInIndex=$trackIndex")
                val trackId = if (trackIndex < 0) {
                    -1
                } else {
                    val count = bridge.getSubtitleTrackCount()
                    if (count <= 0) {
                        trackIndex + 1
                    } else {
                        (0 until count)
                            .firstNotNullOfOrNull { at ->
                                if (bridge.getSubtitleTrackIndex(at) == trackIndex) {
                                    bridge.getSubtitleTrackId(at).toIntOrNull()
                                } else {
                                    null
                                }
                            }
                            ?: if (trackIndex in 0 until count) {
                                bridge.getSubtitleTrackId(trackIndex).toIntOrNull() ?: (trackIndex + 1)
                            } else {
                                trackIndex + 1
                            }
                    }
                }
                InAppLogger.debug("Player/iOS", "clear external subtitle select mpvId=$trackId")
                bridge.clearExternalSubtitleAndSelect(trackId)
            }

            override fun setSubtitleDelayMs(delayMs: Int) {
                val targetMs = delayMs.coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS)
                InAppLogger.info("Player/iOS", "set subtitle delay ms=$targetMs")
                bridge.setSubtitleDelayMs(targetMs)
            }

            override val supportsSecondSubtitleTrack = true

            override fun selectSecondSubtitleTrack(index: Int, delayMs: Int) {
                val trackId = (0 until bridge.getSubtitleTrackCount())
                    .firstOrNull { bridge.getSubtitleTrackIndex(it) == index }
                    ?.let { bridge.getSubtitleTrackId(it).toIntOrNull() }
                bridge.selectSecondSubtitleTrack(trackId = trackId ?: -1, delayMs = delayMs)
            }

            override suspend fun secondSubtitleText(): String = bridge.getProperty("secondary-sub-text")

            override fun livePositionMs(): Long = bridge.getLivePositionMs()

            override suspend fun mainSubtitleStartMs(): Long? =
                bridge.getProperty("sub-start").toDoubleOrNull()?.let { (it * 1000.0).toLong() }

            override val supportsAssStyleCustomization = true

            override val rendersAssNatively = true

            override fun applySubtitleStyle(style: SubtitleStyleState) {
                InAppLogger.debug(
                    "Player/iOS",
                    "apply subtitle style font=${style.fontSizeSp} bold=${style.bold} outline=${style.outlineEnabled}:${style.outlineWidth} bottom=${style.bottomOffset}",
                )
                subtitleStyle = style
                bridge.applySubtitleStyle(
                    textColor = style.textColor.toMpvColorString(),
                    backgroundColor = style.backgroundColor.toMpvColorString(),
                    outlineColor = style.outlineColor.toMpvColorString(),
                    outlineSize = if (style.outlineEnabled) style.outlineWidth.toFloat() else 0f,
                    bold = style.bold,
                    fontSize = style.toMpvSubtitleFontSize(),
                    subPos = style.toMpvSubtitlePosition(),
                    stripSdh = style.stripSdh,
                    styledOverlay = style.requiresComposeStyledOverlay,
                    outlineBlur = style.mpvNativeOutlineBlurLevel,
                    customizeAss = style.appearance.customizeAss,
                    assScale = style.assScale,
                )
            }

            override fun setKeyboardShortcutsEnabled(enabled: Boolean) {
                bridge.setKeyboardShortcutsEnabled(enabled)
            }

            override fun setKeyboardShortcutHandler(handler: ((PlayerKeyboardShortcut) -> Unit)?) {
                if (handler == null) {
                    bridge.setKeyboardShortcutHandler(null)
                    return
                }
                // The bridge speaks plain strings so the Swift side stays free of Kotlin enums.
                bridge.setKeyboardShortcutHandler { code ->
                    PlayerKeyboardShortcut.fromWireCode(code)?.let(handler)
                }
            }
        }
    }

    // AutoSync: the original subtitle shows right away and a confident result replaces it.
    val coroutineScope = rememberCoroutineScope()
    val latestExternalSubtitles = rememberUpdatedState(externalSubtitles)
    val sanitizedSourceHeaders = remember(sourceHeaders) { sanitizePlaybackHeaders(sourceHeaders) }
    val autoSyncCoordinator = remember(sourceUrl, sanitizedSourceHeaders, coroutineScope) {
        val subtitleHeaders: (String) -> Map<String, String> = { subtitleUrl ->
            latestExternalSubtitles.value
                .firstOrNull { it.url == subtitleUrl }
                ?.headers
                .orEmpty()
        }
        AutoSyncMpvCoordinator(
            scope = coroutineScope,
            sourceUrl = sourceUrl,
            sourceHeaders = sanitizedSourceHeaders,
            getSubtitleHeaders = subtitleHeaders,
            getPreferredLanguage = { latestPlayerSettings.value.preferredSubtitleLanguage },
            platform = IosAutoSyncMpvPlatform,
            getPlaybackPositionMs = { bridge.getPositionMs().coerceAtLeast(0L) },
            isPlaybackPaused = { !bridge.getIsPlaying() },
            audioFallbackFactory = {
                createIosAudioSyncFallback(
                    scope = coroutineScope,
                    bridge = bridge,
                    sourceUrl = sourceUrl,
                    sourceHeaders = sanitizedSourceHeaders,
                    getSubtitleHeaders = subtitleHeaders,
                )
            },
            canUseAudioFallback = { AudioSyncNativeRegistry.bridge != null },
        )
    }
    DisposableEffect(autoSyncCoordinator) {
        onDispose { autoSyncCoordinator.dispose() }
    }
    val autoSyncController = remember(controller, autoSyncCoordinator) {
        object :
            AutoSyncMpvEngineController(controller, autoSyncCoordinator, bridge::replaceExternalSubtitle),
            PlayerSystemControlSource by controller {}
    }

    LaunchedEffect(autoSyncController, sourceUrl, sourceAudioUrl, sourceHeaders, sourceResponseHeaders) {
        latestOnControllerReady.value(autoSyncController)
    }

    // Load file and set initial state
    LaunchedEffect(bridge, sourceUrl, sourceAudioUrl, sourceHeaders, clearKeys, externalSubtitles) {
        InAppLogger.info(
            "Player/iOS",
            "load mpv url=${InAppLogger.redactUrl(sourceUrl)} audio=${!sourceAudioUrl.isNullOrBlank()} " +
                "subtitles=${externalSubtitles.size} headers=${InAppLogger.headerKeys(sanitizePlaybackHeaders(sourceHeaders))} " +
                "hwdec=${latestPlayerSettings.value.iosHardwareDecoderMode.mpvValue} toneMapping=${latestPlayerSettings.value.iosToneMappingMode.mpvValue}",
        )
        val loadSettings = latestPlayerSettings.value
        bridge.applyIosVideoOutputSettings(
            loadSettings,
            interpolation = loadSettings.iosInterpolationEnabled &&
                (loadSettings.iosInterpolationAllMedia || latestAnimeContent.value),
        )
        val playbackDrm = PlaybackDrmRegistry.forUrl(sourceUrl)
        if (playbackDrm != null) {
            InAppLogger.info("Player/iOS", "drm=${playbackDrm.logDescription}")
            if (playbackDrm.isUnsupportedByMpv()) {
                InAppLogger.warn("Player/iOS", "mpv only decrypts ClearKey keys from the playlist; this channel needs a license server")
            }
        }
        val streamClearKeys = clearKeys?.takeIf { it.isNotBlank() && playbackDrm?.hasLocalClearKeys != true }
        val lavfOptions = if (streamClearKeys != null) {
            "${MpvBaseDemuxerLavfOptions},${clearKeyLavfOptions(streamClearKeys)}"
        } else {
            playbackDrm.mpvDemuxerLavfOptions()
        }
        val playbackSource = moveUrlCredentialsToHeader(sourceUrl, sourceHeaders)
        bridge.loadFileWithAudio(
            videoUrl = playbackSource.url,
            audioUrl = sourceAudioUrl,
            headersJson = encodePlaybackHeadersForBridge(playbackSource.headers),
            subtitlesJson = encodeExternalSubtitlesForBridge(externalSubtitles),
            lavfOptions = lavfOptions,
        )
        if (playWhenReady) {
            InAppLogger.debug("Player/iOS", "initial play requested")
            bridge.play()
        } else {
            InAppLogger.debug("Player/iOS", "initial pause requested")
            bridge.pause()
        }
    }

    // Update playWhenReady
    LaunchedEffect(bridge, playWhenReady) {
        InAppLogger.debug("Player/iOS", "playWhenReady changed=$playWhenReady")
        if (playWhenReady) bridge.play() else bridge.pause()
    }

    // Update resize mode
    LaunchedEffect(bridge, resizeMode) {
        InAppLogger.debug("Player/iOS", "resizeMode=$resizeMode")
        bridge.setResizeMode(
            when (resizeMode) {
                PlayerResizeMode.Fit -> 0
                PlayerResizeMode.Fill -> 1
                PlayerResizeMode.Zoom -> 2
            }
        )
    }

    LaunchedEffect(bridge, playerSettings) {
        bridge.applyIosVideoOutputSettings(playerSettings, interpolation = motionSmoothingActive)
    }

    val nightMode = playerSettings.nightMode
    LaunchedEffect(bridge, nightMode) {
        bridge.setNightMode(
            enabled = nightMode != NightMode.OFF,
            filter = PlayerNightMode.mpvFilter(nightMode),
            label = PlayerNightMode.MPV_FILTER_LABEL,
        )
    }

    // Polling for snapshots
    LaunchedEffect(bridge) {
        var lastReportedError: String? = null
        var chapters = emptyList<PlayerChapter>()
        var chaptersDurationMs = 0L
        while (isActive) {
            val durationMs = bridge.getDurationMs()
            if (durationMs > 0L && durationMs != chaptersDurationMs) {
                chaptersDurationMs = durationMs
                chapters = PlayerChapters.normalize(mpvChapters { name -> bridge.getProperty(name).ifBlank { null } })
            }
            val videoWidth = bridge.getVideoWidth().coerceAtLeast(0)
            val videoHeight = bridge.getVideoHeight().coerceAtLeast(0)
            val isHighResolution = IosAnimeShaders.isHighResolutionSource(videoWidth, videoHeight)
            if (videoHeight > 0 && isHighResolution != highResolutionSource) {
                highResolutionSource = isHighResolution
            }
            val chainFlags = latestAnimeChainFlags.value
            val surface = latestSurfaceSize.value
            val animeStatus = if (chainFlags != null && videoWidth > 0 && videoHeight > 0) {
                AnimeEnhancementStatus(
                    lineSharpen = chainFlags.second,
                    upscale = chainFlags.first,
                    sourceWidth = videoWidth,
                    sourceHeight = videoHeight,
                    outputWidth = if (surface.width > 0) surface.width else videoWidth,
                    outputHeight = if (surface.height > 0) surface.height else videoHeight,
                )
            } else {
                null
            }
            val snapshot = PlayerPlaybackSnapshot(
                isLoading = bridge.getIsLoading(),
                isOpening = bridge.getIsOpening(),
                isPlaying = bridge.getIsPlaying(),
                isEnded = bridge.getIsEnded(),
                durationMs = durationMs,
                positionMs = bridge.getPositionMs(),
                bufferedPositionMs = bridge.getBufferedMs(),
                playbackSpeed = bridge.getPlaybackSpeed(),
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                mediaInfoJson = bridge.getMediaInfoJson(),
                chapters = chapters,
            ).copy(animeEnhancement = animeStatus)
            latestOnSnapshot.value(snapshot)
            drawsSubtitleText = subtitleStyle.requiresComposeStyledOverlay &&
                SubtitleRendering.supportsTextOverlay(bridge.getProperty("current-tracks/sub/codec"))
            val errorMessage = bridge.getErrorMessage().ifBlank { null }
            if (errorMessage != lastReportedError) {
                lastReportedError = errorMessage
                if (errorMessage != null) {
                    InAppLogger.error("Player/iOS", "Bridge error=$errorMessage")
                }
                latestOnError.value(errorMessage)
            }
            delay(250L)
        }
    }

    // Cleanup
    DisposableEffect(bridge) {
        bridge.setSubtitleTextHandler { subtitleText = it }
        onDispose {
            InAppLogger.info("Player/iOS", "destroy bridge positionMs=${bridge.getPositionMs()} durationMs=${bridge.getDurationMs()}")
            bridge.setSubtitleTextHandler(null)
            bridge.destroy()
        }
    }

    // Render the player view
    Box(modifier = modifier) {
        UIKitViewController(
            factory = { bridge.createPlayerViewController() },
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { size ->
                    surfaceSize = size
                    if (size.width > 1 && size.height > 1) {
                        bridge.syncVideoSurfaceLayout(
                            width = with(density) { size.width.toDp().value.toDouble() },
                            height = with(density) { size.height.toDp().value.toDouble() },
                        )
                    }
                },
            onResize = { viewController, rect ->
                viewController.view.setFrame(rect)
                rect.useContents {
                    bridge.syncVideoSurfaceLayout(
                        width = size.width,
                        height = size.height,
                    )
                }
            },
            interactive = false,
        )
        val subtitleCues = remember(subtitleText) { parseMpvSubtitleText(subtitleText) }
        StyledSubtitleOverlay(
            subtitleCues,
            subtitleStyle,
            videoResizeMode = resizeMode,
            controlsVisible = controlsVisible,
            drawsText = drawsSubtitleText,
        )
        
        if (useNativeController) {
            var isPlayingLocal by remember { mutableStateOf(playWhenReady) }
            
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (!isPlayingLocal) Color.Black.copy(alpha = 0.4f) else Color.Transparent)
                    .clickable {
                        if (isPlayingLocal) {
                            bridge.pause()
                            isPlayingLocal = false
                        } else {
                            bridge.play()
                            isPlayingLocal = true
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (!isPlayingLocal) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(Res.string.action_play),
                        tint = Color.White,
                        modifier = Modifier.size(64.dp)
                    )
                }
            }
        }
    }
}

private fun NuvioPlayerBridge.applyIosVideoOutputSettings(
    settings: PlayerSettingsUiState,
    interpolation: Boolean,
) {
    InAppLogger.debug(
        "Player/iOS",
        "videoOutput hwdec=${settings.iosHardwareDecoderMode.mpvValue} targetColorspaceHint=${settings.iosTargetColorspaceHintEnabled} " +
            "toneMapping=${settings.iosToneMappingMode.mpvValue} hdrComputePeak=${settings.iosHdrComputePeakEnabled} " +
            "targetPrimaries=${settings.iosTargetPrimaries.mpvValue} targetTransfer=${settings.iosTargetTransfer.mpvValue} " +
            "extendedDynamicRange=${settings.iosExtendedDynamicRangeEnabled} audioOutput=${settings.iosAudioOutputMode.mpvValue}",
    )
    configureAudioOutput(audioOutput = settings.iosAudioOutputMode.mpvValue)
    configureVideoOutput(
        hardwareDecoder = settings.iosHardwareDecoderMode.mpvValue,
        targetColorspaceHint = settings.iosTargetColorspaceHintEnabled,
        toneMapping = settings.iosToneMappingMode.mpvValue,
        hdrComputePeak = settings.iosHdrComputePeakEnabled,
        targetPrimaries = settings.iosTargetPrimaries.mpvValue,
        targetTransfer = settings.iosTargetTransfer.mpvValue,
        extendedDynamicRange = settings.iosExtendedDynamicRangeEnabled,
        deband = settings.iosDebandEnabled,
        interpolation = interpolation,
        brightness = settings.iosBrightness,
        contrast = settings.iosContrast,
        saturation = settings.iosSaturation,
        gamma = settings.iosGamma,
    )
}

private fun Color.toMpvColorString(): String {
    val alphaInt = (alpha * 255f).toInt().coerceIn(0, 255)
    val redInt = (red * 255f).toInt().coerceIn(0, 255)
    val greenInt = (green * 255f).toInt().coerceIn(0, 255)
    val blueInt = (blue * 255f).toInt().coerceIn(0, 255)
    return buildString {
        append('#')
        append(alphaInt.toHexByte())
        append(redInt.toHexByte())
        append(greenInt.toHexByte())
        append(blueInt.toHexByte())
    }
}

private fun SubtitleStyleState.toMpvSubtitlePosition(): Int =
    (100 - (bottomOffset / 2)).coerceIn(0, 150)


private fun SubtitleStyleState.toMpvSubtitleFontSize(): Float =
    (fontSizeSp * 3f).coerceIn(18f, 96f)

private fun Int.toHexByte(): String {
    val digits = "0123456789ABCDEF"
    val value = coerceIn(0, 255)
    return buildString {
        append(digits[value / 16])
        append(digits[value % 16])
    }
}

private fun encodeExternalSubtitlesForBridge(subtitles: List<com.nuvio.app.features.streams.StreamSubtitle>): String? {
    if (subtitles.isEmpty()) return null
    return runCatching {
        Json.encodeToString(subtitles)
    }.getOrNull()
}

private fun encodePlaybackHeadersForBridge(headers: Map<String, String>): String? {
    val sanitized = sanitizePlaybackHeaders(headers)
    if (sanitized.isEmpty()) {
        return null
    }
    return runCatching {
        Json.encodeToString(sanitized)
    }.getOrNull()
}
