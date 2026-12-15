package com.nuvio.app.features.player.seekpreview

import androidx.compose.ui.graphics.ImageBitmap

internal interface SeekPreviewFrameSource {
    fun frameAt(positionMs: Long, maxWidthPx: Int): ImageBitmap?

    /** The frame as JPEG bytes (for saving), or null where the platform can't. Throws on errors. */
    fun frameJpeg(positionMs: Long, maxWidthPx: Int): ByteArray? = null

    /** What the video is (size, codec, HDR) for the debug log. */
    fun describe(): String? = null

    /** Timings of the last picture, for the debug log (null where not measured). */
    fun lastTimings(): String? = null

    fun cancel() = Unit

    fun close()
}

internal expect fun openSeekPreviewFrameSource(
    url: String,
    headers: Map<String, String>,
): SeekPreviewFrameSource?

internal interface SeekPreviewFeed {
    fun want(positionMs: Long, showingMs: Long?)

    fun prepare()

    fun close()
}

internal expect fun openSeekPreviewFeed(
    url: String,
    headers: Map<String, String>,
    onThumbnail: (positionMs: Long, bitmap: ImageBitmap?, error: String?) -> Unit,
): SeekPreviewFeed?
