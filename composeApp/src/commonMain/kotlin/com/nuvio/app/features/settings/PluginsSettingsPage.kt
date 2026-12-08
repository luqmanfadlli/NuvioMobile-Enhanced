package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable

internal expect fun LazyListScope.pluginsSettingsContent()

@Composable
internal expect fun PluginProviderTestScreen(
    onBack: () -> Unit,
    initialScraperId: String?,
)
