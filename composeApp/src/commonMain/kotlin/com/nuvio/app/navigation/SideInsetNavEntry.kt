package com.nuvio.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import com.nuvio.app.core.ui.LocalNavigationSideInset

internal fun sideInsetNavEntry(key: NavKey, entry: NavEntry<NavKey>): NavEntry<NavKey> =
    NavEntry(key = key, contentKey = entry.contentKey, metadata = entry.metadata) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(LocalNavigationSideInset.current),
            propagateMinConstraints = true,
        ) {
            entry.Content()
        }
    }
