package com.nuvio.app.core.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import kotlin.math.min

internal object PosterOpenMotion {
    const val LiftMillis = 320
    const val RevealMillis = 300
    const val MaxHoldMillis = 900
    const val CloseMillis = 360
    const val OriginHoldMillis = LiftMillis + MaxHoldMillis + RevealMillis + 180
    val emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    fun restingBounds(start: Rect, viewport: Rect): Rect {
        if (start.width <= 0f || start.height <= 0f) return start
        val scale = min(viewport.width * 0.62f / start.width, viewport.height * 0.5f / start.height)
        val size = Size(start.width * scale, start.height * scale)
        return Rect(Offset(viewport.center.x - size.width / 2f, viewport.center.y - size.height / 2f), size)
    }

    fun openBounds(start: Rect, viewport: Rect, lift: Float, reveal: Float): Rect {
        val bounds = lerp(start, restingBounds(start, viewport), lift)
        return bounds.scaledAboutCenter(1f + 0.08f * reveal)
    }

    fun closeBounds(viewport: Rect, end: Rect, progress: Float): Rect = lerp(viewport, end, progress)

    fun openDim(lift: Float): Float = 0.72f * lift.coerceIn(0f, 1f)

    fun closeDim(progress: Float): Float = 0.55f * (1f - progress.coerceIn(0f, 1f))

    fun openArtworkAlpha(reveal: Float): Float = 1f - reveal.coerceIn(0f, 1f)

    fun closeArtworkAlpha(progress: Float): Float = ((progress - 0.3f) / 0.5f).coerceIn(0f, 1f)

    fun revealScale(reveal: Float): Float = 0.97f + 0.03f * reveal.coerceIn(0f, 1f)

    private fun Rect.scaledAboutCenter(scale: Float): Rect {
        val size = Size(width * scale, height * scale)
        return Rect(Offset(center.x - size.width / 2f, center.y - size.height / 2f), size)
    }
}
