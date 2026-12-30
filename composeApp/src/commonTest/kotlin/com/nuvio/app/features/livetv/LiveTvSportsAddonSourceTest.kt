package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveTvSportsAddonSourceTest {
    private val url = "https://addon.example/manifest.json"

    private fun catalog(id: String, type: String = "tv") = LiveTvSportsAddonCatalog(url, "Addon", type, id, id)

    private fun source(catalogs: List<LiveTvSportsAddonCatalog>, overrides: Map<String, Boolean> = emptyMap()) =
        sportsAddonSource(url, "Addon", catalogs, overrides)

    @Test
    fun onlyAddonsWithSportsCatalogsStartEnabled() {
        assertTrue(source(listOf(catalog("news"), catalog("live-events"))).enabled)
        assertFalse(source(listOf(catalog("news"), catalog("movies"))).enabled)
    }

    @Test
    fun earlierCatalogChoicesDecideTheAddonUntilItIsToggled() {
        val events = catalog("live-events")
        val news = catalog("news")

        assertFalse(source(listOf(events), mapOf(events.key to false)).enabled)
        assertTrue(source(listOf(news), mapOf(news.key to true)).enabled)
        assertTrue(source(listOf(events), mapOf(events.key to false, url to true)).enabled)
        assertFalse(source(listOf(events), mapOf(url to false)).enabled)
    }

    @Test
    fun sportsCatalogsComeFirstAndTheListIsLimited() {
        val catalogs = List(150) { catalog("channel-$it") } + catalog("football", type = "sports")
        val kept = source(catalogs).catalogs

        assertEquals(100, kept.size)
        assertEquals("football", kept.first().catalogId)
    }

    @Test
    fun singularAndPluralSportsTypesAreAccepted() {
        listOf("sport", "Sports", "event", "events", "tv", "channel", "channels").forEach { type ->
            assertTrue(isSportsSourceCatalogType(type), type)
        }
        listOf("movie", "series").forEach { type -> assertFalse(isSportsSourceCatalogType(type), type) }
        assertTrue(source(listOf(catalog("football", type = "sport"))).enabled)
    }
}
