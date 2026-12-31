package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.ui.AppFont
import com.nuvio.app.core.ui.rememberAppFontFilePicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_appearance_custom_font
import nuvio.composeapp.generated.resources.settings_appearance_custom_font_add
import nuvio.composeapp.generated.resources.settings_appearance_custom_font_default
import nuvio.composeapp.generated.resources.settings_appearance_custom_font_error
import nuvio.composeapp.generated.resources.settings_appearance_custom_font_hint
import nuvio.composeapp.generated.resources.settings_appearance_custom_font_remove
import org.jetbrains.compose.resources.stringResource

private fun logFontFailure(error: Throwable) {
    InAppLogger.warn("Fonts", "app font import failed: ${error.message ?: error::class.simpleName}")
}

@Composable
internal fun AppFontSettingsRow(isTablet: Boolean) {
    val scope = rememberCoroutineScope()
    val revision by AppFont.revision.collectAsState()
    var installedName by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(revision) {
        installedName = withContext(Dispatchers.Default) { AppFont.installedName() }
    }

    val pickFont = rememberAppFontFilePicker { result ->
        val picked = result.getOrNull()
        if (picked == null) {
            failed = true
            result.exceptionOrNull()?.let(::logFontFailure)
        } else {
            scope.launch {
                val installed = withContext(Dispatchers.Default) {
                    runCatching { AppFont.install(picked.name, picked.bytes) }
                }
                failed = installed.isFailure
                installed.exceptionOrNull()?.let(::logFontFailure)
            }
        }
    }

    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 16.dp else 14.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(Res.string.settings_appearance_custom_font),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = installedName ?: stringResource(Res.string.settings_appearance_custom_font_default),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    failed = false
                    pickFont()
                },
            ) {
                Text(stringResource(Res.string.settings_appearance_custom_font_add))
            }
            if (installedName != null) {
                OutlinedButton(
                    onClick = {
                        failed = false
                        scope.launch { withContext(Dispatchers.Default) { AppFont.remove() } }
                    },
                ) {
                    Text(stringResource(Res.string.settings_appearance_custom_font_remove))
                }
            }
        }
        Text(
            text = stringResource(Res.string.settings_appearance_custom_font_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (failed) {
            Text(
                text = stringResource(Res.string.settings_appearance_custom_font_error),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
