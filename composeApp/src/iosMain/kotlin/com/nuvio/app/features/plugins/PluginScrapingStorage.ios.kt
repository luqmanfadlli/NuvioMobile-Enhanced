package com.nuvio.app.features.plugins

import platform.Foundation.NSUserDefaults

internal actual object PluginScrapingStorage {
    private const val concurrencyKey = "plugin_scraper_concurrency"
    private const val pluginsFirstKey = "plugin_sources_first"

    actual fun loadConcurrency(): Int? {
        val defaults = NSUserDefaults.standardUserDefaults
        if (defaults.objectForKey(concurrencyKey) == null) return null
        return defaults.integerForKey(concurrencyKey).toInt()
    }

    actual fun saveConcurrency(value: Int) {
        NSUserDefaults.standardUserDefaults.setInteger(value.toLong(), forKey = concurrencyKey)
    }

    actual fun loadPluginsFirst(): Boolean? {
        val defaults = NSUserDefaults.standardUserDefaults
        if (defaults.objectForKey(pluginsFirstKey) == null) return null
        return defaults.boolForKey(pluginsFirstKey)
    }

    actual fun savePluginsFirst(enabled: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(enabled, forKey = pluginsFirstKey)
    }
}
