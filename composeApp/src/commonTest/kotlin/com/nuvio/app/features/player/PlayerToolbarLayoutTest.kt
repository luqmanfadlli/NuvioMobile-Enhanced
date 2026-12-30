package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerToolbarLayoutTest {
    @Test
    fun liveChannelsButtonIsAddedToSavedLayouts() {
        val saved = PlayerToolbarLayout.decode("speed:h,subtitles:v,audio:o;v2;align=center")
        assertTrue(PlayerToolbarButton.LIVE_CHANNELS in saved.visibleButtons)
        assertTrue(PlayerToolbarButton.SPEED in saved.hiddenButtons)
        assertTrue(PlayerToolbarButton.AUDIO in saved.overflowButtons)
        assertEquals(PlayerControlBarAlignment.CENTER, saved.alignment)

        val hidden = saved.withPlacement(PlayerToolbarButton.LIVE_CHANNELS, PlayerToolbarPlacement.HIDDEN)
        assertTrue(PlayerToolbarButton.LIVE_CHANNELS in PlayerToolbarLayout.decode(hidden.encode()).hiddenButtons)
    }

    @Test
    fun toolbarLayoutRoundTripsThreeStatePlacementAlignmentAndOrder() {
        assertTrue(PlayerToolbarLayout.Default.showOverflowArrow)
        assertTrue(PlayerToolbarButton.EPISODES in PlayerToolbarLayout.Default.overflowButtons)

        val custom = PlayerToolbarLayout.Default
            .withPlacement(PlayerToolbarButton.EPISODES, PlayerToolbarPlacement.BAR)
            .withPlacement(PlayerToolbarButton.CHAPTERS, PlayerToolbarPlacement.HIDDEN)
            .withAlignment(PlayerControlBarAlignment.CENTER)
            .moved(0, 2)

        val encoded = custom.encode()
        val decoded = PlayerToolbarLayout.decode(encoded)

        assertEquals(PlayerControlBarAlignment.CENTER, decoded.alignment)
        assertTrue(decoded.showOverflowArrow)
        assertTrue(PlayerToolbarButton.EPISODES in decoded.visibleButtons)
        assertTrue(PlayerToolbarButton.CHAPTERS in decoded.hiddenButtons)
        assertFalse(PlayerToolbarButton.CHAPTERS in decoded.visibleButtons)
        assertFalse(PlayerToolbarButton.CHAPTERS in decoded.overflowButtons)
        assertEquals(custom.entries, decoded.entries)

        val allOff = decoded.entries.fold(decoded) { acc, entry ->
            if (entry.placement == PlayerToolbarPlacement.OVERFLOW) {
                acc.withPlacement(entry.button, PlayerToolbarPlacement.HIDDEN)
            } else {
                acc
            }
        }
        val decodedAllOff = PlayerToolbarLayout.decode(allOff.encode())
        assertFalse(decodedAllOff.showOverflowArrow)

        val legacyOverflowDecoded = PlayerToolbarLayout.decode("speed:v,subtitles:v,resize:h")
        assertEquals(PlayerControlBarAlignment.LEFT, legacyOverflowDecoded.alignment)
        assertTrue(legacyOverflowDecoded.showOverflowArrow)
        assertTrue(PlayerToolbarButton.RESIZE in legacyOverflowDecoded.overflowButtons)
        assertEquals(PlayerToolbarButton.SPEED, legacyOverflowDecoded.visibleButtons.first())

        val legacyHiddenDecoded = PlayerToolbarLayout.decode("speed:v,subtitles:v,resize:h;align=right;overflow=0")
        assertEquals(PlayerControlBarAlignment.RIGHT, legacyHiddenDecoded.alignment)
        assertTrue(PlayerToolbarButton.RESIZE in legacyHiddenDecoded.hiddenButtons)
    }
}
