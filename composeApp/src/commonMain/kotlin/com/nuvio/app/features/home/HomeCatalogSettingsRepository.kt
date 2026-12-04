package com.nuvio.app.features.home

import androidx.compose.ui.text.intl.Locale
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.servers.ServerRepository
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

data class HomeCatalogSettingsItem(
    val key: String,
    val defaultTitle: String,
    val addonName: String,
    val customTitle: String = "",
    val enabled: Boolean = true,
    val heroSourceEnabled: Boolean = true,
    val order: Int = 0,
    val isCollection: Boolean = false,
    val collectionId: String? = null,
    val isPinnedToTop: Boolean = false,
    val rowPlacement: HomeCatalogRowPlacement = HomeCatalogRowPlacement.NORMAL,
    val canReorder: Boolean = true,
    val addonKey: String? = null,
) {
    val displayTitle: String
        get() = customTitle.ifBlank { defaultTitle }
}

enum class HomeCatalogRowPlacement(val storageValue: String) {
    NORMAL("normal"), PINNED_POSITION("pinned_position"), PINNED_TOP("pinned_top"), PINNED_BOTTOM("pinned_bottom");
    companion object {
        fun fromStorage(value: String?): HomeCatalogRowPlacement =
            if (value == PINNED_POSITION.storageValue) NORMAL else values().firstOrNull { it.storageValue == value } ?: NORMAL
    }
}

internal data class HomeCatalogSettingsUiState(
    val heroEnabled: Boolean = true,
    val heroStyle: HomeHeroStyle = HomeHeroStyle.FULL_BLEED,
    val heroTrailerPlaybackEnabled: Boolean = false,
    val heroTrailerStartDelaySeconds: Int = HomeCatalogSettingsRepository.DEFAULT_HERO_TRAILER_START_DELAY_SECONDS,
    val heroTrailerStartUnmuted: Boolean = false,
    val showCatalogType: Boolean = true,
    val hideUnreleasedContent: Boolean = false,
    val followAddonsOrder: Boolean = false,
    val items: List<HomeCatalogSettingsItem> = emptyList(),
) {
    val signature: String
        get() = buildString {
            append(heroEnabled)
            append('|')
            append(heroStyle.storageValue)
            append('|')
            append(heroTrailerPlaybackEnabled)
            append('|')
            append(heroTrailerStartDelaySeconds)
            append('|')
            append(heroTrailerStartUnmuted)
            append('|')
            append(showCatalogType)
            append('|')
            append(hideUnreleasedContent)
            append('|')
            append(followAddonsOrder)
            append('|')
            append(
                items.joinToString(separator = "|") { item ->
                    "${item.key}:${item.order}:${item.enabled}:${item.heroSourceEnabled}:${item.customTitle}:${item.rowPlacement}"
                }
            )
        }
}

/**
 * Not a user setting: the hero derives this from the layout (portrait -> poster,
 * landscape/tablet -> backdrop). See heroUsesWideArtwork in HomeHeroSection.
 */
internal enum class HomeHeroArtworkSource(
    val storageValue: String,
) {
    BACKDROP("backdrop"),
    POSTER("poster"),
    ;

    companion object {
        fun fromStorageValue(value: String?): HomeHeroArtworkSource =
            entries.firstOrNull { it.storageValue == value } ?: BACKDROP
    }
}

/**
 * Full-bleed keeps the original edge-to-edge hero. Card renders the artwork inside a rounded
 * TMDB-poster-ratio card inset from the screen edges, below the status bar.
 */
internal enum class HomeHeroStyle(
    val storageValue: String,
) {
    FULL_BLEED("full_bleed"),
    CARD("card"),
    ;

    companion object {
        fun fromStorageValue(value: String?): HomeHeroStyle =
            entries.firstOrNull { it.storageValue == value } ?: FULL_BLEED
    }
}

internal data class HomeCatalogPreference(
    val customTitle: String,
    val enabled: Boolean,
    val heroSourceEnabled: Boolean,
    val order: Int,
    val rowPlacement: HomeCatalogRowPlacement = HomeCatalogRowPlacement.NORMAL,
)

internal data class HomeCatalogSettingsSnapshot(
    val heroEnabled: Boolean,
    val heroStyle: HomeHeroStyle,
    val showCatalogType: Boolean,
    val hideUnreleasedContent: Boolean,
    val preferences: Map<String, HomeCatalogPreference>,
)

@Serializable
private data class StoredHomeCatalogPreference(
    val key: String,
    val customTitle: String = "",
    val enabled: Boolean = true,
    val heroSourceEnabled: Boolean = true,
    val order: Int = 0,
    val rowPlacement: String = HomeCatalogRowPlacement.NORMAL.storageValue,
)

@Serializable
private data class StoredHomeCatalogSettingsPayload(
    val heroEnabled: Boolean = true,
    val heroStyle: String = HomeHeroStyle.FULL_BLEED.storageValue,
    val heroTrailerPlaybackEnabled: Boolean = false,
    val heroTrailerStartDelaySeconds: Int = HomeCatalogSettingsRepository.DEFAULT_HERO_TRAILER_START_DELAY_SECONDS,
    val heroTrailerStartUnmuted: Boolean = false,
    val showCatalogType: Boolean = true,
    val hideUnreleasedContent: Boolean = false,
    val followAddonsOrder: Boolean = false,
    val items: List<StoredHomeCatalogPreference> = emptyList(),
    val heroSourcesChosen: Boolean? = null,
)

object HomeCatalogSettingsRepository {
    const val HERO_SOURCE_SELECTION_LIMIT = 2

    /** Bounds for the "start hero trailer after N seconds" preference. */
    const val MIN_HERO_TRAILER_START_DELAY_SECONDS = 0
    const val MAX_HERO_TRAILER_START_DELAY_SECONDS = 10
    const val DEFAULT_HERO_TRAILER_START_DELAY_SECONDS = 0

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _uiState = MutableStateFlow(HomeCatalogSettingsUiState())
    internal val uiState: StateFlow<HomeCatalogSettingsUiState> = _uiState.asStateFlow()

    private var hasLoaded = false
    private var definitions: List<HomeCatalogDefinition> = emptyList()
    private var collectionDefinitions: List<CollectionCatalogDefinition> = emptyList()
    private var lastCatalogSync: CatalogSyncInput? = null
    private var lastCollectionSync: Pair<List<Collection>, String>? = null
    private val preferencesRef = atomic<Map<String, StoredHomeCatalogPreference>>(emptyMap())
    private var preferences: Map<String, StoredHomeCatalogPreference>
        get() = preferencesRef.value
        set(value) {
            preferencesRef.value = value
        }
    private var heroEnabled = true
    private var heroStyle = HomeHeroStyle.FULL_BLEED
    private var heroTrailerPlaybackEnabled = false
    private var heroTrailerStartDelaySeconds = DEFAULT_HERO_TRAILER_START_DELAY_SECONDS
    private var heroTrailerStartUnmuted = false
    private var showCatalogType = true
    private var hideUnreleasedContent = false
    private var heroSourcesChosen = false
    private var followAddonsOrder = false

    fun onProfileChanged() {
        hasLoaded = false
        preferences = emptyMap()
        heroEnabled = true
        heroStyle = HomeHeroStyle.FULL_BLEED
        heroTrailerPlaybackEnabled = false
        heroTrailerStartDelaySeconds = DEFAULT_HERO_TRAILER_START_DELAY_SECONDS
        heroTrailerStartUnmuted = false
        showCatalogType = true
        hideUnreleasedContent = false
        heroSourcesChosen = false
        followAddonsOrder = false
        definitions = emptyList()
        collectionDefinitions = emptyList()
        lastCatalogSync = null
        lastCollectionSync = null
        _uiState.value = HomeCatalogSettingsUiState()
    }

    fun clearLocalState() {
        hasLoaded = false
        definitions = emptyList()
        collectionDefinitions = emptyList()
        lastCatalogSync = null
        lastCollectionSync = null
        preferences = emptyMap()
        heroEnabled = true
        heroStyle = HomeHeroStyle.FULL_BLEED
        heroTrailerPlaybackEnabled = false
        heroTrailerStartDelaySeconds = DEFAULT_HERO_TRAILER_START_DELAY_SECONDS
        heroTrailerStartUnmuted = false
        showCatalogType = true
        hideUnreleasedContent = false
        heroSourcesChosen = false
        followAddonsOrder = false
        _uiState.value = HomeCatalogSettingsUiState()
    }

    fun syncCatalogs(
        addons: List<ManagedAddon>,
        catalogDefinitions: List<HomeCatalogDefinition>? = null,
    ) {
        ensureLoaded()
        val collections = CollectionRepository.collections.value
        val syncInput = CatalogSyncInput(addons, collections, Locale.current.toLanguageTag(), ServerRepository.uiState.value.revision)
        if (lastCatalogSync == syncInput) return
        definitions = catalogDefinitions ?: buildHomeCatalogDefinitions(addons)
        collectionDefinitions = buildCollectionDefinitions(collections)
        lastCatalogSync = syncInput
        lastCollectionSync = lastCollectionSync?.takeIf {
            it.first == collections && it.second == syncInput.locale
        }
        if (definitions.isEmpty() && collectionDefinitions.isEmpty()) {
            publish()
            return
        }
        normalizePreferences()
        publish()
        persist()
    }

    fun syncCollections(collections: List<Collection>) {
        ensureLoaded()
        val syncInput = collections to Locale.current.toLanguageTag()
        if (lastCollectionSync == syncInput) return
        collectionDefinitions = buildCollectionDefinitions(collections)
        lastCatalogSync = lastCatalogSync?.takeIf {
            it.collections == collections && it.locale == syncInput.second
        }
        lastCollectionSync = syncInput
        normalizePreferences()
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
    }

    internal fun snapshot(): HomeCatalogSettingsSnapshot {
        ensureLoaded()
        val effectiveOrder = effectiveOrderIndex()
        return HomeCatalogSettingsSnapshot(
            heroEnabled = heroEnabled,
            heroStyle = heroStyle,
            showCatalogType = showCatalogType,
            hideUnreleasedContent = hideUnreleasedContent,
            preferences = preferences.mapValues { (key, value) ->
                HomeCatalogPreference(
                    customTitle = value.customTitle,
                    enabled = value.enabled,
                    heroSourceEnabled = value.heroSourceEnabled,
                    order = effectiveOrder[key] ?: value.order,
                    rowPlacement = HomeCatalogRowPlacement.fromStorage(value.rowPlacement),
                )
            },
        )
    }

    fun setHeroEnabled(enabled: Boolean) {
        ensureLoaded()
        heroEnabled = enabled
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
    }

    internal fun setHeroStyle(style: HomeHeroStyle) {
        ensureLoaded()
        if (heroStyle == style) return
        heroStyle = style
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
        HomeCatalogSettingsSyncService.triggerPush()
    }

    fun setHeroTrailerPlaybackEnabled(enabled: Boolean) {
        ensureLoaded()
        if (heroTrailerPlaybackEnabled == enabled) return
        heroTrailerPlaybackEnabled = enabled
        publish()
        persist()
    }

    /**
     * How long the hero waits, after an item becomes the active page, before its trailer starts.
     * Clamped to [MIN_HERO_TRAILER_START_DELAY_SECONDS]..[MAX_HERO_TRAILER_START_DELAY_SECONDS].
     */
    fun setHeroTrailerStartUnmuted(enabled: Boolean) {
        ensureLoaded()
        if (heroTrailerStartUnmuted == enabled) return
        heroTrailerStartUnmuted = enabled
        publish()
        persist()
    }

    fun setHeroTrailerStartDelaySeconds(seconds: Int) {
        ensureLoaded()
        val clamped = seconds.coerceIn(
            MIN_HERO_TRAILER_START_DELAY_SECONDS,
            MAX_HERO_TRAILER_START_DELAY_SECONDS,
        )
        if (heroTrailerStartDelaySeconds == clamped) return
        heroTrailerStartDelaySeconds = clamped
        publish()
        persist()
    }

    fun setShowCatalogType(enabled: Boolean) {
        ensureLoaded()
        if (showCatalogType == enabled) return
        showCatalogType = enabled
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
        HomeCatalogSettingsSyncService.triggerPush()
    }

    fun setHideUnreleasedContent(enabled: Boolean) {
        ensureLoaded()
        if (hideUnreleasedContent == enabled) return
        hideUnreleasedContent = enabled
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
        HomeCatalogSettingsSyncService.triggerPush()
    }

    fun setFollowAddonsOrder(enabled: Boolean) {
        ensureLoaded()
        if (followAddonsOrder == enabled) return
        followAddonsOrder = enabled
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
    }

    fun setHeroSourceEnabled(key: String, enabled: Boolean) {
        HomeHeroDebugLog.log("settings.userToggle", "key=$key enabled=$enabled")
        ensureLoaded()
        if (!heroSourcesChosen) {
            heroSourcesChosen = true
            persist()
        }
        updatePreference(key, pushRemote = false, heroSourcesChanged = true) { preference ->
            if (!enabled) {
                preference.copy(heroSourceEnabled = false)
            } else if (selectedHeroSourceCount(excludingKey = key) >= HERO_SOURCE_SELECTION_LIMIT) {
                preference
            } else {
                preference.copy(heroSourceEnabled = true)
            }
        }
    }

    fun setRowPlacement(key: String, placement: HomeCatalogRowPlacement) {
        ensureLoaded()
        val current = preferences[key] ?: defaultPreferenceForMissingKey(key) ?: return
        val normalized = if (placement == HomeCatalogRowPlacement.PINNED_POSITION) HomeCatalogRowPlacement.NORMAL else placement
        if (current.rowPlacement == normalized.storageValue) return
        updatePreference(key, pushRemote = false) { it.copy(rowPlacement = normalized.storageValue) }
    }

    fun setEnabled(key: String, enabled: Boolean) {
        updatePreference(key) { preference ->
            preference.copy(enabled = enabled)
        }
    }

    fun setCustomTitle(key: String, title: String) {
        updatePreference(key) { preference ->
            preference.copy(customTitle = title)
        }
    }

    fun resetToDefaults() {
        ensureLoaded()
        heroEnabled = true
        heroStyle = HomeHeroStyle.FULL_BLEED
        heroTrailerPlaybackEnabled = false
        heroTrailerStartDelaySeconds = DEFAULT_HERO_TRAILER_START_DELAY_SECONDS
        heroTrailerStartUnmuted = false
        showCatalogType = true
        hideUnreleasedContent = false
        heroSourcesChosen = false
        followAddonsOrder = false
        preferences = emptyMap()
        normalizePreferences()
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
        HomeCatalogSettingsSyncService.triggerPush()
    }

    fun moveUp(key: String) {
        move(key = key, direction = -1)
    }

    fun moveDown(key: String) {
        move(key = key, direction = 1)
    }

    fun moveByVisibilityIndex(fromIndex: Int, toIndex: Int, visible: Boolean) {
        ensureLoaded()
        val allItems = _uiState.value.items
        val groupItems = allItems.filter { it.enabled == visible }
        if (fromIndex !in groupItems.indices || toIndex !in groupItems.indices || fromIndex == toIndex) return
        val fromItem = groupItems[fromIndex]
        val toItem = groupItems[toIndex]

        fun pinSection(item: HomeCatalogSettingsItem): HomeCatalogRowPlacement = when {
            item.rowPlacement == HomeCatalogRowPlacement.PINNED_TOP ||
                (item.isCollection && item.isPinnedToTop) -> HomeCatalogRowPlacement.PINNED_TOP
            item.rowPlacement == HomeCatalogRowPlacement.PINNED_BOTTOM -> HomeCatalogRowPlacement.PINNED_BOTTOM
            else -> HomeCatalogRowPlacement.NORMAL
        }
        val fromSection = pinSection(fromItem)
        val toSection = pinSection(toItem)
        if (fromSection != toSection) return
        val start = minOf(fromIndex, toIndex)
        val end = maxOf(fromIndex, toIndex)
        if (groupItems.subList(start, end + 1).any { item ->
            pinSection(item) != fromSection
        }) return

        val reorderedGroup = groupItems.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        val otherItems = allItems.filter { it.enabled != visible }
        val orderedItems = if (visible) reorderedGroup + otherItems else otherItems + reorderedGroup
        val updatedPreferences = preferences.toMutableMap()
        orderedItems.forEachIndexed { index, item ->
            val current = updatedPreferences[item.key] ?: return@forEachIndexed
            updatedPreferences[item.key] = current.copy(order = index)
        }
        preferences = updatedPreferences
        enforcePinnedCollectionsAtTop()
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
        HomeCatalogSettingsSyncService.triggerPush()
    }


    fun moveByIndex(fromIndex: Int, toIndex: Int) {
        ensureLoaded()
        moveInEffectiveOrder(effectiveOrderedKeys(), fromIndex, toIndex)
    }

    fun moveByKey(fromKey: String, toKey: String): Boolean {
        ensureLoaded()
        val allKeys = effectiveOrderedKeys()
        return moveInEffectiveOrder(allKeys, allKeys.indexOf(fromKey), allKeys.indexOf(toKey))
    }

    private fun moveInEffectiveOrder(allKeys: List<String>, fromIndex: Int, toIndex: Int): Boolean {
        if (allKeys.isEmpty()) return false
        if (fromIndex !in allKeys.indices || toIndex !in allKeys.indices) return false
        if (fromIndex == toIndex) return false
        val pinnedKeys = pinnedCollectionKeys()
        if (allKeys[fromIndex] in pinnedKeys || allKeys[toIndex] in pinnedKeys) return false
        val placementByKey = _uiState.value.items.associate { item ->
            item.key to when {
                item.rowPlacement == HomeCatalogRowPlacement.PINNED_TOP || item.isPinnedToTop -> HomeCatalogRowPlacement.PINNED_TOP
                item.rowPlacement == HomeCatalogRowPlacement.PINNED_BOTTOM -> HomeCatalogRowPlacement.PINNED_BOTTOM
                else -> HomeCatalogRowPlacement.NORMAL
            }
        }
        fun section(key: String) = placementByKey[key] ?: HomeCatalogRowPlacement.NORMAL
        val fromSection = section(allKeys[fromIndex])
        if (allKeys.subList(minOf(fromIndex, toIndex), maxOf(fromIndex, toIndex) + 1).any { section(it) != fromSection }) return false
        val orderedKeys = if (followAddonsOrder) {
            dragCollectionOverAddonBlock(
                order = allKeys,
                key = allKeys[fromIndex],
                targetKey = allKeys[toIndex],
                collectionKeys = collectionDefinitions.mapTo(mutableSetOf()) { it.key },
                pinnedKeys = pinnedKeys,
                ownerOf = catalogOwnerOf(),
            ) ?: return false
        } else {
            allKeys.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        }
        val updatedPreferences = preferences.toMutableMap()
        orderedKeys.forEachIndexed { index, itemKey ->
            val current = updatedPreferences[itemKey] ?: return@forEachIndexed
            updatedPreferences[itemKey] = current.copy(order = index)
        }
        preferences = updatedPreferences
        enforcePinnedCollectionsAtTop()
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
        HomeCatalogSettingsSyncService.triggerPush()
        return true
    }

    private fun ensureLoaded() {
        if (hasLoaded) return
        hasLoaded = true

        val payload = HomeCatalogSettingsStorage.loadPayload().orEmpty().trim()
        if (payload.isEmpty()) {
            HomeHeroDebugLog.log(
                "settings.load",
                "profile=${com.nuvio.app.features.profiles.ProfileRepository.activeProfileId} empty=true defaultsBytes=${platformPreferencesSizeBytes()}",
            )
            return
        }

        val parsedPayload = runCatching {
            json.decodeFromString<StoredHomeCatalogSettingsPayload>(payload)
        }.getOrNull()

        HomeHeroDebugLog.log(
            "settings.load",
            "profile=${com.nuvio.app.features.profiles.ProfileRepository.activeProfileId} bytes=${payload.length} parsed=${parsedPayload != null}",
        )
        if (parsedPayload != null) {
            heroEnabled = parsedPayload.heroEnabled
            heroStyle = HomeHeroStyle.fromStorageValue(parsedPayload.heroStyle)
            heroTrailerPlaybackEnabled = parsedPayload.heroTrailerPlaybackEnabled
            heroTrailerStartDelaySeconds = parsedPayload.heroTrailerStartDelaySeconds.coerceIn(
                MIN_HERO_TRAILER_START_DELAY_SECONDS,
                MAX_HERO_TRAILER_START_DELAY_SECONDS,
            )
            heroTrailerStartUnmuted = parsedPayload.heroTrailerStartUnmuted
            showCatalogType = parsedPayload.showCatalogType
            hideUnreleasedContent = parsedPayload.hideUnreleasedContent
            followAddonsOrder = parsedPayload.followAddonsOrder
            preferences = parsedPayload.items.associateBy { it.key }
            HomeHeroDebugLog.log(
                "settings.load",
                "items=${preferences.size} heroEnabled=$heroEnabled chosen=$heroSourcesChosen heroSources=${HomeHeroDebugLog.heroKeys(preferences.mapValues { it.value.heroSourceEnabled })}",
            )
            heroSourcesChosen = parsedPayload.heroSourcesChosen ?: hasStoredHeroChoice(parsedPayload.items)
            publish()
            return
        }

        val legacyItems = runCatching {
            json.decodeFromString<List<StoredHomeCatalogPreference>>(payload)
        }.getOrDefault(emptyList())

        preferences = legacyItems.associateBy { it.key }
        heroSourcesChosen = hasStoredHeroChoice(legacyItems)
        publish()
    }

    private fun hasStoredHeroChoice(items: List<StoredHomeCatalogPreference>): Boolean =
        items.any { it.heroSourceEnabled && !it.key.startsWith("collection_") }

    private fun normalizePreferences() {
        val current = preferences
        data class UnifiedEntry(val key: String, val isCollection: Boolean)
        val catalogEntries = definitions.map { UnifiedEntry(it.key, false) }
        val collectionEntries = collectionDefinitions.map { UnifiedEntry(it.key, true) }
        val allEntries = catalogEntries + collectionEntries
        val knownKeys = allEntries.mapTo(linkedSetOf(), UnifiedEntry::key)
        var nextOrder = (current.values.maxOfOrNull(StoredHomeCatalogPreference::order) ?: -1) + 1

        val orderedEntries = allEntries.mapIndexed { defaultIndex, entry ->
            Triple(
                entry,
                current[entry.key]?.order ?: (nextOrder + defaultIndex),
                defaultIndex,
            )
        }.sortedWith(
            compareBy<Triple<UnifiedEntry, Int, Int>>(
                { it.second },
                { it.third },
            ),
        ).map { it.first }

        val normalized = current
            .filterKeys { it !in knownKeys }
            .toMutableMap()
        val hasHeroChoice = !heroSourcesChosen ||
            current.values.any { it.heroSourceEnabled && !it.key.startsWith("collection_") }
        val chosenHeroKeys = if (heroSourcesChosen) {
            orderedEntries
                .filter { entry -> !entry.isCollection && current[entry.key]?.heroSourceEnabled == true }
                .take(HERO_SOURCE_SELECTION_LIMIT)
                .mapTo(mutableSetOf()) { it.key }
        } else {
            val catalogs = orderedEntries.filter { !it.isCollection }
            catalogs.filter { current[it.key]?.enabled ?: true }
                .ifEmpty { catalogs }
                .take(HERO_SOURCE_SELECTION_LIMIT)
                .mapTo(mutableSetOf()) { it.key }
        }
        var enabledHeroSourceCount = chosenHeroKeys.size
        orderedEntries.forEach { entry ->
            val stored = current[entry.key]
            val heroSourceEnabled = when {
                entry.isCollection -> false
                entry.key in chosenHeroKeys -> true
                stored != null || hasHeroChoice -> false
                enabledHeroSourceCount < HERO_SOURCE_SELECTION_LIMIT -> {
                    enabledHeroSourceCount += 1
                    true
                }
                else -> false
            }
            normalized[entry.key] = StoredHomeCatalogPreference(
                key = entry.key,
                customTitle = stored?.customTitle.orEmpty(),
                enabled = stored?.enabled ?: true,
                heroSourceEnabled = heroSourceEnabled,
                order = stored?.order ?: nextOrder++,
                rowPlacement = stored?.rowPlacement ?: HomeCatalogRowPlacement.NORMAL.storageValue,
            )
        }
        preferences = normalized.toMap()
        enforcePinnedCollectionsAtTop()
        HomeHeroDebugLog.log(
            "settings.normalize",
            "catalogs=${definitions.size} collections=${collectionDefinitions.size} stored=${current.size} " +
                "newKeys=${allEntries.count { it.key !in current }} hadChoice=$hasHeroChoice " +
                "before=${HomeHeroDebugLog.heroKeys(current.mapValues { it.value.heroSourceEnabled })} " +
                "after=${HomeHeroDebugLog.heroKeys(preferences.mapValues { it.value.heroSourceEnabled })}",
        )
    }

    private fun publish() {
        val collectionMap = collectionDefinitions.associateBy { it.key }
        val effectiveOrder = effectiveOrderIndex()
        val catalogItems = definitions
            .map { definition ->
                val preference = preferences[definition.key]
                HomeCatalogSettingsItem(
                    key = definition.key,
                    defaultTitle = definition.defaultTitle,
                    addonName = definition.addonName,
                    customTitle = preference?.customTitle.orEmpty(),
                    enabled = preference?.enabled ?: true,
                    heroSourceEnabled = preference?.heroSourceEnabled ?: true,
                    order = effectiveOrder[definition.key] ?: preference?.order ?: 0,
                    rowPlacement = HomeCatalogRowPlacement.fromStorage(preference?.rowPlacement),
                    canReorder = !followAddonsOrder,
                    addonKey = definition.addonKey(),
                )
            }

        val collectionItems = collectionDefinitions.map { colDef ->
            val preference = preferences[colDef.key]
            HomeCatalogSettingsItem(
                key = colDef.key,
                defaultTitle = colDef.title,
                addonName = colDef.subtitle,
                customTitle = preference?.customTitle.orEmpty(),
                enabled = preference?.enabled ?: true,
                heroSourceEnabled = false,
                order = effectiveOrder[colDef.key] ?: preference?.order ?: 0,
                isCollection = true,
                collectionId = colDef.collectionId,
                isPinnedToTop = colDef.isPinnedToTop,
                rowPlacement = HomeCatalogRowPlacement.fromStorage(preference?.rowPlacement),
            )
        }

        val items = orderHomeCatalogSettingsItems(catalogItems + collectionItems)

        _uiState.value = HomeCatalogSettingsUiState(
            heroEnabled = heroEnabled,
            heroStyle = heroStyle,
            heroTrailerPlaybackEnabled = heroTrailerPlaybackEnabled,
            heroTrailerStartDelaySeconds = heroTrailerStartDelaySeconds,
            heroTrailerStartUnmuted = heroTrailerStartUnmuted,
            showCatalogType = showCatalogType,
            hideUnreleasedContent = hideUnreleasedContent,
            followAddonsOrder = followAddonsOrder,
            items = items,
        )
    }

    private fun persist() {
        HomeCatalogSettingsStorage.savePayload(
            json.encodeToString(
                StoredHomeCatalogSettingsPayload(
                    heroEnabled = heroEnabled,
                    heroStyle = heroStyle.storageValue,
                    heroTrailerPlaybackEnabled = heroTrailerPlaybackEnabled,
                    heroTrailerStartDelaySeconds = heroTrailerStartDelaySeconds,
                    heroTrailerStartUnmuted = heroTrailerStartUnmuted,
                    showCatalogType = showCatalogType,
                    hideUnreleasedContent = hideUnreleasedContent,
                    followAddonsOrder = followAddonsOrder,
                    items = preferences.values.sortedBy { it.order },
                    heroSourcesChosen = heroSourcesChosen,
                ),
            ),
        )
        val savedItems = preferences.size
        val readBack = HomeCatalogSettingsStorage.loadPayload().orEmpty()
        val readBackItems = runCatching {
            json.decodeFromString<StoredHomeCatalogSettingsPayload>(readBack).items.size
        }.getOrDefault(-1)
        HomeHeroDebugLog.log(
            "settings.persist",
            "profile=${com.nuvio.app.features.profiles.ProfileRepository.activeProfileId} items=$savedItems " +
                "readBackBytes=${readBack.length} readBackItems=$readBackItems chosen=$heroSourcesChosen " +
                "ok=${readBackItems == savedItems} defaultsBytes=${platformPreferencesSizeBytes()}",
        )
    }

    private fun updatePreference(
        key: String,
        pushRemote: Boolean = true,
        heroSourcesChanged: Boolean = false,
        transform: (StoredHomeCatalogPreference) -> StoredHomeCatalogPreference,
    ) {
        ensureLoaded()
        val current = preferences[key] ?: defaultPreferenceForMissingKey(key) ?: return
        val updated = transform(current)
        if (updated == current) return
        preferences = preferences + (key to updated)
        publish()
        persist()
        HomeRepository.applyCurrentSettings(heroSourcesChanged = heroSourcesChanged)
        if (pushRemote) {
            HomeCatalogSettingsSyncService.triggerPush()
        }
    }

    private fun selectedHeroSourceCount(excludingKey: String? = null): Int {
        val catalogKeys = definitions.mapTo(mutableSetOf()) { it.key }
        return preferences.count { (itemKey, preference) ->
            itemKey != excludingKey && itemKey in catalogKeys && preference.heroSourceEnabled
        }
    }

    private fun move(
        key: String,
        direction: Int,
    ) {
        ensureLoaded()
        val allKeys = effectiveOrderedKeys()
        if (allKeys.isEmpty()) return

        val orderedKeys = if (followAddonsOrder) {
            moveCollectionInAddonsOrder(allKeys, key, direction) ?: return
        } else {
            val currentIndex = allKeys.indexOf(key)
            if (currentIndex == -1) return

            val targetIndex = currentIndex + direction
            if (targetIndex !in allKeys.indices) return

            allKeys.toMutableList().apply { add(targetIndex, removeAt(currentIndex)) }
        }

        val updatedPreferences = preferences.toMutableMap()
        orderedKeys.forEachIndexed { index, itemKey ->
            val current = updatedPreferences[itemKey] ?: return@forEachIndexed
            updatedPreferences[itemKey] = current.copy(order = index)
        }
        preferences = updatedPreferences
        enforcePinnedCollectionsAtTop()

        publish()
        persist()
        HomeRepository.applyCurrentSettings()
        HomeCatalogSettingsSyncService.triggerPush()
    }

    fun exportToSyncPayload(): SyncHomeCatalogPayload {
        ensureLoaded()
        val catalogDefinitionsByKey = definitions.associateBy { it.key }
        val collectionDefinitionsByKey = collectionDefinitions.associateBy { it.key }
        val items = preferences.values.filterNot { ServerCatalog.isServerKey(it.key) }.sortedBy { it.order }.map { pref ->
            val catalogDefinition = catalogDefinitionsByKey[pref.key]
            val collectionDefinition = collectionDefinitionsByKey[pref.key]
            val isCollection = collectionDefinition != null || pref.key.startsWith("collection_")
            if (isCollection) {
                SyncCatalogItem(
                    addonId = "",
                    type = "",
                    catalogId = "",
                    enabled = pref.enabled,
                    order = pref.order,
                    customTitle = pref.customTitle,
                    isCollection = true,
                    collectionId = collectionDefinition?.collectionId ?: pref.key.removePrefix("collection_"),
                    key = pref.key,
                )
            } else {
                val legacyParts = pref.key.split(':', limit = 3)
                SyncCatalogItem(
                    addonId = catalogDefinition?.addonIdForSync() ?: legacyParts.getOrElse(0) { "" },
                    type = catalogDefinition?.type ?: legacyParts.getOrElse(1) { "" },
                    catalogId = catalogDefinition?.catalogId ?: legacyParts.getOrElse(2) { "" },
                    enabled = pref.enabled,
                    order = pref.order,
                    customTitle = pref.customTitle,
                    isCollection = false,
                    key = pref.key,
                )
            }
        }
        return SyncHomeCatalogPayload(
            showCatalogType = showCatalogType,
            hideUnreleasedContent = hideUnreleasedContent,
            items = items,
        )
    }

    fun applyFromRemote(payload: SyncHomeCatalogPayload) {
        ensureLoaded()
        HomeHeroDebugLog.log(
            "settings.remote",
            "items=${payload.items.size} local=${preferences.size} knownCatalogs=${definitions.size} " +
                "missingLocally=${payload.items.count { it.key.isNotBlank() && it.key !in preferences }} " +
                "heroBefore=${HomeHeroDebugLog.heroKeys(preferences.mapValues { it.value.heroSourceEnabled })}",
        )
        showCatalogType = payload.showCatalogType
        hideUnreleasedContent = payload.hideUnreleasedContent
        if (payload.items.isNotEmpty()) {
            val existingHeroState = preferences.mapValues { it.value.heroSourceEnabled }
            val hasHeroChoice = existingHeroState.any { (key, enabled) -> enabled && !key.startsWith("collection_") }
            val remotePreferences = payload.items.associate { item ->
                val key = item.preferenceKey()
                key to StoredHomeCatalogPreference(
                    key = key,
                    customTitle = item.customTitle,
                    enabled = item.enabled,
                    heroSourceEnabled = existingHeroState[key] ?: !hasHeroChoice,
                    order = item.order,
                    rowPlacement = preferences[key]?.rowPlacement
                        ?: HomeCatalogRowPlacement.NORMAL.storageValue,
                )
            }
            val remoteKeys = remotePreferences.keys
            val knownKeys = knownPreferenceKeys()
            val preservedPreferences = preferences.filterKeys { key ->
                key !in remoteKeys && (knownKeys.isEmpty() || key in knownKeys || key.requiresExplicitSyncKey())
            }
            preferences = preservedPreferences + remotePreferences
            normalizePreferences()
        }
        hasLoaded = true
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
    }

    private fun allOrderedKeys(): List<String> {
        val catalogKeys = definitions.map { it.key }
        val collectionKeys = collectionDefinitions.map { it.key }
        return (catalogKeys + collectionKeys)
            .sortedBy { key -> preferences[key]?.order ?: Int.MAX_VALUE }
    }

    private fun pinnedCollectionKeys(): Set<String> =
        collectionDefinitions
            .asSequence()
            .filter { it.isPinnedToTop }
            .map { it.key }
            .toSet()

    private fun catalogOwnerOf(): (String) -> String? {
        val owners = definitions.associate { it.key to it.addonKey() }
        return owners::get
    }

    private fun effectiveOrderedKeys(): List<String> {
        val orderedKeys = allOrderedKeys()
        if (!followAddonsOrder) return orderedKeys
        val pinnedKeys = pinnedCollectionKeys()
        return orderedKeys.filter { it in pinnedKeys } + followAddonsOrderKeys(
            addonKeys = definitions.map { it.key },
            collectionKeys = collectionDefinitions.map { it.key }.filterNot { it in pinnedKeys },
            referenceOrderKeys = orderedKeys.filterNot { it in pinnedKeys },
            ownerOf = catalogOwnerOf(),
        )
    }

    private fun effectiveOrderIndex(): Map<String, Int> {
        if (!followAddonsOrder) return emptyMap()
        return effectiveOrderedKeys().withIndex().associate { (index, key) -> key to index }
    }

    private fun moveCollectionInAddonsOrder(
        orderedKeys: List<String>,
        key: String,
        direction: Int,
    ): List<String>? =
        moveCollectionAcrossAddonBlock(
            order = orderedKeys,
            key = key,
            direction = direction,
            collectionKeys = collectionDefinitions.mapTo(mutableSetOf()) { it.key },
            pinnedKeys = pinnedCollectionKeys(),
            ownerOf = catalogOwnerOf(),
        )

    private fun enforcePinnedCollectionsAtTop() {
        val orderedKeys = allOrderedKeys()
        if (orderedKeys.isEmpty()) return

        val pinnedCollectionKeys = pinnedCollectionKeys()
        if (pinnedCollectionKeys.isEmpty()) return

        val pinnedKeys = orderedKeys.filter { it in pinnedCollectionKeys }
        if (pinnedKeys.isEmpty()) return

        val nonPinnedKeys = orderedKeys.filterNot { it in pinnedCollectionKeys }
        val reorderedKeys = pinnedKeys + nonPinnedKeys
        if (reorderedKeys == orderedKeys) return

        val updatedPreferences = preferences.toMutableMap()
        reorderedKeys.forEachIndexed { index, itemKey ->
            val current = updatedPreferences[itemKey] ?: return@forEachIndexed
            updatedPreferences[itemKey] = current.copy(order = index)
        }
        preferences = updatedPreferences
    }

    private fun defaultPreferenceForMissingKey(key: String): StoredHomeCatalogPreference? {
        val isCollection = collectionDefinitions.any { it.key == key }
        val isCatalog = definitions.any { it.key == key }
        if (!isCollection && !isCatalog) return null

        return StoredHomeCatalogPreference(
            key = key,
            enabled = true,
            heroSourceEnabled = isCatalog &&
                selectedHeroSourceCount(excludingKey = key) < HERO_SOURCE_SELECTION_LIMIT,
            order = _uiState.value.items.firstOrNull { it.key == key }?.order
                ?: ((preferences.values.maxOfOrNull { it.order } ?: -1) + 1),
            rowPlacement = HomeCatalogRowPlacement.NORMAL.storageValue,
        )
    }

    private fun knownPreferenceKeys(): Set<String> =
        definitions.mapTo(mutableSetOf()) { it.key }.also { keys ->
            keys.addAll(collectionDefinitions.map { it.key })
        }

    private fun HomeCatalogDefinition.addonKey(): String = serverConnectionId ?: manifestUrl

    private fun HomeCatalogDefinition.addonIdForSync(): String {
        val suffix = ":$type:$catalogId"
        return key.removeSuffix(suffix)
    }

    private fun SyncCatalogItem.preferenceKey(): String =
        key.ifBlank {
            if (isCollection) {
                "collection_$collectionId"
            } else {
                "$addonId:$type:$catalogId"
            }
        }

    private fun String.requiresExplicitSyncKey(): Boolean =
        !startsWith("collection_") && count { it == ':' } > 2
}

internal data class CollectionCatalogDefinition(
    val key: String,
    val collectionId: String,
    val title: String,
    val subtitle: String,
    val isPinnedToTop: Boolean,
)

internal fun visibleCollectionsWithUniqueIds(collections: List<Collection>): List<Collection> =
    collections
        .filter { collection -> collection.folders.isNotEmpty() }
        .distinctBy(Collection::id)

internal fun buildCollectionDefinitions(collections: List<Collection>): List<CollectionCatalogDefinition> =
    visibleCollectionsWithUniqueIds(collections).map { collection ->
        CollectionCatalogDefinition(
            key = "collection_${collection.id}",
            collectionId = collection.id,
            title = collection.title,
            subtitle = runBlocking { getString(Res.string.collections_folder_count, collection.folders.size) },
            isPinnedToTop = collection.pinToTop,
        )
    }

private data class CatalogSyncInput(
    val addons: List<ManagedAddon>,
    val collections: List<Collection>,
    val locale: String,
    val serverRevision: Int,
)


internal fun orderHomeCatalogSettingsItems(items: List<HomeCatalogSettingsItem>): List<HomeCatalogSettingsItem> {
    val ordered = items.withIndex().sortedWith(compareBy<IndexedValue<HomeCatalogSettingsItem>> { it.value.order }.thenBy { it.index }).map { it.value }
    val top = ordered.filter { it.rowPlacement == HomeCatalogRowPlacement.PINNED_TOP || it.isPinnedToTop }
    val bottom = ordered.filter { it.rowPlacement == HomeCatalogRowPlacement.PINNED_BOTTOM && it !in top }
    return top + ordered.filterNot { it in top || it in bottom } + bottom
}

internal fun orderHomeCatalogDefinitions(definitions: List<HomeCatalogDefinition>, snapshot: HomeCatalogSettingsSnapshot): List<HomeCatalogDefinition> {
    val ordered = definitions.withIndex().sortedWith(compareBy<IndexedValue<HomeCatalogDefinition>> { snapshot.preferences[it.value.key]?.order ?: Int.MAX_VALUE }.thenBy { it.index }).map { it.value }
    val top = ordered.filter { snapshot.preferences[it.key]?.rowPlacement == HomeCatalogRowPlacement.PINNED_TOP }
    val bottom = ordered.filter { snapshot.preferences[it.key]?.rowPlacement == HomeCatalogRowPlacement.PINNED_BOTTOM }
    return top + ordered.filterNot { it in top || it in bottom } + bottom
}
