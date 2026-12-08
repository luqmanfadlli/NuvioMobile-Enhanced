package com.nuvio.app.features.plugins

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioAsyncImage
import com.nuvio.app.core.ui.NuvioInfoBadge
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.streams.PLUGIN_SCRAPER_CONCURRENCY
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.time.TimeSource

private val OkColor = Color(0xFF68B76A)
private val TimeoutColor = Color(0xFFE0A030)

@Composable
internal fun PluginProviderTestPage(
    onBack: () -> Unit,
    initialScraperId: String?,
) {
    LaunchedEffect(Unit) {
        PluginRepository.initialize()
    }
    val uiState by PluginRepository.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var query by rememberSaveable { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<PluginTestTitle>?>(null) }
    var selectedTitle by remember { mutableStateOf<PluginTestTitle?>(null) }
    var seasonText by remember { mutableStateOf("") }
    var episodeText by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf<Set<String>?>(null) }
    var providerFilter by remember { mutableStateOf<String?>(null) }
    var isEditingSelection by remember { mutableStateOf(false) }
    val rows = remember { mutableStateMapOf<String, PluginTestRow>() }
    val expandedRows = remember { mutableStateMapOf<String, Boolean>() }
    var runJob by remember { mutableStateOf<Job?>(null) }
    var showDisableConfirm by remember { mutableStateOf(false) }

    val repositoryNames = remember(uiState.repositories) {
        uiState.repositories.associate { it.manifestUrl to it.name }
    }
    val scrapers = remember(uiState.scrapers, repositoryNames) {
        uiState.scrapers.sortedWith(
            compareBy<PluginScraper>(
                { repositoryNames[it.repositoryUrl]?.lowercase() ?: it.repositoryUrl.lowercase() },
                { it.name.lowercase() },
            ),
        )
    }
    LaunchedEffect(scrapers) {
        if (selectedIds == null && scrapers.isNotEmpty()) {
            selectedIds = if (initialScraperId != null && scrapers.any { it.id == initialScraperId }) {
                setOf(initialScraperId)
            } else {
                scrapers.filter { it.enabled }.map { it.id }.toSet()
            }
        }
    }
    val selection = selectedIds.orEmpty()
    fun providerName(scraper: PluginScraper): String =
        repositoryNames[scraper.repositoryUrl] ?: scraper.repositoryUrl

    val isRunning = runJob?.isActive == true
    val finishedStatuses = setOf(
        PluginTestStatus.Ok,
        PluginTestStatus.Empty,
        PluginTestStatus.Timeout,
        PluginTestStatus.Error,
    )
    val testedRows = rows.values.filter { it.status != PluginTestStatus.Unsupported }
    val doneCount = testedRows.count { it.status in finishedStatuses }
    val okCount = rows.values.count { it.status == PluginTestStatus.Ok }
    val emptyCount = rows.values.count { it.status == PluginTestStatus.Empty }
    val timeoutRows = rows.values.filter { it.status == PluginTestStatus.Timeout }
    val errorCount = rows.values.count { it.status == PluginTestStatus.Error }
    val enabledTimeoutIds = timeoutRows
        .map { it.scraper.id }
        .filter { id -> uiState.scrapers.any { it.id == id && it.enabled } }

    val searchingLabel = stringResource(Res.string.plugin_test_searching)
    val labelQueued = stringResource(Res.string.plugin_test_status_queued)
    val labelRunning = stringResource(Res.string.plugin_test_status_running)
    val labelEmpty = stringResource(Res.string.plugin_test_status_empty)
    val labelTimeout = stringResource(Res.string.plugin_test_status_timeout)
    val labelError = stringResource(Res.string.plugin_test_status_error)
    val labelUnsupportedMovie = stringResource(Res.string.plugin_test_status_unsupported_movie)
    val labelUnsupportedSeries = stringResource(Res.string.plugin_test_status_unsupported_series)
    val okTemplate = stringResource(Res.string.plugin_test_status_ok, 999_001)
    val okQualityTemplate = stringResource(Res.string.plugin_test_status_ok_quality, 999_001, "\u0000")
    val durationTemplate = stringResource(Res.string.plugin_test_duration, "\u0000")
    val reportCopied = stringResource(Res.string.plugin_test_report_copied)
    val disabledDoneTemplate = stringResource(Res.string.plugin_test_disabled_done, 999_001)
    val summaryText = stringResource(
        Res.string.plugin_test_summary,
        testedRows.size,
        okCount,
        emptyCount,
        timeoutRows.size,
        errorCount,
    )
    val pickTitleFirst = stringResource(Res.string.plugin_test_pick_title_first)

    fun statusLabel(row: PluginTestRow): String = when (row.status) {
        PluginTestStatus.Queued -> labelQueued
        PluginTestStatus.Running -> labelRunning
        PluginTestStatus.Ok -> {
            val quality = row.results.bestQualityLabel()
            if (quality != null) {
                okQualityTemplate.replace("999001", row.results.size.toString()).replace("\u0000", quality)
            } else {
                okTemplate.replace("999001", row.results.size.toString())
            }
        }
        PluginTestStatus.Empty -> labelEmpty
        PluginTestStatus.Timeout -> labelTimeout
        PluginTestStatus.Error -> labelError
        PluginTestStatus.Unsupported -> if (selectedTitle?.isSeries == true) labelUnsupportedSeries else labelUnsupportedMovie
    }

    fun durationLabel(durationMs: Long): String =
        durationTemplate.replace("\u0000", "${durationMs / 1000}.${(durationMs % 1000) / 100}")

    fun runSearch() {
        val text = query.trim()
        if (text.isEmpty() || isSearching) return
        isSearching = true
        scope.launch {
            candidates = PluginTestTitleLookup.find(text)
            isSearching = false
        }
    }

    fun pickTitle(title: PluginTestTitle) {
        selectedTitle = title
        candidates = null
        seasonText = ""
        episodeText = ""
        rows.clear()
        if (title.isSeries) {
            scope.launch {
                val latest = PluginTestTitleLookup.latestAiredEpisode(title) ?: PluginTestEpisode(1, 1)
                if (selectedTitle?.key == title.key && seasonText.isEmpty() && episodeText.isEmpty()) {
                    seasonText = latest.season.toString()
                    episodeText = latest.episode.toString()
                }
            }
        }
    }

    fun startRun() {
        val title = selectedTitle ?: run {
            NuvioToastController.show(pickTitleFirst)
            return
        }
        val chosen = scrapers.filter { it.id in selection }
        if (chosen.isEmpty()) return
        val mediaType = if (title.isSeries) "series" else "movie"
        val season = if (title.isSeries) seasonText.toIntOrNull()?.coerceAtLeast(1) ?: 1 else null
        val episode = if (title.isSeries) episodeText.toIntOrNull()?.coerceAtLeast(1) ?: 1 else null
        PluginTestRecentTitles.remember(title)
        runJob?.cancel()
        rows.clear()
        expandedRows.clear()
        chosen.forEach { scraper ->
            rows[scraper.id] = PluginTestRow(
                scraper = scraper,
                providerName = providerName(scraper),
                status = if (scraper.supportsType(mediaType)) PluginTestStatus.Queued else PluginTestStatus.Unsupported,
            )
        }
        runJob = scope.launch {
            val permits = Semaphore(PLUGIN_SCRAPER_CONCURRENCY)
            coroutineScope {
                chosen.filter { it.supportsType(mediaType) }.forEach { scraper ->
                    launch {
                        permits.withPermit {
                            rows[scraper.id] = rows.getValue(scraper.id).copy(status = PluginTestStatus.Running)
                            val mark = TimeSource.Monotonic.markNow()
                            val result = PluginRepository.executeScraper(
                                scraper = scraper,
                                tmdbId = title.tmdbId,
                                mediaType = mediaType,
                                season = season,
                                episode = episode,
                            )
                            currentCoroutineContext().ensureActive()
                            val durationMs = mark.elapsedNow().inWholeMilliseconds
                            val current = rows.getValue(scraper.id)
                            rows[scraper.id] = result.fold(
                                onSuccess = { results ->
                                    current.copy(
                                        status = if (results.isEmpty()) PluginTestStatus.Empty else PluginTestStatus.Ok,
                                        durationMs = durationMs,
                                        results = results,
                                    )
                                },
                                onFailure = { error ->
                                    current.copy(
                                        status = if (error is TimeoutCancellationException) {
                                            PluginTestStatus.Timeout
                                        } else {
                                            PluginTestStatus.Error
                                        },
                                        durationMs = durationMs,
                                        error = error.message ?: error::class.simpleName,
                                    )
                                },
                            )
                        }
                    }
                }
            }
            runJob = null
        }
    }

    fun stopRun() {
        runJob?.cancel()
        runJob = null
    }

    fun buildReport(): String = buildString {
        val title = selectedTitle ?: return@buildString
        append(title.title)
        title.year?.let { append(" ($it)") }
        if (title.isSeries) {
            append(" S").append(seasonText.ifBlank { "1" }).append("E").append(episodeText.ifBlank { "1" })
        }
        append(" · TMDB ").append(title.tmdbId).append('\n')
        append(summaryText).append('\n').append('\n')
        rows.values.sortedWith(compareBy({ it.status.rank }, { it.scraper.name.lowercase() })).forEach { row ->
            append(row.scraper.name).append(" (").append(row.providerName).append(") · ").append(statusLabel(row))
            row.durationMs?.let { append(" · ").append(durationLabel(it)) }
            row.error?.takeIf { row.status == PluginTestStatus.Error }?.let { append(" · ").append(it.take(120)) }
            append('\n')
        }
    }

    NuvioScreen(modifier = Modifier.fillMaxSize()) {
        stickyHeader {
            NuvioScreenHeader(
                title = stringResource(Res.string.plugin_test_title),
                onBack = onBack,
            )
        }

        item(key = "title-label") {
            NuvioSectionLabel(stringResource(Res.string.plugin_test_section_title))
        }
        item(key = "title-card") {
            NuvioSurfaceCard {
                val title = selectedTitle
                if (title != null) {
                    PluginTestTitleRow(title = title, onClick = null)
                    if (title.isSeries) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            NuvioInputField(
                                value = seasonText,
                                onValueChange = { seasonText = it.filter(Char::isDigit).take(3) },
                                placeholder = stringResource(Res.string.plugin_test_season),
                                modifier = Modifier.weight(1f),
                            )
                            NuvioInputField(
                                value = episodeText,
                                onValueChange = { episodeText = it.filter(Char::isDigit).take(4) },
                                placeholder = stringResource(Res.string.plugin_test_episode),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButton(
                        onClick = {
                            selectedTitle = null
                            rows.clear()
                            stopRun()
                        },
                        enabled = !isRunning,
                    ) {
                        Text(stringResource(Res.string.plugin_test_change_title))
                    }
                } else {
                    NuvioInputField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = stringResource(Res.string.plugin_test_search_placeholder),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    NuvioPrimaryButton(
                        text = if (isSearching) searchingLabel else stringResource(Res.string.plugin_test_search_button),
                        enabled = query.isNotBlank() && !isSearching,
                        onClick = ::runSearch,
                    )
                    val found = candidates
                    if (found != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        if (found.isEmpty()) {
                            Text(
                                text = stringResource(Res.string.plugin_test_no_titles),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            found.forEach { candidate ->
                                PluginTestTitleRow(title = candidate, onClick = { pickTitle(candidate) })
                            }
                        }
                    }
                    val recent = PluginTestRecentTitles.snapshot()
                    if (found == null && recent.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(Res.string.plugin_test_recent),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        recent.forEach { candidate ->
                            PluginTestTitleRow(title = candidate, onClick = { pickTitle(candidate) })
                        }
                    }
                }
            }
        }

        item(key = "providers-label") {
            NuvioSectionLabel(stringResource(Res.string.plugin_test_section_providers))
        }
        item(key = "providers-card") {
            NuvioSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(Res.string.plugin_test_selected_count, selection.size, scrapers.size),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { isEditingSelection = !isEditingSelection },
                        enabled = !isRunning,
                    ) {
                        Text(
                            stringResource(
                                if (isEditingSelection) {
                                    Res.string.plugin_test_hide_selection
                                } else {
                                    Res.string.plugin_test_edit_selection
                                },
                            ),
                        )
                    }
                }
                if (isEditingSelection && !isRunning) {
                    val repositoryUrls = scrapers.map { it.repositoryUrl }.distinct()
                    val visible = scrapers.filter { providerFilter == null || it.repositoryUrl == providerFilter }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Chip(
                            label = stringResource(Res.string.plugin_test_filter_all),
                            selected = providerFilter == null,
                            onClick = { providerFilter = null },
                        )
                        repositoryUrls.forEach { url ->
                            Chip(
                                label = repositoryNames[url] ?: url,
                                selected = providerFilter == url,
                                onClick = { providerFilter = url },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { selectedIds = selection + visible.map { it.id } }) {
                            Text(stringResource(Res.string.plugin_test_select_all))
                        }
                        TextButton(onClick = { selectedIds = selection - visible.map { it.id }.toSet() }) {
                            Text(stringResource(Res.string.plugin_test_select_none))
                        }
                    }
                    visible.forEach { scraper ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedIds = if (scraper.id in selection) {
                                        selection - scraper.id
                                    } else {
                                        selection + scraper.id
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = scraper.id in selection,
                                onCheckedChange = { checked ->
                                    selectedIds = if (checked) selection + scraper.id else selection - scraper.id
                                },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = scraper.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = providerName(scraper) + " · " + scraper.supportedTypes.joinToString(" | "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!scraper.enabled) {
                                NuvioInfoBadge(text = stringResource(Res.string.plugin_test_provider_off))
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (isRunning) {
                    NuvioPrimaryButton(
                        text = stringResource(Res.string.plugin_test_stop),
                        onClick = ::stopRun,
                    )
                } else {
                    NuvioPrimaryButton(
                        text = stringResource(Res.string.plugin_test_run),
                        enabled = selectedTitle != null && selection.isNotEmpty(),
                        onClick = ::startRun,
                    )
                }
            }
        }

        if (rows.isNotEmpty()) {
            item(key = "results-label") {
                NuvioSectionLabel(stringResource(Res.string.plugin_test_section_results))
            }
            item(key = "results-summary") {
                NuvioSurfaceCard {
                    Text(
                        text = if (isRunning) {
                            stringResource(Res.string.plugin_test_running, doneCount, testedRows.size)
                        } else {
                            summaryText
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (!isRunning) {
                        Spacer(modifier = Modifier.height(12.dp))
                        if (enabledTimeoutIds.isNotEmpty()) {
                            NuvioPrimaryButton(
                                text = stringResource(Res.string.plugin_test_disable_timed_out, enabledTimeoutIds.size),
                                onClick = { showDisableConfirm = true },
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(buildReport()))
                                NuvioToastController.show(reportCopied)
                            },
                        ) {
                            Text(stringResource(Res.string.plugin_test_copy_report))
                        }
                    }
                }
            }
            val sortedRows = rows.values.sortedWith(compareBy({ it.status.rank }, { it.scraper.name.lowercase() }))
            sortedRows.forEach { row ->
                item(key = "row-${row.scraper.id}") {
                    val expanded = expandedRows[row.scraper.id] == true
                    NuvioSurfaceCard(
                        modifier = Modifier.clickable(
                            enabled = row.results.isNotEmpty() || row.error != null,
                        ) { expandedRows[row.scraper.id] = !expanded },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = row.scraper.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = row.providerName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            if (row.status == PluginTestStatus.Running) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = statusLabel(row),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = when (row.status) {
                                        PluginTestStatus.Ok -> OkColor
                                        PluginTestStatus.Timeout -> TimeoutColor
                                        PluginTestStatus.Error -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                                row.durationMs?.let { durationMs ->
                                    Text(
                                        text = durationLabel(durationMs),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        if (expanded) {
                            Spacer(modifier = Modifier.height(8.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Spacer(modifier = Modifier.height(8.dp))
                            row.error?.let { error ->
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            row.results.take(MAX_EXPANDED_RESULTS).forEach { result ->
                                Text(
                                    text = listOfNotNull(result.quality, result.title).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(vertical = 2.dp),
                                )
                            }
                            if (row.results.size > MAX_EXPANDED_RESULTS) {
                                Text(
                                    text = stringResource(
                                        Res.string.plugin_test_more_results,
                                        row.results.size - MAX_EXPANDED_RESULTS,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDisableConfirm) {
        val ids = enabledTimeoutIds
        DialogSurface(
            onDismissRequest = { showDisableConfirm = false },
            title = stringResource(Res.string.plugin_test_disable_confirm_title, ids.size),
            message = stringResource(Res.string.plugin_test_disable_confirm_message),
        ) {
            DialogButtons {
                DialogButton(
                    text = stringResource(Res.string.plugin_test_cancel),
                    onClick = { showDisableConfirm = false },
                )
                DialogButton(
                    text = stringResource(Res.string.plugin_test_disable_confirm),
                    style = DialogButtonStyle.Destructive,
                    onClick = {
                        ids.forEach { id -> PluginRepository.toggleScraper(id, false) }
                        showDisableConfirm = false
                        NuvioToastController.show(disabledDoneTemplate.replace("999001", ids.size.toString()))
                    },
                )
            }
        }
    }
}

@Composable
private fun PluginTestTitleRow(
    title: PluginTestTitle,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val poster = title.posterUrl
        if (poster != null) {
            NuvioAsyncImage(
                imageUrl = poster,
                contentDescription = title.title,
                modifier = Modifier.width(40.dp).height(60.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(
                    stringResource(
                        if (title.isSeries) Res.string.plugin_test_type_series else Res.string.plugin_test_type_movie,
                    ),
                    title.year,
                    "TMDB ${title.tmdbId}",
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private const val MAX_EXPANDED_RESULTS = 10
