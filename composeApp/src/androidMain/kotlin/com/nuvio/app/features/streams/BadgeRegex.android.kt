package com.nuvio.app.features.streams

internal actual fun compileBadgeRegex(pattern: String): BadgeRegex? {
    val regex = kotlinBadgeRegex(pattern) ?: return null
    return BadgeRegex { input ->
        try {
            regex.containsMatchIn(input)
        } catch (_: StackOverflowError) {
            false
        }
    }
}
