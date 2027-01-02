package com.nuvio.app.features.player

import kotlin.math.abs
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SubtitleAppearance(
    val fontId: String = "default",
    val backgroundRadius: Int = 0,
    val shadowEnabled: Boolean = false,
    val shadowOpacity: Int = 75,
    val shadowSize: Int = 2,
    val outlineBlur: Int = 0,
    val customizeAss: Boolean = false,
    val backgroundPerLine: Boolean = true,
) {
    // Keep the existing constructor used by Swift callers.
    constructor(
        fontId: String,
        backgroundRadius: Int,
        shadowEnabled: Boolean,
        shadowOpacity: Int,
        shadowSize: Int,
    ) : this(fontId, backgroundRadius, shadowEnabled, shadowOpacity, shadowSize, customizeAss = false)

    fun normalized(): SubtitleAppearance = copy(
        fontId = fontId.takeIf { it in BuiltInSubtitleFonts || it.matches(Regex("custom-[a-f0-9-]{36}")) } ?: "default",
        backgroundRadius = backgroundRadius.coerceIn(0, 24),
        shadowOpacity = shadowOpacity.coerceIn(0, 100),
        shadowSize = shadowSize.coerceIn(1, 8),
        outlineBlur = outlineBlur.coerceIn(SUBTITLE_OUTLINE_BLUR_MIN, SUBTITLE_OUTLINE_BLUR_MAX),
    )
}

const val SUBTITLE_OUTLINE_BLUR_MIN = 0
const val SUBTITLE_OUTLINE_BLUR_MAX = 10

internal const val SUBTITLE_BLUR_REFERENCE_HEIGHT_PX = 720f
internal const val SUBTITLE_BLUR_REFERENCE_WIDTH_PX = 1280f
internal const val SUBTITLE_BLUR_SIGMA_FACTOR = 0.8493218f
internal const val SUBTITLE_BLUR_SOFTNESS_SCALE = 1.5f
internal const val SUBTITLE_BLUR_OUTSET_SIGMAS = 3f
internal const val MPV_SUBTITLE_BLUR_MAX = 20f

/**
 * Reduce the outline's ink density as blur increases. This prevents a blurred
 * outline from looking like a wider, still-opaque border.
 */
internal fun subtitleOutlineBlurOpacity(level: Int): Float {
    val safeLevel = level.coerceIn(SUBTITLE_OUTLINE_BLUR_MIN, SUBTITLE_OUTLINE_BLUR_MAX)
    return 1f / (1f + safeLevel * 0.4f)
}

internal fun subtitleOutlineBlurSigmaXPx(level: Int, videoWidthPx: Float): Float {
    val safeVideoWidth = videoWidthPx.takeIf { it.isFinite() && it > 0f }
        ?: SUBTITLE_BLUR_REFERENCE_WIDTH_PX
    return level.coerceIn(SUBTITLE_OUTLINE_BLUR_MIN, SUBTITLE_OUTLINE_BLUR_MAX) *
        SUBTITLE_BLUR_SIGMA_FACTOR *
        SUBTITLE_BLUR_SOFTNESS_SCALE *
        safeVideoWidth / SUBTITLE_BLUR_REFERENCE_WIDTH_PX
}

internal fun subtitleOutlineBlurSigmaYPx(level: Int, videoHeightPx: Float): Float {
    val safeVideoHeight = videoHeightPx.takeIf { it.isFinite() && it > 0f }
        ?: SUBTITLE_BLUR_REFERENCE_HEIGHT_PX
    return level.coerceIn(SUBTITLE_OUTLINE_BLUR_MIN, SUBTITLE_OUTLINE_BLUR_MAX) *
        SUBTITLE_BLUR_SIGMA_FACTOR *
        SUBTITLE_BLUR_SOFTNESS_SCALE *
        safeVideoHeight / SUBTITLE_BLUR_REFERENCE_HEIGHT_PX
}

internal data class SubtitleVideoBoundsPx(
    val width: Float,
    val height: Float,
)

internal fun subtitleVideoBoundsPx(
    containerWidthPx: Float,
    containerHeightPx: Float,
    videoAspectRatio: Float,
    resizeMode: PlayerResizeMode,
): SubtitleVideoBoundsPx {
    val width = containerWidthPx.takeIf { it.isFinite() && it > 0f } ?: 0f
    val height = containerHeightPx.takeIf { it.isFinite() && it > 0f } ?: 0f
    if (width == 0f || height == 0f || !videoAspectRatio.isFinite() || videoAspectRatio <= 0f) {
        return SubtitleVideoBoundsPx(width, height)
    }

    val containerAspectRatio = width / height
    return when (resizeMode) {
        PlayerResizeMode.Fit -> if (containerAspectRatio > videoAspectRatio) {
            SubtitleVideoBoundsPx(height * videoAspectRatio, height)
        } else {
            SubtitleVideoBoundsPx(width, width / videoAspectRatio)
        }

        PlayerResizeMode.Fill -> SubtitleVideoBoundsPx(width, height)

        PlayerResizeMode.Zoom -> if (containerAspectRatio > videoAspectRatio) {
            SubtitleVideoBoundsPx(width, width / videoAspectRatio)
        } else {
            SubtitleVideoBoundsPx(height * videoAspectRatio, height)
        }
    }
}

internal val BuiltInSubtitleFonts = listOf("default", "sans", "serif", "mono")
private val subtitleAppearanceJson = Json { ignoreUnknownKeys = true }

internal fun decodeSubtitleAppearance(value: String?): SubtitleAppearance =
    value?.let { runCatching { subtitleAppearanceJson.decodeFromString<SubtitleAppearance>(it).normalized() }.getOrNull() }
        ?: SubtitleAppearance()

internal fun SubtitleAppearance.encode(): String = subtitleAppearanceJson.encodeToString(normalized())

@Serializable
private data class StoredAssSubtitleStyle(
    val textColor: String? = null,
    val backgroundColor: String? = null,
    val outlineColor: String? = null,
    val outlineEnabled: Boolean? = null,
    val outlineWidth: Int? = null,
    val bold: Boolean? = null,
    val fontSizeSp: Int? = null,
    val bottomOffset: Int? = null,
    val appearance: SubtitleAppearance? = null,
)

internal fun decodeAssSubtitleStyle(value: String?): SubtitleStyleState {
    val defaults = SubtitleStyleState.DEFAULT
    val stored = value?.let {
        runCatching { subtitleAppearanceJson.decodeFromString<StoredAssSubtitleStyle>(it) }.getOrNull()
    } ?: return defaults
    return defaults.copy(
        textColor = subtitleColorFromStorage(stored.textColor) ?: defaults.textColor,
        backgroundColor = subtitleColorFromStorage(stored.backgroundColor) ?: defaults.backgroundColor,
        outlineColor = subtitleColorFromStorage(stored.outlineColor) ?: defaults.outlineColor,
        outlineEnabled = stored.outlineEnabled ?: defaults.outlineEnabled,
        outlineWidth = (stored.outlineWidth ?: defaults.outlineWidth).coerceIn(subtitleOutlineWidthRange),
        bold = stored.bold ?: defaults.bold,
        fontSizeSp = (stored.fontSizeSp ?: defaults.fontSizeSp).coerceIn(subtitleFontSizeRangeSp),
        bottomOffset = (stored.bottomOffset ?: defaults.bottomOffset).coerceIn(0, 200),
        appearance = stored.appearance?.normalized() ?: defaults.appearance,
    )
}

internal fun SubtitleStyleState.encodeAssStyle(): String = subtitleAppearanceJson.encodeToString(
    StoredAssSubtitleStyle(
        textColor = textColor.toStorageHexString(),
        backgroundColor = backgroundColor.toStorageHexString(),
        outlineColor = outlineColor.toStorageHexString(),
        outlineEnabled = outlineEnabled,
        outlineWidth = outlineWidth,
        bold = bold,
        fontSizeSp = fontSizeSp,
        bottomOffset = bottomOffset,
        appearance = appearance.normalized(),
    ),
)

internal val SubtitleStyleState.requiresComposeStyledOverlay: Boolean
    get() = drawnByApp ||
        appearance.fontId != "default" ||
        backgroundColor.alpha > 0f ||
        appearance.shadowEnabled ||
        (outlineEnabled && outlineWidth != SUBTITLE_OUTLINE_WIDTH_DEFAULT)

internal val SubtitleStyleState.usesStyledOverlay: Boolean
    get() = requiresComposeStyledOverlay ||
        (outlineEnabled && outlineWidth > 0 && appearance.outlineBlur > SUBTITLE_OUTLINE_BLUR_MIN)

internal val SubtitleStyleState.mpvNativeOutlineBlurLevel: Int
    get() = if (outlineEnabled && outlineWidth > 0) {
        appearance.outlineBlur.coerceIn(SUBTITLE_OUTLINE_BLUR_MIN, SUBTITLE_OUTLINE_BLUR_MAX)
    } else {
        SUBTITLE_OUTLINE_BLUR_MIN
    }

/**
 * Give low slider values enough native blur to soften the border instead of
 * making it look like a thicker outline. Keep the native value within 0..10.
 */
internal val SubtitleStyleState.mpvNativeOutlineBlurAmount: Float
    get() = (mpvNativeOutlineBlurLevel * SUBTITLE_BLUR_SOFTNESS_SCALE)
        .coerceIn(SUBTITLE_OUTLINE_BLUR_MIN.toFloat(), MPV_SUBTITLE_BLUR_MAX)

internal expect fun supportsNativeSubtitleBlur(): Boolean

object SubtitleRendering {
    private fun isAss(codec: String): Boolean =
        codec.equals("ass", ignoreCase = true) || codec.equals("ssa", ignoreCase = true)

    fun assOverride(codec: String, customizeAss: Boolean, assScale: Double = 1.0): String = when {
        !isAss(codec) -> "no"
        customizeAss -> "force"
        abs(assScale - 1.0) > 0.001 -> "scale"
        else -> "no"
    }

    fun supportsTextOverlay(codec: String): Boolean = codec.lowercase() in setOf(
        "subrip", "srt", "webvtt", "text", "mov_text", "microdvd", "mpl2", "subviewer", "subviewer1", "sami", "realtext",
    )
}

internal val SubtitleStyleState.assScale: Double
    get() = fontSizeSp.toDouble() / SubtitleStyleState.DEFAULT.fontSizeSp

internal fun SubtitleStyleState.resetAppearance(): SubtitleStyleState = SubtitleStyleState.DEFAULT.copy(
    stripSdh = stripSdh,
    useForcedSubtitles = useForcedSubtitles,
    showOnlyPreferredLanguages = showOnlyPreferredLanguages,
    secondStacked = secondStacked,
    secondTextColor = secondTextColor,
    secondOutlineColor = secondOutlineColor,
)
