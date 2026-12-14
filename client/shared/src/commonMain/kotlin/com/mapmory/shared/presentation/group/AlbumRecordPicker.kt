package com.mapmory.shared.presentation.group

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mapmory.shared.domain.model.TripRecordSummary
import com.mapmory.shared.presentation.components.MapmoryAsyncImage
import com.mapmory.shared.presentation.triprecord.screen.TripRecordCardLayout
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Identifies records by photo, region and dates using the journal's card layout. */
@Composable
internal fun AlbumRecordPicker(
    records: List<TripRecordSummary>, loading: Boolean, error: String?, hasMore: Boolean,
    enabled: Boolean, status: (TripRecordSummary) -> String?, onBack: () -> Unit,
    onSelect: (TripRecordSummary) -> Unit, onMore: () -> Unit, onRetry: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        GroupHeader(stringResource(Res.string.group_import_records), onBack)
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            Text(stringResource(Res.string.group_record_picker_prompt), Modifier.padding(vertical = 12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (records.isEmpty() && !loading && error == null) item { Text(stringResource(Res.string.group_record_picker_empty)) }
                items(records, key = { it.id }) { record ->
                    val label = status(record)
                    val selectable = enabled && label == null
                    TripRecordCardLayout(
                        modifier = Modifier.alpha(if (selectable) 1f else 0.55f).clickable(enabled = selectable) { onSelect(record) },
                        photo = {
                            MapmoryAsyncImage(imageBytes = record.thumbnailPreviewBytes, imageUri = record.thumbnailUrl,
                                contentDescription = record.regionName ?: stringResource(Res.string.group_travel_photo), modifier = Modifier.fillMaxSize())
                        },
                        details = {
                            Text(record.regionName?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.group_travel_record), fontWeight = FontWeight.Bold)
                            Text(listOfNotNull(record.startDate.takeIf { it.isNotBlank() }, record.endDate?.takeIf { it.isNotBlank() })
                                .distinct().joinToString(" – ").replace('-', '.'), style = MaterialTheme.typography.bodySmall)
                            record.photoCount?.let { Text(stringResource(Res.string.group_photo_count, it), style = MaterialTheme.typography.bodySmall) }
                            label?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                        },
                    )
                }
                if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (error != null) item {
                    Text(error, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onRetry, enabled = !loading) { Text(stringResource(Res.string.group_retry)) }
                }
                if (hasMore) item { TextButton(onClick = onMore, enabled = enabled) { Text(stringResource(Res.string.group_more_records)) } }
            }
        }
    }
}

/** Offset pages may overlap when records are inserted between requests. */
internal fun mergeAlbumRecordPage(
    current: List<TripRecordSummary>, incoming: List<TripRecordSummary>,
): List<TripRecordSummary> = (current + incoming).distinctBy { it.id }
