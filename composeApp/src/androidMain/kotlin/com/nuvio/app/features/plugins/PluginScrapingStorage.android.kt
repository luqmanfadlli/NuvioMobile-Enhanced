package com.nuvio.app.features.plugins

import android.content.Context
import android.content.SharedPreferences

internal actual object PluginScrapingStorage {
    private const val preferencesName = "nuvio_plugin_scraping"
    private const val concurrencyKey = "plugin_scraper_concurrency"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadConcurrency(): Int? {
        val prefs = preferences ?: return null
        if (!prefs.contains(concurrencyKey)) return null
        return prefs.getInt(concurrencyKey, PluginScrapingSettings.DEFAULT_CONCURRENCY)
    }

    actual fun saveConcurrency(value: Int) {
        preferences?.edit()?.putInt(concurrencyKey, value)?.apply()
    }
}
