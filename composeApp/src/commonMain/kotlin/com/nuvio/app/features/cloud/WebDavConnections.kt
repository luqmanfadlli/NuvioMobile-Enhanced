package com.nuvio.app.features.cloud

import com.nuvio.app.features.debrid.DebridProvider
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridServiceCredential
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.random.Random

internal expect object WebDavStorage {
    fun load(): String?
    fun save(payload: String)
}

@Serializable
data class WebDavConnection(
    val id: String,
    val name: String,
    val url: String,
    val username: String = "",
    val password: String = "",
) {
    val providerId: String
        get() = "$WebDavProviderPrefix$id"

    val authorizationHeader: Map<String, String>
        get() = if (username.isBlank() && password.isBlank()) {
            emptyMap()
        } else {
            mapOf("Authorization" to "Basic ${Base64.encode("$username:$password".encodeToByteArray())}")
        }
}

internal const val WebDavProviderPrefix = "webdav-"

internal fun isWebDavProviderId(providerId: String?): Boolean =
    providerId?.startsWith(WebDavProviderPrefix, ignoreCase = true) == true

internal fun normalizeWebDavUrl(raw: String): String? {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isBlank()) return null
    val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
    val scheme = withScheme.substringBefore("://").lowercase()
    if (scheme != "http" && scheme != "https") return null
    val host = withScheme.substringAfter("://").substringBefore('/').substringBefore('?')
    if (host.isBlank() || '@' in host) return null
    return withScheme
}

object WebDavRepository {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(WebDavConnection.serializer())
    private val _connections = MutableStateFlow<List<WebDavConnection>>(emptyList())
    val connections: StateFlow<List<WebDavConnection>> = _connections.asStateFlow()

    fun reload(): List<WebDavConnection> {
        val loaded = WebDavStorage.load()
            ?.let { raw -> runCatching { json.decodeFromString(serializer, raw) }.getOrNull() }
            .orEmpty()
        _connections.value = loaded
        return loaded
    }

    fun connection(providerId: String): WebDavConnection? =
        reload().firstOrNull { it.providerId.equals(providerId, ignoreCase = true) }

    internal fun credentials(): List<DebridServiceCredential> =
        reload().map { connection ->
            DebridServiceCredential(
                provider = DebridProvider(
                    id = connection.providerId,
                    displayName = connection.name,
                    shortName = connection.name,
                    visibleInUi = false,
                    capabilities = setOf(DebridProviderCapability.CloudLibrary),
                ),
                apiKey = "${connection.url}|${connection.username}|${connection.password.hashCode()}",
            )
        }

    fun newId(): String = Random.nextLong().toULong().toString(36)

    fun save(connection: WebDavConnection) {
        val current = reload()
        val updated = if (current.any { it.id == connection.id }) {
            current.map { if (it.id == connection.id) connection else it }
        } else {
            current + connection
        }
        persist(updated)
    }

    fun remove(id: String) {
        persist(reload().filterNot { it.id == id })
    }

    private fun persist(connections: List<WebDavConnection>) {
        WebDavStorage.save(json.encodeToString(serializer, connections))
        _connections.value = connections
        CloudLibraryRepository.refresh()
    }

    suspend fun test(connection: WebDavConnection): Result<Int> =
        runCatching { WebDavClient.list(connection, connection.url).size }
}
