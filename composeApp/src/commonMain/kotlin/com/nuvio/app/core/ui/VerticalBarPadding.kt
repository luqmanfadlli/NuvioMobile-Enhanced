package com.nuvio.app.core.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val LocalVerticalBarPadding = compositionLocalOf { PaddingValues() }
val LocalNavigationSideInset = compositionLocalOf { PaddingValues() }
val LocalVerticalBarWidth = compositionLocalOf { 0.dp }

@Composable
fun PaddingValues.withVerticalBar(): PaddingValues = withSidePadding(LocalVerticalBarPadding.current)

@Composable
internal fun PaddingValues.withSidePadding(side: PaddingValues): PaddingValues {
    val layoutDirection = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(layoutDirection) + side.calculateStartPadding(layoutDirection),
        top = calculateTopPadding(),
        end = calculateEndPadding(layoutDirection) + side.calculateEndPadding(layoutDirection),
        bottom = calculateBottomPadding(),
    )
}

@Composable
fun centeredVerticalBarPadding(minimum: Dp = 0.dp): PaddingValues {
    val verticalBar = LocalVerticalBarPadding.current
    val layoutDirection = LocalLayoutDirection.current
    return PaddingValues(
        horizontal = maxOf(
            minimum,
            verticalBar.calculateStartPadding(layoutDirection),
            verticalBar.calculateEndPadding(layoutDirection),
        ),
    )
}

@Composable
fun verticalBarWidth(): Dp = LocalVerticalBarWidth.current
