package com.nuvio.app.features.cloud

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object WebDavStorage {
    private const val preferencesName = "nuvio_webdav"
    private const val connectionsKey = "webdav_connections"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun load(): String? = preferences?.getString(ProfileScopedKey.of(connectionsKey), null)

    actual fun save(payload: String) {
        preferences?.edit()?.putString(ProfileScopedKey.of(connectionsKey), payload)?.apply()
    }
}
