package com.nuvio.app.features.player

import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvSportsChannelMatch
import com.nuvio.app.features.livetv.LiveTvSportsEvent
import com.nuvio.app.features.livetv.LiveTvSportsMatchReason
import com.nuvio.app.features.livetv.LiveTvSportsSession
import com.nuvio.app.features.livetv.LiveTvSportsSessions
import com.nuvio.app.features.livetv.LiveTvSportsState
import com.nuvio.app.features.livetv.liveTvSportsLeagues
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerSportsSeekPreviewTest {
    private val channel = LiveTvChannel(id = "espn", name = "ESPN", streamUrl = "https://tv/espn")

    private fun remember(state: LiveTvSportsState) = LiveTvSportsSessions.remember(
        "game",
        LiveTvSportsSession(
            event = LiveTvSportsEvent("1", liveTvSportsLeagues.first(), "A vs B", 0L, state, "", emptyList(), emptyList()),
            items = emptyList(),
            streams = emptyMap(),
            matches = listOf(LiveTvSportsChannelMatch(channel, LiveTvSportsMatchReason.Guide)),
        ),
    )

    private fun runtime(contentType: String, parentMetaType: String = "live") = PlayerScreenRuntime(
        testPlayerScreenArgs().copy(contentType = contentType, parentMetaType = parentMetaType, parentMetaId = "game"),
    )

    @AfterTest
    fun forget() = LiveTvSportsSessions.forget("game")

    @Test
    fun aLiveGameOpensNoExtraConnection() {
        remember(LiveTvSportsState.Live)
        val runtime = runtime("sport")
        assertFalse(runtime.allowsSeekPreview)
        runtime.activeVideoId = channel.id
        assertFalse(runtime.allowsSeekPreview)
    }

    @Test
    fun replaysAndMoviesKeepTheirThumbnails() {
        assertTrue(runtime("movie", "movie").allowsSeekPreview)
        remember(LiveTvSportsState.Finished)
        assertTrue(runtime("sport").allowsSeekPreview)
    }
}
