package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable

internal actual fun LazyListScope.pluginsSettingsContent() = Unit

@Composable
internal actual fun PluginProviderTestScreen(
    onBack: () -> Unit,
    initialScraperId: String?,
) = Unit
