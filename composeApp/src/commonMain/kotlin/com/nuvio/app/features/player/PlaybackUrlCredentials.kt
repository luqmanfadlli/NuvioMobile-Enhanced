package com.nuvio.app.features.player

import kotlin.io.encoding.Base64

internal data class PlaybackUrlWithCredentials(
    val url: String,
    val headers: Map<String, String>,
)

internal fun moveUrlCredentialsToHeader(
    url: String,
    headers: Map<String, String>,
): PlaybackUrlWithCredentials {
    val schemeEnd = url.indexOf("://")
    if (schemeEnd <= 0) return PlaybackUrlWithCredentials(url, headers)
    val scheme = url.substring(0, schemeEnd).lowercase()
    if (scheme != "http" && scheme != "https") return PlaybackUrlWithCredentials(url, headers)
    val authorityStart = schemeEnd + 3
    val authorityEnd = url.indexOfAny(charArrayOf('/', '?', '#'), authorityStart).let { if (it < 0) url.length else it }
    val authority = url.substring(authorityStart, authorityEnd)
    val at = authority.lastIndexOf('@')
    if (at < 0) return PlaybackUrlWithCredentials(url, headers)
    val userInfo = authority.substring(0, at)
    val strippedUrl = url.substring(0, authorityStart) + authority.substring(at + 1) + url.substring(authorityEnd)
    if (headers.keys.any { it.equals("Authorization", ignoreCase = true) }) {
        return PlaybackUrlWithCredentials(strippedUrl, headers)
    }
    val user = percentDecode(userInfo.substringBefore(':'))
    val password = percentDecode(userInfo.substringAfter(':', ""))
    val token = Base64.encode("$user:$password".encodeToByteArray())
    return PlaybackUrlWithCredentials(strippedUrl, headers + ("Authorization" to "Basic $token"))
}

private fun percentDecode(value: String): String {
    if ('%' !in value) return value
    val bytes = ArrayList<Byte>(value.length)
    var i = 0
    while (i < value.length) {
        val c = value[i]
        if (c == '%' && i + 2 < value.length) {
            val hex = value.substring(i + 1, i + 3).toIntOrNull(16)
            if (hex != null) {
                bytes.add(hex.toByte())
                i += 3
                continue
            }
        }
        c.toString().encodeToByteArray().forEach(bytes::add)
        i++
    }
    return bytes.toByteArray().decodeToString()
}
