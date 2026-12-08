package com.nuvio.app.core.memory

object AppMemoryDiagnostics {
    private var sink: ((String) -> Unit)? = null

    var isAppReady: Boolean = false
        private set

    fun markAppReady() {
        isAppReady = true
    }

    fun registerSink(write: (String) -> Unit) {
        sink = write
    }

    fun event(name: String, details: String = "") {
        val write = sink ?: return
        runCatching { write(if (details.isBlank()) "event=$name" else "event=$name $details") }
    }
}
