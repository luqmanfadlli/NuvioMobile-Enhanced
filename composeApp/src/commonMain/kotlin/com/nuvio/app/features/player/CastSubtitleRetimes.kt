package com.nuvio.app.features.player

import com.nuvio.app.features.autosync.AutoSyncTimelineRetimeResult
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * The AutoSync timelines applied to the phone's subtitles, by subtitle URL, so the copy sent to a
 * Cast device is retimed the same way. AutoSync reports a delay of 0 after it retimes a subtitle,
 * so without this the TV would keep showing the unsynced original.
 *
 * Every change bumps a generation: it goes into the subtitle's Cast URL, so the receiver loads the
 * new file instead of keeping the one it already has.
 */
internal object CastSubtitleRetimes {
    private class Entry(val timeline: AutoSyncTimelineRetimeResult, val generation: Long)

    private val lock = SynchronizedObject()
    private val entries = HashMap<String, Entry>()
    private var generation = 0L

    fun record(subtitleUrl: String, timeline: AutoSyncTimelineRetimeResult) {
        synchronized(lock) {
            generation += 1
            entries[subtitleUrl] = Entry(timeline, generation)
        }
    }

    /** Any subtitle change drops the timelines, as the player drops its own retimed copies then. */
    fun clear() {
        synchronized(lock) { entries.clear() }
    }

    /** The timeline and its generation, read together; null when [subtitleUrl] plays with its own timing. */
    fun snapshotFor(subtitleUrl: String): Pair<AutoSyncTimelineRetimeResult, Long>? =
        synchronized(lock) { entries[subtitleUrl]?.let { it.timeline to it.generation } }

    /** 0 when [subtitleUrl] plays with its own timing. */
    fun generationFor(subtitleUrl: String): Long =
        synchronized(lock) { entries[subtitleUrl]?.generation ?: 0L }
}
