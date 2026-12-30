package com.nuvio.app.features.player.seekpreview

/** The full seek-bar picture sets are iPhone-only; Android keeps working as before. */
internal actual object SeekPreviewDisk {
    actual val supported: Boolean = false
    actual fun write(setId: String, name: String, bytes: ByteArray): Boolean = false
    actual fun read(setId: String, name: String): ByteArray? = null
    actual fun list(setId: String): List<String> = emptyList()
    actual fun listSets(): List<String> = emptyList()
    actual fun delete(setId: String) = Unit
    actual fun sizeBytes(setId: String): Long = 0L
}
