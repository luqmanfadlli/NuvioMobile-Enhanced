package com.nuvio.app.features.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.anilist.AniListTracker
import com.nuvio.app.features.mdblist.MdbListTracker
import com.nuvio.app.features.publicmetadb.PublicMetaDbTracker
import com.nuvio.app.features.settings.TrackingAdaptivePicker
import com.nuvio.app.features.settings.librarySourceOptions
import com.nuvio.app.features.simkl.SimklAuthRepository
import com.nuvio.app.features.simkl.SimklConnectionMode
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.trakt.TraktAuthRepository
import com.nuvio.app.features.trakt.TraktConnectionMode
import com.nuvio.app.features.wetrakr.WeTrakrTracker
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.trakt_library_source_dialog_subtitle
import nuvio.composeapp.generated.resources.trakt_library_source_dialog_title
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LibrarySavedSourcePicker(
    selectedSource: LibrarySourceMode,
    isTablet: Boolean,
    onConnectClick: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val traktState by TraktAuthRepository.uiState.collectAsStateWithLifecycle()
    val simklState by SimklAuthRepository.uiState.collectAsStateWithLifecycle()
    val mdblistConnected by remember { MdbListTracker.ensureLoaded(); MdbListTracker.isAuthenticated }.collectAsStateWithLifecycle()
    val anilistConnected by remember { AniListTracker.ensureLoaded(); AniListTracker.isAuthenticated }.collectAsStateWithLifecycle()
    val wetrakrConnected by remember { WeTrakrTracker.ensureLoaded(); WeTrakrTracker.isAuthenticated }.collectAsStateWithLifecycle()
    val publicMetaDbConnected by remember { PublicMetaDbTracker.ensureLoaded(); PublicMetaDbTracker.isAuthenticated }.collectAsStateWithLifecycle()
    TrackingAdaptivePicker(
        isTablet = isTablet,
        title = stringResource(Res.string.trakt_library_source_dialog_title),
        subtitle = stringResource(Res.string.trakt_library_source_dialog_subtitle),
        selectedValue = selectedSource,
        options = librarySourceOptions(
            traktConnected = traktState.mode == TraktConnectionMode.CONNECTED,
            simklConnected = simklState.mode == SimklConnectionMode.CONNECTED,
            mdblistConnected = mdblistConnected,
            anilistConnected = anilistConnected,
            wetrakrConnected = wetrakrConnected,
            publicMetaDbConnected = publicMetaDbConnected,
            onConnect = onConnectClick,
        ),
        onSelected = TrackingSettingsRepository::setLibrarySourceMode,
        onDismiss = onDismiss,
    )
}
