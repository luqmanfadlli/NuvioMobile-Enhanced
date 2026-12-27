package com.nuvio.app.core.logging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class InAppLoggerSecretsTest {
    private val key = "MADEUPKEY1234"
    private val uuid = "01234567-89ab-cdef-0123-456789abcdef"
    private val hash = "0123456789abcdef0123456789abcdef01234567"

    private fun assertHidden(url: String, secret: String) {
        assertFalse(secret in InAppLogger.redactUrl(url), "redactUrl($url)")
        assertFalse(secret in InAppLogger.hideLinkSecrets("GET $url failed"), "hideLinkSecrets($url)")
    }

    @Test
    fun keysInsideTheLinkAreHidden() {
        assertHidden("https://addon.example/sort=quality|torbox=$key/manifest.json", key)
        assertHidden("https://addon.example/sort=quality%7Crealdebrid=$key/manifest.json", key)
        assertHidden("https://addon.example/sort=quality|debridkey=$key/manifest.json", key)
        assertHidden("https://addon.example/resolve/realdebrid/$key/$hash/file.mkv", key)
        assertHidden("https://addon.example/stremio/$uuid/manifest.json", uuid)
        assertHidden("https://addon.example/${"aB3_".repeat(20)}/manifest.json", "aB3_aB3_")
        assertHidden("https://addon.example/file.mkv?token=$key", key)
        assertHidden("https://name:$key@addon.example/file.mkv", key)
    }

    @Test
    fun aKeyIsHiddenBeforeALongLinkIsCut() {
        val url = "https://addon.example/${"a/".repeat(75)}$uuid/manifest.json"
        assertFalse("01234567" in InAppLogger.redactUrl(url))
    }

    @Test
    fun theRestStaysReadable() {
        val url = "https://addon.example/stream/movie/tt0133093/$hash/The.Matrix.1999.1080p.mkv"
        assertEquals(url, InAppLogger.redactUrl(url))
        val line = "restored key=home_hero token=3 in 12 ms"
        assertEquals(line, InAppLogger.hideLinkSecrets(line))
    }
}
