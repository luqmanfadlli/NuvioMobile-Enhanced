package com.nuvio.app.features.player.seekpreview

/**
 * Where the seek-bar pictures are kept on the phone: one folder per set (one video file of
 * one movie or episode), one JPEG per 10 seconds plus a small "meta.txt". iPhone only (Android
 * keeps nothing, so it works as before).
 */
internal expect object SeekPreviewDisk {
    /** Whether whole-movie picture sets are made on this platform. */
    val supported: Boolean
    fun write(setId: String, name: String, bytes: ByteArray): Boolean
    fun read(setId: String, name: String): ByteArray?
    fun list(setId: String): List<String>
    fun listSets(): List<String>
    fun delete(setId: String)
    fun sizeBytes(setId: String): Long
}
