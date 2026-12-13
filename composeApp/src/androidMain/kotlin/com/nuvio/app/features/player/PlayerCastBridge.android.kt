package com.nuvio.app.features.player

import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.autosync.AutoSyncPlayerController
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MimeTypes
import androidx.mediarouter.app.MediaRouteChooserDialog
import androidx.mediarouter.app.MediaRouteControllerDialog
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.TextTrackStyle
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.CastState
import com.google.android.gms.cast.framework.CastStateListener
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.images.WebImage
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.streams.StreamSubtitle
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private const val CAST_PROGRESS_INTERVAL_MS = 500L
private const val CAST_METADATA_GRACE_MS = 1_500L
private const val CAST_STOP_DELAY_MS = 1_200L
private const val CAST_SUBTITLE_SYNC_DEBOUNCE_MS = 150L
private const val CAST_SUBTITLE_DELAY_DEBOUNCE_MS = 1_200L
private const val CAST_SIDELOADED_TEXT_TRACK_ID = 90_001L
private const val CAST_SUBTITLE_CONTENT_TYPE = "text/vtt"
private const val CAST_DEFAULT_SUBTITLE_FONT_SP = 18f
private const val CAST_SUBTITLE_LOG_TAG = "Player/CastSubtitles"
private val castLanguageTagPattern = Regex("^[a-z]{2,3}(-[a-z0-9]{2,8})*$")

internal data class PlayerCastSource(
    val url: String,
    val audioUrl: String?,
    val responseHeaders: Map<String, String>,
    val streamType: String?,
    val initialPositionMs: Long?,
    /** Subtitles the stream itself provides, with any request headers they need. */
    val subtitles: List<StreamSubtitle> = emptyList(),
)

/** The subtitle picked in the player, which the Cast device mirrors. */
private sealed interface CastSubtitleChoice {
    data object Off : CastSubtitleChoice
    data class External(val url: String) : CastSubtitleChoice
    data class BuiltIn(val index: Int, val track: SubtitleTrack?) : CastSubtitleChoice
}

/** What the Cast device shows for the current [CastSubtitleChoice]. */
private sealed interface CastRemoteText {
    data object None : CastRemoteText

    /** One of the receiver's own text tracks (an HLS or DASH subtitle rendition). */
    data class InBand(val trackId: Long) : CastRemoteText

    /** A subtitle file the phone serves to the receiver as WebVTT. */
    data class Sideloaded(
        val source: CastSubtitleSource,
        val variant: CastSubtitleVariant,
        val name: String,
        val languageTag: String,
    ) : CastRemoteText
}

/** The side-loaded text track in the media the receiver has now. */
private data class CastLoadedTextTrack(
    val id: Long,
    val sourceUrl: String,
    val variant: CastSubtitleVariant,
)

internal class PlayerCastBridge(private val hostContext: Context) {

    private val appContext: Context = hostContext.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val castContext: CastContext? = runCatching {
        val availability = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext)
        if (availability == ConnectionResult.SUCCESS) CastContext.getSharedInstance(appContext) else null
    }.getOrNull()

    private val mediaRouter: MediaRouter? = runCatching { MediaRouter.getInstance(appContext) }.getOrNull()
    private val routeListener = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = onRoutesChanged()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = onRoutesChanged()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = onRoutesChanged()
    }

    var isCasting by mutableStateOf(false)
        private set

    var deviceName by mutableStateOf<String?>(null)
        private set

    private var castState: Int = castContext?.castState ?: CastState.NO_DEVICES_AVAILABLE
    private var session: CastSession? = null
    private var client: RemoteMediaClient? = null
    private var delegate: PlayerEngineController? = null
    private var source: PlayerCastSource? = null
    private var nowPlaying: PlayerNowPlayingInfo? = null
    private var snapshotSink: (PlayerPlaybackSnapshot) -> Unit = {}
    private var controllerSink: (PlayerEngineController) -> Unit = {}
    private var latestLocal = PlayerPlaybackSnapshot()
    private var loadedUrl: String? = null
    private var pendingStartMs: Long = 0L
    private var metadataGraceOver = false
    private var metadataGraceScheduled = false
    private var warnedUrl: String? = null
    private var lastRemotePositionMs: Long = 0L
    private var lastRemotePlaying: Boolean = false
    private var lastRemoteEnded: Boolean = false
    private var started = false

    // Every load gets a generation, so results of a load that a newer one replaced are ignored.
    private var loadGeneration = 0L
    private var remotePlayedSinceLoad = false

    // Subtitles: the player's choice is tracked even while not casting, so casting starts with it.
    private var subtitleChoice: CastSubtitleChoice = CastSubtitleChoice.Off
    private var subtitleDelayMs = 0
    private var subtitleStyle: SubtitleStyleState? = null
    private var loadedTextTrack: CastLoadedTextTrack? = null
    private var subtitlesRejectedForUrl: String? = null
    private var retryingWithoutSubtitles = false
    private var builtInNoticeKey: String? = null
    private var subtitleUnavailableNoticeShown = false
    private var subtitleFailureNoticeUrl: String? = null
    private val subtitleSyncRunnable = Runnable { syncRemoteSubtitles() }

    private val castStateListener = CastStateListener { state ->
        castState = state
        if (!isCasting) emitLocal()
    }

    private fun onRoutesChanged() {
        if (started && !isCasting) emitLocal()
    }

    private fun hasCastRoutes(): Boolean = runCatching {
        val selector = castContext?.mergedSelector ?: return@runCatching false
        mediaRouter?.routes?.any { it.isEnabled && it.matchesSelector(selector) } == true
    }.getOrDefault(false)

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) = Unit
        override fun onSessionStarted(session: CastSession, sessionId: String) = onSessionAvailable(session)
        override fun onSessionStartFailed(session: CastSession, error: Int) = Unit
        override fun onSessionEnding(session: CastSession) = Unit
        override fun onSessionEnded(session: CastSession, error: Int) = onSessionGone(session)
        override fun onSessionResuming(session: CastSession, sessionId: String) = Unit
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = onSessionAvailable(session)
        override fun onSessionResumeFailed(session: CastSession, error: Int) = onSessionGone(session)
        override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
    }

    private val remoteCallback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() = onRemoteStatus()
        override fun onMetadataUpdated() = onRemoteStatus()
    }

    private val progressListener = RemoteMediaClient.ProgressListener { _, _ ->
        if (isCasting) emitRemote()
    }

    fun start() {
        val cast = castContext ?: return
        if (started) return
        started = true
        pendingStop?.let { stopHandler.removeCallbacks(it) }
        pendingStop = null
        castState = cast.castState
        cast.mergedSelector?.let { selector ->
            runCatching {
                mediaRouter?.addCallback(selector, routeCallback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
                mediaRouter?.addCallback(selector, routeListener, 0)
            }
        }
        cast.addCastStateListener(castStateListener)
        cast.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
        cast.sessionManager.currentCastSession
            ?.takeIf { it.isConnected }
            ?.let(::onSessionAvailable)
        emitLocal()
    }

    fun release() {
        val cast = castContext
        if (cast != null && started) {
            cast.removeCastStateListener(castStateListener)
            runCatching { mediaRouter?.removeCallback(routeListener) }
            cast.sessionManager.removeSessionManagerListener(sessionListener, CastSession::class.java)
        }
        started = false
        val hadMedia = isCasting && loadedUrl != null
        detachClient()
        mainHandler.removeCallbacksAndMessages(null)
        CastSubtitleServer.stop(this)
        if (hadMedia) scheduleRemoteStop(appContext)
    }

    fun bind(
        source: PlayerCastSource,
        snapshotSink: (PlayerPlaybackSnapshot) -> Unit,
        controllerSink: (PlayerEngineController) -> Unit,
    ) {
        val changed = this.source?.url != source.url
        if (changed) resetSubtitlesForNewSource()
        this.source = source
        this.snapshotSink = snapshotSink
        this.controllerSink = controllerSink
        if (changed && started) refreshMode()
    }

    fun onLocalControllerReady(controller: PlayerEngineController) {
        delegate = controller
        controllerSink(
            if (controller is AutoSyncPlayerController) {
                AutoSyncCastAwareController(controller, this, controller)
            } else {
                PlayerCastAwareController(controller, this)
            },
        )
        if (isCasting) controller.pause()
    }

    fun onLocalSnapshot(snapshot: PlayerPlaybackSnapshot) {
        latestLocal = snapshot
        if (isCasting) {
            if (snapshot.isPlaying) delegate?.pause()
        } else {
            emitLocal()
        }
    }

    fun onNowPlaying(info: PlayerNowPlayingInfo) {
        nowPlaying = info
        if (isCasting) ensureLoaded()
    }

    fun showDialog() {
        val cast = castContext ?: return
        val activity = hostContext.findHostActivity() ?: return
        if (activity.isFinishing) return
        runCatching {
            if (cast.castState == CastState.CONNECTED || cast.castState == CastState.CONNECTING) {
                MediaRouteControllerDialog(activity).show()
            } else {
                val selector = cast.mergedSelector ?: return
                MediaRouteChooserDialog(activity).also { it.routeSelector = selector }.show()
            }
        }
    }

    fun play(): Boolean {
        if (!isCasting) return false
        client?.takeIf { loadedUrl != null }?.play()
        return true
    }

    fun pause(): Boolean {
        if (!isCasting) return false
        client?.takeIf { loadedUrl != null }?.pause()
        return true
    }

    fun seekTo(positionMs: Long): Boolean {
        if (!isCasting) return false
        val target = positionMs.coerceAtLeast(0L)
        client?.takeIf { loadedUrl != null }?.seek(
            MediaSeekOptions.Builder().setPosition(target).build(),
        )
        return true
    }

    fun seekBy(offsetMs: Long): Boolean {
        if (!isCasting) return false
        val current = client?.approximateStreamPosition ?: lastRemotePositionMs
        val duration = client?.streamDuration?.takeIf { it > 0L } ?: Long.MAX_VALUE
        return seekTo((current + offsetMs).coerceIn(0L, duration))
    }

    fun setSpeed(speed: Float): Boolean {
        if (!isCasting) return false
        client?.takeIf { loadedUrl != null }?.setPlaybackRate(speed.toDouble().coerceIn(0.5, 2.0))
        return true
    }

    fun retry(): Boolean {
        if (!isCasting) return false
        loadedUrl = null
        ensureLoaded()
        return true
    }

    fun remoteVolume(): PlayerAudioLevel? {
        if (!isCasting) return null
        val current = session ?: return null
        return runCatching {
            PlayerAudioLevel(
                fraction = current.volume.toFloat().coerceIn(0f, 1f),
                isMuted = current.isMute,
            )
        }.getOrNull()
    }

    fun setRemoteVolume(level: Float): PlayerAudioLevel? {
        if (!isCasting) return null
        val current = session ?: return null
        val target = level.coerceIn(0f, 1f)
        return runCatching {
            current.volume = target.toDouble()
            PlayerAudioLevel(fraction = target, isMuted = target <= 0.001f)
        }.getOrNull()
    }

    // region Subtitles: the player's choice, mirrored on the Cast device

    /** An add-on, stream or local subtitle file was picked. */
    fun onExternalSubtitleSelected(url: String) {
        subtitleChoice = CastSubtitleChoice.External(url)
        onSubtitleChoiceChanged()
    }

    /** One of the video's own subtitle tracks was picked; a negative [index] turns subtitles off. */
    fun onBuiltInSubtitleSelected(index: Int) {
        subtitleChoice = if (index < 0) {
            CastSubtitleChoice.Off
        } else {
            CastSubtitleChoice.BuiltIn(index, localSubtitleTrack(index))
        }
        onSubtitleChoiceChanged()
    }

    fun onSubtitleCleared() {
        subtitleChoice = CastSubtitleChoice.Off
        onSubtitleChoiceChanged()
    }

    /** AutoSync settled on [url], which may be another candidate than the one picked, and may have retimed it. */
    fun onAutoSyncApplied(url: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { onAutoSyncApplied(url) }
            return
        }
        if (subtitleChoice is CastSubtitleChoice.External) {
            subtitleChoice = CastSubtitleChoice.External(url)
        }
        if (isCasting) scheduleSubtitleSync(CAST_SUBTITLE_SYNC_DEBOUNCE_MS)
    }

    fun onSubtitleDelay(delayMs: Int) {
        if (subtitleDelayMs == delayMs) return
        subtitleDelayMs = delayMs
        // The receiver cannot shift a loaded file: wait for the user to stop adjusting, then reload once.
        if (isCasting && subtitleChoice != CastSubtitleChoice.Off) {
            scheduleSubtitleSync(CAST_SUBTITLE_DELAY_DEBOUNCE_MS)
        }
    }

    fun onSubtitleStyle(style: SubtitleStyleState) {
        val previous = subtitleStyle
        if (previous == style) return
        subtitleStyle = style
        if (!isCasting || loadedUrl == null) return
        runCatching { client?.setTextTrackStyle(style.toCastTextTrackStyle()) }
        if (previous?.stripSdh != style.stripSdh) scheduleSubtitleSync(CAST_SUBTITLE_SYNC_DEBOUNCE_MS)
    }

    private fun onSubtitleChoiceChanged() {
        builtInNoticeKey = null
        if (isCasting) scheduleSubtitleSync(CAST_SUBTITLE_SYNC_DEBOUNCE_MS)
    }

    private fun resetSubtitlesForNewSource() {
        // The new source starts without a subtitle, like the local player; the runtime picks one again.
        subtitleChoice = CastSubtitleChoice.Off
        builtInNoticeKey = null
        subtitleFailureNoticeUrl = null
        mainHandler.removeCallbacks(subtitleSyncRunnable)
        CastSubtitleRetimes.clear()
    }

    private fun scheduleSubtitleSync(delayMs: Long) {
        mainHandler.removeCallbacks(subtitleSyncRunnable)
        mainHandler.postDelayed(subtitleSyncRunnable, delayMs)
    }

    /** Brings the Cast device's subtitle in line with the player's, reloading the media only when needed. */
    private fun syncRemoteSubtitles() {
        val remote = client ?: return
        val src = source ?: return
        if (!isCasting || loadedUrl != src.url) return
        val status = remote.mediaStatus ?: return
        // A load is still on its way: its result calls this again.
        if (status.mediaInfo?.contentId != src.url) return
        when (val desired = remoteTextFor(src, duringLoad = false)) {
            CastRemoteText.None -> activateRemoteText(remote, null)
            is CastRemoteText.InBand -> activateRemoteText(remote, desired.trackId)
            is CastRemoteText.Sideloaded -> {
                val loaded = loadedTextTrack
                if (loaded != null && loaded.sourceUrl == desired.source.url && loaded.variant == desired.variant) {
                    activateRemoteText(remote, loaded.id)
                } else {
                    // Text tracks are fixed when media loads: a new file means loading again where it is.
                    reloadRemote(remote, src)
                }
            }
        }
    }

    /**
     * What the receiver should show for the player's subtitle. [duringLoad]: the receiver may not
     * know an adaptive stream's own subtitle renditions yet, so a built-in pick is decided after it does.
     */
    private fun remoteTextFor(src: PlayerCastSource, duringLoad: Boolean): CastRemoteText =
        when (val choice = subtitleChoice) {
            CastSubtitleChoice.Off -> CastRemoteText.None
            is CastSubtitleChoice.External -> sideloadedText(src, choice.url) ?: CastRemoteText.None
            is CastSubtitleChoice.BuiltIn -> builtInRemoteText(src, choice, duringLoad)
        }

    private fun builtInRemoteText(
        src: PlayerCastSource,
        choice: CastSubtitleChoice.BuiltIn,
        duringLoad: Boolean,
    ): CastRemoteText {
        val track = choice.track ?: localSubtitleTrack(choice.index)
        val receiverKnowsTracks = client?.mediaStatus?.mediaInfo?.contentId == src.url
        if (duringLoad && !receiverKnowsTracks && src.isAdaptive()) return CastRemoteText.None
        // HLS and DASH subtitle renditions are the receiver's own tracks too.
        receiverTextTrackFor(src, track)?.let { return CastRemoteText.InBand(it) }
        // Subtitles inside an MKV or MP4 file never reach the receiver; a file in the same language stands in.
        val fallback = builtInFallback(src, track)
        noticeBuiltInSubtitle(src, choice, fallback)
        return fallback ?: CastRemoteText.None
    }

    private fun sideloadedText(src: PlayerCastSource, url: String): CastRemoteText.Sideloaded? {
        if (url.isBlank() || subtitlesRejectedForUrl == src.url) return null
        // Without a server the receiver cannot fetch the file; asking again would only reload the media.
        if (CastSubtitleServer.isUnavailable(this)) return null
        val stream = src.subtitles.firstOrNull { it.url == url }
        val addon = if (stream == null) SubtitleRepository.addonSubtitles.value.firstOrNull { it.url == url } else null
        val language = stream?.language ?: addon?.language
        val name = stream?.name?.takeIf { it.isNotBlank() }
            ?: addon?.let { it.label ?: it.title ?: it.display }?.takeIf { it.isNotBlank() }
            ?: language?.takeIf { it.isNotBlank() }
            ?: "Subtitles"
        return CastRemoteText.Sideloaded(
            source = CastSubtitleSource(url = url, headers = stream?.headers.orEmpty(), language = language),
            variant = CastSubtitleVariant(
                delayMs = subtitleDelayMs,
                retimeGeneration = CastSubtitleRetimes.generationFor(url),
                stripSdh = subtitleStyle?.stripSdh == true,
            ),
            name = name,
            languageTag = castLanguageTag(language),
        )
    }

    private fun receiverTextTrackFor(src: PlayerCastSource, track: SubtitleTrack?): Long? {
        track ?: return null
        val info = client?.mediaStatus?.mediaInfo?.takeIf { it.contentId == src.url } ?: return null
        val candidates = info.mediaTracks.orEmpty().filter { remoteTrack ->
            remoteTrack.type == MediaTrack.TYPE_TEXT && remoteTrack.id != CAST_SIDELOADED_TEXT_TRACK_ID
        }
        if (candidates.isEmpty()) return null
        val label = track.label.takeIf { it.isNotBlank() }
        val language = track.language?.takeIf { it.isNotBlank() }
        val sameLanguage = language?.let { target ->
            candidates.filter { SubtitleLanguageMatching.matchesLanguageCode(it.language, target) }
        }.orEmpty()
        return (
            sameLanguage.firstOrNull { label != null && it.name.equals(label, ignoreCase = true) }
                ?: sameLanguage.firstOrNull()
                ?: candidates.firstOrNull { label != null && it.name.equals(label, ignoreCase = true) }
            )?.id
    }

    /** A subtitle file in the language of the built-in [track]: the stream's own first, then add-ons. */
    private fun builtInFallback(src: PlayerCastSource, track: SubtitleTrack?): CastRemoteText.Sideloaded? {
        val language = track?.language?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("und", ignoreCase = true) }
            ?: return null
        val forced = track.isForced
        val url = src.subtitles.firstOrNull { subtitle ->
            SubtitleLanguageMatching.matchesLanguageCode(subtitle.language, language) &&
                subtitle.looksForced() == forced
        }?.url ?: SubtitleRepository.addonSubtitles.value.firstOrNull { subtitle ->
            SubtitleLanguageMatching.matchesLanguageCode(subtitle.language, language) &&
                addonSubtitleIsForced(subtitle) == forced
        }?.url ?: return null
        return sideloadedText(src, url)
    }

    /** Tells the user what the TV shows for a built-in pick: a named stand-in, or why there is none. */
    private fun noticeBuiltInSubtitle(
        src: PlayerCastSource,
        choice: CastSubtitleChoice.BuiltIn,
        fallback: CastRemoteText.Sideloaded?,
    ) {
        val key = "${src.url}|${choice.index}|${fallback?.source?.url.orEmpty()}"
        if (builtInNoticeKey == key) return
        builtInNoticeKey = key
        when {
            fallback != null -> {
                val addonName = SubtitleRepository.addonSubtitles.value
                    .firstOrNull { it.url == fallback.source.url }
                    ?.addonName
                    ?.takeIf { it.isNotBlank() }
                if (addonName != null && src.subtitles.none { it.url == fallback.source.url }) {
                    showMessage(Res.string.player_cast_subtitle_builtin_fallback, addonName)
                } else {
                    showMessage(Res.string.player_cast_subtitle_builtin_fallback_stream)
                }
            }
            !hasSubtitleAddon() -> showMessage(Res.string.player_cast_subtitle_builtin_needs_addon)
            else -> showMessage(Res.string.player_cast_subtitle_builtin_unavailable)
        }
    }

    private fun hasSubtitleAddon(): Boolean =
        AddonRepository.uiState.value.addons.enabledAddons().any { addon ->
            addon.manifest?.resources.orEmpty().any { resource ->
                resource.name.equals("subtitles", ignoreCase = true) ||
                    resource.name.equals("subtitle", ignoreCase = true)
            }
        }

    private fun localSubtitleTrack(index: Int): SubtitleTrack? =
        runCatching { delegate?.getSubtitleTracks()?.firstOrNull { it.index == index } }.getOrNull()

    /** Turns the receiver's text track [trackId] on, or every text track off for null; other tracks stay. */
    private fun activateRemoteText(remote: RemoteMediaClient, trackId: Long?) {
        val status = remote.mediaStatus ?: return
        val textTrackIds = status.mediaInfo?.mediaTracks.orEmpty()
            .filter { it.type == MediaTrack.TYPE_TEXT }
            .map { it.id }
            .toSet()
        val current = status.activeTrackIds?.toList().orEmpty()
        val target = current.filterNot { it in textTrackIds || it == CAST_SIDELOADED_TEXT_TRACK_ID } +
            listOfNotNull(trackId)
        if (target.toSet() == current.toSet()) return
        remote.setActiveMediaTracks(target.toLongArray()).setResultCallback { result ->
            if (!result.status.isSuccess) {
                InAppLogger.warn(CAST_SUBTITLE_LOG_TAG, "track switch failed code=${result.status.statusCode}")
            }
        }
    }

    private fun startSubtitleServer() {
        @Suppress("DEPRECATION")
        val deviceAddress = runCatching { session?.castDevice?.ipAddress }.getOrNull()
        CastSubtitleServer.start(
            context = appContext,
            owner = this,
            castDevice = deviceAddress,
            onFailure = ::onSubtitleSourceFailed,
            onDone = ::onSubtitleServerReady,
        )
    }

    private fun onSubtitleServerReady() {
        val src = source ?: return
        if (!isCasting || client == null) return
        if (CastSubtitleServer.isUnavailable(this)) noticeSubtitlesUnavailable()
        if (loadedUrl != src.url) ensureLoaded() else syncRemoteSubtitles()
    }

    private fun onSubtitleSourceFailed(failed: CastSubtitleSource) {
        if (!isCasting || subtitleFailureNoticeUrl == failed.url) return
        subtitleFailureNoticeUrl = failed.url
        showMessage(Res.string.player_cast_subtitle_load_failed)
    }

    /** The receiver failed media that carried a subtitle track: play on without subtitles rather than stop. */
    private fun onSubtitleLoadRejected(remote: RemoteMediaClient, src: PlayerCastSource) {
        subtitlesRejectedForUrl = src.url
        retryingWithoutSubtitles = true
        InAppLogger.warn(CAST_SUBTITLE_LOG_TAG, "receiver failed media with subtitles; retrying without them")
        showMessage(Res.string.player_cast_subtitle_rejected)
        loadRemote(remote, src, pendingStartMs, autoplay = true)
        emitRemote()
    }

    private fun noticeSubtitlesUnavailable() {
        if (subtitleUnavailableNoticeShown) return
        subtitleUnavailableNoticeShown = true
        showMessage(Res.string.player_cast_subtitle_unavailable)
    }

    // endregion

    private fun onSessionAvailable(newSession: CastSession) {
        detachClient()
        session = newSession
        deviceName = newSession.castDevice?.friendlyName
        val remote = newSession.remoteMediaClient
        client = remote
        remote?.registerCallback(remoteCallback)
        remote?.addProgressListener(progressListener, CAST_PROGRESS_INTERVAL_MS)
        loadedUrl = null
        loadedTextTrack = null
        // Another device can be on another network, and may accept subtitles the last one did not.
        CastSubtitleServer.stop(this)
        subtitlesRejectedForUrl = null
        retryingWithoutSubtitles = false
        subtitleUnavailableNoticeShown = false
        refreshMode()
        if (!isCasting) emitLocal()
    }

    private fun onSessionGone(endedSession: CastSession) {
        if (session != null && session !== endedSession) return
        val wasCasting = isCasting
        val resumeAt = lastRemotePositionMs
        val resumePlaying = lastRemotePlaying
        val ended = lastRemoteEnded
        val hadMedia = loadedUrl != null
        detachClient()
        session = null
        loadedUrl = null
        loadedTextTrack = null
        retryingWithoutSubtitles = false
        mainHandler.removeCallbacks(subtitleSyncRunnable)
        CastSubtitleServer.stop(this)
        isCasting = false
        deviceName = null
        if (wasCasting && hadMedia && !ended) {
            delegate?.seekTo(resumeAt)
            if (resumePlaying) delegate?.play()
        }
        emitLocal()
    }

    private fun detachClient() {
        client?.unregisterCallback(remoteCallback)
        client?.removeProgressListener(progressListener)
        client = null
    }

    private fun refreshMode() {
        val src = source
        val connected = session?.isConnected == true && client != null
        val castable = src != null && src.isCastable()
        val shouldCast = connected && castable
        if (connected && src != null && !castable && warnedUrl != src.url) {
            warnedUrl = src.url
            showMessage(Res.string.player_cast_stream_unsupported)
        }
        if (shouldCast && !isCasting) {
            isCasting = true
            delegate?.pause()
        } else if (!shouldCast && isCasting) {
            isCasting = false
            loadedUrl = null
            loadedTextTrack = null
            mainHandler.removeCallbacks(subtitleSyncRunnable)
            emitLocal()
            return
        }
        if (isCasting) {
            ensureLoaded()
            emitRemote()
        }
    }

    private fun ensureLoaded() {
        val remote = client ?: return
        val src = source ?: return
        if (loadedUrl == src.url) return
        if (nowPlaying == null && !metadataGraceOver) {
            if (!metadataGraceScheduled) {
                metadataGraceScheduled = true
                mainHandler.postDelayed(
                    {
                        metadataGraceOver = true
                        if (isCasting) ensureLoaded()
                    },
                    CAST_METADATA_GRACE_MS,
                )
            }
            return
        }
        val startMs = latestLocal.positionMs.takeIf { it > 0L }
            ?: src.initialPositionMs
            ?: 0L
        loadRemote(remote, src, startMs, autoplay = true)
        emitRemote()
    }

    /** Loads [src] again where the receiver is, keeping play/pause and speed, to change its subtitle file. */
    private fun reloadRemote(remote: RemoteMediaClient, src: PlayerCastSource) {
        val status = remote.mediaStatus
        val positionMs = remote.approximateStreamPosition.takeIf { it > 0L } ?: lastRemotePositionMs
        val autoplay = status?.playerState != MediaStatus.PLAYER_STATE_PAUSED
        val playbackRate = status?.playbackRate?.takeIf { it > 0.0 } ?: 1.0
        InAppLogger.info(CAST_SUBTITLE_LOG_TAG, "reloading media at ${positionMs}ms to change subtitles")
        loadRemote(remote, src, positionMs, autoplay, playbackRate)
        emitRemote()
    }

    /**
     * Sends [src] to the receiver with the subtitle the player shows. Returns false, without
     * loading, while the subtitle server is still starting: it loads once the server is ready.
     */
    private fun loadRemote(
        remote: RemoteMediaClient,
        src: PlayerCastSource,
        startMs: Long,
        autoplay: Boolean,
        playbackRate: Double = 1.0,
    ): Boolean {
        pendingStartMs = startMs
        val text = remoteTextFor(src, duringLoad = true) as? CastRemoteText.Sideloaded
        var textTrack: MediaTrack? = null
        if (text != null) {
            val trackUrl = CastSubtitleServer.urlFor(this, text.source, text.variant)
            if (trackUrl == null) {
                // Not started yet (an unavailable server never gets here): load once it is ready.
                startSubtitleServer()
                return false
            }
            textTrack = MediaTrack.Builder(CAST_SIDELOADED_TEXT_TRACK_ID, MediaTrack.TYPE_TEXT)
                .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                .setName(text.name)
                .setLanguage(text.languageTag)
                .setContentId(trackUrl)
                .setContentType(CAST_SUBTITLE_CONTENT_TYPE)
                .build()
        }

        loadGeneration += 1
        val generation = loadGeneration
        loadedUrl = src.url
        lastRemoteEnded = false
        remotePlayedSinceLoad = false
        loadedTextTrack = if (text != null && textTrack != null) {
            CastLoadedTextTrack(CAST_SIDELOADED_TEXT_TRACK_ID, text.source.url, text.variant)
        } else {
            null
        }
        val requestBuilder = MediaLoadRequestData.Builder()
            .setMediaInfo(buildMediaInfo(src, textTrack))
            .setAutoplay(autoplay)
            .setCurrentTime(startMs)
        if (textTrack != null) requestBuilder.setActiveTrackIds(longArrayOf(CAST_SIDELOADED_TEXT_TRACK_ID))
        val withText = textTrack != null
        remote.load(requestBuilder.build()).setResultCallback { result ->
            if (generation != loadGeneration || loadedUrl != src.url) return@setResultCallback
            retryingWithoutSubtitles = false
            when {
                result.status.isSuccess -> {
                    if (playbackRate != 1.0) remote.setPlaybackRate(playbackRate)
                    scheduleSubtitleSync(0L)
                }
                withText && subtitlesRejectedForUrl != src.url -> onSubtitleLoadRejected(remote, src)
                else -> onRemoteFailure()
            }
        }
        return true
    }

    private fun buildMediaInfo(src: PlayerCastSource, textTrack: MediaTrack?): MediaInfo {
        val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE)
        nowPlaying?.let { info ->
            metadata.putString(MediaMetadata.KEY_TITLE, info.title)
            info.subtitle?.takeIf { it.isNotBlank() }
                ?.let { metadata.putString(MediaMetadata.KEY_SUBTITLE, it) }
            info.artworkUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?.let { metadata.addImage(WebImage(Uri.parse(it))) }
        }
        val builder = MediaInfo.Builder(src.url)
            .setContentUrl(src.url)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(src.castContentType())
            .setMetadata(metadata)
        if (textTrack != null) builder.setMediaTracks(listOf(textTrack))
        subtitleStyle?.let { style -> builder.setTextTrackStyle(style.toCastTextTrackStyle()) }
        return builder.build()
    }

    private fun onRemoteStatus() {
        val remote = client ?: return
        val status = remote.mediaStatus
        val matches = loadedUrl != null && status?.mediaInfo?.contentId == loadedUrl
        if (matches && status?.playerState == MediaStatus.PLAYER_STATE_PLAYING) remotePlayedSinceLoad = true
        if (matches && status != null &&
            status.playerState == MediaStatus.PLAYER_STATE_IDLE &&
            status.idleReason == MediaStatus.IDLE_REASON_ERROR
        ) {
            // The load that replaced the failed one reports for itself.
            if (retryingWithoutSubtitles) return
            val src = source
            if (src != null && loadedTextTrack != null && !remotePlayedSinceLoad && subtitlesRejectedForUrl != src.url) {
                onSubtitleLoadRejected(remote, src)
            } else {
                onRemoteFailure()
            }
            return
        }
        if (isCasting) emitRemote()
    }

    private fun onRemoteFailure() {
        showMessage(Res.string.player_cast_playback_failed)
        runCatching { castContext?.sessionManager?.endCurrentSession(true) }
    }

    private fun emitLocal() {
        snapshotSink(
            latestLocal.copy(
                castAvailable = castContext != null && (castState != CastState.NO_DEVICES_AVAILABLE || hasCastRoutes()),
                castDeviceName = deviceName,
                isCastingMedia = false,
            ),
        )
    }

    private fun emitRemote() {
        val remote = client
        val status = remote?.mediaStatus
        val matches = remote != null && loadedUrl != null && status?.mediaInfo?.contentId == loadedUrl
        val state = if (matches) status?.playerState else null
        val ended = matches && state == MediaStatus.PLAYER_STATE_IDLE &&
            status?.idleReason == MediaStatus.IDLE_REASON_FINISHED
        val positionMs = if (matches) {
            remote?.approximateStreamPosition?.coerceAtLeast(0L) ?: pendingStartMs
        } else {
            pendingStartMs
        }
        val durationMs = remote?.streamDuration?.takeIf { matches && it > 0L } ?: latestLocal.durationMs
        val playing = state == MediaStatus.PLAYER_STATE_PLAYING || state == MediaStatus.PLAYER_STATE_BUFFERING
        lastRemotePositionMs = if (ended && durationMs > 0L) durationMs else positionMs
        lastRemotePlaying = playing
        lastRemoteEnded = ended
        snapshotSink(
            latestLocal.copy(
                isLoading = !matches ||
                    state == MediaStatus.PLAYER_STATE_LOADING ||
                    state == MediaStatus.PLAYER_STATE_BUFFERING,
                isPlaying = playing,
                isEnded = ended,
                durationMs = durationMs,
                positionMs = lastRemotePositionMs,
                bufferedPositionMs = lastRemotePositionMs,
                playbackSpeed = status?.playbackRate?.toFloat() ?: 1f,
                castAvailable = true,
                castDeviceName = deviceName,
                isCastingMedia = true,
            ),
        )
    }

    private fun showMessage(resource: StringResource, vararg formatArgs: Any) {
        val text = runBlocking { getString(resource, *formatArgs) }
        Toast.makeText(appContext, text, Toast.LENGTH_LONG).show()
    }

    private fun PlayerCastSource.isCastable(): Boolean {
        if (!audioUrl.isNullOrBlank()) return false
        val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val scheme = parsed.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return false
        return when (parsed.host?.lowercase()) {
            null, "", "localhost", "127.0.0.1", "0.0.0.0", "::1", "[::1]" -> false
            else -> true
        }
    }

    private fun PlayerCastSource.castContentType(): String =
        playbackMediaItemFromUrl(
            url = url,
            responseHeaders = responseHeaders,
            streamType = streamType,
        ).localConfiguration?.mimeType ?: "video/mp4"

    private fun PlayerCastSource.isAdaptive(): Boolean =
        when (castContentType()) {
            MimeTypes.APPLICATION_M3U8, MimeTypes.APPLICATION_MPD, MimeTypes.APPLICATION_SS -> true
            else -> false
        }

    private companion object {
        val stopHandler = Handler(Looper.getMainLooper())
        val routeCallback = object : MediaRouter.Callback() {}
        var pendingStop: Runnable? = null

        fun scheduleRemoteStop(context: Context) {
            pendingStop?.let { stopHandler.removeCallbacks(it) }
            val stop = Runnable {
                pendingStop = null
                runCatching {
                    CastContext.getSharedInstance(context)
                        .sessionManager
                        .currentCastSession
                        ?.remoteMediaClient
                        ?.stop()
                }
            }
            pendingStop = stop
            stopHandler.postDelayed(stop, CAST_STOP_DELAY_MS)
        }
    }
}

private fun StreamSubtitle.looksForced(): Boolean =
    listOfNotNull(url, name).any { it.contains("forced", ignoreCase = true) }

/** A BCP-47 tag for the receiver's track; it requires one for subtitles. */
private fun castLanguageTag(language: String?): String {
    val normalized = language?.let(SubtitleLanguageMatching::normalizeLanguageCode).orEmpty()
    return normalized.takeIf { castLanguageTagPattern.matches(it) } ?: "und"
}

/** The player's subtitle look on the TV: size relative to the default, colors, outline and weight. */
private fun SubtitleStyleState.toCastTextTrackStyle(): TextTrackStyle {
    val style = TextTrackStyle()
    style.setFontScale((fontSizeSp / CAST_DEFAULT_SUBTITLE_FONT_SP).coerceIn(0.5f, 2.5f))
    style.setForegroundColor(textColor.toArgb())
    style.setBackgroundColor(backgroundColor.toArgb())
    style.setEdgeType(if (outlineEnabled) TextTrackStyle.EDGE_TYPE_OUTLINE else TextTrackStyle.EDGE_TYPE_NONE)
    style.setEdgeColor(outlineColor.toArgb())
    style.setWindowType(TextTrackStyle.WINDOW_TYPE_NONE)
    style.setFontGenericFamily(TextTrackStyle.FONT_FAMILY_SANS_SERIF)
    style.setFontStyle(if (bold) TextTrackStyle.FONT_STYLE_BOLD else TextTrackStyle.FONT_STYLE_NORMAL)
    return style
}

private open class PlayerCastAwareController(
    private val base: PlayerEngineController,
    private val bridge: PlayerCastBridge,
) : PlayerEngineController by base {

    override fun play() {
        if (!bridge.play()) base.play()
    }

    override fun pause() {
        if (!bridge.pause()) base.pause()
    }

    override fun seekTo(positionMs: Long) {
        if (!bridge.seekTo(positionMs)) base.seekTo(positionMs)
    }

    override fun seekBy(offsetMs: Long) {
        if (!bridge.seekBy(offsetMs)) base.seekBy(offsetMs)
    }

    override fun retry() {
        if (!bridge.retry()) base.retry()
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (!bridge.setSpeed(speed)) base.setPlaybackSpeed(speed)
    }

    override fun currentPlayerVolume(): PlayerAudioLevel =
        bridge.remoteVolume() ?: base.currentPlayerVolume()

    override fun setPlayerVolume(level: Float): PlayerAudioLevel =
        bridge.setRemoteVolume(level) ?: base.setPlayerVolume(level)

    override fun updateNowPlayingMetadata(info: PlayerNowPlayingInfo) {
        bridge.onNowPlaying(info)
        base.updateNowPlayingMetadata(info)
    }

    override fun showCastDialog() {
        bridge.showDialog()
    }

    // Subtitle changes go to the Cast device and to the local player, which picks up from there
    // when casting stops. The bridge reads the picked track before the local player reloads.

    override fun selectSubtitleTrack(index: Int) {
        bridge.onBuiltInSubtitleSelected(index)
        base.selectSubtitleTrack(index)
    }

    override fun setSubtitleUri(url: String) {
        bridge.onExternalSubtitleSelected(url)
        base.setSubtitleUri(url)
    }

    override fun clearExternalSubtitle() {
        bridge.onSubtitleCleared()
        base.clearExternalSubtitle()
    }

    override fun clearExternalSubtitleAndSelect(trackIndex: Int) {
        bridge.onBuiltInSubtitleSelected(trackIndex)
        base.clearExternalSubtitleAndSelect(trackIndex)
    }

    override fun setSubtitleDelayMs(delayMs: Int) {
        bridge.onSubtitleDelay(delayMs)
        base.setSubtitleDelayMs(delayMs)
    }

    override fun applySubtitleStyle(style: SubtitleStyleState) {
        bridge.onSubtitleStyle(style)
        base.applySubtitleStyle(style)
    }
}

@Composable
internal fun rememberPlayerCastBridge(enabled: Boolean): PlayerCastBridge? {
    if (!enabled) return null
    val context = LocalContext.current
    val bridge = remember(context) { PlayerCastBridge(context) }
    DisposableEffect(bridge) {
        bridge.start()
        onDispose { bridge.release() }
    }
    return bridge
}

@Composable
internal fun PlayerCastOverlay(bridge: PlayerCastBridge, modifier: Modifier = Modifier) {
    if (!bridge.isCasting) return
    Box(
        modifier = modifier.background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 32.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.CastConnected,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(56.dp),
            )
            Text(
                text = stringResource(Res.string.player_cast_casting_to, bridge.deviceName.orEmpty()),
                color = Color.White,
                fontSize = 16.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private tailrec fun Context.findHostActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findHostActivity()
        else -> null
    }

private class AutoSyncCastAwareController(
    base: PlayerEngineController,
    private val castBridge: PlayerCastBridge,
    private val autoSync: AutoSyncPlayerController,
) : PlayerCastAwareController(base, castBridge), AutoSyncPlayerController by autoSync {

    // AutoSync attaches subtitles through its own entry points: the Cast device follows them too.

    override fun setSubtitleUriWithAutoSync(url: String) {
        castBridge.onExternalSubtitleSelected(url)
        autoSync.setSubtitleUriWithAutoSync(url)
    }

    override fun setSubtitleUriWithSelectedAutoSync(url: String) {
        castBridge.onExternalSubtitleSelected(url)
        autoSync.setSubtitleUriWithSelectedAutoSync(url)
    }

    override fun setSubtitleUriWithRestoredAutoSync(url: String) {
        castBridge.onExternalSubtitleSelected(url)
        autoSync.setSubtitleUriWithRestoredAutoSync(url)
    }

    override fun setAutoSyncAppliedListener(listener: ((subtitleUrl: String, delayMs: Int) -> Unit)?) {
        autoSync.setAutoSyncAppliedListener(
            listener?.let { downstream ->
                { subtitleUrl: String, delayMs: Int ->
                    castBridge.onAutoSyncApplied(subtitleUrl)
                    downstream(subtitleUrl, delayMs)
                }
            },
        )
    }
}
