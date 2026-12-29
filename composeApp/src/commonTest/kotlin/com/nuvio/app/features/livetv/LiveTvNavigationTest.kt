package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveTvNavigationTest {
    @Test
    fun tabShowsSportsHubWithoutAPlaylist() {
        val state = LiveTvUiState()
        assertTrue(state.showInNavigation)
        assertTrue(state.isSportsHubOnly)
    }

    @Test
    fun aPlaylistTurnsTheTabIntoLiveTv() {
        val state = LiveTvUiState(playlistUrl = "https://example.com/list.m3u")
        assertTrue(state.showInNavigation)
        assertFalse(state.isSportsHubOnly)
    }

    @Test
    fun theTabCanBeHiddenWithoutAPlaylist() {
        assertFalse(LiveTvUiState(isNavigationEnabled = false).showInNavigation)
    }
}
