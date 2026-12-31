package com.nuvio.app.features.player

import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.livetv.LiveTvSportsSession
import com.nuvio.app.features.livetv.LiveTvSportsSessions
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_sports_hub_replay_failed
import org.jetbrains.compose.resources.getString

internal val PlayerScreenRuntime.sportsSession: LiveTvSportsSession?
    get() = LiveTvSportsSessions.find(parentMetaId)
        .takeIf { parentMetaType == "live" }
        ?.takeIf { !isLiveTvPlayback || activeVideoId == parentMetaId || activeVideoId in it.channelIds }

internal val PlayerScreenRuntime.sourcesVideoId: String?
    get() = activeVideoId ?: parentMetaId.takeIf { sportsSession?.hasSources == true }

internal fun PlayerScreenRuntime.sourceSwitchPositionMs(stream: StreamItem): Long? {
    val reachedMs = reachedPositionMs()
    val session = sportsSession ?: return reachedMs
    return session.positionAfterSwitch(
        fromHighlights = session.isHighlights(activeSourceUrl, activeProviderAddonId, activeStreamTitle, activeStreamSubtitle),
        toHighlights = session.isHighlights(stream.playableDirectUrl.orEmpty(), stream.addonId, stream.streamLabel, stream.streamSubtitle),
        reachedMs = reachedMs,
    )
}

internal val PlayerScreenRuntime.isLiveSource: Boolean
    get() = isLiveTvPlayback || sportsSession?.channel(activeVideoId) != null

internal val PlayerScreenRuntime.allowsSeekPreview: Boolean
    get() = !isLiveSource && sportsSession?.isReplay != false

internal fun PlayerScreenRuntime.leaveSportsChannel() {
    if (!isLiveTvPlayback && sportsSession?.channel(activeVideoId) != null) activeVideoId = parentMetaId
}

internal fun PlayerScreenRuntime.renewSportsLinkForPlayer(stream: StreamItem, onRenewed: (StreamItem) -> Unit): Boolean {
    val session = sportsSession?.takeIf { it.needsNewLink(stream) } ?: return false
    scope.launch {
        val renewed = session.withNewLink(stream)
        if (renewed == null) {
            NuvioToastController.show(getString(Res.string.live_tv_sports_hub_replay_failed))
        } else {
            onRenewed(renewed)
        }
    }
    return true
}
