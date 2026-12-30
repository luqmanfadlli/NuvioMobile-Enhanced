package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.livetv.LiveTvEpgSource
import com.nuvio.app.features.livetv.LiveTvPlaylist
import com.nuvio.app.features.livetv.LiveTvPlaylistType
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.LiveTvStalkerSettings
import com.nuvio.app.features.livetv.LiveTvUiState
import com.nuvio.app.features.livetv.LiveTvXtreamSettings
import com.nuvio.app.features.livetv.rememberLiveTvPlaylistFilePicker
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_remove
import nuvio.composeapp.generated.resources.live_tv_settings_add_local_playlist
import nuvio.composeapp.generated.resources.live_tv_settings_add_url_playlist
import nuvio.composeapp.generated.resources.live_tv_settings_cancel_edit
import nuvio.composeapp.generated.resources.live_tv_settings_configured_playlists
import nuvio.composeapp.generated.resources.live_tv_settings_description
import nuvio.composeapp.generated.resources.live_tv_settings_edit_playlist
import nuvio.composeapp.generated.resources.live_tv_settings_epg_add
import nuvio.composeapp.generated.resources.live_tv_settings_epg_auto_description
import nuvio.composeapp.generated.resources.live_tv_settings_epg_auto_title
import nuvio.composeapp.generated.resources.live_tv_settings_epg_configured
import nuvio.composeapp.generated.resources.live_tv_settings_epg_description
import nuvio.composeapp.generated.resources.live_tv_settings_epg_label
import nuvio.composeapp.generated.resources.live_tv_settings_epg_loading
import nuvio.composeapp.generated.resources.live_tv_settings_epg_name_placeholder
import nuvio.composeapp.generated.resources.live_tv_settings_epg_none
import nuvio.composeapp.generated.resources.live_tv_settings_epg_refresh
import nuvio.composeapp.generated.resources.live_tv_settings_epg_status
import nuvio.composeapp.generated.resources.live_tv_settings_epg_url_placeholder
import nuvio.composeapp.generated.resources.live_tv_settings_navigation_description
import nuvio.composeapp.generated.resources.live_tv_settings_navigation_title
import nuvio.composeapp.generated.resources.live_tv_settings_no_playlists
import nuvio.composeapp.generated.resources.live_tv_settings_pick_file_failed
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_disabled
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_enabled
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_label
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_name_label
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_name_placeholder
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_placeholder
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_source_local
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_type_local
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_type_url
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_url_label
import nuvio.composeapp.generated.resources.live_tv_settings_save_playlist
import nuvio.composeapp.generated.resources.live_tv_settings_section_epg
import nuvio.composeapp.generated.resources.live_tv_settings_section_navigation
import nuvio.composeapp.generated.resources.live_tv_settings_section_playlist
import nuvio.composeapp.generated.resources.live_tv_settings_section_providers
import nuvio.composeapp.generated.resources.live_tv_settings_section_reload
import nuvio.composeapp.generated.resources.live_tv_settings_reload_description
import nuvio.composeapp.generated.resources.live_tv_settings_reload_channels
import nuvio.composeapp.generated.resources.live_tv_settings_reload_channels_loading
import nuvio.composeapp.generated.resources.live_tv_settings_reload_channels_status
import nuvio.composeapp.generated.resources.live_tv_settings_reload_epg
import nuvio.composeapp.generated.resources.live_tv_connect
import nuvio.composeapp.generated.resources.live_tv_disconnect
import nuvio.composeapp.generated.resources.live_tv_password
import nuvio.composeapp.generated.resources.live_tv_stalker_description
import nuvio.composeapp.generated.resources.live_tv_stalker_mac
import nuvio.composeapp.generated.resources.live_tv_stalker_portal
import nuvio.composeapp.generated.resources.live_tv_stalker_title
import nuvio.composeapp.generated.resources.live_tv_username
import nuvio.composeapp.generated.resources.live_tv_xtream_description
import nuvio.composeapp.generated.resources.live_tv_xtream_server
import nuvio.composeapp.generated.resources.live_tv_xtream_title
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.livetv.LiveTvSportsAddonRepository
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nuvio.composeapp.generated.resources.live_tv_settings_section_sports_sources
import nuvio.composeapp.generated.resources.live_tv_sports_hub_navigation_description
import nuvio.composeapp.generated.resources.live_tv_sports_hub_navigation_title
import nuvio.composeapp.generated.resources.live_tv_sports_sources_description
import nuvio.composeapp.generated.resources.live_tv_sports_sources_empty
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.liveTvSettingsContent(
    isTablet: Boolean,
    uiState: LiveTvUiState,
) {
    item {
        SettingsSection(
            title = stringResource(Res.string.live_tv_settings_section_navigation),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                LiveTvNavigationVisibilityRow(
                    isTablet = isTablet,
                    isSportsHubOnly = uiState.isSportsHubOnly,
                    enabled = uiState.isNavigationEnabled,
                    onEnabledChanged = LiveTvRepository::setNavigationEnabled,
                )
            }
        }
    }

    if (uiState.hasPlaylist) {
        item {
            SettingsSection(
                title = stringResource(Res.string.live_tv_settings_section_reload),
                isTablet = isTablet,
            ) {
                SettingsGroup(isTablet = isTablet) {
                    LiveTvManualReloadRow(
                        isTablet = isTablet,
                        uiState = uiState,
                    )
                }
            }
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.live_tv_settings_section_providers),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                LiveTvProviderSettingsRow(isTablet, uiState)
            }
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.live_tv_settings_section_playlist),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                LiveTvPlaylistSourcesRow(
                    isTablet = isTablet,
                    uiState = uiState,
                    onUrlAdded = LiveTvRepository::addPlaylistUrl,
                    onLocalPlaylistAdded = LiveTvRepository::addLocalPlaylist,
                    onPlaylistUpdated = LiveTvRepository::updatePlaylist,
                    onPlaylistEnabledChanged = LiveTvRepository::setPlaylistEnabled,
                    onPlaylistRemoved = LiveTvRepository::removePlaylist,
                )
            }
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.live_tv_settings_section_epg),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                LiveTvEpgSettingsRow(
                    isTablet = isTablet,
                    uiState = uiState,
                )
            }
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.live_tv_settings_section_sports_sources),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                LiveTvSportsSourcesRows(isTablet)
            }
        }
    }
}

@Composable
private fun LiveTvManualReloadRow(
    isTablet: Boolean,
    uiState: LiveTvUiState,
) {
    LaunchedEffect(Unit) {
        LiveTvRepository.ensureChannelsLoaded()
    }
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 16.dp else 14.dp
    val matchedChannelCount = uiState.channels.count { channel -> !uiState.epgPrograms[channel.id].isNullOrEmpty() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.live_tv_settings_reload_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = LiveTvRepository::reloadChannels,
                enabled = !uiState.isLoading,
            ) {
                Text(stringResource(Res.string.live_tv_settings_reload_channels))
            }
            OutlinedButton(
                onClick = LiveTvRepository::reloadEpg,
                enabled = uiState.channels.isNotEmpty() && !uiState.isLoading && !uiState.isEpgLoading,
            ) {
                Text(stringResource(Res.string.live_tv_settings_reload_epg))
            }
        }

        when {
            uiState.isLoading -> Text(
                text = stringResource(Res.string.live_tv_settings_reload_channels_loading),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            uiState.channels.isNotEmpty() -> Text(
                text = stringResource(Res.string.live_tv_settings_reload_channels_status, uiState.channels.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        uiState.errorMessage?.takeIf(String::isNotBlank)?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        when {
            uiState.isEpgLoading -> Text(
                text = stringResource(Res.string.live_tv_settings_epg_loading),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            uiState.channels.isNotEmpty() && !uiState.isLoading -> Text(
                text = stringResource(Res.string.live_tv_settings_epg_status, matchedChannelCount, uiState.channels.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LiveTvEpgSettingsRow(
    isTablet: Boolean,
    uiState: LiveTvUiState,
) {
    LaunchedEffect(Unit) {
        LiveTvRepository.ensureChannelsLoaded()
    }
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 16.dp else 14.dp
    var draftName by rememberSaveable { mutableStateOf("") }
    var draftUrl by rememberSaveable { mutableStateOf("") }
    val normalizedName = draftName.trim()
    val normalizedUrl = draftUrl.trim()
    val matchedChannelCount = uiState.channels.count { channel -> !uiState.epgPrograms[channel.id].isNullOrEmpty() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(Res.string.live_tv_settings_epg_auto_title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = stringResource(Res.string.live_tv_settings_epg_auto_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = uiState.isEpgAutoDetectEnabled,
                onCheckedChange = LiveTvRepository::setEpgAutoDetectEnabled,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(Res.string.live_tv_settings_epg_label),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(Res.string.live_tv_settings_epg_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        OutlinedTextField(
            value = draftName,
            onValueChange = { draftName = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.live_tv_settings_epg_name_placeholder)) },
            colors = liveTvOutlinedTextFieldColors(),
        )

        OutlinedTextField(
            value = draftUrl,
            onValueChange = { draftUrl = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.live_tv_settings_epg_url_placeholder)) },
            colors = liveTvOutlinedTextFieldColors(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    LiveTvRepository.addEpgSource(normalizedName.takeIf(String::isNotBlank), normalizedUrl)
                    draftName = ""
                    draftUrl = ""
                },
                enabled = normalizedUrl.isNotBlank(),
            ) {
                Text(stringResource(Res.string.live_tv_settings_epg_add))
            }
            OutlinedButton(
                onClick = { LiveTvRepository.refreshEpg() },
                enabled = uiState.channels.isNotEmpty() && !uiState.isEpgLoading,
            ) {
                Text(stringResource(Res.string.live_tv_settings_epg_refresh))
            }
        }

        when {
            uiState.isEpgLoading -> Text(
                text = stringResource(Res.string.live_tv_settings_epg_loading),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            uiState.channels.isNotEmpty() -> Text(
                text = stringResource(Res.string.live_tv_settings_epg_status, matchedChannelCount, uiState.channels.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        uiState.epgErrorMessage?.takeIf(String::isNotBlank)?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        Text(
            text = stringResource(Res.string.live_tv_settings_epg_configured),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
        )

        if (uiState.epgSources.isEmpty()) {
            Text(
                text = stringResource(Res.string.live_tv_settings_epg_none),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uiState.epgSources.forEach { source ->
                    LiveTvEpgSourceRow(
                        source = source,
                        onEnabledChanged = { isEnabled -> LiveTvRepository.setEpgSourceEnabled(source.id, isEnabled) },
                        onRemove = { LiveTvRepository.removeEpgSource(source.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTvEpgSourceRow(
    source: LiveTvEpgSource,
    onEnabledChanged: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    val enabledLabel = stringResource(
        if (source.isEnabled) {
            Res.string.live_tv_settings_playlist_enabled
        } else {
            Res.string.live_tv_settings_playlist_disabled
        },
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = source.name,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "($enabledLabel)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (source.isEnabled) {
                            LiveTvPlaylistEnabledColor
                        } else {
                            LiveTvPlaylistDisabledColor
                        },
                        maxLines = 1,
                    )
                }
                Text(
                    text = source.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Switch(
                checked = source.isEnabled,
                onCheckedChange = onEnabledChanged,
            )
        }
        TextButton(onClick = onRemove) {
            Text(stringResource(Res.string.action_remove))
        }
    }
}

@Composable
private fun LiveTvProviderSettingsRow(isTablet: Boolean, uiState: LiveTvUiState) {
    val padding = if (isTablet) 20.dp else 16.dp
    var xtreamServer by rememberSaveable(uiState.xtreamSettings.serverUrl) { mutableStateOf(uiState.xtreamSettings.serverUrl) }
    var xtreamUser by rememberSaveable(uiState.xtreamSettings.username) { mutableStateOf(uiState.xtreamSettings.username) }
    var xtreamPassword by rememberSaveable(uiState.xtreamSettings.password) { mutableStateOf(uiState.xtreamSettings.password) }
    var stalkerPortal by rememberSaveable(uiState.stalkerSettings.portalUrl) { mutableStateOf(uiState.stalkerSettings.portalUrl) }
    var stalkerMac by rememberSaveable(uiState.stalkerSettings.macAddress) { mutableStateOf(uiState.stalkerSettings.macAddress) }
    var stalkerUser by rememberSaveable(uiState.stalkerSettings.username) { mutableStateOf(uiState.stalkerSettings.username) }
    var stalkerPassword by rememberSaveable(uiState.stalkerSettings.password) { mutableStateOf(uiState.stalkerSettings.password) }

    Column(Modifier.fillMaxWidth().padding(padding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.live_tv_xtream_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(stringResource(Res.string.live_tv_xtream_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(xtreamServer, { xtreamServer = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.live_tv_xtream_server)) })
        OutlinedTextField(xtreamUser, { xtreamUser = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.live_tv_username)) })
        OutlinedTextField(xtreamPassword, { xtreamPassword = it }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(Res.string.live_tv_password)) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { LiveTvRepository.saveXtreamSettings(LiveTvXtreamSettings(xtreamServer, xtreamUser, xtreamPassword)) },
                enabled = xtreamServer.isNotBlank() && xtreamUser.isNotBlank() && xtreamPassword.isNotBlank(),
            ) { Text(stringResource(Res.string.live_tv_connect)) }
            if (uiState.xtreamSettings.isConfigured) OutlinedButton(onClick = LiveTvRepository::removeXtream) { Text(stringResource(Res.string.live_tv_disconnect)) }
        }

        HorizontalDivider()
        Text(stringResource(Res.string.live_tv_stalker_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(stringResource(Res.string.live_tv_stalker_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(stalkerPortal, { stalkerPortal = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.live_tv_stalker_portal)) })
        OutlinedTextField(stalkerMac, { stalkerMac = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.live_tv_stalker_mac)) })
        OutlinedTextField(stalkerUser, { stalkerUser = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.live_tv_username)) })
        OutlinedTextField(stalkerPassword, { stalkerPassword = it }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(Res.string.live_tv_password)) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { LiveTvRepository.saveStalkerSettings(LiveTvStalkerSettings(stalkerPortal, stalkerMac, stalkerUser, stalkerPassword)) },
                enabled = stalkerPortal.isNotBlank() && stalkerMac.isNotBlank(),
            ) { Text(stringResource(Res.string.live_tv_connect)) }
            if (uiState.stalkerSettings.isConfigured) OutlinedButton(onClick = LiveTvRepository::removeStalker) { Text(stringResource(Res.string.live_tv_disconnect)) }
        }
    }
}

@Composable
private fun LiveTvNavigationVisibilityRow(
    isTablet: Boolean,
    isSportsHubOnly: Boolean,
    enabled: Boolean,
    onEnabledChanged: (Boolean) -> Unit,
) {
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 16.dp else 14.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(
                    if (isSportsHubOnly) {
                        Res.string.live_tv_sports_hub_navigation_title
                    } else {
                        Res.string.live_tv_settings_navigation_title
                    },
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(
                    if (isSportsHubOnly) {
                        Res.string.live_tv_sports_hub_navigation_description
                    } else {
                        Res.string.live_tv_settings_navigation_description
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = onEnabledChanged,
        )
    }
}

@Composable
private fun LiveTvPlaylistSourcesRow(
    isTablet: Boolean,
    uiState: LiveTvUiState,
    onUrlAdded: (String?, String) -> Unit,
    onLocalPlaylistAdded: (String?, String?, String) -> Unit,
    onPlaylistUpdated: (playlistId: String, name: String, source: String) -> Unit,
    onPlaylistEnabledChanged: (playlistId: String, isEnabled: Boolean) -> Unit,
    onPlaylistRemoved: (String) -> Unit,
) {
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 16.dp else 14.dp
    var draftName by rememberSaveable { mutableStateOf("") }
    var draftUrl by rememberSaveable { mutableStateOf("") }
    var filePickerError by rememberSaveable { mutableStateOf<String?>(null) }
    val normalizedName = draftName.trim()
    val normalizedUrl = draftUrl.trim()
    val fallbackPickFileFailed = stringResource(Res.string.live_tv_settings_pick_file_failed)
    val filePicker = rememberLiveTvPlaylistFilePicker(
        onPlaylistLoaded = { fileName, content ->
            filePickerError = null
            onLocalPlaylistAdded(normalizedName.takeIf(String::isNotBlank), fileName, content)
            draftName = ""
        },
        onError = { message ->
            filePickerError = message.ifBlank { fallbackPickFileFailed }
        },
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(Res.string.live_tv_settings_playlist_label),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(Res.string.live_tv_settings_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        OutlinedTextField(
            value = draftName,
            onValueChange = { draftName = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.live_tv_settings_playlist_name_placeholder)) },
            colors = liveTvOutlinedTextFieldColors(),
        )

        OutlinedTextField(
            value = draftUrl,
            onValueChange = { draftUrl = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.live_tv_settings_playlist_placeholder)) },
            colors = liveTvOutlinedTextFieldColors(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    onUrlAdded(normalizedName.takeIf(String::isNotBlank), normalizedUrl)
                    draftName = ""
                    draftUrl = ""
                },
                enabled = normalizedUrl.isNotBlank(),
            ) {
                Text(stringResource(Res.string.live_tv_settings_add_url_playlist))
            }
            OutlinedButton(
                onClick = filePicker::launch,
                enabled = filePicker.canPickFiles,
            ) {
                Text(stringResource(Res.string.live_tv_settings_add_local_playlist))
            }
        }

        filePickerError?.takeIf(String::isNotBlank)?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        Text(
            text = stringResource(Res.string.live_tv_settings_configured_playlists),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
        )

        if (uiState.playlists.isEmpty()) {
            Text(
                text = stringResource(Res.string.live_tv_settings_no_playlists),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uiState.playlists.forEach { playlist ->
                    LiveTvPlaylistRow(
                        playlist = playlist,
                        onUpdate = { name, source -> onPlaylistUpdated(playlist.id, name, source) },
                        onEnabledChanged = { isEnabled -> onPlaylistEnabledChanged(playlist.id, isEnabled) },
                        onRemove = { onPlaylistRemoved(playlist.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTvPlaylistRow(
    playlist: LiveTvPlaylist,
    onUpdate: (name: String, source: String) -> Unit,
    onEnabledChanged: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    var isEditing by rememberSaveable(playlist.id) { mutableStateOf(false) }
    var draftName by rememberSaveable(playlist.id) { mutableStateOf(playlist.name) }
    var draftSource by rememberSaveable(playlist.id) { mutableStateOf(playlist.source) }
    val sourceLabel = when (playlist.type) {
        LiveTvPlaylistType.Url -> playlist.source
        LiveTvPlaylistType.LocalFile -> stringResource(Res.string.live_tv_settings_playlist_source_local)
    }
    val enabledLabel = stringResource(
        if (playlist.isEnabled) {
            Res.string.live_tv_settings_playlist_enabled
        } else {
            Res.string.live_tv_settings_playlist_disabled
        },
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isEditing) {
            OutlinedTextField(
                value = draftName,
                onValueChange = { draftName = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(Res.string.live_tv_settings_playlist_name_label)) },
                colors = liveTvOutlinedTextFieldColors(),
            )
            if (playlist.type == LiveTvPlaylistType.Url) {
                OutlinedTextField(
                    value = draftSource,
                    onValueChange = { draftSource = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(Res.string.live_tv_settings_playlist_url_label)) },
                    colors = liveTvOutlinedTextFieldColors(),
                )
            } else {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        onUpdate(draftName, draftSource)
                        isEditing = false
                    },
                    enabled = draftName.trim().isNotBlank() && draftSource.trim().isNotBlank(),
                ) {
                    Text(stringResource(Res.string.live_tv_settings_save_playlist))
                }
                OutlinedButton(
                    onClick = {
                        draftName = playlist.name
                        draftSource = playlist.source
                        isEditing = false
                    },
                ) {
                    Text(stringResource(Res.string.live_tv_settings_cancel_edit))
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = playlist.name,
                                modifier = Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "($enabledLabel)",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (playlist.isEnabled) {
                                    LiveTvPlaylistEnabledColor
                                } else {
                                    LiveTvPlaylistDisabledColor
                                },
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = sourceLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Switch(
                        checked = playlist.isEnabled,
                        onCheckedChange = onEnabledChanged,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { isEditing = true }) {
                        Text(stringResource(Res.string.live_tv_settings_edit_playlist))
                    }
                    TextButton(onClick = onRemove) {
                        Text(stringResource(Res.string.action_remove))
                    }
                }
            }
        }
    }
}

private val LiveTvPlaylistEnabledColor = Color(0xFF2E7D32)
private val LiveTvPlaylistDisabledColor = Color(0xFFC62828)

@Composable
private fun liveTvOutlinedTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
)

@Composable
private fun LiveTvSportsSourcesRows(isTablet: Boolean) {
    val addonsState by AddonRepository.uiState.collectAsStateWithLifecycle()
    val state by LiveTvSportsAddonRepository.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(addonsState.addons) {
        LiveTvSportsAddonRepository.syncSources()
    }
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    Text(
        text = stringResource(
            if (state.sources.isEmpty()) Res.string.live_tv_sports_sources_empty
            else Res.string.live_tv_sports_sources_description,
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 14.dp),
    )
    val repeatedNames = state.sources.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys
    state.sources.forEach { source ->
        SettingsGroupDivider(isTablet = isTablet)
        SettingsSwitchRow(
            title = source.name,
            description = if (source.name in repeatedNames) {
                source.manifestUrl.substringAfter("://").substringBefore('/')
            } else {
                ""
            },
            checked = source.enabled,
            isTablet = isTablet,
            onCheckedChange = { enabled -> LiveTvSportsAddonRepository.setEnabled(source, enabled) },
        )
    }
}
