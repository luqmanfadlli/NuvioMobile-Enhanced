package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SubtitleZoomBoundsTest {
    @Test
    fun mpvAssForceMarginsTracksZoomModeAndContinuousPinchZoom() {
        assertFalse(resolveMpvAssForceMargins(PlayerResizeMode.Fit, 0.8f))
        assertFalse(resolveMpvAssForceMargins(PlayerResizeMode.Fit, 1f))
        assertFalse(resolveMpvAssForceMargins(PlayerResizeMode.Fit, 1.001f))
        assertTrue(resolveMpvAssForceMargins(PlayerResizeMode.Fit, 1.15f))
        assertTrue(resolveMpvAssForceMargins(PlayerResizeMode.Fit, 2f))

        assertFalse(resolveMpvAssForceMargins(PlayerResizeMode.Fill, 1f))
        assertTrue(resolveMpvAssForceMargins(PlayerResizeMode.Fill, 1.2f))

        assertTrue(resolveMpvAssForceMargins(PlayerResizeMode.Zoom, 0.85f))
        assertTrue(resolveMpvAssForceMargins(PlayerResizeMode.Zoom, 1f))
        assertTrue(resolveMpvAssForceMargins(PlayerResizeMode.Zoom, 1.5f))
    }
    @Test
    fun zoomPreservesAspectInsideViewportAndFillReturnsFullBounds() {
        val zoomBounds = assertNotNull(
            computeFitVideoBoundsFraction(
                viewWidth = 2400f,
                viewHeight = 1080f,
                aspectRatio = 16f / 9f,
                resizeMode = PlayerResizeMode.Zoom,
            ),
        )
        assertEquals(0.1f, zoomBounds.left, 0.001f)
        assertEquals(0f, zoomBounds.top, 0.0001f)
        assertEquals(0.9f, zoomBounds.right, 0.001f)
        assertEquals(1f, zoomBounds.bottom, 0.0001f)

        val fillBounds = assertNotNull(
            computeFitVideoBoundsFraction(
                viewWidth = 2400f,
                viewHeight = 1080f,
                aspectRatio = 16f / 9f,
                resizeMode = PlayerResizeMode.Fill,
            ),
        )
        assertEquals(1f, fillBounds.width(), 0.0001f)
        assertEquals(1f, fillBounds.height(), 0.0001f)
    }

    @Test
    fun fitModeComputesPillarboxAndLetterboxBounds() {
        val pillarbox = assertNotNull(
            computeFitVideoBoundsFraction(
                viewWidth = 2400f,
                viewHeight = 1080f,
                aspectRatio = 16f / 9f,
                resizeMode = PlayerResizeMode.Fit,
            ),
        )
        assertEquals(0.1f, pillarbox.left, 0.001f)
        assertEquals(0.9f, pillarbox.right, 0.001f)
        assertEquals(0f, pillarbox.top, 0.001f)
        assertEquals(1f, pillarbox.bottom, 0.001f)
    }

    @Test
    fun mpvSubPosRespectsAssScaleAndControlsLift() {
        val style = SubtitleStyleState.DEFAULT.copy(bottomOffset = 100)
        assertEquals(90, resolveMpvSubPos(style, assOverride = "no", controlsOpen = false))
        assertEquals(72, resolveMpvSubPos(style, assOverride = "no", controlsOpen = true))
        assertEquals(100, resolveMpvSubPos(style, assOverride = "scale", controlsOpen = false))
        assertEquals(82, resolveMpvSubPos(style, assOverride = "scale", controlsOpen = true))
        assertEquals(90, resolveMpvSubPos(style, assOverride = "force", controlsOpen = false))
        assertEquals(72, resolveMpvSubPos(style, assOverride = "force", controlsOpen = true))
    }
}
