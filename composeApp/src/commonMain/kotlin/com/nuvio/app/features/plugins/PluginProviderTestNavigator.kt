package com.nuvio.app.features.plugins

object PluginProviderTestNavigator {
    private var opener: ((String?) -> Unit)? = null

    fun register(open: (String?) -> Unit) {
        opener = open
    }

    fun unregister(open: (String?) -> Unit) {
        if (opener === open) opener = null
    }

    fun open(scraperId: String? = null) {
        opener?.invoke(scraperId)
    }
}
