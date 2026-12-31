package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.tmdb.isTalkShowGuestAppearance

enum class PersonCreditField {
    Acting,
    Voice,
    Directing,
    Writing,
    Creator,
    Production,
    Sound,
    Camera,
    Editing,
    Art,
    VisualEffects,
    Lighting,
    Costume,
    Crew,
    Appearances,
}

enum class PersonCreditType { All, Movies, Series }

enum class PersonCreditSort { Popular, Latest }

data class PersonCredit(
    val item: MetaPreview,
    val field: PersonCreditField,
    val roles: List<String>,
    val prominence: Double,
)

internal data class PersonCreditSource(
    val item: MetaPreview,
    val isCast: Boolean,
    val character: String? = null,
    val department: String? = null,
    val job: String? = null,
    val genreIds: List<Int> = emptyList(),
    val order: Int? = null,
    val episodeCount: Int? = null,
)

internal data class PersonCreditsPage(
    val released: List<PersonCredit>,
    val upcoming: List<PersonCredit>,
)

private const val ANIMATION_GENRE_ID = 16
private const val KNOWN_FOR_LIMIT = 10
private const val KNOWN_FOR_MINIMUM = 4
private val voiceMark = Regex("\\s*\\([^()]*\\bvoice\\b[^()]*\\)", RegexOption.IGNORE_CASE)
private val selfRole = Regex("^(self|himself|herself|themselves|themself)\\b", RegexOption.IGNORE_CASE)
private val hostRole = Regex("\\b(co-?)?(host(s|ess)?|presenter|judge)\\b", RegexOption.IGNORE_CASE)
private val archiveRole = Regex("\\barchiv(e|al)\\b", RegexOption.IGNORE_CASE)

internal fun personCreditField(department: String?): PersonCreditField? = when (department?.trim()?.lowercase()) {
    null, "" -> null
    "acting" -> PersonCreditField.Acting
    "directing" -> PersonCreditField.Directing
    "writing" -> PersonCreditField.Writing
    "creator" -> PersonCreditField.Creator
    "production" -> PersonCreditField.Production
    "sound" -> PersonCreditField.Sound
    "camera" -> PersonCreditField.Camera
    "editing" -> PersonCreditField.Editing
    "art" -> PersonCreditField.Art
    "visual effects" -> PersonCreditField.VisualEffects
    "lighting" -> PersonCreditField.Lighting
    "costume & make-up" -> PersonCreditField.Costume
    else -> PersonCreditField.Crew
}

private fun PersonCreditSource.field(): PersonCreditField {
    if (!isCast) return personCreditField(department) ?: PersonCreditField.Crew
    val role = character.orEmpty().trim()
    val isSelf = selfRole.containsMatchIn(role) && !hostRole.containsMatchIn(role)
    return when {
        archiveRole.containsMatchIn(role) || isSelf || isTalkShowGuestAppearance(genreIds, role) -> PersonCreditField.Appearances
        voiceMark.containsMatchIn(role) -> PersonCreditField.Voice
        item.type == "series" && ANIMATION_GENRE_ID in genreIds -> PersonCreditField.Voice
        else -> PersonCreditField.Acting
    }
}

private fun PersonCreditSource.role(): String? =
    (if (isCast) character?.replace(voiceMark, "") else job)?.trim()?.takeIf { it.isNotEmpty() }

private fun prominence(order: Int?, episodeCount: Int?): Double = when {
    episodeCount != null -> (episodeCount / 10.0).coerceIn(0.1, 1.0)
    order != null -> 1.0 / (1.0 + order.coerceAtLeast(0) / 5.0)
    else -> 1.0
}

internal fun buildPersonCredits(sources: List<PersonCreditSource>): List<PersonCredit> =
    sources.groupBy { it.field() to it.item.stableKey() }.map { (key, credits) ->
        val episodes = credits.sumOf { it.episodeCount ?: 0 }.takeIf { it > 0 }
        PersonCredit(
            item = credits.first().item,
            field = key.first,
            roles = credits.mapNotNull { it.role() }.distinct(),
            prominence = prominence(credits.mapNotNull { it.order }.minOrNull(), episodes),
        )
    }

internal fun personCreditFields(
    credits: List<PersonCredit>,
    knownFor: String?,
): List<Pair<PersonCreditField, Int>> {
    val primary = personCreditField(knownFor)
    return credits.groupingBy { it.field }.eachCount().toList().sortedWith(
        compareBy<Pair<PersonCreditField, Int>> { it.first == PersonCreditField.Appearances }
            .thenBy { it.first != primary }
            .thenByDescending { it.second }
            .thenBy { it.first },
    )
}

internal fun initialPersonCreditField(
    fields: List<Pair<PersonCreditField, Int>>,
    requested: PersonCreditField?,
): PersonCreditField? {
    val counts = fields.toMap()
    if (requested == PersonCreditField.Acting) {
        val acting = counts[PersonCreditField.Acting] ?: 0
        val voice = counts[PersonCreditField.Voice] ?: 0
        if (voice > acting) return PersonCreditField.Voice
    }
    return requested?.takeIf { it in counts } ?: fields.firstOrNull()?.first
}

internal fun personKnownFor(credits: List<PersonCredit>, knownFor: String?, todayIsoDate: String): List<MetaPreview> {
    val primary = personCreditField(knownFor) ?: return emptyList()
    val fields = if (primary == PersonCreditField.Acting) setOf(primary, PersonCreditField.Voice) else setOf(primary)
    val released = credits.filter { credit ->
        credit.field in fields && credit.item.rawReleaseDate.let { !it.isNullOrBlank() && it <= todayIsoDate }
    }
    return released
        .sortedByDescending { (it.item.voteCount ?: 0) * it.prominence }
        .map { it.item }
        .distinctBy { it.stableKey() }
        .takeIf { it.size >= KNOWN_FOR_MINIMUM }
        ?.take(KNOWN_FOR_LIMIT)
        .orEmpty()
}

internal fun personCreditsPage(
    credits: List<PersonCredit>,
    field: PersonCreditField?,
    type: PersonCreditType,
    sort: PersonCreditSort,
    todayIsoDate: String,
): PersonCreditsPage {
    val shown = credits.filter { credit ->
        credit.field == field && when (type) {
            PersonCreditType.All -> true
            PersonCreditType.Movies -> credit.item.type == "movie"
            PersonCreditType.Series -> credit.item.type == "series"
        }
    }
    val (upcoming, released) = shown.partition { it.item.rawReleaseDate.orEmpty() > todayIsoDate }
    return PersonCreditsPage(
        released = when (sort) {
            PersonCreditSort.Popular -> released.sortedByDescending { (it.item.popularity ?: 0.0) * it.prominence }
            PersonCreditSort.Latest -> released.sortedByDescending { it.item.rawReleaseDate.orEmpty() }
        },
        upcoming = upcoming.sortedBy { it.item.rawReleaseDate },
    )
}
