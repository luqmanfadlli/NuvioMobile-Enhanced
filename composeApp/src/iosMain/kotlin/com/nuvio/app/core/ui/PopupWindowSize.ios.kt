package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.uikit.LocalUIViewController
import com.nuvio.app.core.logging.InAppLogger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun RefreshPopupWindowSize() {
    val controller = LocalUIViewController.current
    val known = LocalWindowInfo.current.containerSize
    LaunchedEffect(controller, known) {
        val window = controller.view.window ?: return@LaunchedEffect
        val isLandscape = window.bounds.useContents { size.width > size.height }
        if (isLandscape == known.width > known.height) return@LaunchedEffect
        InAppLogger.info("PopupLayer", "refreshing the window size, was ${known.width}x${known.height}")
        controller.view.setNeedsLayout()
        controller.view.layoutIfNeeded()
    }
}
