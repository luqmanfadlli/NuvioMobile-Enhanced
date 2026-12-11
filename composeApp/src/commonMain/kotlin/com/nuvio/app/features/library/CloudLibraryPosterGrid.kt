package com.nuvio.app.features.library

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudMetadataRepository
import com.nuvio.app.features.cloud.CloudStreamSource
import com.nuvio.app.features.cloud.CloudTitleMeta
import com.nuvio.app.features.cloud.cloudTitleFiles
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomePosterCard

internal data class CloudPosterEntry(
    val key: String,
    val meta: CloudTitleMeta?,
    val items: List<CloudLibraryItem>,
)

internal fun buildCloudPosterEntries(
    items: List<CloudLibraryItem>,
    metas: Map<String, CloudTitleMeta>,
): List<CloudPosterEntry> {
    val entries = linkedMapOf<String, Pair<CloudTitleMeta?, MutableList<CloudLibraryItem>>>()
    items.forEach { item ->
        val meta = item.cloudTitleFiles().firstNotNullOfOrNull { titleFile ->
            titleFile.parsed?.let { metas[it.lookupKey] }?.takeIf { it.found }
        }
        val key = meta?.let { "${it.type}:${it.tmdbId}" } ?: item.stableKey
        entries.getOrPut(key) { meta to mutableListOf() }.second += item
    }
    return entries.map { (key, value) -> CloudPosterEntry(key, value.first, value.second) }
}

internal fun LazyListScope.cloudPosterGrid(
    cloudItems: List<CloudLibraryItem>,
    metas: Map<String, CloudTitleMeta>,
    columns: Int,
    onOpenTitle: (MetaPreview) -> Unit,
    onOpenItem: (CloudLibraryItem) -> Unit,
) {
    item(key = "cloud-poster-metadata") {
        LaunchedEffect(cloudItems) { CloudMetadataRepository.request(cloudItems) }
        CloudFixMatch.entry?.let { entry ->
            CloudFixMatchSheet(entry = entry, onDismiss = { CloudFixMatch.entry = null })
        }
    }
    val rows = buildCloudPosterEntries(cloudItems, metas).chunked(columns.coerceAtLeast(1))
    items(rows, key = { row -> "cloud-poster-row-" + row.first().key }) { row ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            row.forEach { entry ->
                Box(modifier = Modifier.weight(1f)) {
                    val meta = entry.meta
                    if (meta != null) {
                        val preview = MetaPreview(
                            id = meta.contentId,
                            type = meta.type,
                            name = meta.name,
                            poster = meta.poster,
                            banner = meta.background,
                            releaseInfo = meta.year?.toString(),
                        )
                        HomePosterCard(
                            item = preview,
                            onClick = {
                                CloudStreamSource.focus(meta.contentId)
                                onOpenTitle(preview)
                            },
                            onLongClick = { CloudFixMatch.entry = entry },
                        )
                    } else {
                        CloudFilenameCard(
                            item = entry.items.first(),
                            onClick = { onOpenItem(entry.items.first()) },
                            onLongClick = { CloudFixMatch.entry = entry },
                        )
                    }
                }
            }
            repeat(columns - row.size) { Spacer(modifier = Modifier.weight(1f)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CloudFilenameCard(item: CloudLibraryItem, onClick: () -> Unit, onLongClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Column(modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(colors.surfaceVariant, colors.surfaceVariant.copy(alpha = 0.55f)),
                    ),
                ),
        ) {
            Icon(
                imageVector = Icons.Rounded.Movie,
                contentDescription = null,
                tint = colors.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp).size(28.dp),
            )
            Text(
                text = item.name,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurface,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
            )
        }
        Text(
            text = item.providerName,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
