package com.nuvio.app.features.watchprogress

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ContinueWatchingCardDisplay(
    val showTitle: Boolean = true,
    val showStatusBadge: Boolean = true,
)

object ContinueWatchingCardDisplayRepository {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _uiState = MutableStateFlow(ContinueWatchingCardDisplay())
    val uiState: StateFlow<ContinueWatchingCardDisplay> = _uiState.asStateFlow()
    private var hasLoaded = false

    fun ensureLoaded() {
        if (hasLoaded) return
        load()
    }

    fun onProfileChanged() {
        load()
    }

    fun setShowTitle(enabled: Boolean) {
        ensureLoaded()
        update(_uiState.value.copy(showTitle = enabled))
    }

    fun setShowStatusBadge(enabled: Boolean) {
        ensureLoaded()
        update(_uiState.value.copy(showStatusBadge = enabled))
    }

    private fun load() {
        hasLoaded = true
        val payload = ContinueWatchingPreferencesStorage.loadCardDisplayPayload()?.trim().orEmpty()
        _uiState.value = if (payload.isEmpty()) {
            ContinueWatchingCardDisplay()
        } else {
            runCatching { json.decodeFromString(ContinueWatchingCardDisplay.serializer(), payload) }
                .getOrDefault(ContinueWatchingCardDisplay())
        }
    }

    private fun update(value: ContinueWatchingCardDisplay) {
        if (_uiState.value == value) return
        _uiState.value = value
        ContinueWatchingPreferencesStorage.saveCardDisplayPayload(json.encodeToString(ContinueWatchingCardDisplay.serializer(), value))
    }
}
