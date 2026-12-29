package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LiveTvSportsStreamsTest {
    @Test
    fun labelsReadNameDescriptionAndQuality() {
        val label = sportsStreamLabel("SportsHub\nFHD", "Sky Sports Main Event\n🇬🇧 English", "Arsenal vs Chelsea")
        assertEquals("SportsHub · FHD", label.title)
        assertEquals("Sky Sports Main Event · 🇬🇧 English", label.details)
        assertEquals("1080p", label.quality)
        assertEquals("Arsenal vs Chelsea", sportsStreamLabel(null, null, "Arsenal vs Chelsea").title)
        assertNull(sportsStreamQuality("Channel 720 Sports Arena 4Kids").takeIf { it == "4K" })
    }

    @Test
    fun aReloadedListKeepsThePickedStream() {
        val before = listOf("A" to 1, "B" to 2, "A" to 3)
        val after = listOf("B" to 20, "A" to 10, "A" to 30)
        assertEquals("A" to 30, sameStream(before, "A" to 3, after) { it.first })
        assertEquals("B" to 20, sameStream(before, "B" to 2, after) { it.first })
        assertNull(sameStream(before, "B" to 2, listOf("C" to 1)) { it.first })
    }
}
