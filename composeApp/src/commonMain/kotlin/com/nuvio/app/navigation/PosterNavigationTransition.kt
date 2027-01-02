package com.nuvio.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import com.nuvio.app.core.ui.PosterOpenMotion
import com.nuvio.app.features.details.LocalDetailsRevealHandled

internal fun posterNavigationEntry(
    key: NavKey,
    entry: NavEntry<NavKey>,
    state: PosterNavigationState,
    awaitContent: suspend (DetailRoute) -> Unit = {},
): NavEntry<NavKey> {
    val opening = state.opening?.takeIf { it.to == key }
    val metadata = entry.metadata +
        (if (key is DetailRoute) posterCloseTransition(key, state) else emptyMap()) +
        (opening?.let { posterOpenTransition(it) } ?: emptyMap())
    return NavEntry(key = key, contentKey = entry.contentKey, metadata = metadata) {
        Box(
            modifier = Modifier.fillMaxSize().onGloballyPositioned { coordinates ->
                state.updateViewport(
                    Rect(
                        coordinates.positionInRoot(),
                        Size(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()),
                    ),
                )
            },
        ) {
            val origin = state.opening?.from
            if (key !is TabsRoute && origin == key) HoldPosterOrigin()
            if (key is DetailRoute) {
                PosterDetailEntry(key, state, awaitContent) { entry.Content() }
            } else {
                entry.Content()
            }
        }
    }
}

@Composable
private fun PosterDetailEntry(
    route: DetailRoute,
    state: PosterNavigationState,
    awaitContent: suspend (DetailRoute) -> Unit,
    content: @Composable () -> Unit,
) {
    val opening = state.opening?.takeIf { it.to == route }
    val closing = state.closing?.takeIf { it.route == route }
    val contentReady = rememberPosterOpenContentReady(opening, state, awaitContent)
    val closeProgress = posterCloseProgress(closing)
    val revealHandled = remember(state, route) {
        { state.opening?.let { it.to == route && it.reveal < 1f } == true }
    }

    DisposableEffect(closing) {
        onDispose { closing?.let { state.complete(it) } }
    }

    Box(
        modifier = Modifier.fillMaxSize().drawBehind {
            val dim = when {
                opening != null -> PosterOpenMotion.openDim(opening.lift)
                closing != null -> PosterOpenMotion.closeDim(closeProgress.value)
                else -> 0f
            }
            if (dim > 0f) drawRect(Color.Black, alpha = dim)
        },
    ) {
        Box(
            modifier = Modifier.fillMaxSize().graphicsLayer {
                if (opening != null) {
                    alpha = opening.reveal
                    val scale = PosterOpenMotion.revealScale(opening.reveal)
                    scaleX = scale
                    scaleY = scale
                } else if (closing != null && size.width > 0f) {
                    val rect = PosterOpenMotion.closeBounds(closing.viewport, closing.target, closeProgress.value)
                    val scale = rect.width / size.width
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    translationX = rect.left - closing.viewport.left
                    translationY = rect.top - closing.viewport.top
                    shape = PosterNavigationShape(
                        height = rect.height / scale,
                        radius = closing.anchor.cornerRadius.toPx() * closeProgress.value / scale,
                    )
                    clip = true
                }
            },
        ) {
            if (contentReady) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    CompositionLocalProvider(LocalDetailsRevealHandled provides revealHandled, content = content)
                }
            }
        }
        opening?.let { request ->
            request.anchor.source?.let { source ->
                PosterNavigationArtwork(
                    source = source,
                    viewportOrigin = request.viewport.topLeft,
                    bounds = {
                        PosterOpenMotion.openBounds(
                            request.anchor.boundsInRoot,
                            request.viewport,
                            request.lift,
                            request.reveal,
                        )
                    },
                    alpha = { PosterOpenMotion.openArtworkAlpha(request.reveal) },
                    onPlaced = { request.placeArtwork() },
                )
            }
        }
        closing?.let { request ->
            request.anchor.source?.let { source ->
                PosterNavigationArtwork(
                    source = source,
                    viewportOrigin = request.viewport.topLeft,
                    bounds = {
                        PosterOpenMotion.closeBounds(request.viewport, request.target, closeProgress.value)
                    },
                    alpha = { PosterOpenMotion.closeArtworkAlpha(closeProgress.value) },
                    onPlaced = { request.placeArtwork() },
                )
            }
        }
    }
}

private class PosterNavigationShape(private val height: Float, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(
            RoundRect(
                Rect(0f, 0f, size.width, height.coerceAtMost(size.height)),
                CornerRadius(radius),
            ),
        )
}
