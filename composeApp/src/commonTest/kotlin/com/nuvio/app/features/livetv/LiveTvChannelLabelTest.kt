package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals

class LiveTvChannelLabelTest {
    @Test
    fun qualityAndNotesAreTakenOffTheName() {
        val label = liveTvChannelLabel("AKTV (1080p) [Geo-blocked] [Not 24/7]")
        assertEquals("AKTV", label.name)
        assertEquals(listOf("1080p", "Geo-blocked", "Not 24/7"), label.tags)
    }

    @Test
    fun otherBracketsStayInTheName() {
        assertEquals("ANTV (Indonesia)", liveTvChannelLabel("ANTV (Indonesia) (720p)").name)
        assertEquals("ESPN [HD] East", liveTvChannelLabel("ESPN [HD] East").name)
        assertEquals("[Geo-blocked]", liveTvChannelLabel("[Geo-blocked]").name)
    }
}
