package com.nuvio.app.features.watchprogress

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveTvContentTypeTest {
    @Test
    fun sportsAndLiveTypesStayOutOfWatchProgress() {
        listOf("live", "sport", "Sports", "event", " events ").forEach { assertTrue(it.isLiveTvContentType(), it) }
    }

    @Test
    fun moviesAndSeriesAreTracked() {
        listOf("movie", "series", "anime", "tv", "other").forEach { assertFalse(it.isLiveTvContentType(), it) }
    }
}
