package com.nuvio.app.features.player.seekpreview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

internal class SeekPreviewFilmstripGesture(val isOpen: Boolean, val modifier: Modifier)

@Composable
internal fun rememberSeekPreviewFilmstripGesture(
    controller: SeekPreviewController?,
    enabled: Boolean,
    isInteracting: Boolean,
): SeekPreviewFilmstripGesture {
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(isInteracting) { if (!isInteracting) open = false }
    val slidePx = with(LocalDensity.current) { 40.dp.toPx() }
    val allowed by rememberUpdatedState(controller?.preparesPictures == true && SeekPreviewDisk.supported && enabled)
    val modifier = Modifier.pointerInput(slidePx) {
        awaitPointerEventScope {
            while (true) {
                val down = awaitPointerEvent(PointerEventPass.Initial)
                val first = down.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: continue
                val startY = first.position.y
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == first.id } ?: break
                    if (!change.pressed) break
                    if (!open && allowed && startY - change.position.y > slidePx) open = true
                }
            }
        }
    }
    return SeekPreviewFilmstripGesture(open, modifier)
}
