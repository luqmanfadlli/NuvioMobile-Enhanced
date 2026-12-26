package com.nuvio.app.core.logging

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

private const val DEFAULT_MAX_LOG_LINES = 3_000
private const val MAX_LOG_MESSAGE_CHARS = 2_000

internal expect fun currentInAppLogTimestamp(): String

enum class InAppLogLevel(val label: String) {
    Debug("Debug"),
    Info("Info"),
    Warn("Warn"),
    Error("Error"),
}

data class InAppLogEntry(
    val timestamp: String,
    val level: InAppLogLevel,
    val tag: String,
    val category: String,
    val message: String,
    val line: String,
)

/**
 * In-memory app log buffer shown from Settings -> Advanced -> Debugging.
 *
 * This is intentionally process-local and non-persistent so playback URLs,
 * headers, or account state are not written to disk.
 */
object InAppLogger {
    val maxRetainedEntries: Int = DEFAULT_MAX_LOG_LINES

    private val maxLines = DEFAULT_MAX_LOG_LINES
    private val _entries = MutableStateFlow<List<InAppLogEntry>>(emptyList())
    private val _lines = MutableStateFlow<List<String>>(emptyList())

    val entries: StateFlow<List<InAppLogEntry>> = _entries.asStateFlow()

    /**
     * Backward-compatible text-only view for existing callers.
     */
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    fun debug(tag: String, message: String) = log(InAppLogLevel.Debug, tag, message)
    fun info(tag: String, message: String) = log(InAppLogLevel.Info, tag, message)
    fun warn(tag: String, message: String) = log(InAppLogLevel.Warn, tag, message)
    fun error(tag: String, message: String) = log(InAppLogLevel.Error, tag, message)

    fun log(level: InAppLogLevel, tag: String, message: String) {
        val fullMessage = hideLinkSecrets(message.trim())
        if (fullMessage.isEmpty()) return
        val trimmedMessage = if (fullMessage.length <= MAX_LOG_MESSAGE_CHARS) {
            fullMessage
        } else {
            fullMessage.take(MAX_LOG_MESSAGE_CHARS) + "… (+${fullMessage.length - MAX_LOG_MESSAGE_CHARS} chars)"
        }

        val timestamp = currentInAppLogTimestamp()
        val safeTag = tag.trim().ifEmpty { "App" }
        val line = buildString {
            append(timestamp)
            append(" [")
            append(level.label)
            append("] [")
            append(safeTag)
            append("] ")
            append(trimmedMessage)
        }
        appendEntry(
            InAppLogEntry(
                timestamp = timestamp,
                level = level,
                tag = safeTag,
                category = deriveCategory(safeTag),
                message = trimmedMessage,
                line = line,
            ),
        )
    }

    fun logMpv(platform: String, prefix: String, level: String, message: String) {
        val normalizedLevel = when (level.trim().lowercase()) {
            "fatal", "error" -> InAppLogLevel.Error
            "warn", "warning" -> InAppLogLevel.Warn
            "info", "status" -> InAppLogLevel.Info
            else -> InAppLogLevel.Debug
        }
        val tag = buildString {
            append("MPV")
            val safePlatform = platform.trim()
            if (safePlatform.isNotEmpty()) {
                append('/')
                append(safePlatform)
            }
            val safePrefix = prefix.trim()
            if (safePrefix.isNotEmpty()) {
                append('/')
                append(safePrefix)
            }
        }
        log(normalizedLevel, tag, message)
    }

    fun redactUrl(url: String?, maxLength: Int = 180): String {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return "<empty>"

        val withoutQuery = raw.substringBefore('?').substringBefore('#')
        val schemeSeparator = withoutQuery.indexOf("://")
        val withoutCredentials = if (schemeSeparator >= 0) {
            val prefix = withoutQuery.take(schemeSeparator + 3)
            val rest = withoutQuery.drop(schemeSeparator + 3)
            val slashIndex = rest.indexOf('/')
            val authority = if (slashIndex >= 0) rest.take(slashIndex) else rest
            val path = if (slashIndex >= 0) rest.drop(slashIndex) else ""
            prefix + authority.substringAfter('@') + path
        } else {
            withoutQuery
        }
        // Before the link is cut, so a key can't be left half visible.
        val safe = hideLinkSecrets(withoutCredentials)
        return if (safe.length <= maxLength) safe else safe.take(maxLength) + "…"
    }

    /**
     * Hides keys inside the links of [text]. Many addons keep the user's settings, including debrid API keys, in the
     * path of their link. Host names, file names and torrent hashes stay readable.
     */
    internal fun hideLinkSecrets(text: String): String {
        if ("://" !in text) return text
        return linkPattern.replace(text) { link ->
            linkSecretPatterns.fold(link.value) { value, (pattern, replacement) -> pattern.replace(value, replacement) }
        }
    }

    // Lazy, because something may log while this object is still being created.
    private val linkPattern by lazy { Regex("[A-Za-z][A-Za-z0-9+.-]*://[^\\s\"<>]+") }

    private val linkSecretPatterns: List<Pair<Regex, String>> by lazy {
        val debrid = "torbox|realdebrid|alldebrid|premiumize|debridlink|offcloud|putio|easydebrid"
        listOf(
            // name:password@host
            Regex("(://)[^/\\s@]+@") to "$1[hidden]@",
            // .../torbox=KEY/manifest.json, ...|debridkey=KEY, ?token=KEY
            Regex("(?i)((?:$debrid|[a-z_-]*(?:key|token|password|passkey|secret|auth|signature))=)[^|%/&#\\s]+") to "$1[hidden]",
            // .../resolve/realdebrid/KEY/...
            Regex("(?i)(/resolve/(?:$debrid)/)[^/\\s]+") to "$1[hidden]",
            // Personal addon ids and keys written as a UUID
            Regex("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}") to "[hidden]",
            // Encoded addon settings: one long path part (a torrent hash has 40 characters)
            Regex("/[A-Za-z0-9_-]{48,}(?:%3D|=){0,2}(?=[/?#…]|$)") to "/[hidden]",
        )
    }

    fun headerKeys(headers: Map<String, String>?): String {
        val keys = headers.orEmpty().keys
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .sortedBy { it.lowercase() }
        return keys.joinToString(separator = ",").ifBlank { "none" }
    }

    fun throwableSummary(error: Throwable): String {
        val type = error::class.simpleName ?: "Throwable"
        val message = error.message?.trim().orEmpty()
        return if (message.isBlank()) type else "$type: $message"
    }

    fun dump(): String = entries.value.joinToString(separator = "\n") { it.line }

    fun clear() {
        _entries.value = emptyList()
        syncLines(emptyList())
    }

    private fun appendEntry(entry: InAppLogEntry) {
        _entries.update { current ->
            val updated = if (current.size < maxLines) {
                current + entry
            } else {
                current.drop(current.size - maxLines + 1) + entry
            }
            syncLines(updated)
            updated
        }
    }

    private fun syncLines(entries: List<InAppLogEntry>) {
        _lines.value = entries.map { it.line }
    }

    private fun deriveCategory(tag: String): String {
        val root = tag.substringBefore('/').substringBefore(':').trim()
        val normalized = root.lowercase()
        return when (normalized) {
            "mpv", "exoplayer", "player", "p2p", "pip" -> "Player"
            "streams", "stream", "debrid" -> "Streams"
            "addons", "addon" -> "Addon"
            "plugins", "plugin", "pluginruntime" -> "Plugin"
            "metadata", "tmdb", "mdblist", "trakt" -> "Metadata"
            "network", "http", "datasource", "supabase" -> "Network"
            "app", "application", "deeplink", "sync", "auth", "profile" -> "App"
            else -> root.toTitleCaseOrDefault("Other")
        }
    }

    private fun String.toTitleCaseOrDefault(default: String): String {
        val value = trim()
        if (value.isEmpty()) return default
        return value.take(1).uppercase() + value.drop(1).lowercase()
    }
}

/**
 * Small Swift/Java friendly facade. Swift calls this as InAppLogBridge.shared.*
 * from MPVPlayerBridge.swift.
 */
object InAppLogBridge {
    fun debug(tag: String, message: String) = InAppLogger.debug(tag, message)
    fun info(tag: String, message: String) = InAppLogger.info(tag, message)
    fun warn(tag: String, message: String) = InAppLogger.warn(tag, message)
    fun error(tag: String, message: String) = InAppLogger.error(tag, message)

    fun mpv(platform: String, prefix: String, level: String, message: String) {
        InAppLogger.logMpv(platform = platform, prefix = prefix, level = level, message = message)
    }
}
