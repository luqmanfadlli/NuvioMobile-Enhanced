package com.nuvio.app.features.player.anime

import android.content.Context
import android.os.Build
import android.util.Log
import android.view.WindowManager
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import com.nuvio.app.features.player.AnimeEnhancementStatus
import com.nuvio.app.features.player.AnimeModeA
import com.nuvio.app.features.player.AnimeModeNames
import com.nuvio.app.features.player.AnimeSharpenModePerformance
import com.nuvio.app.features.player.AnimeSharpenModeQuality
import com.nuvio.app.features.player.PlayerSettingsRepository
import java.io.File
import kotlin.math.max
import kotlin.math.min

internal object AnimeShaders {
    private const val TAG = "AnimeShaders"
    private const val ASSET_DIR = "anime4k"
    private const val RESTORE_SHADER = "Anime4K_Restore_CNN_S.glsl"
    private const val RESTORE_SOFT_SHADER = "Anime4K_Restore_CNN_Soft_S.glsl"
    private const val DARKEN_SHADER = "Anime4K_Darken_HQ.glsl"
    private const val THIN_SHADER = "Anime4K_Thin_HQ.glsl"
    private const val UPSCALE_SHADER = "Anime4K_Upscale_CNN_x2_S.glsl"
    private const val DENOISE_UPSCALE_SHADER = "Anime4K_Upscale_Denoise_CNN_x2_S.glsl"
    private const val FINAL_SHARPEN_SHADER = "Nuvio_Line_Sharpen.glsl"
    private const val UPSCALE_CONDITION = "//!WHEN OUTPUT.w MAIN.w / 1.200 > OUTPUT.h MAIN.h / 1.200 > *"
    const val MINIMUM_UPSCALE_LONG_SIDE = 2560
    const val MINIMUM_UPSCALE_SHORT_SIDE = 1440

    private class Chain(
        val before: List<String>,
        val upscale: List<String>,
        val after: List<String>,
        val modeLabel: String?,
    ) {
        val names: List<String> get() = before + upscale + after
    }

    private fun effectiveMode(context: Context): Int {
        val state = PlayerSettingsRepository.uiState.value
        val requested = state.androidAnimeMode.coerceIn(AnimeModeNames.indices)
        val neededAsset = when (AnimeModeNames[requested]) {
            "B", "B+B" -> RESTORE_SOFT_SHADER
            "C", "C+A" -> DENOISE_UPSCALE_SHADER
            else -> return requested
        }
        val bundled = runCatching {
            context.assets.list(ASSET_DIR)?.contains(neededAsset) == true
        }.getOrDefault(false)
        return if (bundled) requested else AnimeModeA
    }

    private fun useMinimumUpscaleTarget(tier: Int): Boolean =
        tier == AnimeSharpenModeQuality

    private fun chain(
        context: Context,
        upscaleEnabled: Boolean,
        lineSharpenEnabled: Boolean,
    ): Chain {
        val tier = PlayerSettingsRepository.uiState.value.androidAnimeSharpenMode
        val baseUpscaler = if (upscaleEnabled) listOf(UPSCALE_SHADER) else emptyList()
        if (!lineSharpenEnabled) {
            return Chain(before = emptyList(), upscale = baseUpscaler, after = emptyList(), modeLabel = null)
        }

        val modeIndex = effectiveMode(context)
        val modeName = AnimeModeNames[modeIndex]

        // Performance tier: ultra-fast for mobile/budget GPUs (e.g. Galaxy Tab A9 / Mali-G57).
        // Runs our crisp 1-pass CAS line sharpener with zero heavy CNN restore/darken/thin stalls.
        if (tier == AnimeSharpenModePerformance) {
            val fastUpscale = if (upscaleEnabled && modeName.startsWith("C")) {
                listOf(DENOISE_UPSCALE_SHADER)
            } else {
                baseUpscaler
            }
            return Chain(
                before = listOf(FINAL_SHARPEN_SHADER),
                upscale = fastUpscale,
                after = emptyList(),
                modeLabel = modeName,
            )
        }

        val primaryRestore = when (modeName) {
            "A", "A+A" -> RESTORE_SHADER
            "B", "B+B" -> RESTORE_SOFT_SHADER
            else -> null
        }

        val upscale = if (upscaleEnabled && modeName.startsWith("C")) {
            listOf(DENOISE_UPSCALE_SHADER)
        } else {
            baseUpscaler
        }

        // Run sharpen and line-strengthening passes BEFORE x2 upscale so the GPU
        // processes ~4x fewer pixels and avoids stutter or audio/subtitle desync.
        val before = buildList {
            primaryRestore?.let(::add)
            if (tier == AnimeSharpenModeQuality) {
                add(DARKEN_SHADER)
            }
            add(FINAL_SHARPEN_SHADER)
        }

        // Extra post-upscale restoration only for double-pass modes on Quality tier.
        val after = buildList {
            if (tier == AnimeSharpenModeQuality) {
                when (modeName) {
                    "A+A", "C+A" -> add(RESTORE_SHADER)
                    "B+B" -> add(RESTORE_SOFT_SHADER)
                }
            }
        }

        return Chain(before = before, upscale = upscale, after = after, modeLabel = modeName)
    }

    fun shaderNames(context: Context, upscaleEnabled: Boolean, lineSharpenEnabled: Boolean): List<String> =
        chain(context, upscaleEnabled, lineSharpenEnabled).names

    fun mpvShaderPaths(context: Context, upscaleEnabled: Boolean, lineSharpenEnabled: Boolean): List<String> {
        val names = shaderNames(context, upscaleEnabled, lineSharpenEnabled)
        if (names.isEmpty()) return emptyList()
        val forceMinTarget = useMinimumUpscaleTarget(PlayerSettingsRepository.uiState.value.androidAnimeSharpenMode)
        val directory = File(context.filesDir, ASSET_DIR)
        return names.mapNotNull { name ->
            runCatching {
                val bytes = shaderSource(context, name, forceMinTarget).toByteArray()
                directory.mkdirs()
                val file = File(directory, name)
                if (!file.exists() || !file.readBytes().contentEquals(bytes)) {
                    val temp = File(directory, "$name.tmp")
                    temp.writeBytes(bytes)
                    if (!temp.renameTo(file)) {
                        file.writeBytes(bytes)
                        temp.delete()
                    }
                }
                file.absolutePath
            }.onFailure { error ->
                Log.w(TAG, "Unable to prepare $name for libmpv", error)
            }.getOrNull()
        }
    }

    @UnstableApi
    fun exoVideoEffects(
        context: Context,
        upscaleEnabled: Boolean,
        lineSharpenEnabled: Boolean,
        statusTracker: AnimeShaderStatusTracker? = null,
    ): List<Effect> {
        if (!upscaleEnabled && !lineSharpenEnabled) return emptyList()
        return runCatching {
            val (longSide, shortSide) = displaySize(context)
            val passes = orderedPasses(context, upscaleEnabled, lineSharpenEnabled)
            listOf<Effect>(
                AnimeShaderEffect(
                    passes = passes.ordered,
                    sharpenPasses = passes.sharpen,
                    upscalePasses = passes.upscale,
                    displayLongSide = longSide,
                    displayShortSide = shortSide,
                    statusTracker = statusTracker,
                    modeLabel = passes.modeLabel,
                    forceMinimumUpscaleTarget = useMinimumUpscaleTarget(PlayerSettingsRepository.uiState.value.androidAnimeSharpenMode),
                ),
            )
        }.onFailure { error ->
            Log.w(TAG, "Unable to prepare anime shaders for ExoPlayer", error)
        }.getOrDefault(emptyList())
    }

    fun mpvStatus(
        context: Context,
        shaderPaths: List<String>,
        videoWidth: Int,
        videoHeight: Int,
        outputWidth: Int,
        outputHeight: Int,
    ): AnimeEnhancementStatus? {
        val upscaleEnabled = shaderPaths.any {
            it.endsWith("/$UPSCALE_SHADER") || it.endsWith("/$DENOISE_UPSCALE_SHADER")
        }
        val lineSharpenEnabled = shaderPaths.any {
            !it.endsWith("/$UPSCALE_SHADER") && !it.endsWith("/$DENOISE_UPSCALE_SHADER")
        }
        if (!upscaleEnabled && !lineSharpenEnabled) return null
        if (videoWidth <= 0 || videoHeight <= 0 || outputWidth <= 0 || outputHeight <= 0) return null
        return runCatching {
            val passes = orderedPasses(context, upscaleEnabled, lineSharpenEnabled)
            val input = MpvTextureSize(videoWidth, videoHeight)
            MpvUserShaderParser
                .plan(passes.ordered, input, MpvTextureSize(outputWidth, outputHeight))
                .toAnimeEnhancementStatus(input, passes.sharpen, passes.upscale, passes.modeLabel)
        }.getOrNull()
    }

    private class OrderedPasses(
        val ordered: List<MpvUserShaderPass>,
        val sharpen: List<MpvUserShaderPass>,
        val upscale: List<MpvUserShaderPass>,
        val modeLabel: String?,
    )

    private fun orderedPasses(context: Context, upscaleEnabled: Boolean, lineSharpenEnabled: Boolean): OrderedPasses {
        val forceMinTarget = useMinimumUpscaleTarget(PlayerSettingsRepository.uiState.value.androidAnimeSharpenMode)
        val shaderChain = chain(context, upscaleEnabled, lineSharpenEnabled)
        fun parse(names: List<String>) = names.flatMap { parsedShader(context, it, forceMinTarget) }
        val before = parse(shaderChain.before)
        val upscale = parse(shaderChain.upscale)
        val after = parse(shaderChain.after)
        return OrderedPasses(
            ordered = before + upscale + after,
            sharpen = before + after,
            upscale = upscale,
            modeLabel = shaderChain.modeLabel,
        )
    }

    private val parsedShaders = mutableMapOf<String, List<MpvUserShaderPass>>()

    @Synchronized
    private fun parsedShader(
        context: Context,
        name: String,
        forceMinTarget: Boolean,
    ): List<MpvUserShaderPass> {
        val cacheKey = if (forceMinTarget && (name == UPSCALE_SHADER || name == DENOISE_UPSCALE_SHADER)) {
            "$name#min1440"
        } else {
            name
        }
        return parsedShaders.getOrPut(cacheKey) {
            MpvUserShaderParser.parse(shaderSource(context, name, forceMinTarget))
        }
    }

    private fun shaderSource(context: Context, name: String, forceMinTarget: Boolean): String {
        val source = context.assets.open("$ASSET_DIR/$name").bufferedReader().use { it.readText() }
        return if (forceMinTarget && (name == UPSCALE_SHADER || name == DENOISE_UPSCALE_SHADER)) {
            withMinimumUpscaleTarget(source)
        } else {
            source
        }
    }

    fun withMinimumUpscaleTarget(source: String): String {
        val long = MINIMUM_UPSCALE_LONG_SIDE
        val short = MINIMUM_UPSCALE_SHORT_SIDE
        val condition = "$UPSCALE_CONDITION " +
            "$long MAIN.w / 1.200 > $short MAIN.h / 1.200 > * + " +
            "$short MAIN.w / 1.200 > $long MAIN.h / 1.200 > * + 0 >"
        return source.replace(UPSCALE_CONDITION + "\n", condition + "\n")
    }

    private fun displaySize(context: Context): Pair<Int, Int> {
        val (width, height) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = context.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
            if (bounds != null) {
                bounds.width() to bounds.height()
            } else {
                context.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
            }
        } else {
            context.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
        }
        return max(width, height) to min(width, height)
    }
}
