package com.nuvio.app.features.livetv

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

actual object LiveTvStorage {
    private const val preferencesName = "nuvio_live_tv"
    private const val playlistUrlKey = "playlist_url"
    private const val playlistsBlobKey = "playlists_blob"
    private const val favoriteChannelIdsBlobKey = "favorite_channel_ids_blob"
    private const val lastWatchedChannelIdKey = "last_watched_channel_id"
    private const val recentChannelIdsBlobKey = "recent_channel_ids"
    private const val channelViewModeKey = "channel_view_mode"
    private const val navigationEnabledKey = "navigation_enabled"
    private const val stalkerSettingsKey = "stalker_settings"
    private const val xtreamSettingsKey = "xtream_settings"
    private const val epgSourcesBlobKey = "epg_sources_blob"
    private const val epgAutoDetectEnabledKey = "epg_auto_detect_enabled"
    private const val sportsHubBlobKey = "sports_hub_blob"
    private const val toggledChannelGroupsBlobKey = "toggled_channel_groups_blob"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadPlaylistUrl(): String? =
        preferences?.getString(ProfileScopedKey.of(playlistUrlKey), null)

    actual fun savePlaylistUrl(url: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(playlistUrlKey), url)
            ?.apply()
    }

    actual fun loadPlaylistsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(playlistsBlobKey), null)

    actual fun savePlaylistsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(playlistsBlobKey), blob)
            ?.apply()
    }

    actual fun loadFavoriteChannelIdsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(favoriteChannelIdsBlobKey), null)

    actual fun saveFavoriteChannelIdsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(favoriteChannelIdsBlobKey), blob)
            ?.apply()
    }

    actual fun loadLastWatchedChannelId(): String? =
        preferences?.getString(ProfileScopedKey.of(lastWatchedChannelIdKey), null)

    actual fun saveLastWatchedChannelId(channelId: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(lastWatchedChannelIdKey), channelId)
            ?.apply()
    }

    actual fun loadRecentChannelIdsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(recentChannelIdsBlobKey), null)

    actual fun saveRecentChannelIdsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(recentChannelIdsBlobKey), blob)
            ?.apply()
    }

    actual fun loadSportsHubBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(sportsHubBlobKey), null)

    actual fun saveSportsHubBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(sportsHubBlobKey), blob)
            ?.apply()
    }

    actual fun loadToggledChannelGroupsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(toggledChannelGroupsBlobKey), null)

    actual fun saveToggledChannelGroupsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(toggledChannelGroupsBlobKey), blob)
            ?.apply()
    }

    actual fun loadChannelViewMode(): String? =
        preferences?.getString(ProfileScopedKey.of(channelViewModeKey), null)

    actual fun saveChannelViewMode(mode: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(channelViewModeKey), mode)
            ?.apply()
    }

    actual fun loadNavigationEnabled(): Boolean? {
        val preferences = preferences ?: return null
        val key = ProfileScopedKey.of(navigationEnabledKey)
        return if (preferences.contains(key)) preferences.getBoolean(key, true) else null
    }

    actual fun saveNavigationEnabled(enabled: Boolean) {
        preferences
            ?.edit()
            ?.putBoolean(ProfileScopedKey.of(navigationEnabledKey), enabled)
            ?.apply()
    }

    actual fun loadStalkerSettings(): LiveTvStalkerSettings =
        preferences?.getString(ProfileScopedKey.of(stalkerSettingsKey), null)
            ?.split('\u001F')
            ?.let { LiveTvStalkerSettings(it.getOrNull(0).orEmpty(), it.getOrNull(1).orEmpty(), it.getOrNull(2).orEmpty(), it.getOrNull(3).orEmpty(), it.getOrNull(4) != "false") }
            ?: LiveTvStalkerSettings()

    actual fun saveStalkerSettings(settings: LiveTvStalkerSettings) {
        preferences?.edit()?.putString(ProfileScopedKey.of(stalkerSettingsKey), listOf(settings.portalUrl, settings.macAddress, settings.username, settings.password, settings.isEnabled).joinToString("\u001F"))?.apply()
    }

    actual fun loadXtreamSettings(): LiveTvXtreamSettings =
        preferences?.getString(ProfileScopedKey.of(xtreamSettingsKey), null)
            ?.split('\u001F')
            ?.let { LiveTvXtreamSettings(it.getOrNull(0).orEmpty(), it.getOrNull(1).orEmpty(), it.getOrNull(2).orEmpty(), it.getOrNull(3) != "false") }
            ?: LiveTvXtreamSettings()

    actual fun saveXtreamSettings(settings: LiveTvXtreamSettings) {
        preferences?.edit()?.putString(ProfileScopedKey.of(xtreamSettingsKey), listOf(settings.serverUrl, settings.username, settings.password, settings.isEnabled).joinToString("\u001F"))?.apply()
    }

    actual fun publishNavigationVisibility(visible: Boolean, sportsHubOnly: Boolean) = Unit

    actual fun loadEpgSourcesBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(epgSourcesBlobKey), null)

    actual fun saveEpgSourcesBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(epgSourcesBlobKey), blob)
            ?.apply()
    }

    actual fun loadEpgAutoDetectEnabled(): Boolean? {
        val preferences = preferences ?: return null
        val key = ProfileScopedKey.of(epgAutoDetectEnabledKey)
        return if (preferences.contains(key)) preferences.getBoolean(key, true) else null
    }

    actual fun saveEpgAutoDetectEnabled(enabled: Boolean) {
        preferences
            ?.edit()
            ?.putBoolean(ProfileScopedKey.of(epgAutoDetectEnabledKey), enabled)
            ?.apply()
    }
}
