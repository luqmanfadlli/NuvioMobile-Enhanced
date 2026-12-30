package com.nuvio.app.features.library

import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.cloud.CloudTitleMeta
import com.nuvio.app.features.cloud.parseCloudTimestamp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CloudLibrarySortTest {
    private val items = listOf(
        item("undated", "Delta", null),
        item("old", "alpha", 1_000L),
        item("new", "Charlie", 3_000L),
        item("middle", "Bravo", 2_000L),
    )

    @Test
    fun addedSortsKeepUndatedItemsLast() {
        assertEquals(listOf("new", "middle", "old", "undated"), sorted(LibrarySortOption.ADDED_DESC))
        assertEquals(listOf("old", "middle", "new", "undated"), sorted(LibrarySortOption.ADDED_ASC))
    }

    @Test
    fun titleSortsIgnoreCase() {
        assertEquals(listOf("old", "middle", "new", "undated"), sorted(LibrarySortOption.TITLE_ASC))
        assertEquals(listOf("undated", "new", "middle", "old"), sorted(LibrarySortOption.TITLE_DESC))
    }

    @Test
    fun posterViewSortsByMatchedTitle() {
        val metas = mapOf(items[1].stableKey to listOf(CloudTitleMeta(tmdbId = 1, name = "Zulu")))
        val result = items.sortedForCloudLibrary(LibrarySortOption.TITLE_ASC, metas, useMatchedTitles = true)
        assertEquals(listOf("middle", "new", "undated", "old"), result.map { it.id })
    }

    @Test
    fun timestampsFromEveryProviderFormatAreRead() {
        assertEquals(1_715_196_574_000L, parseCloudTimestamp("2024-05-08T19:29:34Z"))
        assertEquals(1_715_196_574_000L, parseCloudTimestamp("2024-05-08T19:29:34+00:00"))
        assertEquals(1_715_196_574_000L, parseCloudTimestamp("2024-05-08 19:29:34"))
        assertEquals(1_715_196_574_000L, parseCloudTimestamp("Wed, 08 May 2024 19:29:34 GMT"))
        assertNull(parseCloudTimestamp("1970-01-01T00:00:00Z"))
        assertNull(parseCloudTimestamp("unknown"))
    }

    private fun sorted(option: LibrarySortOption): List<String> =
        items.sortedForCloudLibrary(option, emptyMap(), useMatchedTitles = false).map { it.id }

    private fun item(id: String, name: String, addedAt: Long?) = CloudLibraryItem(
        providerId = "torbox",
        providerName = "Torbox",
        id = id,
        type = CloudLibraryItemType.File,
        name = name,
        addedAtEpochMs = addedAt,
    )
}
