package com.nuvio.app.features.plugins

import platform.Foundation.NSUserDefaults

internal actual object PluginScrapingStorage {
    private const val concurrencyKey = "plugin_scraper_concurrency"

    actual fun loadConcurrency(): Int? {
        val defaults = NSUserDefaults.standardUserDefaults
        if (defaults.objectForKey(concurrencyKey) == null) return null
        return defaults.integerForKey(concurrencyKey).toInt()
    }

    actual fun saveConcurrency(value: Int) {
        NSUserDefaults.standardUserDefaults.setInteger(value.toLong(), forKey = concurrencyKey)
    }
}
