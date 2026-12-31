package com.nuvio.app.features.plugins

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal expect object PluginScrapingStorage {
    fun loadConcurrency(): Int?
    fun saveConcurrency(value: Int)
    fun loadPluginsFirst(): Boolean?
    fun savePluginsFirst(enabled: Boolean)
}

object PluginScrapingSettings {
    const val UNLIMITED = 0
    const val DEFAULT_CONCURRENCY = 3
    val concurrencyOptions: List<Int> = listOf(1, 2, 3, 5, 10, UNLIMITED)

    private val _concurrency = MutableStateFlow(DEFAULT_CONCURRENCY)
    private val _pluginsFirst = MutableStateFlow(false)
    private var loaded = false

    val concurrencyState: StateFlow<Int>
        get() {
            ensureLoaded()
            return _concurrency.asStateFlow()
        }

    val pluginsFirstState: StateFlow<Boolean>
        get() {
            ensureLoaded()
            return _pluginsFirst.asStateFlow()
        }

    fun concurrency(): Int {
        ensureLoaded()
        return _concurrency.value
    }

    fun setConcurrency(value: Int) {
        ensureLoaded()
        val sanitized = value.coerceAtLeast(UNLIMITED)
        _concurrency.value = sanitized
        PluginScrapingStorage.saveConcurrency(sanitized)
    }

    fun pluginsFirst(): Boolean {
        ensureLoaded()
        return _pluginsFirst.value
    }

    fun setPluginsFirst(enabled: Boolean) {
        ensureLoaded()
        _pluginsFirst.value = enabled
        PluginScrapingStorage.savePluginsFirst(enabled)
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        PluginScrapingStorage.loadConcurrency()
            ?.takeIf { it >= UNLIMITED }
            ?.let { _concurrency.value = it }
        PluginScrapingStorage.loadPluginsFirst()?.let { _pluginsFirst.value = it }
    }
}

internal class PluginScraperSlots(limit: Int) {
    private val semaphore = if (limit > PluginScrapingSettings.UNLIMITED) Semaphore(limit) else null

    suspend fun <T> withSlot(block: suspend () -> T): T {
        val permits = semaphore ?: return block()
        return permits.withPermit { block() }
    }
}
