package com.nuvio.app.features.player

import android.net.Uri
import java.io.File

private const val MAX_LOCAL_SUBTITLE_BYTES = 10L * 1024L * 1024L

internal actual fun readLocalSubtitleBytes(url: String): ByteArray? =
    Uri.parse(url).path?.let(::File)?.takeIf { it.isFile && it.length() <= MAX_LOCAL_SUBTITLE_BYTES }?.readBytes()
