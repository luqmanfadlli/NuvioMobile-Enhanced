package com.nuvio.app.features.player.seekpreview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.features.player.formatPlaybackTime
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import com.nuvio.app.core.logging.InAppLogger
import kotlinx.coroutines.delay

// On a large phone held sideways (about 930 pt wide): about a quarter of the width.
private val PreviewWidth = 256.dp
private val PreviewShape = RoundedCornerShape(12.dp)
private const val DefaultAspectRatio = 16f / 9f

@Composable
internal fun SeekPreviewOverlay(
    controller: SeekPreviewController?,
    active: Boolean,
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
    gap: Dp = 12.dp,
    /** Show the filmstrip (scenes before and after) instead of one picture. */
    strip: Boolean = false,
) {
    if (controller == null || durationMs <= 0L) return
    val visible = active && !controller.isUnavailable

    LaunchedEffect(controller, visible, positionMs, durationMs) {
        if (visible) controller.request(positionMs, durationMs)
    }
    LaunchedEffect(controller, active) {
        if (!active) controller.endScrub()
    }
    LaunchedEffect(controller) {
        controller.warmUp(positionMs, durationMs)
    }
    // A light tap when you start dragging.
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    LaunchedEffect(visible) {
        if (visible) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
    }
    val showStrip = strip && visible
    LaunchedEffect(showStrip) {
        if (showStrip) {
            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            val centre = stripCentreSecond(positionMs)
            val have = (-20..20 step 10).count { controller.hasSaved(centre + it) }
            InAppLogger.debug(
                "Player/SeekPreview",
                "filmstrip opened at ${centre}s: $have of 5 nearby pictures ready, ${controller.savedCount} saved in all",
            )
        } else if (strip) {
            InAppLogger.debug("Player/SeekPreview", "filmstrip closed")
        }
    }

    BoxWithConstraints(modifier) {
    val stripTiles = when {
        maxWidth >= StripWideMinWidth -> StripWide
        maxWidth >= StripNarrowMinWidth -> StripNarrow
        else -> null
    }
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            AnimatedVisibility(
                visible = visible,
                // Grows out of the scrub dot with a gentle spring; shrinks back into it.
                enter = fadeIn(tween(120)) + scaleIn(
                    initialScale = 0.6f,
                    transformOrigin = TransformOrigin(0.5f, 1f),
                    animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.78f, stiffness = 600f),
                ),
                exit = fadeOut(tween(160)) + scaleOut(
                    targetScale = 0.6f,
                    transformOrigin = TransformOrigin(0.5f, 1f),
                    animationSpec = tween(160),
                ),
            ) {
                if (showStrip && stripTiles != null) {
                    SeekPreviewStrip(controller = controller, positionMs = positionMs, durationMs = durationMs, tiles = stripTiles)
                } else {
                    SeekPreviewBubble(controller = controller, positionMs = positionMs)
                }
            }
        },
    ) { measurables, constraints ->
        val placeable = measurables.firstOrNull()?.measure(Constraints())
        val width = constraints.maxWidth
        layout(width, constraints.maxHeight) {
            if (placeable == null) return@layout
            val fraction = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            val x = (fraction * width - placeable.width / 2f).roundToInt()
                .coerceIn(0, (width - placeable.width).coerceAtLeast(0))
            placeable.place(x, -placeable.height - gap.roundToPx())
        }
    }
    }
}

/** One filmstrip tile: how far from the middle (seconds) and how wide. */
private class StripTile(val offsetS: Int, val width: Dp, val alpha: Float)

// Sideways on a large phone: 5 pictures (about 770 dp in all). Upright: 3 smaller ones.
private val StripWideMinWidth = 780.dp
private val StripNarrowMinWidth = 352.dp
private val StripWide = listOf(
    StripTile(-20, 100.dp, 0.55f), StripTile(-10, 140.dp, 0.8f), StripTile(0, PreviewWidth, 1f),
    StripTile(10, 140.dp, 0.8f), StripTile(20, 100.dp, 0.55f),
)
private val StripNarrow = listOf(StripTile(-10, 80.dp, 0.75f), StripTile(0, 176.dp, 1f), StripTile(10, 80.dp, 0.75f))

private const val StripStandInWithinS = 30

private fun stripCentreSecond(positionMs: Long): Int = ((positionMs / 1000L + 5L) / 10L * 10L).toInt()

@Composable
private fun SeekPreviewStrip(
    controller: SeekPreviewController,
    positionMs: Long,
    durationMs: Long,
    tiles: List<StripTile>,
) {
    val centre = stripCentreSecond(positionMs)
    val lastSecond = (durationMs / 1000L).toInt()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tiles.forEach { tile ->
                val second = centre + tile.offsetS
                val shape = RoundedCornerShape(if (tile.offsetS == 0) 12.dp else 8.dp)
                val boxModifier = Modifier
                    .size(width = tile.width, height = tile.width / DefaultAspectRatio)
                    .clip(shape)
                when {
                    second < 0 || second > lastSecond -> Spacer(boxModifier)
                    tile.offsetS == 0 -> Box(
                        boxModifier
                            .background(Color.Black)
                            .border(1.dp, Color.White.copy(alpha = 0.3f), shape),
                        contentAlignment = Alignment.Center,
                    ) {
                        val frame = controller.frame
                        if (frame != null) {
                            Image(frame.bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            CircularProgressIndicator(color = Color.White.copy(alpha = 0.8f), strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        }
                    }
                    else -> StripSideTile(controller, second, boxModifier.border(1.dp, Color.White.copy(alpha = 0.12f), shape), tile.alpha)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = formatPlaybackTime(positionMs),
            style = MaterialTheme.nuvioTypeScale.labelSm.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
            color = Color.White,
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

/** A side picture: the saved one for [second]; a faint box that fills in once it's made. */
@Composable
private fun StripSideTile(controller: SeekPreviewController, second: Int, modifier: Modifier, alpha: Float) {
    // ProduceState keeps its old value when [second] changes, so the side pictures used to
    // stay frozen while dragging. Each new second now loads its own picture (or clears to empty).
    // Exact picture for [second] when it's made; until then the closest one within 30 s (a bit darker)
    // instead of an empty black box. Re-checks every 0.4 s until the exact one arrives.
    val shown by produceState<Pair<ImageBitmap, Boolean>?>(initialValue = null, controller, second) {
        while (true) {
            val exact = controller.savedPicture(second)
            if (exact != null) {
                value = exact to true
                break
            }
            value = controller.savedPictureNear(second, StripStandInWithinS)?.let { it to false }
            delay(400)
        }
    }
    Box(modifier.background(Color.Black)) {
        shown?.let { (picture, _) ->
            Image(
                bitmap = picture,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Solid picture, darkened (not see-through, so buttons and video don't show behind it);
        // a stand-in picture is darker still.
        val standIn = shown?.second == false
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (1f - alpha + if (standIn) 0.25f else 0f).coerceAtMost(0.9f))))
    }
}

@Composable
private fun SeekPreviewBubble(controller: SeekPreviewController, positionMs: Long) {
    val frame = controller.frame
    val aspectRatio = frame?.bitmap
        ?.takeIf { it.width > 0 && it.height > 0 }
        ?.let { it.width.toFloat() / it.height.toFloat() }
        ?.coerceIn(1f, 2.4f)
        ?: DefaultAspectRatio

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = PreviewWidth, height = PreviewWidth / aspectRatio)
                .shadow(14.dp, PreviewShape, clip = false)
                .clip(PreviewShape)
                .background(Color.Black)
                .border(1.dp, Color.White.copy(alpha = 0.16f), PreviewShape),
            contentAlignment = Alignment.Center,
        ) {
            if (frame != null) {
                // Each new picture fades in over the last (no flicker, no blank frame).
                androidx.compose.animation.Crossfade(
                    targetState = frame,
                    animationSpec = tween(80),
                    label = "seekPreviewFrame",
                ) { shown ->
                    Image(
                        bitmap = shown.bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                CircularProgressIndicator(
                    color = Color.White.copy(alpha = 0.8f),
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = formatPlaybackTime(positionMs),
            style = MaterialTheme.nuvioTypeScale.labelSm.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum", // digits that don't wiggle
            ),
            color = Color.White,
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}
