package com.nuvio.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import com.nuvio.app.core.ui.PosterLiftSource
import com.nuvio.app.core.ui.drawLiftedPoster

@Composable
internal fun PosterNavigationArtwork(
    source: PosterLiftSource,
    viewportOrigin: Offset,
    bounds: () -> Rect,
    alpha: () -> Float,
    onPlaced: () -> Unit,
) {
    val layerSize = source.layer.size
    if (layerSize.width <= 0 || layerSize.height <= 0) return
    val density = LocalDensity.current
    val width = with(density) { layerSize.width.toDp() }
    val height = with(density) { layerSize.height.toDp() }

    Box(
        modifier = Modifier.fillMaxSize()
            .wrapContentSize(AbsoluteAlignment.TopLeft, unbounded = true)
            .requiredSize(width, height)
            .onPlaced { onPlaced() }
            .graphicsLayer {
                if (size.width <= 0f || size.height <= 0f) return@graphicsLayer
                val rect = bounds()
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = rect.width / size.width
                scaleY = rect.height / size.height
                translationX = rect.left - viewportOrigin.x
                translationY = rect.top - viewportOrigin.y
                this.alpha = alpha()
            }
            .drawBehind { drawLiftedPoster(source) },
    )
}
