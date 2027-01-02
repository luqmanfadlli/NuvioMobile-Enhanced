package com.nuvio.app.core.ui

import androidx.compose.ui.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PosterOpenMotionTest {
    private val viewport = Rect(0f, 0f, 1080f, 2400f)
    private val poster = Rect(40f, 1500f, 340f, 1950f)

    @Test
    fun `poster travels from its shelf to the centre with its aspect ratio`() {
        assertEquals(poster, PosterOpenMotion.openBounds(poster, viewport, 0f, 0f))
        val resting = PosterOpenMotion.openBounds(poster, viewport, 1f, 0f)
        assertEquals(viewport.center.x, resting.center.x, 0.5f)
        assertEquals(viewport.center.y, resting.center.y, 0.5f)
        assertEquals(poster.width / poster.height, resting.width / resting.height, 0.001f)
        assertTrue(resting.width <= viewport.width * 0.621f && resting.height <= viewport.height * 0.501f)
    }

    @Test
    fun `closing ends exactly on the shelf poster`() {
        assertEquals(viewport, PosterOpenMotion.closeBounds(viewport, poster, 0f))
        assertEquals(poster, PosterOpenMotion.closeBounds(viewport, poster, 1f))
        assertEquals(0f, PosterOpenMotion.closeArtworkAlpha(0f))
        assertEquals(1f, PosterOpenMotion.closeArtworkAlpha(1f))
        assertEquals(0f, PosterOpenMotion.closeDim(1f))
    }
}
