package com.nuvio.app.features.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import kotlin.math.roundToInt

private const val SECOND_SUBTITLE_SCALE = 0.85f
private val ownLineStarts = setOf('-', '\u2010', '\u2011', '\u2013', '\u2014', '\u266A', '\u266B')

internal class SecondSubtitleStack {
    var isOn by mutableStateOf(false)
    var isMainDrawn by mutableStateOf(false)
    var text by mutableStateOf("")
}

internal val LocalSecondSubtitleStack = staticCompositionLocalOf<SecondSubtitleStack?> { null }

internal val SecondSubtitleTextColor = Color(0xFF8CF29A)
internal val SecondSubtitleOutlineColor = Color.Black
internal val SecondSubtitleTextSwatches = (listOf(SecondSubtitleTextColor) + SubtitleColorSwatches).distinct()

internal fun SubtitleStyleState.forSecondSubtitle(): SubtitleStyleState = copy(
    fontSizeSp = (fontSizeSp * SECOND_SUBTITLE_SCALE).roundToInt(),
    textColor = secondTextColor?.copy(alpha = textColor.alpha) ?: textColor,
    outlineColor = secondOutlineColor ?: outlineColor,
)

internal fun joinedSubtitleLines(text: AnnotatedString): AnnotatedString? {
    val lines = text.text.split('\n')
    if (lines.size < 2 || lines.any { it.trimStart().firstOrNull() in ownLineStarts }) return null
    return buildAnnotatedString {
        append(text.text.replace('\n', ' '))
        text.spanStyles.forEach { addStyle(it.item, it.start, it.end) }
    }
}
