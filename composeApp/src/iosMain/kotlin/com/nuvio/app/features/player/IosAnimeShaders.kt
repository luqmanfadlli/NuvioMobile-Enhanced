package com.nuvio.app.features.player

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import org.jetbrains.compose.resources.ExperimentalResourceApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.writeToFile

/**
 * iOS Anime4K shader chains for the Swift mpv bridge.
 *
 * Presets mirror the official Anime4K v4.0.1 mpv chains:
 *  - Fast (1): the light chain the Android fork ships (Restore S + line
 *    restore/sharpen + Upscale S), identical to the original iOS wiring.
 *  - Soft & Clear (2): Mode A — Clamp, Restore M, Upscale M, pre-downscale,
 *    Upscale S.
 *  - Sharp & Detailed (3): Mode A+A — Mode A with a second Restore S +
 *    Upscale S pass and the line sharpener at the end.
 *
 * The `//!WHEN` gate of every bundled `Upscale_CNN_x2` shader is rewritten
 * with a minimum 1440p target, exactly like the Android implementation, so
 * upscaling engages whenever the output reaches at least 1440p in either
 * orientation.
 */
@OptIn(ExperimentalForeignApi::class, ExperimentalResourceApi::class)
internal object IosAnimeShaders {
    private const val RESOURCE_DIR = "files/anime4k"
    private const val CLAMP_SHADER = "Anime4K_Clamp_Highlights.glsl"
    private const val RESTORE_S_SHADER = "Anime4K_Restore_CNN_S.glsl"
    private const val RESTORE_M_SHADER = "Anime4K_Restore_CNN_M.glsl"
    private const val DARKEN_SHADER = "Anime4K_Darken_HQ.glsl"
    private const val THIN_SHADER = "Anime4K_Thin_HQ.glsl"
    private const val UPSCALE_S_SHADER = "Anime4K_Upscale_CNN_x2_S.glsl"
    private const val UPSCALE_M_SHADER = "Anime4K_Upscale_CNN_x2_M.glsl"
    private const val DOWNSCALE_X2_SHADER = "Anime4K_AutoDownscalePre_x2.glsl"
    private const val DOWNSCALE_X4_SHADER = "Anime4K_AutoDownscalePre_x4.glsl"
    private const val FINAL_SHARPEN_SHADER = "Nuvio_Line_Sharpen.glsl"
    private const val UPSCALE_CONDITION = "//!WHEN OUTPUT.w MAIN.w / 1.200 > OUTPUT.h MAIN.h / 1.200 > *"

    /** Shader file names, in application order, for [preset] (1..3). */
    fun shaderNames(preset: Int): List<String> = when (preset) {
        1 -> listOf(
            RESTORE_S_SHADER,
            DARKEN_SHADER,
            THIN_SHADER,
            UPSCALE_S_SHADER,
            FINAL_SHARPEN_SHADER,
        )
        2 -> listOf(
            CLAMP_SHADER,
            RESTORE_M_SHADER,
            UPSCALE_M_SHADER,
            DOWNSCALE_X2_SHADER,
            DOWNSCALE_X4_SHADER,
            UPSCALE_S_SHADER,
        )
        3 -> listOf(
            CLAMP_SHADER,
            RESTORE_M_SHADER,
            UPSCALE_M_SHADER,
            DOWNSCALE_X2_SHADER,
            DOWNSCALE_X4_SHADER,
            RESTORE_S_SHADER,
            UPSCALE_S_SHADER,
            FINAL_SHARPEN_SHADER,
        )
        else -> emptyList()
    }

    /** (upscale, lineSharpen) flags describing [preset], for status display. */
    fun chainFlags(preset: Int): Pair<Boolean, Boolean> = when (preset) {
        1 -> true to true
        2 -> true to false
        3 -> true to true
        else -> false to false
    }

    suspend fun shaderPaths(preset: Int): List<String> {
        val names = shaderNames(preset)
        if (names.isEmpty()) return emptyList()
        return withContext(Dispatchers.Default) {
            val directory = NSTemporaryDirectory().trimEnd('/') + "/anime4k"
            NSFileManager.defaultManager.createDirectoryAtPath(
                directory,
                withIntermediateDirectories = true,
                attributes = null,
                error = null,
            )
            names.mapNotNull { name ->
                runCatching {
                    var source = Res.readBytes("$RESOURCE_DIR/$name").decodeToString()
                    if (name == UPSCALE_S_SHADER || name == UPSCALE_M_SHADER) {
                        source = withMinimumUpscaleTarget(source)
                    }
                    val path = "$directory/$name"
                    val written = NSString.create(string = source).writeToFile(
                        path,
                        atomically = true,
                        encoding = NSUTF8StringEncoding,
                        error = null,
                    )
                    if (written) path else null
                }.getOrNull()
            }
        }
    }

    private fun withMinimumUpscaleTarget(source: String): String {
        val condition = "$UPSCALE_CONDITION " +
            "2560 MAIN.w / 1.200 > 1440 MAIN.h / 1.200 > * + " +
            "1440 MAIN.w / 1.200 > 2560 MAIN.h / 1.200 > * + 0 >"
        return source.replace(UPSCALE_CONDITION + "\n", condition + "\n")
    }
}
