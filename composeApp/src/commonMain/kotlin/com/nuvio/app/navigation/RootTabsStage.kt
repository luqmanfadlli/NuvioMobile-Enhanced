package com.nuvio.app.navigation

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import com.nuvio.app.core.ui.LocalRootTabsCovered

private const val DefaultPageFadeMillis = 700

internal class RootTabsStage {
    var entryAlpha by mutableStateOf<State<Float>?>(null)
}

@Composable
internal fun RootTabsEntry(stage: RootTabsStage, posterNavigation: PosterNavigationState) {
    val staysVisible = posterNavigation.tabsStayVisible
    val alpha = LocalNavAnimatedContentScope.current.transition.animateFloat(
        transitionSpec = { if (staysVisible) snap() else tween(DefaultPageFadeMillis) },
        label = "rootTabsAlpha",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    DisposableEffect(stage, alpha) {
        stage.entryAlpha = alpha
        onDispose { if (stage.entryAlpha === alpha) stage.entryAlpha = null }
    }
    Box(Modifier.fillMaxSize())
}

@Composable
internal fun RootTabsHost(
    stage: RootTabsStage,
    posterNavigation: PosterNavigationState,
    tabsActive: Boolean,
    content: @Composable () -> Unit,
) {
    val visible = tabsActive || stage.entryAlpha != null || posterNavigation.opening?.from is TabsRoute
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = if (posterNavigation.tabsStayVisible) 1f else stage.entryAlpha?.value ?: 1f
            }
            .layout { measurable, constraints ->
                if (visible) {
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                } else {
                    layout(constraints.maxWidth, constraints.maxHeight) { }
                }
            },
    ) {
        CompositionLocalProvider(LocalRootTabsCovered provides !tabsActive, content = content)
    }
}
