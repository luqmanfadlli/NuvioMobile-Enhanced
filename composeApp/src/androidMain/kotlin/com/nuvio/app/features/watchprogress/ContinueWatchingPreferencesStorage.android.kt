package com.nuvio.app.features.watchprogress

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

actual object ContinueWatchingPreferencesStorage {
    private const val preferencesName = "nuvio_continue_watching_preferences"
    private const val payloadKey = "continue_watching_preferences_payload"
    private const val cardDisplayKey = "continue_watching_card_display_payload"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadPayload(): String? =
        preferences?.getString(ProfileScopedKey.of(payloadKey), null)

    actual fun savePayload(payload: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(payloadKey), payload)
            ?.apply()
    }

    actual fun loadCardDisplayPayload(): String? =
        preferences?.getString(ProfileScopedKey.of(cardDisplayKey), null)

    actual fun saveCardDisplayPayload(payload: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(cardDisplayKey), payload)
            ?.apply()
    }
}
