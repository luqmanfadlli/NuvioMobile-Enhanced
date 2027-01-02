package com.nuvio.app.features.player

import platform.Foundation.NSURL

internal actual fun readLocalSubtitleBytes(url: String): ByteArray? =
    NSURL.URLWithString(url)?.path?.let(::readFontFile)
