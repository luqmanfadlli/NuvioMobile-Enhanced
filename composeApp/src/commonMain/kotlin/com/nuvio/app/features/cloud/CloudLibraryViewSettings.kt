package com.nuvio.app.features.cloud

import com.nuvio.app.core.storage.AppFileCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object CloudLibraryViewSettings {
    private const val Path = "cloud_library/view_mode.txt"
    private val _posterMode = MutableStateFlow(true)
    private var loaded = false

    val posterMode: StateFlow<Boolean>
        get() {
            ensureLoaded()
            return _posterMode.asStateFlow()
        }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        _posterMode.value = runCatching { AppFileCache.read(Path)?.trim() }.getOrNull() != "list"
    }

    fun toggle() {
        ensureLoaded()
        val next = !_posterMode.value
        _posterMode.value = next
        runCatching { AppFileCache.write(Path, if (next) "poster" else "list") }
    }
}
