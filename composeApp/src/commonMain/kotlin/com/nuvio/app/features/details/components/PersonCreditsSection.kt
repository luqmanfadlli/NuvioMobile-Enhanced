package com.nuvio.app.features.details.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.details.PersonCredit
import com.nuvio.app.features.details.PersonCreditField
import com.nuvio.app.features.details.PersonCreditSort
import com.nuvio.app.features.details.PersonCreditType
import com.nuvio.app.features.details.PersonDetail
import com.nuvio.app.features.details.initialPersonCreditField
import com.nuvio.app.features.details.personCreditFields
import com.nuvio.app.features.details.personCreditsPage
import com.nuvio.app.features.details.personKnownFor
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.PosterGridRow
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.collections_tab_all
import nuvio.composeapp.generated.resources.media_movies
import nuvio.composeapp.generated.resources.media_series
import nuvio.composeapp.generated.resources.person_credit_as
import nuvio.composeapp.generated.resources.person_credit_field_acting
import nuvio.composeapp.generated.resources.person_credit_field_appearances
import nuvio.composeapp.generated.resources.person_credit_field_art
import nuvio.composeapp.generated.resources.person_credit_field_camera
import nuvio.composeapp.generated.resources.person_credit_field_costume
import nuvio.composeapp.generated.resources.person_credit_field_creator
import nuvio.composeapp.generated.resources.person_credit_field_crew
import nuvio.composeapp.generated.resources.person_credit_field_directing
import nuvio.composeapp.generated.resources.person_credit_field_editing
import nuvio.composeapp.generated.resources.person_credit_field_lighting
import nuvio.composeapp.generated.resources.person_credit_field_production
import nuvio.composeapp.generated.resources.person_credit_field_sound
import nuvio.composeapp.generated.resources.person_credit_field_visual_effects
import nuvio.composeapp.generated.resources.person_credit_field_voice
import nuvio.composeapp.generated.resources.person_credit_field_writing
import nuvio.composeapp.generated.resources.person_credits_known_for
import nuvio.composeapp.generated.resources.person_latest
import nuvio.composeapp.generated.resources.person_popular
import nuvio.composeapp.generated.resources.person_upcoming
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val GridSpacing = 12.dp
private val GridPosterMinWidth = 130.dp
private const val GRID_MIN_COLUMNS = 3

internal fun personCreditColumns(availableWidth: Dp): Int =
    ((availableWidth + GridSpacing) / (GridPosterMinWidth + GridSpacing)).toInt().coerceAtLeast(GRID_MIN_COLUMNS)

@Stable
internal class PersonCreditsState(
    private val credits: List<PersonCredit>,
    knownForDepartment: String?,
    requestedField: PersonCreditField?,
    private val todayIsoDate: String,
    pickedField: MutableState<String?>,
    pickedType: MutableState<String>,
    pickedSort: MutableState<String>,
) {
    private var pickedFieldName by pickedField
    private var pickedTypeName by pickedType
    private var pickedSortName by pickedSort
    private val initialField: PersonCreditField?
    val fields = personCreditFields(credits, knownForDepartment)
    val knownFor = personKnownFor(credits, knownForDepartment, todayIsoDate)

    init {
        initialField = initialPersonCreditField(fields, requestedField)
    }

    var field: PersonCreditField?
        get() = fields.firstOrNull { it.first.name == pickedFieldName }?.first ?: initialField
        set(value) {
            pickedFieldName = value?.name
        }

    val hasBothTypes by derivedStateOf {
        credits.filter { it.field == field }.distinctBy { it.item.type }.size > 1
    }

    var type: PersonCreditType
        get() = PersonCreditType.entries.firstOrNull { it.name == pickedTypeName && hasBothTypes } ?: PersonCreditType.All
        set(value) {
            pickedTypeName = value.name
        }

    var sort: PersonCreditSort
        get() = PersonCreditSort.entries.firstOrNull { it.name == pickedSortName } ?: PersonCreditSort.Popular
        set(value) {
            pickedSortName = value.name
        }

    val page by derivedStateOf { personCreditsPage(credits, field, type, sort, todayIsoDate) }
}

@Composable
internal fun rememberPersonCreditsState(person: PersonDetail, requestedField: PersonCreditField?): PersonCreditsState {
    val pickedField = rememberSaveable { mutableStateOf<String?>(null) }
    val pickedType = rememberSaveable { mutableStateOf(PersonCreditType.All.name) }
    val pickedSort = rememberSaveable { mutableStateOf(PersonCreditSort.Popular.name) }
    return remember(person, requestedField) {
        PersonCreditsState(
            credits = person.credits,
            knownForDepartment = person.knownFor,
            requestedField = requestedField,
            todayIsoDate = CurrentDateProvider.todayIsoDate(),
            pickedField = pickedField,
            pickedType = pickedType,
            pickedSort = pickedSort,
        )
    }
}

internal fun LazyListScope.personCreditsSections(
    state: PersonCreditsState,
    columns: Int,
    startPadding: Dp,
    endPadding: Dp,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    onOpenMeta: (MetaPreview) -> Unit,
) {
    if (state.knownFor.isNotEmpty()) {
        item(key = "known-for", contentType = "rail") {
            DetailPosterRailSection(
                title = stringResource(Res.string.person_credits_known_for),
                items = state.knownFor,
                watchedKeys = watchedKeys,
                modifier = Modifier.padding(top = 24.dp),
                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                headerHorizontalPadding = startPadding,
                onPosterClick = onOpenMeta,
            )
        }
    }
    if (state.fields.isEmpty()) return
    item(key = "filters", contentType = "filters") {
        PersonCreditFilters(state = state, startPadding = startPadding, endPadding = endPadding)
    }
    val page = state.page
    if (page.upcoming.isNotEmpty()) {
        item(key = "upcoming", contentType = "rail") {
            DetailPosterRailSection(
                title = stringResource(Res.string.person_upcoming),
                items = page.upcoming.map { it.item },
                watchedKeys = watchedKeys,
                modifier = Modifier.padding(bottom = 16.dp),
                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                headerHorizontalPadding = startPadding,
                onPosterClick = onOpenMeta,
            )
        }
    }
    items(
        items = page.released.chunked(columns),
        key = { row -> "credits:${row.first().item.stableKey()}" },
        contentType = { "credits" },
    ) { row ->
        val roles = remember(row) { row.associateBy { it.item.stableKey() } }
        PosterGridRow(
            items = row.map { it.item },
            columns = columns,
            modifier = Modifier.padding(start = startPadding, end = endPadding, bottom = 14.dp),
            watchedKeys = watchedKeys,
            fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
            onPosterClick = onOpenMeta,
            extraLabel = { item -> roles[item.stableKey()]?.roleLabel() },
        )
    }
}

@Composable
private fun PersonCredit.roleLabel(): String? {
    if (roles.isEmpty()) return null
    val names = roles.joinToString(", ")
    return when (field) {
        PersonCreditField.Acting, PersonCreditField.Voice -> stringResource(Res.string.person_credit_as, names)
        else -> names
    }
}

@Composable
private fun PersonCreditFilters(state: PersonCreditsState, startPadding: Dp, endPadding: Dp) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val rowPadding = PaddingValues(start = startPadding, end = endPadding)
        LazyRow(contentPadding = rowPadding, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.fields, key = { it.first.name }) { (field, count) ->
                Chip(
                    label = "${stringResource(field.labelRes)} · $count",
                    selected = field == state.field,
                    onClick = { state.field = field },
                )
            }
        }
        LazyRow(
            contentPadding = rowPadding,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.hasBothTypes) {
                items(PersonCreditType.entries, key = { it.name }) { type ->
                    Chip(
                        label = stringResource(type.labelRes),
                        selected = type == state.type,
                        onClick = { state.type = type },
                    )
                }
                item(key = "divider") {
                    Box(Modifier.width(1.dp).height(20.dp).background(MaterialTheme.nuvio.colors.borderStrong))
                }
            }
            items(PersonCreditSort.entries, key = { it.name }) { sort ->
                Chip(
                    label = stringResource(sort.labelRes),
                    selected = sort == state.sort,
                    onClick = { state.sort = sort },
                )
            }
        }
    }
}

private val PersonCreditType.labelRes: StringResource
    get() = when (this) {
        PersonCreditType.All -> Res.string.collections_tab_all
        PersonCreditType.Movies -> Res.string.media_movies
        PersonCreditType.Series -> Res.string.media_series
    }

private val PersonCreditSort.labelRes: StringResource
    get() = when (this) {
        PersonCreditSort.Popular -> Res.string.person_popular
        PersonCreditSort.Latest -> Res.string.person_latest
    }

internal val PersonCreditField.labelRes: StringResource
    get() = when (this) {
        PersonCreditField.Acting -> Res.string.person_credit_field_acting
        PersonCreditField.Voice -> Res.string.person_credit_field_voice
        PersonCreditField.Directing -> Res.string.person_credit_field_directing
        PersonCreditField.Writing -> Res.string.person_credit_field_writing
        PersonCreditField.Creator -> Res.string.person_credit_field_creator
        PersonCreditField.Production -> Res.string.person_credit_field_production
        PersonCreditField.Sound -> Res.string.person_credit_field_sound
        PersonCreditField.Camera -> Res.string.person_credit_field_camera
        PersonCreditField.Editing -> Res.string.person_credit_field_editing
        PersonCreditField.Art -> Res.string.person_credit_field_art
        PersonCreditField.VisualEffects -> Res.string.person_credit_field_visual_effects
        PersonCreditField.Lighting -> Res.string.person_credit_field_lighting
        PersonCreditField.Costume -> Res.string.person_credit_field_costume
        PersonCreditField.Crew -> Res.string.person_credit_field_crew
        PersonCreditField.Appearances -> Res.string.person_credit_field_appearances
    }
