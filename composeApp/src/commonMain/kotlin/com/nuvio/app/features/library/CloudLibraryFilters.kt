package com.nuvio.app.features.library

import androidx.compose.runtime.Composable
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudTitleMeta
import com.nuvio.app.features.cloud.cloudTitleFiles
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.library_filter_genre
import nuvio.composeapp.generated.resources.library_filter_sort
import nuvio.composeapp.generated.resources.library_filter_type
import nuvio.composeapp.generated.resources.library_filter_watched
import nuvio.composeapp.generated.resources.library_filter_year
import nuvio.composeapp.generated.resources.library_type_all
import nuvio.composeapp.generated.resources.media_movies
import nuvio.composeapp.generated.resources.media_series
import org.jetbrains.compose.resources.stringResource

internal enum class CloudMediaType { Movie, Series }

internal data class CloudLibraryMetaFilter(
    val mediaType: CloudMediaType? = null,
    val genreId: Int? = null,
    val year: Int? = null,
    val watched: LibraryWatchedFilter = LibraryWatchedFilter.ALL,
) {
    val isActive: Boolean
        get() = mediaType != null || genreId != null || year != null || watched != LibraryWatchedFilter.ALL
}

internal data class CloudLibraryFacets(
    val genres: List<Pair<Int, Int>>,
    val years: List<Pair<Int, Int>>,
)

internal val CloudTitleMeta.mediaType: CloudMediaType
    get() = if (type == "series") CloudMediaType.Series else CloudMediaType.Movie

internal fun CloudLibraryItem.titleMetas(metas: Map<String, CloudTitleMeta>): List<CloudTitleMeta> =
    cloudTitleFiles()
        .mapNotNull { titleFile -> titleFile.parsed?.let { metas[it.lookupKey] }?.takeIf { it.found } }
        .distinctBy { it.contentId }

internal fun CloudTitleMeta.matches(
    filter: CloudLibraryMetaFilter,
    isWatched: (CloudTitleMeta) -> Boolean,
): Boolean =
    (filter.mediaType == null || mediaType == filter.mediaType) &&
        (filter.genreId == null || genreIds.orEmpty().contains(filter.genreId)) &&
        (filter.year == null || year == filter.year) &&
        when (filter.watched) {
            LibraryWatchedFilter.ALL -> true
            LibraryWatchedFilter.WATCHED -> isWatched(this)
            LibraryWatchedFilter.UNWATCHED -> !isWatched(this)
        }

internal fun List<CloudLibraryItem>.filterByMeta(
    metasByItem: Map<String, List<CloudTitleMeta>>,
    filter: CloudLibraryMetaFilter,
    isWatched: (CloudTitleMeta) -> Boolean,
): List<CloudLibraryItem> {
    if (!filter.isActive) return this
    return filter { item -> metasByItem[item.stableKey].orEmpty().any { it.matches(filter, isWatched) } }
}

internal fun cloudLibraryFacets(
    items: List<CloudLibraryItem>,
    metasByItem: Map<String, List<CloudTitleMeta>>,
    filter: CloudLibraryMetaFilter,
    isWatched: (CloudTitleMeta) -> Boolean,
): CloudLibraryFacets {
    val metas = items.flatMap { metasByItem[it.stableKey].orEmpty() }.distinctBy { it.contentId }
    val forGenres = metas.filter { it.matches(filter.copy(genreId = null), isWatched) }
    val forYears = metas.filter { it.matches(filter.copy(year = null), isWatched) }
    return CloudLibraryFacets(
        genres = forGenres.flatMap { it.genreIds.orEmpty() }
            .groupingBy { it }.eachCount().toList(),
        years = forYears.mapNotNull { it.year }
            .groupingBy { it }.eachCount().toList().sortedByDescending { it.first },
    )
}

@Composable
internal fun CloudLibraryMetaFilterChips(
    filter: CloudLibraryMetaFilter,
    facets: CloudLibraryFacets,
    genreNames: Map<Int, String>,
    sortOption: LibrarySortOption,
    onSortSelected: (LibrarySortOption) -> Unit,
    onFilterChange: (CloudLibraryMetaFilter) -> Unit,
) {
    val allLabel = stringResource(Res.string.library_type_all)
    val moviesLabel = stringResource(Res.string.media_movies)
    val seriesLabel = stringResource(Res.string.media_series)
    val typeLabel = when (filter.mediaType) {
        CloudMediaType.Movie -> moviesLabel
        CloudMediaType.Series -> seriesLabel
        null -> allLabel
    }
    NuvioDropdownChip(
        title = stringResource(Res.string.library_filter_type),
        label = typeLabel,
        selectedKey = filter.mediaType?.name.orEmpty(),
        options = listOf(
            NuvioDropdownOption(key = "", label = allLabel),
            NuvioDropdownOption(key = CloudMediaType.Movie.name, label = moviesLabel),
            NuvioDropdownOption(key = CloudMediaType.Series.name, label = seriesLabel),
        ),
        onSelected = { option ->
            onFilterChange(filter.copy(mediaType = CloudMediaType.entries.firstOrNull { it.name == option.key }))
        },
    )
    NuvioDropdownChip(
        title = stringResource(Res.string.library_filter_sort),
        label = librarySortOptionLabel(sortOption),
        selectedKey = sortOption.name,
        options = CloudLibrarySortOptions.map { option ->
            NuvioDropdownOption(key = option.name, label = librarySortOptionLabel(option))
        },
        onSelected = { option ->
            CloudLibrarySortOptions.firstOrNull { it.name == option.key }?.let(onSortSelected)
        },
    )
    val namedGenres = facets.genres
        .mapNotNull { (id, count) -> genreNames[id]?.let { Triple(id, it, count) } }
        .sortedBy { it.second.lowercase() }
    if (namedGenres.isNotEmpty() || filter.genreId != null) {
        val genreTitle = stringResource(Res.string.library_filter_genre)
        NuvioDropdownChip(
            title = genreTitle,
            label = "$genreTitle: ${filter.genreId?.let { genreNames[it] } ?: allLabel}",
            selectedKey = filter.genreId?.toString().orEmpty(),
            options = listOf(NuvioDropdownOption(key = "", label = allLabel)) +
                namedGenres.map { (id, name, count) -> NuvioDropdownOption(key = id.toString(), label = "$name ($count)") },
            onSelected = { option -> onFilterChange(filter.copy(genreId = option.key.toIntOrNull())) },
        )
    }
    if (facets.years.isNotEmpty() || filter.year != null) {
        val yearTitle = stringResource(Res.string.library_filter_year)
        NuvioDropdownChip(
            title = yearTitle,
            label = "$yearTitle: ${filter.year ?: allLabel}",
            selectedKey = filter.year?.toString().orEmpty(),
            options = listOf(NuvioDropdownOption(key = "", label = allLabel)) +
                facets.years.map { (year, count) -> NuvioDropdownOption(key = year.toString(), label = "$year ($count)") },
            onSelected = { option -> onFilterChange(filter.copy(year = option.key.toIntOrNull())) },
        )
    }
    val watchedTitle = stringResource(Res.string.library_filter_watched)
    NuvioDropdownChip(
        title = watchedTitle,
        label = "$watchedTitle: ${libraryWatchedFilterLabel(filter.watched)}",
        selectedKey = filter.watched.name,
        options = LibraryWatchedFilter.entries.map { option ->
            NuvioDropdownOption(key = option.name, label = libraryWatchedFilterLabel(option))
        },
        onSelected = { option ->
            LibraryWatchedFilter.entries.firstOrNull { it.name == option.key }
                ?.let { onFilterChange(filter.copy(watched = it)) }
        },
    )
}
