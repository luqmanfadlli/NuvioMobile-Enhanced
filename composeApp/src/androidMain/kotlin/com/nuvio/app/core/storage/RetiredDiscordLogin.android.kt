package com.nuvio.app.core.storage

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebStorage
import java.security.KeyStore

internal actual object RetiredDiscordLogin {
    private const val PreferencesName = "nuvio_discord_rpc"
    private const val KeyAlias = "com.nuvio.media.discord.token.v1"

    private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    actual fun clear() {
        val context = appContext ?: return
        val preferences = context.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
        if (preferences.all.isEmpty()) return
        Handler(Looper.getMainLooper()).post {
            val webDataCleared = runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
            }.isSuccess
            val keyCleared = runCatching {
                val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                if (keyStore.containsAlias(KeyAlias)) keyStore.deleteEntry(KeyAlias)
            }.isSuccess
            preferences.edit().remove("token").commit()
            if (webDataCleared && keyCleared) context.deleteSharedPreferences(PreferencesName)
        }
    }
}
