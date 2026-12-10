package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.cloud.WebDavConnection
import com.nuvio.app.features.cloud.WebDavException
import com.nuvio.app.features.cloud.WebDavRepository
import com.nuvio.app.features.cloud.normalizeWebDavUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.webdav_add
import nuvio.composeapp.generated.resources.webdav_add_description
import nuvio.composeapp.generated.resources.webdav_empty
import nuvio.composeapp.generated.resources.webdav_error_auth
import nuvio.composeapp.generated.resources.webdav_error_failed
import nuvio.composeapp.generated.resources.webdav_error_not_found
import nuvio.composeapp.generated.resources.webdav_error_url
import nuvio.composeapp.generated.resources.webdav_name
import nuvio.composeapp.generated.resources.webdav_name_hint
import nuvio.composeapp.generated.resources.webdav_password
import nuvio.composeapp.generated.resources.webdav_remove
import nuvio.composeapp.generated.resources.webdav_save
import nuvio.composeapp.generated.resources.webdav_saved
import nuvio.composeapp.generated.resources.webdav_section_connected
import nuvio.composeapp.generated.resources.webdav_sheet_add_title
import nuvio.composeapp.generated.resources.webdav_sheet_edit_title
import nuvio.composeapp.generated.resources.webdav_sheet_subtitle
import nuvio.composeapp.generated.resources.webdav_testing
import nuvio.composeapp.generated.resources.webdav_url
import nuvio.composeapp.generated.resources.webdav_url_hint
import nuvio.composeapp.generated.resources.webdav_username
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.webDavSettingsContent(isTablet: Boolean) {
    item {
        val connections by remember {
            WebDavRepository.reload()
            WebDavRepository.connections
        }.collectAsStateWithLifecycle()
        var editing by remember { mutableStateOf<WebDavConnection?>(null) }
        var adding by remember { mutableStateOf(false) }

        SettingsSection(
            title = stringResource(Res.string.webdav_section_connected),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                if (connections.isEmpty()) {
                    Text(
                        text = stringResource(Res.string.webdav_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.nuvio.colors.textMuted,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    )
                }
                connections.forEachIndexed { index, connection ->
                    if (index > 0) SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        title = connection.name,
                        description = connection.url,
                        icon = Icons.Rounded.FolderShared,
                        isTablet = isTablet,
                        onClick = { editing = connection },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(NuvioTokens.Space.s16))
        SettingsGroup(isTablet = isTablet) {
            SettingsNavigationRow(
                title = stringResource(Res.string.webdav_add),
                description = stringResource(Res.string.webdav_add_description),
                icon = Icons.Rounded.Add,
                isTablet = isTablet,
                onClick = { adding = true },
            )
        }

        if (adding || editing != null) {
            WebDavConnectionSheet(
                existing = editing,
                onDismiss = {
                    adding = false
                    editing = null
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WebDavConnectionSheet(
    existing: WebDavConnection?,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    var url by rememberSaveable { mutableStateOf(existing?.url.orEmpty()) }
    var username by rememberSaveable { mutableStateOf(existing?.username.orEmpty()) }
    var password by remember { mutableStateOf(existing?.password.orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val invalidUrlMessage = stringResource(Res.string.webdav_error_url)
    val canSave = !saving && url.isNotBlank()

    fun save() {
        if (!canSave) return
        val normalizedUrl = normalizeWebDavUrl(url)
        if (normalizedUrl == null) {
            error = invalidUrlMessage
            return
        }
        val connection = WebDavConnection(
            id = existing?.id ?: WebDavRepository.newId(),
            name = name.trim().ifBlank { normalizedUrl.substringAfter("://").substringBefore('/') },
            url = normalizedUrl,
            username = username.trim(),
            password = password,
        )
        saving = true
        error = null
        scope.launch {
            try {
                WebDavRepository.test(connection).getOrThrow()
                WebDavRepository.save(connection)
                NuvioToastController.show(getString(Res.string.webdav_saved, connection.name))
                dismissNuvioBottomSheet(sheetState) { onDismiss() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: WebDavException) {
                error = when (failure.status) {
                    401, 403 -> getString(Res.string.webdav_error_auth)
                    404, 405 -> getString(Res.string.webdav_error_not_found)
                    else -> getString(Res.string.webdav_error_failed, failure.message.orEmpty())
                }
            } catch (failure: Exception) {
                error = getString(Res.string.webdav_error_failed, failure.message.orEmpty())
            } finally {
                saving = false
            }
        }
    }

    NuvioModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(
                    start = tokens.spacing.sheetPadding,
                    end = tokens.spacing.sheetPadding,
                    bottom = tokens.spacing.sheetPadding,
                ),
        ) {
            SheetHeader(
                title = stringResource(
                    if (existing == null) Res.string.webdav_sheet_add_title else Res.string.webdav_sheet_edit_title,
                ),
                subtitle = stringResource(Res.string.webdav_sheet_subtitle),
            )
            Spacer(modifier = Modifier.height(NuvioTokens.Space.s20))
            Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                    singleLine = true,
                    label = { Text(stringResource(Res.string.webdav_name)) },
                    placeholder = { Text(stringResource(Res.string.webdav_name_hint)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    shape = tokens.shapes.button,
                    colors = sheetFieldColors(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                    singleLine = true,
                    label = { Text(stringResource(Res.string.webdav_url)) },
                    placeholder = { Text(stringResource(Res.string.webdav_url_hint)) },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                    shape = tokens.shapes.button,
                    colors = sheetFieldColors(),
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = {
                        username = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                    singleLine = true,
                    label = { Text(stringResource(Res.string.webdav_username)) },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next,
                    ),
                    shape = tokens.shapes.button,
                    colors = sheetFieldColors(),
                )
                SettingsSecretTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        error = null
                    },
                    label = stringResource(Res.string.webdav_password),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                    shape = tokens.shapes.button,
                    colors = sheetFieldColors(),
                    imeAction = ImeAction.Done,
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
            }
            error?.let { message ->
                Spacer(modifier = Modifier.height(NuvioTokens.Space.s10))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.danger,
                )
            }
            Spacer(modifier = Modifier.height(NuvioTokens.Space.s20))
            Button(
                onClick = ::save,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(NuvioTokens.Space.s56),
                enabled = canSave,
                shape = tokens.shapes.button,
                colors = ButtonDefaults.buttonColors(
                    containerColor = tokens.colors.accent,
                    contentColor = tokens.colors.onAccent,
                ),
            ) {
                if (saving) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NuvioLoadingIndicator(
                            modifier = Modifier.size(tokens.icons.sm),
                            color = tokens.colors.onAccent,
                        )
                        Text(stringResource(Res.string.webdav_testing))
                    }
                } else {
                    Text(stringResource(Res.string.webdav_save))
                }
            }
            if (existing != null) {
                Spacer(modifier = Modifier.height(NuvioTokens.Space.s8))
                TextButton(
                    onClick = {
                        WebDavRepository.remove(existing.id)
                        scope.launch { dismissNuvioBottomSheet(sheetState) { onDismiss() } }
                    },
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(Res.string.webdav_remove),
                        color = tokens.colors.danger,
                    )
                }
            }
        }
    }
}
