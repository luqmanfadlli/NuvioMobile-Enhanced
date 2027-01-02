package com.nuvio.app.navigation

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import com.nuvio.app.core.ui.PosterOpenMotion
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private const val CoverFadeInMillis = 280
private const val CoverFadeOutMillis = 260
private const val CloseLandProgress = 0.985f

internal val coveringPageTransition: Map<String, Any> =
    NavDisplay.transitionSpec {
        fadeIn(tween(CoverFadeInMillis)) togetherWith ExitTransition.KeepUntilTransitionsFinished
    } + NavDisplay.popTransitionSpec {
        EnterTransition.None togetherWith fadeOut(tween(CoverFadeOutMillis))
    }

internal fun posterOpenTransition(request: PosterOpenRequest): Map<String, Any> =
    NavDisplay.transitionSpec {
        EnterTransition.None togetherWith
            if (request.from is TabsRoute) ExitTransition.None else ExitTransition.KeepUntilTransitionsFinished
    }

internal fun posterCloseTransition(route: AppRoute, state: PosterNavigationState): Map<String, Any> =
    NavDisplay.popTransitionSpec {
        EnterTransition.None togetherWith
            if (state.closing?.route == route) {
                ExitTransition.KeepUntilTransitionsFinished
            } else {
                fadeOut(tween(CoverFadeOutMillis))
            }
    }

@Composable
internal fun HoldPosterOrigin() {
    LocalNavAnimatedContentScope.current.transition.animateFloat(
        transitionSpec = { tween(PosterOpenMotion.OriginHoldMillis, easing = LinearEasing) },
        label = "posterOriginHold",
    ) { if (it == EnterExitState.Visible) 0f else 1f }
}

@Composable
internal fun rememberPosterOpenContentReady(
    request: PosterOpenRequest?,
    state: PosterNavigationState,
    awaitContent: suspend (DetailRoute) -> Unit,
): Boolean {
    var composeContent by remember { mutableStateOf(request == null) }
    LaunchedEffect(request) {
        if (request == null) {
            composeContent = true
            return@LaunchedEffect
        }
        request.lift()
        composeContent = true
        withTimeoutOrNull(PosterOpenMotion.MaxHoldMillis.toLong()) { awaitContent(request.to) }
        repeat(3) { withFrameNanos { } }
        request.reveal()
        state.complete(request)
    }
    return composeContent
}

@Composable
internal fun posterCloseProgress(request: PosterCloseRequest?): State<Float> {
    val progress = LocalNavAnimatedContentScope.current.transition.animateFloat(
        transitionSpec = { tween(PosterOpenMotion.CloseMillis, easing = PosterOpenMotion.emphasized) },
        label = "posterCloseProgress",
    ) { if (it == EnterExitState.PostExit) 1f else 0f }
    LaunchedEffect(request) {
        if (request == null) return@LaunchedEffect
        snapshotFlow { progress.value }.first { it >= CloseLandProgress }
        request.finish()
    }
    return progress
}
