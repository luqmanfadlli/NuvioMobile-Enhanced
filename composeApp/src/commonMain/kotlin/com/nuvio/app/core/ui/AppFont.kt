package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import com.nuvio.app.features.player.MaxSubtitleFontBytes
import com.nuvio.app.features.player.SubtitleFontStorage
import com.nuvio.app.features.player.isSupportedSubtitleFont
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Custom interface font chosen by the user. `null` means the built-in app font is used. */
internal val LocalCustomAppFontFamily = compositionLocalOf<FontFamily?> { null }

internal const val MaxAppFontBytes = MaxSubtitleFontBytes // 10 MB

internal class PickedFontFile(val name: String, val bytes: ByteArray)

@Serializable
private data class AppFontMeta(val name: String)

/**
 * Stores a single user-imported font that replaces the interface font of the whole app.
 * The font file and its display name live next to the subtitle fonts but are tracked separately,
 * so they never show up in the subtitle font list.
 */
internal object AppFont {
    private const val FileId = "app-font"
    private const val MetaId = "app-font.json"

    private val revisionState = MutableStateFlow(0)

    /** Increases every time the font is added or removed so the theme can reload it. */
    val revision: StateFlow<Int> = revisionState

    fun installedName(): String? = runCatching {
        if (SubtitleFontStorage.read(FileId) == null) return null
        val meta = SubtitleFontStorage.read(MetaId)?.decodeToString()?.let { Json.decodeFromString<AppFontMeta>(it) }
        meta?.name?.takeIf { it.isNotBlank() } ?: "Custom"
    }.getOrNull()

    fun loadFamily(): FontFamily? = runCatching {
        if (SubtitleFontStorage.read(FileId) == null) null else SubtitleFontStorage.fontFamily(FileId)
    }.getOrNull()

    /** Validates (extension, 10 MB limit, font header) and installs the font. Throws if the file is not usable. */
    fun install(fileName: String, bytes: ByteArray) {
        require(isSupportedSubtitleFont(fileName, bytes)) { "Unsupported font file" }
        val previousFont = SubtitleFontStorage.read(FileId)
        val previousMeta = SubtitleFontStorage.read(MetaId)
        try {
            SubtitleFontStorage.write(FileId, bytes)
            requireNotNull(SubtitleFontStorage.fontFamily(FileId)) { "Font could not be loaded" }
            val meta = AppFontMeta(fileName.substringBeforeLast('.').take(80))
            SubtitleFontStorage.write(MetaId, Json.encodeToString(meta).encodeToByteArray())
        } catch (error: Throwable) {
            restore(FileId, previousFont)
            restore(MetaId, previousMeta)
            throw error
        }
        revisionState.value += 1
    }

    /** Goes back to the original app font. */
    fun remove() {
        SubtitleFontStorage.remove(FileId)
        SubtitleFontStorage.remove(MetaId)
        revisionState.value += 1
    }

    private fun restore(name: String, bytes: ByteArray?) {
        runCatching {
            if (bytes == null) SubtitleFontStorage.remove(name) else SubtitleFontStorage.write(name, bytes)
        }
    }
}

/** Opens the system file picker and returns the chosen file's name and bytes (max 10 MB). */
@Composable
internal expect fun rememberAppFontFilePicker(onResult: (Result<PickedFontFile>) -> Unit): () -> Unit
