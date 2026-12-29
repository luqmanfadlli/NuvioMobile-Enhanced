package com.nuvio.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.nuvio.app.core.ui.collectMappedAsState
import com.nuvio.app.features.livetv.LiveTvRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_nav_live_tv
import nuvio.composeapp.generated.resources.live_tv_section_sports_hub
import org.jetbrains.compose.resources.stringResource

internal class LiveTvNavigationTab(val label: String, val isSportsHub: Boolean)

@Composable
internal fun rememberLiveTvNavigationTab(): LiveTvNavigationTab {
    val isSportsHub by remember { LiveTvRepository.uiState }.collectMappedAsState { it.isSportsHubOnly }
    val label = stringResource(
        if (isSportsHub) Res.string.live_tv_section_sports_hub else Res.string.compose_nav_live_tv,
    )
    return remember(label, isSportsHub) { LiveTvNavigationTab(label, isSportsHub) }
}
