package com.nuvio.app.features.watching.sync

import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry

internal fun isNuvioSyncContentType(type: String?): Boolean {
    val normalized = type?.trim()?.lowercase() ?: return false
    return normalized == "movie" || normalized == "series" || normalized == "anime"
}

internal fun WatchProgressEntry.isNuvioSyncEligible(): Boolean =
    isNuvioSyncContentType(parentMetaType) || (parentMetaType.isBlank() && isNuvioSyncContentType(contentType))

internal fun WatchedItem.isNuvioSyncEligible(): Boolean = isNuvioSyncContentType(type)
