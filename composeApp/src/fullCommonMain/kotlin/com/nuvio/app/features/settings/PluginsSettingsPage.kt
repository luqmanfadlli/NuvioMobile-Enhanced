package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.nuvio.app.features.plugins.PluginProviderTestPage
import com.nuvio.app.features.plugins.PluginsSettingsPageContent

internal actual fun LazyListScope.pluginsSettingsContent() {
    item {
        PluginsSettingsPageContent(
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal actual fun PluginProviderTestScreen(
    onBack: () -> Unit,
    initialScraperId: String?,
) {
    PluginProviderTestPage(
        onBack = onBack,
        initialScraperId = initialScraperId,
    )
}
