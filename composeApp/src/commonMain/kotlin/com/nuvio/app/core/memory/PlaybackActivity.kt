package com.nuvio.app.core.memory

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

object PlaybackActivity {
    private val activePlayers = MutableStateFlow(0)

    val isActive: Boolean
        get() = activePlayers.value > 0

    fun enter() {
        activePlayers.update { it + 1 }
    }

    fun exit() {
        activePlayers.update { (it - 1).coerceAtLeast(0) }
    }

    suspend fun awaitIdle() {
        if (activePlayers.value == 0) return
        activePlayers.first { it == 0 }
    }
}
