package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals

class PersonCreditsTest {
    private val today = "2026-12-31"

    private fun title(id: Int, type: String = "movie", date: String? = "2020-01-01", popularity: Double = 1.0, votes: Int = 100) =
        MetaPreview(
            id = "tmdb:$id",
            type = type,
            name = "Title $id",
            rawReleaseDate = date,
            popularity = popularity,
            voteCount = votes,
        )

    private fun cast(
        item: MetaPreview,
        character: String?,
        genres: List<Int> = emptyList(),
        order: Int? = null,
        episodes: Int? = null,
    ) = PersonCreditSource(item, isCast = true, character = character, genreIds = genres, order = order, episodeCount = episodes)

    private fun crew(item: MetaPreview, department: String, job: String) =
        PersonCreditSource(item, isCast = false, department = department, job = job)

    private fun fieldOf(source: PersonCreditSource) = buildPersonCredits(listOf(source)).single().field

    @Test
    fun castIsSplitIntoActingVoiceAndAppearances() {
        assertEquals(PersonCreditField.Acting, fieldOf(cast(title(1), "Tony Stark")))
        assertEquals(PersonCreditField.Acting, fieldOf(cast(title(1), null)))
        assertEquals(PersonCreditField.Voice, fieldOf(cast(title(1), "Groot (voice)")))
        assertEquals(PersonCreditField.Voice, fieldOf(cast(title(1), "Haku (English version) (voice, uncredited)")))
        assertEquals(PersonCreditField.Voice, fieldOf(cast(title(1, "series"), "Luffy", genres = listOf(16))))
        assertEquals(PersonCreditField.Appearances, fieldOf(cast(title(1), "Self")))
        assertEquals(PersonCreditField.Appearances, fieldOf(cast(title(1), "Tony Stark (archive footage)")))
        assertEquals(PersonCreditField.Appearances, fieldOf(cast(title(1, "series"), "Guest", genres = listOf(10767))))
        assertEquals(PersonCreditField.Acting, fieldOf(cast(title(1, "series"), "Self - Host", genres = listOf(10767))))
        assertEquals(PersonCreditField.Acting, fieldOf(cast(title(1), "Selfridge")))
    }

    @Test
    fun jobsOnOneTitleShareACard() {
        val credits = buildPersonCredits(
            listOf(
                crew(title(1), "Writing", "Screenplay"),
                crew(title(1), "Writing", "Story"),
                crew(title(1), "Directing", "Director"),
                cast(title(1), "Groot (voice)"),
            ),
        )
        assertEquals(
            mapOf(
                PersonCreditField.Writing to listOf("Screenplay", "Story"),
                PersonCreditField.Directing to listOf("Director"),
                PersonCreditField.Voice to listOf("Groot"),
            ),
            credits.associate { it.field to it.roles },
        )
    }

    @Test
    fun aFilmAndASeriesWithTheSameNumberAreBothKept() {
        val credits = buildPersonCredits(listOf(cast(title(7), "A"), cast(title(7, "series"), "B")))
        assertEquals(2, credits.size)
        fun page(type: PersonCreditType) =
            personCreditsPage(credits, PersonCreditField.Acting, type, PersonCreditSort.Popular, today).released.map { it.item.type }
        assertEquals(listOf("series"), page(PersonCreditType.Series))
        assertEquals(listOf("movie"), page(PersonCreditType.Movies))
    }

    @Test
    fun smallRolesDoNotLeadThePopularList() {
        val credits = buildPersonCredits(
            listOf(
                cast(title(1, popularity = 90.0, votes = 9_000), "Man in bar", order = 60),
                cast(title(2, popularity = 40.0, votes = 4_000), "Lead", order = 0),
                cast(title(3, "series", popularity = 200.0, votes = 9_000), "Guest star", episodes = 1),
                cast(title(4, votes = 10, date = "2024-01-01"), "Lead", order = 0),
                cast(title(5, date = "2027-05-01"), "Lead", order = 0),
                cast(title(6, date = null), "Lead", order = 0),
            ),
        )
        fun page(sort: PersonCreditSort) = personCreditsPage(credits, PersonCreditField.Acting, PersonCreditType.All, sort, today)
        assertEquals("tmdb:2", page(PersonCreditSort.Popular).released.first().item.id)
        assertEquals("tmdb:4", page(PersonCreditSort.Latest).released.first().item.id)
        assertEquals("tmdb:6", page(PersonCreditSort.Latest).released.last().item.id)
        assertEquals(listOf("tmdb:5"), page(PersonCreditSort.Popular).upcoming.map { it.item.id })
        assertEquals(listOf("tmdb:2", "tmdb:3", "tmdb:1", "tmdb:4"), personKnownFor(credits, "Acting", today).map { it.id })
    }

    @Test
    fun thePageOpensOnTheRoleThatWasTapped() {
        val credits = buildPersonCredits(
            listOf(
                cast(title(1), "Self"),
                cast(title(2), "Self"),
                cast(title(3), "Self"),
                cast(title(4), "Lead"),
                crew(title(5), "Directing", "Director"),
                crew(title(6), "Production", "Producer"),
                crew(title(7), "Production", "Producer"),
            ),
        )
        val fields = personCreditFields(credits, "Directing")
        assertEquals(
            listOf(PersonCreditField.Directing, PersonCreditField.Production, PersonCreditField.Acting, PersonCreditField.Appearances),
            fields.map { it.first },
        )
        assertEquals(PersonCreditField.Acting, initialPersonCreditField(fields, PersonCreditField.Acting))
        assertEquals(PersonCreditField.Directing, initialPersonCreditField(fields, PersonCreditField.Writing))
        val voices = listOf(PersonCreditField.Acting to 2, PersonCreditField.Voice to 9)
        assertEquals(PersonCreditField.Voice, initialPersonCreditField(voices, PersonCreditField.Acting))
    }
}
