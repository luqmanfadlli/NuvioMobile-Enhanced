package com.nuvio.app.features.cloud

import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.DebridServiceCredential
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.supports
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.cloud_library_playback_disabled
import nuvio.composeapp.generated.resources.cloud_library_provider_unavailable
import org.jetbrains.compose.resources.getString

internal class CloudLibraryStore(
    private val credentialsProvider: suspend () -> List<DebridServiceCredential>,
    private val providerApis: List<CloudLibraryProviderApi>,
) {
    suspend fun refresh(
        reusableItems: (providerId: String) -> List<CloudLibraryItem>? = { null },
    ): CloudLibraryUiState {
        val credentials = credentialsProvider()
            .filter { credential -> credential.provider.supports(DebridProviderCapability.CloudLibrary) }

        val providerStates = credentials.map { credential ->
            reusableItems(credential.provider.id)?.let { items ->
                return@map CloudLibraryProviderState(provider = credential.provider, items = items)
            }
            val api = providerApis.firstOrNull { it.handles(credential.provider.id) }
            if (api == null) {
                return@map CloudLibraryProviderState(
                    provider = credential.provider,
                    errorMessage = getString(
                        Res.string.cloud_library_provider_unavailable,
                        credential.provider.displayName,
                    ),
                )
            }

            api.listItems(credential)
                .fold(
                    onSuccess = { items ->
                        CloudLibraryProviderState(
                            provider = credential.provider,
                            items = items,
                        )
                    },
                    onFailure = { error ->
                        CloudLibraryProviderState(
                            provider = credential.provider,
                            errorMessage = error.message,
                        )
                    },
                )
        }

        return CloudLibraryUiState(
            isLoaded = true,
            isRefreshing = false,
            providers = providerStates,
        )
    }

    suspend fun resolvePlayback(
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult {
        if (!file.playable) return CloudLibraryPlaybackResult.NotPlayable
        val credential = credentialsProvider()
            .firstOrNull { credential -> credential.provider.id == item.providerId }
            ?: return CloudLibraryPlaybackResult.MissingCredentials
        val api = providerApis.firstOrNull { it.handles(item.providerId) }
            ?: return CloudLibraryPlaybackResult.Failed()
        file.playbackUrl?.takeIf { it.isNotBlank() }?.let { url ->
            return CloudLibraryPlaybackResult.Success(
                url = url,
                filename = file.name.takeIf { it.isNotBlank() },
                videoSizeBytes = file.sizeBytes,
            )
        }
        return api.resolvePlayback(
            apiKey = credential.apiKey,
            item = item,
            file = file,
        )
    }
}

private const val WebDavCacheMaxAgeMs = 12L * 60L * 60L * 1000L

object CloudLibraryRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store = CloudLibraryStore(
        credentialsProvider = {
            DebridSettingsRepository.ensureLoaded()
            DebridProviders.configuredServices(DebridSettingsRepository.snapshot()) + WebDavRepository.credentials()
        },
        providerApis = CloudLibraryProviderApis.all(),
    )
    private val _uiState = MutableStateFlow(CloudLibraryUiState())
    private var loadedConnectionKeys: List<CloudConnectionKey> = emptyList()
    private var restoredConnectionKeys: List<CloudConnectionKey> = emptyList()
    private var providerSavedAt: Map<String, Long> = emptyMap()
    private val profileLock = SynchronizedObject()
    private var profileId: Int? = null
    private var profileGeneration = 0L
    val uiState = _uiState.asStateFlow()

    fun onProfileChanged(profileId: Int) = synchronized(profileLock) {
        if (this.profileId != profileId) resetProfile(profileId)
    }

    fun clearLocalState() = synchronized(profileLock) {
        resetProfile(null)
    }

    private fun resetProfile(profileId: Int?) {
        profileGeneration++
        this.profileId = profileId
        loadedConnectionKeys = emptyList()
        restoredConnectionKeys = emptyList()
        providerSavedAt = emptyMap()
        _uiState.value = CloudLibraryUiState()
    }

    fun ensureLoaded() {
        DebridSettingsRepository.ensureLoaded()
        if (!DebridSettingsRepository.snapshot().cloudLibraryEnabled) {
            loadedConnectionKeys = emptyList()
            _uiState.value = CloudLibraryUiState(isLoaded = true, isEnabled = false)
            return
        }
        val current = _uiState.value
        if (current.isRefreshing) return
        val connectedKeys = connectedCloudConnectionKeys()
        if (!current.isLoaded || connectedKeys != loadedConnectionKeys) {
            refreshInternal(cachedKeys = connectedKeys)
        }
    }

    fun refresh() {
        refreshInternal(cachedKeys = null)
    }

    private fun refreshInternal(cachedKeys: List<CloudConnectionKey>?) {
        DebridSettingsRepository.ensureLoaded()
        if (!DebridSettingsRepository.snapshot().cloudLibraryEnabled) {
            loadedConnectionKeys = emptyList()
            _uiState.value = CloudLibraryUiState(isLoaded = true, isEnabled = false)
            return
        }
        val generation = beginRefresh()
        scope.launch { refreshForCurrentProfile(generation, cachedKeys) }
    }

    private fun beginRefresh(): Long = synchronized(profileLock) {
        _uiState.update { current ->
            current.copy(
                isEnabled = true,
                isRefreshing = true,
                providers = current.providers.map { it.copy(isLoading = true, errorMessage = null) },
            )
        }
        profileGeneration
    }

    private suspend fun refreshForCurrentProfile(
        generation: Long,
        cachedKeys: List<CloudConnectionKey>? = null,
    ): CloudLibraryUiState {
        if (cachedKeys != null) restoreCachedState(cachedKeys, generation)
        val (previous, savedAt) = synchronized(profileLock) {
            if (generation == profileGeneration) _uiState.value to providerSavedAt else null
        } ?: return CloudLibraryUiState()
        val now = Clock.System.now().toEpochMilliseconds()
        val reused = mutableSetOf<String>()
        val refreshed = store.refresh { providerId ->
            if (cachedKeys == null || !isWebDavProviderId(providerId)) return@refresh null
            val savedAtMs = savedAt[providerId] ?: return@refresh null
            if (now - savedAtMs !in 0 until WebDavCacheMaxAgeMs) return@refresh null
            previous.providers.firstOrNull { it.providerId == providerId && it.errorMessage == null }
                ?.items
                ?.also { reused += providerId }
        }.keepingItemsOnFailure(previous)
        return synchronized(profileLock) {
            if (generation != profileGeneration) return@synchronized CloudLibraryUiState()
            loadedConnectionKeys = connectedCloudConnectionKeys()
            _uiState.value = refreshed
            saveCache(refreshed, now, reused)
            refreshed
        }
    }

    suspend fun findPlaybackTargetForProgress(
        contentId: String,
        videoId: String,
    ): CloudLibraryPlaybackTarget? =
        when (val result = findPlaybackTargetForProgressResult(contentId = contentId, videoId = videoId)) {
            is CloudLibraryPlaybackTargetLookupResult.Found -> result.target
            CloudLibraryPlaybackTargetLookupResult.Disabled,
            is CloudLibraryPlaybackTargetLookupResult.NotConnected,
            CloudLibraryPlaybackTargetLookupResult.NotFound,
            -> null
        }

    suspend fun findPlaybackTargetForProgressResult(
        contentId: String,
        videoId: String,
    ): CloudLibraryPlaybackTargetLookupResult {
        DebridSettingsRepository.ensureLoaded()
        if (!DebridSettingsRepository.snapshot().cloudLibraryEnabled) {
            loadedConnectionKeys = emptyList()
            _uiState.value = CloudLibraryUiState(isLoaded = true, isEnabled = false)
            return CloudLibraryPlaybackTargetLookupResult.Disabled
        }

        val providerId = cloudLibraryProviderId(contentId)
            .ifBlank { cloudLibraryProviderId(videoId) }
        val connectedCredentials = connectedCloudCredentials()
        if (connectedCredentials.isEmpty()) {
            return CloudLibraryPlaybackTargetLookupResult.NotConnected(
                providerName = providerId.takeIf { it.isNotBlank() }?.let(DebridProviders::displayName),
            )
        }
        if (
            providerId.isNotBlank() &&
            connectedCredentials.none { credential -> credential.provider.id.equals(providerId, ignoreCase = true) }
        ) {
            return CloudLibraryPlaybackTargetLookupResult.NotConnected(
                providerName = DebridProviders.displayName(providerId),
            )
        }

        val connectedKeys = connectedCloudConnectionKeys()
        if (connectedKeys != loadedConnectionKeys && connectedKeys != restoredConnectionKeys) {
            restoreCachedState(connectedKeys, synchronized(profileLock) { profileGeneration })
        }

        _uiState.value.findPlaybackTargetForProgress(
            contentId = contentId,
            videoId = videoId,
        )?.let { target -> return CloudLibraryPlaybackTargetLookupResult.Found(target) }

        val refreshed = refreshForCurrentProfile(beginRefresh())
        val refreshedTarget = refreshed.findPlaybackTargetForProgress(
            contentId = contentId,
            videoId = videoId,
        )
        return if (refreshedTarget != null) {
            CloudLibraryPlaybackTargetLookupResult.Found(refreshedTarget)
        } else {
            CloudLibraryPlaybackTargetLookupResult.NotFound
        }
    }

    suspend fun resolvePlayback(
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult {
        DebridSettingsRepository.ensureLoaded()
        if (!DebridSettingsRepository.snapshot().cloudLibraryEnabled) {
            return CloudLibraryPlaybackResult.Failed(getString(Res.string.cloud_library_playback_disabled))
        }
        val generation = synchronized(profileLock) { profileGeneration }
        val result = store.resolvePlayback(item, file)
        return synchronized(profileLock) {
            if (generation != profileGeneration) return@synchronized CloudLibraryPlaybackResult.MissingCredentials
            if (result is CloudLibraryPlaybackResult.Success) {
                rememberResolvedPlaybackUrl(item = item, file = file, url = result.url)
            }
            result
        }
    }

    private fun rememberResolvedPlaybackUrl(
        item: CloudLibraryItem,
        file: CloudLibraryFile,
        url: String,
    ) {
        if (url.isBlank()) return
        _uiState.update { current ->
            current.withResolvedPlaybackUrl(
                item = item,
                file = file,
                url = url,
            )
        }
    }

    private fun connectedCloudCredentials(): List<DebridServiceCredential> =
        DebridSettingsRepository.snapshot()
            .takeIf { settings -> settings.cloudLibraryEnabled }
            ?.let { settings -> DebridProviders.configuredServices(settings) + WebDavRepository.credentials() }
            .orEmpty()
            .filter { credential -> credential.provider.supports(DebridProviderCapability.CloudLibrary) }

    private fun connectedCloudConnectionKeys(): List<CloudConnectionKey> =
        connectedCloudCredentials().map { credential ->
            CloudConnectionKey(
                providerId = credential.provider.id,
                apiKeyHash = credential.apiKey.hashCode(),
            )
        }.sortedBy { it.providerId }

    private fun saveCache(state: CloudLibraryUiState, now: Long, reused: Set<String>) {
        providerSavedAt = state.providers.associate { provider ->
            val id = provider.providerId
            id to if (id in reused) providerSavedAt[id] ?: now else if (provider.errorMessage == null) now else providerSavedAt[id] ?: 0L
        }
        CloudLibraryCacheStore.save(loadedConnectionKeys.cacheSignature(), state.providers, providerSavedAt)
    }

    private suspend fun restoreCachedState(keys: List<CloudConnectionKey>, generation: Long) {
        if (keys.isEmpty()) return
        val webDavProviders = WebDavRepository.credentials().associate { it.provider.id to it.provider }
        val cached = withContext(Dispatchers.Default) {
            CloudLibraryCacheStore.load(keys.cacheSignature()) { providerId -> webDavProviders[providerId] }
        } ?: return
        val cachedProviders = cached.providers
        synchronized(profileLock) {
            if (generation != profileGeneration || connectedCloudConnectionKeys() != keys) return@synchronized
            providerSavedAt = cached.savedAtEpochMs
            restoredConnectionKeys = keys
            _uiState.update { current ->
                current.copy(
                    isLoaded = true,
                    isEnabled = true,
                    providers = cachedProviders.map { providerState ->
                        providerState.copy(isLoading = current.isRefreshing)
                    },
                )
            }
        }
    }

    private fun List<CloudConnectionKey>.cacheSignature(): List<String> =
        map { key -> "${key.providerId}:${key.apiKeyHash}" }

    private data class CloudConnectionKey(
        val providerId: String,
        val apiKeyHash: Int,
    )
}

internal fun CloudLibraryUiState.keepingItemsOnFailure(
    previous: CloudLibraryUiState,
): CloudLibraryUiState =
    copy(
        providers = providers.map { providerState ->
            if (providerState.errorMessage.isNullOrBlank() || providerState.items.isNotEmpty()) {
                return@map providerState
            }
            val previousItems = previous.providers
                .firstOrNull { it.providerId == providerState.providerId }
                ?.items
                .orEmpty()
            if (previousItems.isEmpty()) providerState else providerState.copy(items = previousItems)
        },
    )

internal fun CloudLibraryUiState.findPlaybackTargetForProgress(
    contentId: String,
    videoId: String,
): CloudLibraryPlaybackTarget? {
    val normalizedContentId = contentId.trim()
    val normalizedVideoId = videoId.trim()
    if (normalizedContentId.isBlank()) return null

    val matchingItems = items.filter { item -> item.stableKey == normalizedContentId }
    if (matchingItems.isEmpty()) return null

    for (item in matchingItems) {
        val exactFile = item.playableFiles.firstOrNull { file ->
            item.playbackVideoId(file) == normalizedVideoId
        }
        if (exactFile != null) {
            return CloudLibraryPlaybackTarget(item = item, file = exactFile)
        }
    }

    val singleItem = matchingItems.singleOrNull() ?: return null
    val singleFile = singleItem.playableFiles.singleOrNull() ?: return null
    return CloudLibraryPlaybackTarget(item = singleItem, file = singleFile)
}

internal fun CloudLibraryUiState.withResolvedPlaybackUrl(
    item: CloudLibraryItem,
    file: CloudLibraryFile,
    url: String,
): CloudLibraryUiState {
    val normalizedUrl = url.trim().takeIf { it.isNotBlank() } ?: return this
    val targetItemKey = item.stableKey
    val targetFileKey = file.stableKey
    var didUpdate = false
    val updatedProviders = providers.map { providerState ->
        if (providerState.providerId != item.providerId) return@map providerState
        val updatedItems = providerState.items.map { candidateItem ->
            if (candidateItem.stableKey != targetItemKey) return@map candidateItem
            val updatedFiles = candidateItem.files.map { candidateFile ->
                if (candidateFile.stableKey != targetFileKey) {
                    candidateFile
                } else {
                    didUpdate = true
                    candidateFile.copy(playbackUrl = normalizedUrl)
                }
            }
            candidateItem.copy(files = updatedFiles)
        }
        providerState.copy(items = updatedItems)
    }
    return if (didUpdate) {
        copy(providers = updatedProviders)
    } else {
        this
    }
}
