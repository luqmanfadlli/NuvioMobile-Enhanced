package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import com.nuvio.app.features.player.MaxSubtitleFontBytes
import com.nuvio.app.features.player.SubtitleFontStorage
import com.nuvio.app.features.player.subtitleFontName
import com.nuvio.app.features.player.subtitleFontProblem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal val LocalCustomAppFontFamily = compositionLocalOf<FontFamily?> { null }

internal const val MaxAppFontBytes = MaxSubtitleFontBytes

internal class PickedFontFile(val name: String, val bytes: ByteArray)

@Serializable
private data class AppFontMeta(val name: String)

internal object AppFont {
    private const val FileId = "app-font"
    private const val MetaId = "app-font.json"

    private val revisionState = MutableStateFlow(0)

    val revision: StateFlow<Int> = revisionState

    fun installedName(): String? = runCatching {
        if (SubtitleFontStorage.read(FileId) == null) return null
        val meta = SubtitleFontStorage.read(MetaId)?.decodeToString()?.let { Json.decodeFromString<AppFontMeta>(it) }
        meta?.name?.takeIf { it.isNotBlank() } ?: "Custom"
    }.getOrNull()

    fun loadFamily(): FontFamily? = runCatching {
        if (SubtitleFontStorage.read(FileId) == null) null else SubtitleFontStorage.fontFamily(FileId)
    }.getOrNull()

    fun install(fileName: String, bytes: ByteArray) {
        subtitleFontProblem(bytes)?.let { throw IllegalArgumentException(it) }
        val previousFont = SubtitleFontStorage.read(FileId)
        val previousMeta = SubtitleFontStorage.read(MetaId)
        try {
            SubtitleFontStorage.write(FileId, bytes)
            requireNotNull(SubtitleFontStorage.fontFamily(FileId)) { "Font could not be loaded" }
            val meta = AppFontMeta(subtitleFontName(fileName))
            SubtitleFontStorage.write(MetaId, Json.encodeToString(meta).encodeToByteArray())
        } catch (error: Throwable) {
            restore(FileId, previousFont)
            restore(MetaId, previousMeta)
            throw error
        }
        revisionState.value += 1
    }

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

@Composable
internal expect fun rememberAppFontFilePicker(onResult: (Result<PickedFontFile>) -> Unit): () -> Unit
