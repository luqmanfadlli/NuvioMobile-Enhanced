package com.nuvio.app.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.navigation3.runtime.NavKey
import com.nuvio.app.core.ui.PosterOpenMotion
import com.nuvio.app.core.ui.PosterZoomAnchor
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal val AppRoute?.coversPreviousPage: Boolean
    get() = this is DetailRoute || this is PersonDetailRoute

internal class PosterNavigationState {
    private var pending: PosterZoomAnchor? = null
    private var pendingSince: TimeMark? = null
    private var viewportBounds: Rect? = null
    private val returnAnchors = mutableMapOf<AppRoute, PosterZoomAnchor>()
    var enabled = true
    var opening by mutableStateOf<PosterOpenRequest?>(null)
        private set
    var closing by mutableStateOf<PosterCloseRequest?>(null)
        private set
    var tabsStayVisible by mutableStateOf(false)
        private set

    fun prepare(anchor: PosterZoomAnchor) {
        pending = anchor
        pendingSince = TimeSource.Monotonic.markNow()
    }

    fun updateViewport(bounds: Rect) {
        if (bounds.width > 0f && bounds.height > 0f) viewportBounds = bounds
    }

    fun navigate(from: AppRoute?, to: AppRoute) {
        val anchor = pending
        val recent = pendingSince?.elapsedNow()?.let { it < 2.seconds } == true
        clear()
        tabsStayVisible = to.coversPreviousPage
        if (!enabled || from == null || from == to || to !is DetailRoute || anchor == null || !recent) return
        val viewport = viewportBounds ?: return
        if (anchor.source?.canLift != true) return
        if (from is TabsRoute) returnAnchors[to] = anchor
        opening = PosterOpenRequest(from, to, anchor, viewport)
    }

    fun pop(from: AppRoute?, to: AppRoute?) {
        val interrupted = opening != null
        clear()
        tabsStayVisible = from.coversPreviousPage
        val anchor = from?.let { returnAnchors.remove(it) }
        if (to is TabsRoute) returnAnchors.clear()
        if (from == null || anchor == null) return
        val viewport = viewportBounds ?: return
        val source = anchor.source ?: return
        val target = source.bounds ?: return
        if (interrupted || !enabled || to !is TabsRoute || !source.canLift || !target.overlaps(viewport)) return
        closing = PosterCloseRequest(from, anchor, target, viewport)
    }

    fun complete(request: PosterOpenRequest) {
        request.finish()
        if (opening === request) opening = null
    }

    fun complete(request: PosterCloseRequest) {
        request.finish()
        if (closing === request) closing = null
    }

    fun clear() {
        pending = null
        pendingSince = null
        opening?.finish()
        opening = null
        closing?.finish()
        closing = null
    }
}

internal class PosterOpenRequest(
    val from: AppRoute,
    val to: DetailRoute,
    val anchor: PosterZoomAnchor,
    val viewport: Rect,
) {
    private var finished = false
    private val liftProgress = Animatable(0f)
    private val revealProgress = Animatable(0f)
    val lift: Float
        get() = liftProgress.value
    val reveal: Float
        get() = revealProgress.value

    fun placeArtwork(): Boolean = !finished && anchor.source?.lift() == true

    suspend fun lift() {
        liftProgress.animateTo(1f, tween(PosterOpenMotion.LiftMillis, easing = PosterOpenMotion.emphasized))
    }

    suspend fun reveal() {
        revealProgress.animateTo(1f, tween(PosterOpenMotion.RevealMillis))
    }

    fun finish() {
        if (finished) return
        finished = true
        anchor.source?.land()
    }
}

internal class PosterCloseRequest(
    val route: NavKey,
    val anchor: PosterZoomAnchor,
    val target: Rect,
    val viewport: Rect,
) {
    private var finished = false

    fun placeArtwork(): Boolean = !finished && anchor.source?.lift() == true

    fun finish() {
        if (finished) return
        finished = true
        anchor.source?.land()
    }
}
