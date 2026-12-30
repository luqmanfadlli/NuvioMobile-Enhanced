package com.nuvio.app.features.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.features.cloud.CloudMetadataRepository
import com.nuvio.app.features.cloud.CloudTitleMeta
import com.nuvio.app.features.cloud.cloudTitleFiles
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.cloud_fix_match_auto
import nuvio.composeapp.generated.resources.cloud_fix_match_movie
import nuvio.composeapp.generated.resources.cloud_fix_match_no_results
import nuvio.composeapp.generated.resources.cloud_fix_match_search
import nuvio.composeapp.generated.resources.cloud_fix_match_series
import nuvio.composeapp.generated.resources.cloud_fix_match_title
import nuvio.composeapp.generated.resources.cloud_fix_match_unmatch
import org.jetbrains.compose.resources.stringResource

internal object CloudFixMatch {
    var entry by mutableStateOf<CloudPosterEntry?>(null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CloudFixMatchSheet(entry: CloudPosterEntry, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val titleFiles = remember(entry) { entry.items.flatMap { it.cloudTitleFiles() } }
    val lookupKeys = remember(titleFiles) { titleFiles.mapNotNull { it.parsed?.lookupKey }.distinct() }
    val parsed = titleFiles.firstNotNullOfOrNull { it.parsed }
    var series by remember(entry) { mutableStateOf(entry.meta?.type?.let { it == "series" } ?: (parsed?.isSeries == true)) }
    var query by remember(entry) { mutableStateOf(entry.meta?.name ?: parsed?.title ?: entry.items.first().name) }
    var results by remember(entry) { mutableStateOf<List<CloudTitleMeta>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    fun runSearch() {
        searching = true
        scope.launch {
            results = runCatching { CloudMetadataRepository.search(query, series) }.getOrDefault(emptyList())
            searching = false
        }
    }

    fun finish(action: suspend () -> Unit) {
        saving = true
        scope.launch {
            action()
            dismissNuvioBottomSheet(sheetState) { onDismiss() }
        }
    }

    LaunchedEffect(entry, series) { runSearch() }

    NuvioModalBottomSheet(scrollContent = false, onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(Res.string.cloud_fix_match_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = entry.items.first().name,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !series,
                    onClick = { series = false },
                    label = { Text(stringResource(Res.string.cloud_fix_match_movie)) },
                )
                FilterChip(
                    selected = series,
                    onClick = { series = true },
                    label = { Text(stringResource(Res.string.cloud_fix_match_series)) },
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(Res.string.cloud_fix_match_search)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                shape = RoundedCornerShape(14.dp),
            )
            Box(modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp, max = 360.dp)) {
                val list = results
                when {
                    searching || saving -> NuvioLoadingIndicator(modifier = Modifier.align(Alignment.Center).size(28.dp))
                    list != null && list.isEmpty() -> Text(
                        text = stringResource(Res.string.cloud_fix_match_no_results),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    list != null -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(list, key = { "${it.type}:${it.tmdbId}" }) { candidate ->
                            CloudMatchRow(
                                candidate = candidate,
                                selected = candidate.tmdbId == entry.meta?.tmdbId && candidate.type == entry.meta?.type,
                                onClick = { finish { CloudMetadataRepository.override(lookupKeys, candidate) } },
                            )
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !saving, onClick = { finish { CloudMetadataRepository.resetMatch(lookupKeys) } }) {
                    Text(stringResource(Res.string.cloud_fix_match_auto))
                }
                TextButton(enabled = !saving, onClick = { finish { CloudMetadataRepository.override(lookupKeys, null) } }) {
                    Text(
                        text = stringResource(Res.string.cloud_fix_match_unmatch),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun CloudMatchRow(candidate: CloudTitleMeta, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.16f) else colors.surfaceVariant.copy(alpha = 0.4f))
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AsyncImage(
            model = candidate.poster,
            contentDescription = candidate.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(40.dp)
                .height(60.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(colors.surfaceVariant),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = candidate.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            candidate.year?.let {
                Text(
                    text = it.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}
