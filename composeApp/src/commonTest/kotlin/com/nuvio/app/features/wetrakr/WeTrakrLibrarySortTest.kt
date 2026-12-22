package com.nuvio.app.features.wetrakr

import com.nuvio.app.features.library.LibrarySortOption
import com.nuvio.app.features.library.LibrarySourceMode
import com.nuvio.app.features.library.sortLibraryItems
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class WeTrakrLibrarySortTest {
    private val planningKey = "wetrakr:status:planning"

    @Test
    fun planningEntriesReadTheAddedDateFromInteractions() {
        assertEquals(1_715_196_574_000L, entry(row(1, "Alpha", "2024-05-08T19:29:34.000Z")).addedAtEpochMs)
    }

    @Test
    fun trackingDateOfAnotherStatusIsIgnored() {
        assertEquals(0L, entry(row(1, "Alpha", "2024-05-08T19:29:34.000Z", status = "watched")).addedAtEpochMs)
    }

    @Test
    fun addedAndTrackerSortsFollowTheAddedDate() {
        val projection = projection(
            row(1, "Alpha", "2024-05-02T00:00:00.000Z"),
            row(2, "Bravo", "2024-05-03T00:00:00.000Z"),
            row(3, "Charlie", "2024-05-01T00:00:00.000Z"),
        )
        assertEquals(listOf("Bravo", "Alpha", "Charlie"), projection.sorted(LibrarySortOption.DEFAULT))
        assertEquals(listOf("Bravo", "Alpha", "Charlie"), projection.sorted(LibrarySortOption.ADDED_DESC))
        assertEquals(listOf("Charlie", "Alpha", "Bravo"), projection.sorted(LibrarySortOption.ADDED_ASC))
    }

    @Test
    fun entriesWithoutDatesKeepTheOrderOfTheApi() {
        val projection = projection(row(3, "Charlie", null), row(1, "Alpha", null), row(2, "Bravo", null))
        assertEquals(listOf("Charlie", "Alpha", "Bravo"), projection.sorted(LibrarySortOption.DEFAULT))
        assertEquals(listOf("Charlie", "Alpha", "Bravo"), projection.sorted(LibrarySortOption.ADDED_DESC))
        assertEquals(listOf("Bravo", "Alpha", "Charlie"), projection.sorted(LibrarySortOption.ADDED_ASC))
    }

    private fun WeTrakrProjection.sorted(option: LibrarySortOption): List<String> {
        val order = when (option) {
            LibrarySortOption.ADDED_DESC, LibrarySortOption.ADDED_ASC ->
                addedOrder(planningKey, option == LibrarySortOption.ADDED_DESC)
                    ?.withIndex()?.associate { (index, key) -> key to index }
            else -> null
        }
        return sortLibraryItems(
            items = librarySections.single().items,
            selected = option,
            sourceMode = LibrarySourceMode.WETRAKR,
            listKey = planningKey,
            providerOrder = order,
        ).map { it.name }
    }

    private fun projection(vararg rows: JsonObject) =
        WeTrakrProjection(WeTrakrSyncSnapshot(userId = 1L, entries = rows.map(::entry)))

    private fun entry(row: JsonObject): WeTrakrListEntry =
        requireNotNull(parseWeTrakrListEntry(row, WeTrakrStatus.PLANNING, WeTrakrMediaType.MOVIE))

    private fun row(id: Int, title: String, trackedAt: String?, status: String = "planning"): JsonObject {
        val interactions = trackedAt?.let {
            ""","interactions":{"user":{"tracking":{"last":{"status":"$status","tracked_at":"$it"}}}}"""
        }.orEmpty()
        return weTrakrJson.parseToJsonElement(
            """{"id":$id,"type":"movie","title":"$title","ids":{"tmdb":$id}$interactions}""",
        ) as JsonObject
    }
}
