package com.nuvio.app.features.player

import android.graphics.Paint
import android.graphics.Typeface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import com.nuvio.app.core.ui.readPickedFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal actual object SubtitleFontStorage {
    actual fun defaultFamily(): FontFamily = FontFamily.SansSerif

    private fun file(name: String): File {
        require(name == "fonts.json" || name == "app-font" || name == "app-font.json" || name.matches(Regex("custom-[a-f0-9-]{36}")))
        val context = requireNotNull(PlayerSettingsStorage.applicationContext())
        return File(context.filesDir, "subtitle-fonts").resolve(name)
    }

    actual fun read(name: String): ByteArray? = file(name).takeIf {
        it.isFile && it.length() <= MaxSubtitleFontBytes
    }?.readBytes()

    actual fun write(name: String, bytes: ByteArray) {
        val target = file(name)
        target.parentFile?.mkdirs()
        val temporary = File(target.path + ".tmp")
        temporary.writeBytes(bytes)
        check(temporary.renameTo(target))
    }

    actual fun remove(name: String) { file(name).delete() }

    actual fun fontFamily(id: String): FontFamily? = file(id).takeIf { it.isFile }?.let {
        FontFamily(Typeface.createFromFile(it))
    }

    actual fun lineHeightEm(id: String): Float? = when (id) {
        "serif" -> paintLineHeightEm(Typeface.SERIF)
        "mono" -> paintLineHeightEm(Typeface.MONOSPACE)
        "default", "sans" -> paintLineHeightEm(Typeface.DEFAULT)
        else -> read(id)?.let(::subtitleFontLineHeightEm) ?: paintLineHeightEm(Typeface.DEFAULT)
    }

    private fun paintLineHeightEm(typeface: Typeface): Float {
        val metrics = Paint().apply {
            this.typeface = typeface
            textSize = 100f
        }.fontMetrics
        return (metrics.bottom - metrics.top) / 100f
    }
}

@Composable
internal actual fun rememberSubtitleFontImporter(onResult: (Result<SubtitleFont>) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestResult = rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val picked = readPickedFont(context, uri)
                    SubtitleFonts.import(picked.name, picked.bytes)
                }
            }
            latestResult.value(result)
        }
    }
    return { launcher.launch(arrayOf("*/*")) }
}
