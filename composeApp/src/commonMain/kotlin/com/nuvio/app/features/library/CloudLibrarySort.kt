package com.nuvio.app.features.library

import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudTitleMeta

internal val CloudLibrarySortOptions = listOf(
    LibrarySortOption.ADDED_DESC,
    LibrarySortOption.ADDED_ASC,
    LibrarySortOption.TITLE_ASC,
    LibrarySortOption.TITLE_DESC,
)

internal fun List<CloudLibraryItem>.sortedForCloudLibrary(
    option: LibrarySortOption,
    metasByItem: Map<String, List<CloudTitleMeta>>,
    useMatchedTitles: Boolean,
): List<CloudLibraryItem> {
    fun titleKey(item: CloudLibraryItem): String {
        val matchedTitle = if (useMatchedTitles) {
            metasByItem[item.stableKey]?.firstOrNull()?.name?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        return (matchedTitle ?: item.name).trim().lowercase()
    }
    return when (option) {
        LibrarySortOption.ADDED_ASC ->
            sortedWith(compareBy<CloudLibraryItem, Long?>(nullsLast()) { it.addedAtEpochMs })
        LibrarySortOption.TITLE_ASC ->
            map { titleKey(it) to it }.sortedBy { it.first }.map { it.second }
        LibrarySortOption.TITLE_DESC ->
            map { titleKey(it) to it }.sortedByDescending { it.first }.map { it.second }
        else ->
            sortedWith(compareBy<CloudLibraryItem, Long?>(nullsLast(reverseOrder())) { it.addedAtEpochMs })
    }
}
