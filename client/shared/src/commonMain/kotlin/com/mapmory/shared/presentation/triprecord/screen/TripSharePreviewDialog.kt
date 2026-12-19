package com.mapmory.shared.presentation.triprecord.screen

import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import com.mapmory.shared.presentation.triprecord.share.rememberShareImageExporter
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mapmory.shared.presentation.components.MapmoryAsyncImage
import com.mapmory.shared.presentation.triprecord.state.TripRecordItemUiState
import com.mapmory.shared.presentation.triprecord.state.TripRecordPhotoUiState
import com.mapmory.shared.presentation.triprecord.state.TripStatisticsUiModel
import com.mapmory.shared.presentation.triprecord.state.localOriginalUri
import com.mapmory.shared.analytics.ShareMediaAction
import com.mapmory.shared.analytics.ShareMediaAnalytics
import com.mapmory.shared.analytics.ShareMediaOperation
import com.mapmory.shared.analytics.ShareMediaSource
import com.mapmory.shared.analytics.LocalMapmoryAnalytics
import com.mapmory.shared.analytics.MapmoryAnalyticsEvent
import com.mapmory.shared.analytics.emit
import com.mapmory.shared.analytics.trackAction
import kotlinx.coroutines.launch
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val EditorialInk = Color(0xFF192720)
private val EditorialGreen = Color(0xFF4D9272)
private val TicketPaper = Color(0xFFF8F7F3)

@Composable
internal fun TripSharePreviewButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = TripRecordPalette.current
    Box(
        modifier.size(48.dp).clip(RoundedCornerShape(16.dp))
            .semantics { this.contentDescription = contentDescription }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(40.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.primarySoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(Res.drawable.share_outlined_24px), null,
                tint = colors.primary, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
internal fun TripRecordSharePreviewDialog(
    record: TripRecordItemUiState,
    onDismiss: () -> Unit,
) {
    val analytics = LocalMapmoryAnalytics.current
    LaunchedEffect(record.id) {
        analytics.emit(MapmoryAnalyticsEvent.RECORD_SHARE_PREVIEW_OPENED)
    }
    val telemetry = remember(analytics) { ShareMediaAnalytics(analytics, ShareMediaSource.RECORD) }
    val photos = remember(record.id, record.photos) {
        record.photos.sortedBy(TripRecordPhotoUiState::sortOrder)
    }
    var selectedPhotoId by remember(record.id) {
        mutableStateOf(photos.firstOrNull()?.id)
    }
    val selectedPhoto = photos.firstOrNull { it.id == selectedPhotoId } ?: photos.firstOrNull()
    val pageTitles = listOf(stringResource(Res.string.stats_share_magazine), stringResource(Res.string.stats_share_postcard), stringResource(Res.string.stats_share_ticket), stringResource(Res.string.stats_share_editorial), stringResource(Res.string.stats_share_overlay))
    SharePreviewDialog(
        source = ShareMediaSource.RECORD,
        title = stringResource(Res.string.stats_share_trip_record),
        pageTitles = pageTitles,
        supportingText = stringResource(Res.string.stats_share_record_help),
        actionAnalyticsEvent = MapmoryAnalyticsEvent.RECORD_SHARE_ACTION,
        photoSelector = {
            RecordSharePhotoSelector(
                photos = photos,
                selectedPhotoId = selectedPhoto?.id,
                onSelect = { id ->
                    if (id != selectedPhoto?.id) {
                        telemetry.action(ShareMediaAction.PHOTO_SELECTED, photos.indexOfFirst { it.id == id })
                        selectedPhotoId = id
                    }
                },
            )
        },
        onDismiss = onDismiss,
    ) { page, modifier ->
        TripRecordSharePoster(record, page, selectedPhoto, modifier)
    }
}

/** The preview and exported image use the same composition. */
@Composable
internal fun TripRecordSharePoster(
    record: TripRecordItemUiState,
    page: Int,
    selectedPhoto: TripRecordPhotoUiState?,
    modifier: Modifier,
) {
    when (page) {
        0 -> DestinationEditionPoster(record, selectedPhoto, modifier)
        1 -> PostcardPoster(record, selectedPhoto, modifier)
        2 -> TravelTicketPoster(record, selectedPhoto, modifier)
        3 -> PhotoEditorialPoster(record, selectedPhoto, modifier)
        else -> PhotoOverlayPoster(record, selectedPhoto, modifier)
    }
}

@Composable
internal fun TripArchiveSharePreviewDialog(
    statistics: TripStatisticsUiModel,
    onDismiss: () -> Unit,
) {
    SharePreviewDialog(
        source = ShareMediaSource.STATISTICS,
        title = stringResource(Res.string.stats_share_archive),
        pageTitles = listOf(stringResource(Res.string.stats_share_statistics)),
        pageTitleAbovePreview = true,
        onDismiss = onDismiss,
    ) { _, modifier ->
        ArchivePoster(statistics, modifier)
    }
}

@Composable
internal fun TripAchievementSharePreviewDialog(
    achievement: TripAchievementBadge,
    onDismiss: () -> Unit,
) {
    SharePreviewDialog(
        source = ShareMediaSource.ACHIEVEMENT,
        title = stringResource(Res.string.stats_share_achievement),
        pageTitles = listOf(stringResource(achievement.title)),
        onDismiss = onDismiss,
    ) { _, modifier ->
        TripAchievementPoster(achievement, modifier)
    }
}

internal enum class PosterPhotoState { Loading, Ready, Failed }

internal class PosterCapture {
    var layer: GraphicsLayer? = null
    var drawn = false
    val photos = mutableStateMapOf<String, PosterPhotoState>()
    var retryAttempt by mutableStateOf(0)
        private set

    val hasFailedPhotos: Boolean get() = photos.values.any { it == PosterPhotoState.Failed }
    val canExport: Boolean get() = drawn && photos.values.all { it == PosterPhotoState.Ready }

    fun retryPhotos() {
        photos.clear()
        drawn = false
        retryAttempt++
    }
}

private val LocalPosterCapture = staticCompositionLocalOf<PosterCapture?> { null }

@Composable
private fun SharePreviewDialog(
    source: ShareMediaSource,
    title: String,
    pageTitles: List<String>,
    supportingText: String = stringResource(Res.string.stats_share_design_hint),
    pageTitleAbovePreview: Boolean = false,
    photoSelector: (@Composable () -> Unit)? = null,
    actionAnalyticsEvent: String? = null,
    onDismiss: () -> Unit,
    poster: @Composable (Int, Modifier) -> Unit,
) {
    val colors = TripRecordPalette.current
    val analytics = LocalMapmoryAnalytics.current
    val telemetry = remember(analytics, source) { ShareMediaAnalytics(analytics, source) }
    LaunchedEffect(telemetry) { telemetry.action(ShareMediaAction.OPENED) }
    fun dismissPreview() { telemetry.action(ShareMediaAction.CLOSED); onDismiss() }
    val pagerState = rememberPagerState(pageCount = { pageTitles.size })
    LaunchedEffect(pagerState.settledPage, telemetry) {
        telemetry.action(ShareMediaAction.DESIGN_VIEWED, pagerState.settledPage)
    }
    val scope = rememberCoroutineScope()
    val exporter = rememberShareImageExporter()
    val captures = remember { mutableStateMapOf<Int, PosterCapture>() }
    var exporting by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val hasFailedPhotos = captures[pagerState.currentPage]?.hasFailedPhotos == true
    val loadingMessage = stringResource(Res.string.stats_share_loading)
    val savedMessage = stringResource(Res.string.stats_share_saved)
    val exportErrorMessage = stringResource(Res.string.stats_share_export_error)
    LaunchedEffect(feedback, hasFailedPhotos) {
        val notice = feedback ?: return@LaunchedEffect
        if (hasFailedPhotos) return@LaunchedEffect
        snackbar.showSnackbar(notice)
        feedback = null
    }
    fun export(save: Boolean) {
        if (exporting || pagerState.isScrollInProgress) return
        val capture = captures[pagerState.currentPage]
        if (capture?.hasFailedPhotos == true) {
            telemetry.action(ShareMediaAction.EXPORT_BLOCKED_FAILED)
            feedback = null
            return
        }
        if (capture == null || !capture.canExport) {
            telemetry.action(ShareMediaAction.EXPORT_BLOCKED_LOADING)
            feedback = loadingMessage
            return
        }
        val layer = capture.layer ?: return
        telemetry.action(if (save) ShareMediaAction.SAVE_CLICKED else ShareMediaAction.SHARE_CLICKED)
        exporting = true
        feedback = null
        scope.launch {
            try {
                val action = if (save) "save_image" else "share_sheet"
                val exportImage: suspend () -> Unit = {
                    val image = telemetry.observe(ShareMediaOperation.IMAGE_CAPTURE) {
                        withFrameNanos { }
                        layer.toImageBitmap()
                    }
                    if (save) telemetry.observe(ShareMediaOperation.SAVE) { exporter.save(image) }
                    else telemetry.observe(ShareMediaOperation.SHARE_SHEET) { exporter.share(image) }
                }
                if (actionAnalyticsEvent == null) {
                    exportImage()
                } else {
                    analytics.trackAction(
                        eventName = actionAnalyticsEvent,
                        operation = "record_share_$action",
                        action = action,
                        reportErrors = false,
                        block = exportImage,
                    )
                }
                feedback = if (save) savedMessage else null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                feedback = error.message ?: exportErrorMessage
            } finally {
                exporting = false
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!exporting) dismissPreview() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier.fillMaxSize()
                .background(colors.background)
                .padding(top = 8.dp, bottom = 20.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (pageTitleAbovePreview) {
                    Column(verticalArrangement = Arrangement.Center) {
                        Text(title, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(
                            pageTitles[pagerState.currentPage],
                            color = colors.secondaryText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                } else {
                    Text(title, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = ::dismissPreview, enabled = !exporting) {
                    Box(
                        Modifier.size(36.dp).background(colors.surfaceElevated, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(Res.drawable.close_outlined_24px), stringResource(Res.string.stats_share_close),
                            tint = colors.text, modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (pageTitles.size > 1) {
                Text(
                    text = supportingText,
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(start = 22.dp, bottom = 8.dp),
                )
            } else {
                Spacer(Modifier.height(8.dp))
            }
            HorizontalPager(
                state = pagerState,
                contentPadding = PaddingValues(horizontal = 28.dp),
                pageSpacing = 16.dp,
                userScrollEnabled = !exporting,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { page ->
                val capture = remember { PosterCapture() }
                DisposableEffect(page, capture) {
                    captures[page] = capture
                    onDispose { captures.remove(page) }
                }
                CompositionLocalProvider(LocalPosterCapture provides capture) {
                    key(capture.retryAttempt) {
                        poster(page, Modifier.fillMaxSize())
                    }
                }
            }
            photoSelector?.invoke()
            if (!pageTitleAbovePreview) {
                Text(
                    pageTitles[pagerState.currentPage],
                    color = colors.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp),
                )
            }
            if (pageTitles.size > 1) {
                SharePageIndicators(
                    pagerState = pagerState,
                    pageTitles = pageTitles,
                    onSelect = { page -> if (!exporting) scope.launch { pagerState.animateScrollToPage(page) } },
                )
            }
            val currentCapture = captures[pagerState.currentPage]
            LaunchedEffect(pagerState.currentPage, currentCapture?.hasFailedPhotos, currentCapture?.retryAttempt) {
                if (currentCapture?.hasFailedPhotos == true) telemetry.imageLoadFailed()
            }
            if (currentCapture?.hasFailedPhotos == true) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(Res.string.stats_share_photo_load_error),
                        color = colors.text,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { telemetry.action(ShareMediaAction.PHOTO_RETRY_CLICKED); feedback = null; currentCapture.retryPhotos() },
                        enabled = !exporting && !pagerState.isScrollInProgress,
                    ) {
                        Text(stringResource(Res.string.stats_retry), color = colors.primary)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = { export(save = true) },
                    enabled = !exporting && !pagerState.isScrollInProgress,
                    modifier = Modifier.weight(1f).height(54.dp),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primarySoft, contentColor = colors.text,
                    ),
                ) {
                    Icon(painterResource(Res.drawable.download_outlined_24px), null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (exporting) stringResource(Res.string.stats_share_exporting) else stringResource(Res.string.stats_share_save_image), fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = { export(save = false) },
                    enabled = !exporting && !pagerState.isScrollInProgress,
                    modifier = Modifier.weight(1f).height(54.dp),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary, contentColor = colors.onPrimary,
                    ),
                ) {
                    Icon(painterResource(Res.drawable.share_outlined_24px), null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.stats_share), fontWeight = FontWeight.SemiBold)
                }
            }
            SnackbarHost(snackbar)
        }
    }
}

@Composable
private fun RecordSharePhotoSelector(
    photos: List<TripRecordPhotoUiState>,
    selectedPhotoId: String?,
    onSelect: (String) -> Unit,
) {
    if (photos.size <= 1) return
    val colors = TripRecordPalette.current
    val selectedIndex = photos.indexOfFirst { it.id == selectedPhotoId }.let { if (it < 0) 0 else it }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(Res.string.stats_share_cover_photo), color = colors.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("${selectedIndex + 1} / ${photos.size}", color = colors.secondaryText, fontSize = 11.sp)
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            itemsIndexed(photos, key = { _, photo -> photo.id }) { index, photo ->
                val selected = photo.id == selectedPhotoId
                val shape = RoundedCornerShape(11.dp)
                val description = stringResource(Res.string.stats_share_pick_cover_photo, index + 1)
                Box(
                    Modifier.size(52.dp).clip(shape)
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = { onSelect(photo.id) },
                        )
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) colors.primary else colors.border,
                            shape = shape,
                        )
                        .semantics { contentDescription = description },
                ) {
                    MapmoryAsyncImage(
                        imageBytes = photo.previewBytes?.bytesForDecoding() ?: photo.originalBytes?.bytesForDecoding(),
                        imageUri = photo.previewUri ?: photo.fullResolutionUri ?: photo.localOriginalUri,
                        fallbackBytes = photo.originalBytes?.bytesForDecoding(),
                        fallbackUri = photo.fullResolutionUri ?: photo.localOriginalUri,
                        cacheKey = "share-photo-picker:${photo.id}",
                        contentDescription = stringResource(Res.string.stats_share_photo_index, index + 1),
                        modifier = Modifier.fillMaxSize().padding(3.dp),
                        shape = RoundedCornerShape(8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SharePageIndicators(
    pagerState: PagerState,
    pageTitles: List<String>,
    onSelect: (Int) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        pageTitles.forEachIndexed { index, pageTitle ->
            val selected = pagerState.currentPage == index
            val description = stringResource(Res.string.stats_share_design_index, index + 1, pageTitle)
            Box(
                Modifier.size(width = minOf(40, 280 / pageTitles.size).dp, height = 40.dp)
                    .clip(CircleShape)
                    .selectable(
                        selected = selected,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .semantics {
                        this.selected = selected
                        contentDescription = description
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .width(if (selected) 20.dp else 7.dp)
                        .height(7.dp)
                        .clip(CircleShape)
                        .background(
                            if (selected) Color(0xFF9CC5AB)
                            else Color(0xFF53665A),
                        ),
                )
            }
        }
    }
}

@Composable
internal fun PosterFrame(
    modifier: Modifier,
    content: @Composable Modifier.() -> Unit,
) {
    val capture = LocalPosterCapture.current
    val layer = rememberGraphicsLayer()
    SideEffect { capture?.layer = layer }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val posterWidth = minOf(maxWidth, maxHeight * (4f / 5f))
        val density = LocalDensity.current
        // Keep the reference's 360 x 450 composition intact on every preview size.
        val posterDensity = Density(density.density * posterWidth.value / 360f, fontScale = 1f)
        Box(
            Modifier.width(posterWidth)
                .aspectRatio(4f / 5f)
                .clip(RoundedCornerShape(3.dp))
                .drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                    capture?.drawn = true
                },
        ) {
            CompositionLocalProvider(LocalDensity provides posterDensity) {
                ProvideTextStyle(LocalTextStyle.current.copy(lineHeight = 16.sp)) {
                    content(Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun PhotoEditorialPoster(record: TripRecordItemUiState, selectedPhoto: TripRecordPhotoUiState?, modifier: Modifier) {
    PosterFrame(modifier) {
        Column(Modifier.fillMaxSize().background(TicketPaper).padding(24.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("mapmory", color = EditorialInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(Res.string.stats_record_count_label), color = Color(0xFF65736B), fontSize = 9.sp)
            }
            Spacer(Modifier.height(22.dp))
            SingleRecordPhoto(record, selectedPhoto, Modifier.fillMaxWidth().weight(1f))
            Text(record.locationName, color = EditorialInk, fontSize = 29.sp, lineHeight = 34.sp,
                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 19.dp))
            ShareRecordCaption(record, EditorialInk, Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(14.dp))
            ShareRecordFooter(record, Color(0xFF58665E))
        }
    }
}

@Composable
private fun TravelTicketPoster(record: TripRecordItemUiState, selectedPhoto: TripRecordPhotoUiState?, modifier: Modifier) {
    PosterFrame(modifier) {
        Column(Modifier.fillMaxSize().background(TicketPaper)) {
            Row(Modifier.fillMaxWidth().background(EditorialInk).padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("mapmory", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(Res.string.stats_share_ticket_poster_header), color = Color(0xFFD7E2DA), fontSize = 8.sp, letterSpacing = 1.sp)
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                Text(stringResource(Res.string.stats_share_destination), color = Color(0xFF65736B), fontSize = 9.sp, modifier = Modifier.padding(top = 20.dp))
                Text(record.locationName, color = EditorialInk,
                    fontSize = if (record.locationName.length > 10) 30.sp else 36.sp, lineHeight = 38.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 5.dp, bottom = 18.dp))
            }
            SingleRecordPhoto(record, selectedPhoto, Modifier.padding(horizontal = 24.dp).fillMaxWidth().weight(1f))
            DashedDivider(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 18.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TicketMetadata(stringResource(Res.string.stats_share_travel_dates), recordDateRange(record), Modifier.weight(1f))
                TicketMetadata(stringResource(Res.string.stats_share_photos_taken), stringResource(Res.string.stats_share_photo_short_count, record.photoCount ?: record.photos.size), Modifier.width(58.dp))
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(22.dp).height(2.dp).background(EditorialGreen))
                Text(stringResource(Res.string.stats_share_my_trip_record), color = Color(0xFF65736B), fontSize = 9.sp)
            }
        }
    }
}

@Composable
private fun PhotoOverlayPoster(record: TripRecordItemUiState, selectedPhoto: TripRecordPhotoUiState?, modifier: Modifier) {
    PosterFrame(modifier) {
        Box(Modifier.fillMaxSize().background(EditorialInk)) {
            SingleRecordPhoto(record, selectedPhoto, Modifier.fillMaxSize())
            // Shade only the caption area so the photograph keeps its original colors.
            Box(Modifier.fillMaxWidth().height(280.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))))
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(26.dp)) {
                Text(record.locationName, color = Color.White, fontSize = 34.sp, lineHeight = 40.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                ShareRecordCaption(record, Color.White.copy(alpha = 0.9f), Modifier.padding(top = 8.dp))
                Text(recordDateRange(record), color = Color.White.copy(alpha = 0.88f), fontSize = 10.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
                Row(Modifier.fillMaxWidth().padding(top = 23.dp), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("mapmory", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(Res.string.stats_share_photo_count, record.photoCount ?: record.photos.size), color = Color.White.copy(alpha = 0.85f), fontSize = 9.sp)
                }
            }
        }
    }
}

@Composable
private fun SingleRecordPhoto(
    record: TripRecordItemUiState,
    selectedPhoto: TripRecordPhotoUiState?,
    modifier: Modifier,
) {
    val photo = selectedPhoto ?: record.photos.minByOrNull(TripRecordPhotoUiState::sortOrder)
    if (photo == null) PosterPhotoPlaceholder(modifier, stringResource(Res.string.stats_share_photo_placeholder))
    else SharePosterPhoto(photo, modifier, stringResource(Res.string.stats_share_photo_location, record.locationName))
}

@Composable
private fun ShareRecordCaption(record: TripRecordItemUiState, color: Color, modifier: Modifier) {
    val caption = record.title.trim().takeIf { it.isNotEmpty() && it != record.locationName.trim() }
    if (caption != null) {
        Text(caption, color = color, fontSize = 12.sp, lineHeight = 18.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = modifier)
    }
}

@Composable
private fun ShareRecordFooter(record: TripRecordItemUiState, color: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
        Text(recordDateRange(record), color = color, fontSize = 9.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(stringResource(Res.string.stats_share_photo_count, record.photoCount ?: record.photos.size), color = color, fontSize = 9.sp)
    }
}

@Composable
private fun ArchivePoster(statistics: TripStatisticsUiModel, modifier: Modifier) {
    val colors = TripRecordPalette.current
    PosterFrame(modifier) {
        Column(Modifier.fillMaxSize().background(colors.surface).padding(horizontal = 26.dp, vertical = 26.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("MAPMORY", color = colors.secondaryText, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Text(stringResource(Res.string.stats_share_stats_poster_header), color = colors.secondaryText, fontSize = 8.sp, letterSpacing = 1.sp)
            }
            Text(stringResource(Res.string.stats_share_archive_poster_title), color = colors.text, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
            Text(stringResource(Res.string.stats_share_archive_poster_hint), color = colors.secondaryText, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
            Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(1.dp).background(colors.border))
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArchiveMetric(statistics.recordCount.toString().padStart(2, '0'), stringResource(Res.string.stats_record_count_label), Modifier.weight(1f))
                Box(Modifier.width(1.dp).height(57.dp).background(colors.border))
                ArchiveMetric(statistics.photoCount.toString().padStart(2, '0'), stringResource(Res.string.stats_photo_count_label), Modifier.weight(1f).padding(start = 18.dp))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
            Text(stringResource(Res.string.stats_share_frequent_locations), color = colors.secondaryText, fontSize = 10.sp, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            if (statistics.topLocations.isEmpty()) {
                Text(stringResource(Res.string.stats_share_frequent_locations_empty), color = colors.secondaryText, fontSize = 11.sp)
            } else {
                val locations = statistics.topLocations.take(3)
                val maxVisitCount = locations.maxOf { it.visitCount }.coerceAtLeast(1)
                locations.forEach { location ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(location.locationName, color = colors.text, fontSize = 11.sp, modifier = Modifier.width(54.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(colors.primarySoft)) {
                            Box(Modifier.fillMaxWidth(location.visitCount.toFloat() / maxVisitCount).height(4.dp).background(colors.primary, CircleShape))
                        }
                        Text(stringResource(Res.string.stats_share_location_record_count, location.visitCount), color = colors.secondaryText, fontSize = 9.sp)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(
                        Res.string.stats_share_traveler_records,
                        statistics.travelerName ?: stringResource(Res.string.stats_traveler),
                    ),
                    color = colors.secondaryText,
                    fontSize = 10.sp,
                )
                Text("mapmory", color = colors.text, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun DashedDivider(modifier: Modifier) {
    Canvas(modifier.height(1.dp)) {
        drawLine(
            color = Color(0xFFB8C1B9),
            start = Offset.Zero.copy(y = size.height / 2),
            end = Offset(size.width, size.height / 2),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
        )
    }
}

@Composable
private fun TicketMetadata(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, color = Color(0xFF65736B), fontSize = 9.sp)
        Text(value, color = EditorialInk, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TripAchievementPoster(achievement: TripAchievementBadge, modifier: Modifier) {
    PosterFrame(modifier) {
        Box(Modifier.fillMaxSize().background(Color(0xFFFFF6E8))) {
            Box(
                Modifier.align(Alignment.TopEnd).size(170.dp)
                    .background(Color(0xFFFFD46A).copy(alpha = 0.20f), CircleShape),
            )
            Box(
                Modifier.align(Alignment.BottomStart).size(145.dp)
                    .background(Color(0xFF56C7C0).copy(alpha = 0.13f), CircleShape),
            )
            Column(
                Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("MAPMORY", color = EditorialGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                    Box(
                        Modifier.background(Color.White.copy(alpha = 0.72f), RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(stringResource(Res.string.stats_share_badge_number, if (achievement.id == "first_record") "01" else "02"), color = Color(0xFF65736B), fontSize = 8.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(15.dp))
                Box(Modifier.size(166.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(152.dp).background(Color.White.copy(alpha = 0.68f), CircleShape))
                    TripAchievementBadgeArtwork(achievement.id, earned = true, modifier = Modifier.size(150.dp))
                }
                Text(
                    stringResource(Res.string.stats_share_achievement_poster_header),
                    color = if (achievement.id == "first_record") Color(0xFFBD4D43) else Color(0xFF435DC5),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    modifier = Modifier.padding(top = 5.dp),
                )
                Text(
                    stringResource(achievement.title),
                    color = EditorialInk,
                    fontSize = 27.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 5.dp),
                )
                Text(
                    achievement.descriptionLabel(),
                    color = Color(0xFF65736B),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 5.dp),
                )
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.75f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(Res.string.stats_share_milestone), color = Color(0xFF849087), fontSize = 9.sp)
                    Text(achievement.requirementLabel(), color = EditorialInk, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(14.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFDCE4DE)))
                Text(stringResource(Res.string.stats_share_mapmory_tagline), color = Color(0xFF65736B), fontSize = 9.sp, modifier = Modifier.padding(top = 10.dp))
            }
        }
    }
}

@Composable
private fun ArchiveMetric(value: String, label: String, modifier: Modifier = Modifier) {
    val colors = TripRecordPalette.current
    Column(modifier) {
        Text(value, color = colors.primary, fontSize = 43.sp, fontWeight = FontWeight.Light, lineHeight = 47.sp)
        Text(label, color = colors.secondaryText, fontSize = 10.sp)
    }
}

@Composable
internal fun SharePosterPhoto(
    photo: TripRecordPhotoUiState,
    modifier: Modifier,
    description: String,
    shape: RoundedCornerShape = RoundedCornerShape(0.dp),
) {
    val capture = LocalPosterCapture.current
    DisposableEffect(capture, photo.id) {
        capture?.photos?.set(photo.id, PosterPhotoState.Loading)
        onDispose { capture?.photos?.remove(photo.id) }
    }
    MapmoryAsyncImage(
        imageBytes = photo.originalBytes?.bytesForDecoding() ?: photo.previewBytes?.bytesForDecoding(),
        imageUri = photo.fullResolutionUri ?: photo.localOriginalUri ?: photo.previewUri,
        fallbackBytes = photo.previewBytes?.bytesForDecoding(),
        fallbackUri = photo.previewUri,
        cacheKey = "share-poster:${photo.id}",
        onReadyChanged = { ready ->
            if (ready || capture?.photos?.get(photo.id) != PosterPhotoState.Failed) {
                capture?.photos?.set(photo.id, if (ready) PosterPhotoState.Ready else PosterPhotoState.Loading)
            }
        },
        onLoadFailed = { capture?.photos?.set(photo.id, PosterPhotoState.Failed) },
        contentDescription = description,
        modifier = modifier.clip(shape),
        shape = shape,
    )
}

@Composable
internal fun PosterPhotoPlaceholder(modifier: Modifier, locationName: String) {
    Box(
        modifier.background(Color(0xFFE2EAE4)),
        contentAlignment = Alignment.Center,
    ) {
        Text(locationName, color = Color(0xFF78877E), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
