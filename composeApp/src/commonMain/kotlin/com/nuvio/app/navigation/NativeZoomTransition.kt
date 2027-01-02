package com.nuvio.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import com.nuvio.app.core.ui.PosterZoomAnchor
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.isIos
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class NativeZoomFrame internal constructor(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val cornerRadius: Double,
)

object NativeZoomTransition {
    private var pending: NativeZoomFrame? = null
    private var pendingSince: TimeMark? = null
    private val personTargets = mutableMapOf<Int, NativeZoomFrame>()

    internal fun prepare(anchor: PosterZoomAnchor, density: Float) {
        pending = anchor.boundsInRoot.toFrame(density, anchor.cornerRadius.value.toDouble())
        pendingSince = TimeSource.Monotonic.markNow()
    }

    internal fun updatePersonTarget(personId: Int, bounds: Rect, density: Float) {
        personTargets[personId] = bounds.toFrame(density, (bounds.width / density / 2f).toDouble())
    }

    fun consume(route: AppRoute): NativeZoomFrame? {
        val frame = pending
        val recent = pendingSince?.elapsedNow()?.let { it < 1.seconds } == true
        pending = null
        pendingSince = null
        if (route is PersonDetailRoute) personTargets.remove(route.personId)
        return frame?.takeIf { recent && route.coversPreviousPage && it.width > 1.0 && it.height > 1.0 }
    }

    fun target(route: AppRoute): NativeZoomFrame? {
        val personId = (route as? PersonDetailRoute)?.personId ?: return null
        return personTargets[personId]
            ?.takeIf { it.width > 1.0 && it.height > 1.0 }
    }

    fun usesTarget(route: AppRoute): Boolean = route is PersonDetailRoute

    fun isContentReady(route: AppRoute): Boolean = when (route) {
        is DetailRoute -> MetaDetailsRepository.peek(route.type, route.id) != null ||
            MetaDetailsRepository.uiState.value.errorMessage != null
        is PersonDetailRoute -> target(route) != null
        else -> true
    }

    private fun Rect.toFrame(density: Float, cornerRadius: Double) = NativeZoomFrame(
        x = (left / density).toDouble(),
        y = (top / density).toDouble(),
        width = (width / density).toDouble(),
        height = (height / density).toDouble(),
        cornerRadius = cornerRadius,
    )
}

internal val LocalPersonAvatarTarget = staticCompositionLocalOf<Modifier> { Modifier }

@Composable
internal fun rememberPersonAvatarTarget(personId: Int): Modifier {
    val density = LocalDensity.current.density
    return remember(personId, density) {
        if (isIos) {
            Modifier.onGloballyPositioned { coordinates ->
                NativeZoomTransition.updatePersonTarget(personId, coordinates.boundsInRoot(), density)
            }
        } else {
            Modifier
        }
    }
}
