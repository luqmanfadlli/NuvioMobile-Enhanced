package com.nuvio.app.features.plugins

object PluginProviderTestNavigator {
    private val openers = mutableListOf<(String?) -> Unit>()

    fun register(open: (String?) -> Unit) {
        openers.remove(open)
        openers.add(open)
    }

    fun unregister(open: (String?) -> Unit) {
        openers.remove(open)
    }

    fun open(scraperId: String? = null) {
        openers.lastOrNull()?.invoke(scraperId)
    }
}
