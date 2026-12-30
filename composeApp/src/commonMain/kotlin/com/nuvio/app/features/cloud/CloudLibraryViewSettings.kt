package com.nuvio.app.features.cloud

import com.nuvio.app.core.storage.AppFileCache
import com.nuvio.app.features.library.LibrarySortOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object CloudLibraryViewSettings {
    private const val Path = "cloud_library/view_mode.txt"
    private const val SortPath = "cloud_library/sort.txt"
    private val _posterMode = MutableStateFlow(true)
    private val _sortOption = MutableStateFlow(LibrarySortOption.ADDED_DESC)
    private var loaded = false

    val posterMode: StateFlow<Boolean>
        get() {
            ensureLoaded()
            return _posterMode.asStateFlow()
        }

    val sortOption: StateFlow<LibrarySortOption>
        get() {
            ensureLoaded()
            return _sortOption.asStateFlow()
        }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        _posterMode.value = runCatching { AppFileCache.read(Path)?.trim() }.getOrNull() != "list"
        val savedSort = runCatching { AppFileCache.read(SortPath)?.trim() }.getOrNull()
        _sortOption.value = LibrarySortOption.entries.firstOrNull { it.name == savedSort } ?: LibrarySortOption.ADDED_DESC
    }

    fun toggle() {
        ensureLoaded()
        val next = !_posterMode.value
        _posterMode.value = next
        runCatching { AppFileCache.write(Path, if (next) "poster" else "list") }
    }

    fun setSortOption(option: LibrarySortOption) {
        ensureLoaded()
        _sortOption.value = option
        runCatching { AppFileCache.write(SortPath, option.name) }
    }
}
