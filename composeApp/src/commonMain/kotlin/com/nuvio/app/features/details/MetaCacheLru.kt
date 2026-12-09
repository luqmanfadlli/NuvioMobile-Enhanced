package com.nuvio.app.features.details

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

internal class MetaCacheLru<V : Any>(
    private val maxEntries: Int,
    private val maxWeight: Int = Int.MAX_VALUE,
    private val weigh: (V) -> Int = { 1 },
) {
    private val lock = SynchronizedObject()
    private val entries = LinkedHashMap<String, V>()
    private var totalWeight = 0

    val size: Int
        get() = synchronized(lock) { entries.size }

    operator fun get(key: String): V? = synchronized(lock) {
        val value = entries.remove(key) ?: return@synchronized null
        entries[key] = value
        value
    }

    operator fun set(key: String, value: V) {
        synchronized(lock) {
            entries.remove(key)?.let { totalWeight -= weigh(it) }
            entries[key] = value
            totalWeight += weigh(value)
            while (entries.size > 1 && (entries.size > maxEntries || totalWeight > maxWeight)) {
                val eldest = entries.keys.firstOrNull() ?: break
                entries.remove(eldest)?.let { totalWeight -= weigh(it) }
            }
        }
    }

    fun snapshotValues(): List<V> = synchronized(lock) { entries.values.toList() }

    fun clear() {
        synchronized(lock) {
            entries.clear()
            totalWeight = 0
        }
    }

    fun retainOnly(key: String?) {
        synchronized(lock) {
            val kept = key?.let { entries[it] }
            entries.clear()
            totalWeight = 0
            if (key != null && kept != null) {
                entries[key] = kept
                totalWeight = weigh(kept)
            }
        }
    }
}
