package com.nuvio.app.core.memory

object AppMemoryDiagnostics {
    private var sink: ((String) -> Unit)? = null

    fun registerSink(write: (String) -> Unit) {
        sink = write
    }

    fun event(name: String, details: String = "") {
        val write = sink ?: return
        runCatching { write(if (details.isBlank()) "event=$name" else "event=$name $details") }
    }
}
