package com.nuvio.app.core.storage

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ptr
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.NSDate
import platform.Foundation.NSUserDefaults
import platform.Foundation.distantPast
import platform.Security.SecItemDelete
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.WebKit.WKWebsiteDataStore
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

@OptIn(ExperimentalForeignApi::class)
internal actual object RetiredDiscordLogin {
    private val settingsKeys = listOf("discord_rpc_settings_payload", "discord_rpc_user_payload")

    actual fun clear() {
        val defaults = NSUserDefaults.standardUserDefaults
        val hadSettings = settingsKeys.any { defaults.stringForKey(it) != null }
        val hadToken = deleteToken()
        if (!hadSettings && !hadToken) return
        dispatch_async(dispatch_get_main_queue()) {
            WKWebsiteDataStore.defaultDataStore().removeDataOfTypes(
                dataTypes = WKWebsiteDataStore.allWebsiteDataTypes(),
                modifiedSince = NSDate.distantPast,
                completionHandler = { settingsKeys.forEach(defaults::removeObjectForKey) },
            )
        }
    }

    private fun deleteToken(): Boolean {
        val service = CFStringCreateWithCString(null, "com.nuvio.media.discord", kCFStringEncodingUTF8)
        val account = CFStringCreateWithCString(null, "token", kCFStringEncodingUTF8)
        val query = CFDictionaryCreateMutable(
            null,
            0L,
            kCFTypeDictionaryKeyCallBacks.ptr,
            kCFTypeDictionaryValueCallBacks.ptr,
        )
        try {
            if (service == null || account == null || query == null) return false
            CFDictionarySetValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionarySetValue(query, kSecAttrService, service)
            CFDictionarySetValue(query, kSecAttrAccount, account)
            return SecItemDelete(query) == errSecSuccess
        } finally {
            query?.let { CFRelease(it) }
            account?.let { CFRelease(it) }
            service?.let { CFRelease(it) }
        }
    }
}
