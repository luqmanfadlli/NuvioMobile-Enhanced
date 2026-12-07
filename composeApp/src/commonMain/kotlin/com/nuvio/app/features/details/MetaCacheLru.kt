package com.nuvio.app.features.details

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

internal class MetaCacheLru<V : Any>(private val maxEntries: Int) {
    private val lock = SynchronizedObject()
    private val entries = LinkedHashMap<String, V>()

    val size: Int
        get() = synchronized(lock) { entries.size }

    operator fun get(key: String): V? = synchronized(lock) {
        val value = entries.remove(key) ?: return@synchronized null
        entries[key] = value
        value
    }

    operator fun set(key: String, value: V) {
        synchronized(lock) {
            entries.remove(key)
            entries[key] = value
            while (entries.size > maxEntries) {
                val eldest = entries.keys.firstOrNull() ?: break
                entries.remove(eldest)
            }
        }
    }

    fun snapshotValues(): List<V> = synchronized(lock) { entries.values.toList() }

    fun clear() {
        synchronized(lock) { entries.clear() }
    }

    fun retainOnly(key: String?) {
        synchronized(lock) {
            val kept = key?.let { entries[it] }
            entries.clear()
            if (key != null && kept != null) entries[key] = kept
        }
    }
}
