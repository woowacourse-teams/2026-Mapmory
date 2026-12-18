package com.mapmory.shared.presentation.triprecord.screen

import com.mapmory.shared.presentation.components.ScrollToTopEffect
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

import com.mapmory.shared.presentation.components.MapmoryAsyncImage
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.collect
import com.mapmory.shared.analytics.emit
import com.mapmory.shared.analytics.LocalMapmoryAnalytics
import com.mapmory.shared.analytics.MapmoryAnalyticsEvent
import com.mapmory.shared.domain.model.Location
import com.mapmory.shared.domain.model.LocationType
import com.mapmory.shared.domain.model.TripRecordPhotoRules
import com.mapmory.shared.presentation.photo.PhotoLibraryActionsFactory
import com.mapmory.shared.presentation.photo.PhotoLibraryPermissionIssue
import com.mapmory.shared.presentation.photo.PhotoLoadingProgress
import com.mapmory.shared.presentation.photo.PhotoRecommendationPagingState
import com.mapmory.shared.presentation.photo.RecommendationLoadKey
import com.mapmory.shared.presentation.photo.SelectedPhoto
import com.mapmory.shared.presentation.photo.accept
import com.mapmory.shared.presentation.photo.rememberPhotoLibraryActions
import com.mapmory.shared.presentation.photo.photoRecommendationDateRange
import com.mapmory.shared.presentation.photo.shouldLoadNextRecommendationPage
import com.mapmory.shared.presentation.photo.toggleSelection
import com.mapmory.shared.presentation.date.PlatformDatePicker
import com.mapmory.shared.presentation.date.localizedDateDisplay
import com.mapmory.shared.presentation.triprecord.endDatePickerMinimumDate
import com.mapmory.shared.presentation.triprecord.initialSelectableTripRecordDate
import com.mapmory.shared.presentation.triprecord.startDatePickerMaximumDate
import com.mapmory.shared.presentation.triprecord.state.TripRecordEditorErrorTarget
import com.mapmory.shared.presentation.triprecord.state.TripRecordEditorUiState
import com.mapmory.shared.presentation.triprecord.state.TripRecordPhotoUiState
import com.mapmory.shared.presentation.triprecord.state.localOriginalUri
import com.mapmory.shared.presentation.triprecord.selectableTripRecordDestinations
import com.mapmory.shared.preview.PreviewSurface
import com.mapmory.shared.preview.previewLocations
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

private const val RecommendationGridPrefetchItems = 3
internal const val PhotoRecommendationGridTestTag = "photo-recommendation-grid"
private const val StartDatePickerTarget = "start"
private const val EndDatePickerTarget = "end"

private val EditorBringIntoViewSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        val trailingEdge = offset + size
        return when {
            offset < 0f && trailingEdge > containerSize -> 0f
            offset < 0f -> offset
            trailingEdge > containerSize -> trailingEdge - containerSize
            else -> 0f
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
fun TripRecordEditorScreen(
    uiState: TripRecordEditorUiState,
    locations: List<Location>,
    onLocationSelected: (Location) -> Unit,
    onLocationTouched: () -> Unit = {},
    onTitleChanged: (String) -> Unit,
    onContentChanged: (String) -> Unit,
    onStartDateChanged: (String) -> Unit,
    onEndDateChanged: (String) -> Unit,
    onTagInputChanged: (String) -> Unit = {},
    onTagToggled: (Long) -> Unit = {},
    onPendingTagToggled: (String) -> Unit = {},
    onTagCreate: () -> Unit = {},
    onPhotosAdded: (List<SelectedPhoto>) -> Unit = {},
    onPhotoRemoved: (String) -> Unit = {},
    onPhotoLoadingChanged: (Boolean) -> Unit = {},
    onSaveClick: () -> Unit,
    onBackClick: () -> Unit,
    onMapClick: () -> Unit = {},
    onRecordClick: () -> Unit = {},
    onProfileClick: () -> Unit = {},
    photoLibraryActionsFactory: PhotoLibraryActionsFactory =
        {
            onPicked,
            onRecommended,
            onMessage,
            onLoadingChanged,
            onLoadingProgressChanged,
            onRecommendationLoadingChanged,
            onPermissionRequired,
        ->
            rememberPhotoLibraryActions(
                onPicked,
                onRecommended,
                onMessage,
                onLoadingChanged,
                onLoadingProgressChanged,
                onRecommendationLoadingChanged,
                onPermissionRequired,
            )
        },
    modifier: Modifier = Modifier,
) {
    val analytics = LocalMapmoryAnalytics.current
    val interactedFields = remember(uiState.recordId) { mutableSetOf<String>() }
    fun logFieldInteraction(fieldName: String) {
        if (interactedFields.add(fieldName)) {
            analytics.logEvent(
                MapmoryAnalyticsEvent.RECORD_EDITOR_FIELD_INTERACTED,
                mapOf("field_name" to fieldName),
            )
        }
    }
    val selectableLocations = remember(locations) {
        locations.selectableTripRecordDestinations()
    }
    var showLocationSheet by remember { mutableStateOf(false) }
    var locationSearchQuery by rememberSaveable { mutableStateOf("") }
    var photoMessage by remember { mutableStateOf<String?>(null) }
    var recommendationSelectionMessage by remember { mutableStateOf<String?>(null) }
    var recommendationPagingState by remember { mutableStateOf(PhotoRecommendationPagingState()) }
    var lastAutoLoadTriggerKey by remember { mutableStateOf<RecommendationLoadKey?>(null) }
    var showRecommendationSheet by remember { mutableStateOf(false) }
    var isPreparingRecommendationPhotos by remember { mutableStateOf(false) }
    var isRecommendationLoading by remember { mutableStateOf(false) }
    var photoLoadingProgress by remember { mutableStateOf<PhotoLoadingProgress?>(null) }
    var photoPermissionIssue by remember { mutableStateOf<PhotoLibraryPermissionIssue?>(null) }
    var datePickerTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val remainingPhotoSlots = TripRecordPhotoRules.remainingSlots(uiState.selectedPhotos.size)
    val dismissKeyboardOnTap = rememberDismissKeyboardOnTapModifier()
    val noGpsPhotos = stringResource(Res.string.editor_no_gps_photos)
    val photoLoadCancelled = stringResource(Res.string.editor_cancelled_photo_load)
    val photoPlaceRequired = stringResource(Res.string.editor_photo_place_required)
    val findingPhotos = stringResource(Res.string.editor_finding_photos, uiState.selectedLocation?.name.orEmpty())
    val originalUnavailable = stringResource(Res.string.editor_original_unavailable)
    val suggestionLimitMessage = stringResource(Res.string.editor_suggestion_limit, recommendationPagingState.maxSelectionCount)
    val photoLibrary = photoLibraryActionsFactory(
        { photos ->
            analytics.logEvent(
                MapmoryAnalyticsEvent.PHOTOS_ADDED,
                mapOf("source" to "gallery", "count" to photos.size.toString()),
            )
            photoMessage = null
            onPhotosAdded(photos)
        },
        { page ->
            val nextState = recommendationPagingState.accept(page)
            if (nextState != null) {
                analytics.emit(MapmoryAnalyticsEvent.PHOTO_RECOMMENDATION_PAGE_LOADED, mapOf(
                    "result_count" to page.photos.size.toString(),
                    "has_more" to page.hasMore.toString(),
                ))
                recommendationPagingState = nextState
                if (nextState.photos.isNotEmpty()) {
                    showRecommendationSheet = true
                    photoMessage = null
                } else {
                    showRecommendationSheet = false
                    photoMessage = noGpsPhotos
                }
            }
        },
        { photoMessage = it },
        { isLoading ->
            photoLoadingProgress = null
            onPhotoLoadingChanged(isLoading)
        },
        { progress -> photoLoadingProgress = progress },
        { isLoading -> isRecommendationLoading = isLoading },
        { issue ->
            analytics.emit(MapmoryAnalyticsEvent.PHOTO_PERMISSION_REQUIRED, mapOf("permission_state" to issue.name.lowercase()))
            photoMessage = null
            photoPermissionIssue = issue
        },
    )
    val locationResultsListState = rememberLazyListState()
    val editorScrollState = rememberScrollState()
    ScrollToTopEffect(editorScrollState, enabled = !showRecommendationSheet)
    val recommendationGridState = rememberLazyGridState()
    ScrollToTopEffect(recommendationGridState, enabled = showRecommendationSheet)
    LaunchedEffect(recommendationPagingState.generation) {
        if (recommendationPagingState.generation != null) {
            recommendationGridState.scrollToItem(0)
        }
    }
    LaunchedEffect(
        showRecommendationSheet,
        recommendationPagingState.generation,
        recommendationPagingState.photos.size,
        recommendationPagingState.hasMore,
        isRecommendationLoading,
    ) {
        if (!showRecommendationSheet || isRecommendationLoading) return@LaunchedEffect
        snapshotFlow {
            val layoutInfo = recommendationGridState.layoutInfo
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            layoutInfo.totalItemsCount > 0 &&
                lastVisibleIndex >= layoutInfo.totalItemsCount - RecommendationGridPrefetchItems
        }.collect { isAtBottom ->
            val generation = recommendationPagingState.generation ?: return@collect
            val currentKey = RecommendationLoadKey(
                generation = generation,
                visibleCount = recommendationPagingState.photos.size,
            )
            if (shouldLoadNextRecommendationPage(
                    isAtBottom = isAtBottom,
                    isLoading = isRecommendationLoading,
                    hasMore = recommendationPagingState.hasMore,
                    lastTriggerKey = lastAutoLoadTriggerKey,
                    currentKey = currentKey,
                )
            ) {
                lastAutoLoadTriggerKey = currentKey
                photoLibrary.loadNextRecommendationPage()
            }
        }
    }
    val filteredLocations = remember(locationSearchQuery, selectableLocations) {
        selectableLocations.filter { location ->
            locationSearchQuery.isBlank() ||
                location.name.contains(locationSearchQuery, ignoreCase = true) ||
                location.displayName(locations).contains(locationSearchQuery, ignoreCase = true) ||
                location.regionCode.contains(locationSearchQuery, ignoreCase = true)
        }
    }

    TripRecordBackground(modifier = modifier.then(dismissKeyboardOnTap)) {
        Column(Modifier.fillMaxSize()) {
            EditorTopBar(
                title = if (uiState.recordId == null) stringResource(Res.string.editor_new_entry) else stringResource(Res.string.editor_edit_entry),
                onBackClick = onBackClick,
                isSaveEnabled = uiState.isSaveEnabled,
                isSaving = uiState.isSaving,
                onSaveClick = onSaveClick,
            )
            EditorErrorMessage(
                message = uiState.generalErrorMessage,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            CompositionLocalProvider(
                LocalBringIntoViewSpec provides EditorBringIntoViewSpec,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .imePadding()
                        .navigationBarsPadding()
                        .clipToBounds(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(editorScrollState)
                            .padding(bottom = 32.dp),
                    ) {
                        PhotoSection(
                            locationName = uiState.selectedLocation?.name ?: stringResource(Res.string.editor_destination),
                            photos = uiState.selectedPhotos,
                            onAddClick = {
                                logFieldInteraction("photos")
                                if (remainingPhotoSlots == 0) {
                                    photoMessage = TripRecordPhotoRules.LimitMessage
                                } else {
                                    analytics.logEvent(MapmoryAnalyticsEvent.PHOTO_PICKER_OPENED)
                                    photoLibrary.pickFromGallery()
                                }
                            },
                            onRecommendClick = {
                                logFieldInteraction("photos")
                                if (isRecommendationLoading) {
                                    analytics.logEvent(MapmoryAnalyticsEvent.PHOTO_RECOMMENDATION_CANCELLED)
                                    photoLibrary.cancelRecommendation()
                                    photoMessage = photoLoadCancelled
                                } else {
                                    val selectedLocation = uiState.selectedLocation
                                    if (remainingPhotoSlots == 0) {
                                        photoMessage = TripRecordPhotoRules.LimitMessage
                                    } else if (selectedLocation == null) {
                                        photoMessage = photoPlaceRequired
                                    } else {
                                        analytics.logEvent(
                                            MapmoryAnalyticsEvent.PHOTO_RECOMMENDATION_STARTED,
                                            mapOf("location_type" to selectedLocation.type.name.lowercase()),
                                        )
                                        photoMessage = findingPhotos
                                        recommendationPagingState = PhotoRecommendationPagingState()
                                        lastAutoLoadTriggerKey = null
                                        showRecommendationSheet = false
                                        val parentName = locations
                                            .firstOrNull { it.id == selectedLocation.parentId }
                                            ?.name
                                        val dateRange = photoRecommendationDateRange(
                                            uiState.startDate,
                                            uiState.endDate,
                                        )
                                        if (dateRange == null) {
                                            photoLibrary.recommendForLocation(selectedLocation, parentName)
                                        } else {
                                            photoLibrary.recommendForLocationInDateRange(
                                                selectedLocation,
                                                parentName,
                                                dateRange,
                                            )
                                        }
                                    }
                                }
                            },
                            onRemoveClick = onPhotoRemoved,
                            recommendationsAvailable = photoLibrary.recommendationsAvailable,
                            isLoading = uiState.isPhotoLoading,
                            isRecommendationLoading = isRecommendationLoading,
                            loadingProgress = photoLoadingProgress,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 18.dp),
                        )
                        photoMessage?.let { message ->
                            Text(
                                text = message,
                                color = TripRecordPalette.current.muted,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            )
                        }
                        EditorErrorMessage(
                            message = uiState.errorMessageFor(TripRecordEditorErrorTarget.PHOTOS),
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
                        )
                        EditorDivider()

                        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                            EditorTitleField(
                                value = uiState.title,
                                onValueChange = onTitleChanged,
                                onFocus = { logFieldInteraction("title") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            EditorErrorMessage(
                                message = uiState.errorMessageFor(TripRecordEditorErrorTarget.TITLE),
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        EditorDivider(Modifier.padding(horizontal = 20.dp))

                        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                            LocationSelector(
                                selectedLocation = uiState.selectedLocation,
                                locations = locations,
                                onClick = {
                                    logFieldInteraction("location")
                                    onLocationTouched()
                                    showLocationSheet = true
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            EditorErrorMessage(
                                message = uiState.errorMessageFor(TripRecordEditorErrorTarget.LOCATION),
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        EditorDivider(Modifier.padding(horizontal = 20.dp))

                        DateFields(
                            startDate = uiState.startDate,
                            endDate = uiState.endDate,
                            startDateError = uiState.errorMessageFor(TripRecordEditorErrorTarget.START_DATE),
                            endDateError = uiState.errorMessageFor(TripRecordEditorErrorTarget.END_DATE),
                            onStartDateClick = {
                                logFieldInteraction("start_date")
                                datePickerTarget = StartDatePickerTarget
                            },
                            onEndDateClick = {
                                logFieldInteraction("end_date")
                                datePickerTarget = EndDatePickerTarget
                            },
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        )
                        EditorDivider(Modifier.padding(horizontal = 20.dp))

                        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                            EditorContentField(
                                value = uiState.content,
                                onValueChange = onContentChanged,
                                onFocus = { logFieldInteraction("content") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            EditorErrorMessage(
                                message = uiState.errorMessageFor(TripRecordEditorErrorTarget.CONTENT),
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }

                    }
                }
            }
        }
    }

    if (showLocationSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLocationSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = TripRecordPalette.current.background,
            contentColor = TripRecordPalette.current.text,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .then(dismissKeyboardOnTap)
                    .padding(horizontal = 20.dp),
            ) {
                Text(
                    text = stringResource(Res.string.editor_choose_place),
                    color = TripRecordPalette.current.text,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(Res.string.editor_place_hint),
                    color = TripRecordPalette.current.muted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
                OutlinedTextField(
                    value = locationSearchQuery,
                    onValueChange = { locationSearchQuery = it },
                    placeholder = { Text(stringResource(Res.string.editor_place_search_hint)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TripRecordPalette.current.text,
                        unfocusedTextColor = TripRecordPalette.current.text,
                        cursorColor = TripRecordPalette.current.accent,
                        focusedBorderColor = TripRecordPalette.current.accent,
                        unfocusedBorderColor = TripRecordPalette.current.line,
                        focusedPlaceholderColor = TripRecordPalette.current.muted,
                        unfocusedPlaceholderColor = TripRecordPalette.current.muted,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                )
                Spacer(Modifier.height(14.dp))
                if (filteredLocations.isEmpty()) {
                    Text(
                        text = stringResource(Res.string.editor_no_search_results),
                        color = TripRecordPalette.current.muted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 28.dp),
                    )
                } else {
                    LazyColumn(
                        state = locationResultsListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 500.dp)
                            .nestedScroll(consumeLocationListOverscrollConnection),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        items(filteredLocations) { location ->
                            LocationSearchResult(
                                location = location,
                                locations = locations,
                                selected = uiState.selectedLocation?.regionCode == location.regionCode,
                                onClick = {
                                    analytics.logEvent(
                                        MapmoryAnalyticsEvent.RECORD_LOCATION_SELECTED,
                                        mapOf(
                                            "source" to "location_search",
                                            "location_type" to location.type.name.lowercase(),
                                        ),
                                    )
                                    onLocationSelected(location)
                                    showLocationSheet = false
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRecommendationSheet) {
        ModalBottomSheet(
            onDismissRequest = {
                showRecommendationSheet = false
                photoLibrary.cancelRecommendation()
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = TripRecordPalette.current.background,
            contentColor = TripRecordPalette.current.text,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(vertical = 4.dp),
            ) {
                Text(stringResource(Res.string.editor_photos_taken_here), fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
                Text(
                    stringResource(Res.string.editor_photos_found_by_location),
                    color = TripRecordPalette.current.muted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(start = 20.dp, top = 6.dp, end = 20.dp),
                )
                Text(
                    text = recommendationSelectionMessage
                        ?: "${recommendationPagingState.selectedIds.size}/" +
                        stringResource(Res.string.editor_choose_photo_count, recommendationPagingState.maxSelectionCount),
                    color = if (recommendationSelectionMessage == null) {
                        TripRecordPalette.current.muted
                    } else {
                        TripRecordPalette.current.danger
                    },
                    fontSize = 11.sp,
                    modifier = Modifier.padding(start = 20.dp, top = 6.dp, end = 20.dp),
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    state = recommendationGridState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 360.dp)
                        .testTag(PhotoRecommendationGridTestTag),
                    contentPadding = PaddingValues(top = 18.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    gridItems(
                        items = recommendationPagingState.photos,
                        key = SelectedPhoto::id,
                    ) { photo ->
                        val selected = photo.id in recommendationPagingState.selectedIds
                        RecommendedPhoto(
                            photo = photo,
                            selected = selected,
                            onClick = {
                                val nextState = recommendationPagingState.toggleSelection(photo.id)
                                recommendationSelectionMessage = if (
                                    !selected && nextState == recommendationPagingState
                                ) {
                                    suggestionLimitMessage
                                } else {
                                    null
                                }
                                recommendationPagingState = nextState
                            },
                        )
                    }
                }
                if (isRecommendationLoading && recommendationPagingState.photos.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            color = TripRecordPalette.current.accent,
                            strokeWidth = 1.5.dp,
                        )
                        Text(
                            text = stringResource(Res.string.editor_load_more_photos),
                            color = TripRecordPalette.current.muted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
                TextButton(
                    onClick = {
                        val selectedPhotos = recommendationPagingState.photos
                            .filter { it.id in recommendationPagingState.selectedIds }
                        isPreparingRecommendationPhotos = true
                        onPhotoLoadingChanged(true)
                        photoLibrary.prepareForAdding(selectedPhotos) { preparedPhotos ->
                            isPreparingRecommendationPhotos = false
                            onPhotoLoadingChanged(false)
                            if (preparedPhotos.isEmpty()) {
                                photoMessage = originalUnavailable
                            } else {
                                analytics.logEvent(
                                    MapmoryAnalyticsEvent.PHOTOS_ADDED,
                                    mapOf("source" to "recommendation", "count" to preparedPhotos.size.toString()),
                                )
                                onPhotosAdded(preparedPhotos)
                                showRecommendationSheet = false
                                photoMessage = null
                                recommendationSelectionMessage = null
                            }
                        }
                    },
                    enabled = recommendationPagingState.selectedIds.isNotEmpty() &&
                        !isPreparingRecommendationPhotos,
                    modifier = Modifier.align(Alignment.End).padding(horizontal = 20.dp),
                ) {
                    Text(
                        if (isPreparingRecommendationPhotos) {
                            stringResource(Res.string.editor_load_originals)
                        } else {
                            stringResource(Res.string.editor_add_selected_photos)
                        },
                        color = TripRecordPalette.current.accent,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    photoPermissionIssue?.let { issue ->
        PhotoPermissionDialog(
            issue = issue,
            onOpenSettings = {
                photoPermissionIssue = null
                photoLibrary.openAppSettings()
            },
            onExit = { photoPermissionIssue = null },
        )
    }

    val activeDatePickerTarget = datePickerTarget
    val isStartDatePicker = activeDatePickerTarget == StartDatePickerTarget
    val today = remember(activeDatePickerTarget) {
        Clock.System.now()
            .toLocalDateTime(TimeZone.currentSystemDefault())
            .date
            .toString()
    }
    val minimumDate = if (activeDatePickerTarget == EndDatePickerTarget) {
        endDatePickerMinimumDate(uiState.startDate, today)
    } else {
        null
    }
    val maximumDate = if (activeDatePickerTarget == StartDatePickerTarget) {
        startDatePickerMaximumDate(uiState.endDate, today)
    } else {
        today
    }
    val selectedDate = when (activeDatePickerTarget) {
        StartDatePickerTarget -> uiState.startDate
        EndDatePickerTarget -> uiState.endDate
        else -> null
    }
    PlatformDatePicker(
        visible = activeDatePickerTarget != null,
        initialDate = initialSelectableTripRecordDate(
            selectedDate = selectedDate,
            fallbackDate = today,
            minimumDate = minimumDate,
            maximumDate = maximumDate,
        ),
        minimumDate = minimumDate,
        maximumDate = maximumDate,
        onDateSelected = { date ->
            if (isStartDatePicker) {
                onStartDateChanged(date)
            } else if (activeDatePickerTarget == EndDatePickerTarget) {
                onEndDateChanged(date)
            }
            datePickerTarget = null
        },
        onDismiss = { datePickerTarget = null },
    )
}

@Composable
private fun EditorTopBar(
    title: String,
    onBackClick: () -> Unit,
    isSaveEnabled: Boolean,
    isSaving: Boolean,
    onSaveClick: () -> Unit,
) {
    Column {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(64.dp),
        ) {
            TextButton(
                onClick = onBackClick,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 8.dp)
                    .size(48.dp),
            ) {
                Text(
                    text = "←",
                    color = TripRecordPalette.current.text,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Light,
                )
            }
            Text(
                text = title,
                color = TripRecordPalette.current.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center),
            )
            TextButton(
                onClick = onSaveClick,
                enabled = isSaveEnabled,
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 8.dp),
            ) {
                Text(
                    text = if (isSaving) stringResource(Res.string.journal_saving) else stringResource(Res.string.editor_save),
                    color = if (isSaveEnabled) TripRecordPalette.current.accent else TripRecordPalette.current.muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        EditorDivider()
    }
}

@Composable
private fun PhotoSection(
    locationName: String,
    photos: List<TripRecordPhotoUiState>,
    onAddClick: () -> Unit,
    onRecommendClick: () -> Unit,
    onRemoveClick: (String) -> Unit,
    recommendationsAvailable: Boolean,
    isLoading: Boolean,
    isRecommendationLoading: Boolean,
    loadingProgress: PhotoLoadingProgress? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.editor_recommend_photos, locationName),
                color = TripRecordPalette.current.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            TextButton(
                onClick = onRecommendClick,
                enabled = isRecommendationLoading || (recommendationsAvailable && !isLoading),
                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(TripRecordPalette.current.photoRecommendBackground)
                    .border(
                        width = 1.dp,
                        color = TripRecordPalette.current.photoRecommendBorder,
                        shape = RoundedCornerShape(6.dp),
                    ),
            ) {
                if (isRecommendationLoading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            color = TripRecordPalette.current.photoRecommendText,
                            strokeWidth = 1.5.dp,
                        )
                        Text(
                            text = loadingProgress?.let { progress ->
                                progress.percentage?.let { percentage -> stringResource(Res.string.editor_stopped_percentage, percentage) }
                            } ?: stringResource(Res.string.editor_stopped),
                            color = TripRecordPalette.current.photoRecommendText,
                            fontSize = 9.sp,
                        )
                    }
                } else {
                    Text(
                        text = stringResource(Res.string.editor_find_photos_here),
                        color = TripRecordPalette.current.photoRecommendText,
                        fontSize = 9.sp,
                        lineHeight = 11.sp,
                    )
                }
            }
        }
        PhotoEditor(
            photos = photos,
            onAddClick = onAddClick,
            onRemoveClick = onRemoveClick,
            isAddEnabled = !isLoading && photos.size < TripRecordPhotoRules.MaxPhotosPerRecord,
            modifier = Modifier.padding(top = 12.dp, bottom = 16.dp),
        )
    }
}

@Composable
internal fun PhotoPermissionDialog(
    issue: PhotoLibraryPermissionIssue,
    onOpenSettings: () -> Unit,
    onExit: () -> Unit,
) {
    val isRestricted = issue == PhotoLibraryPermissionIssue.RESTRICTED
    AlertDialog(
        onDismissRequest = onExit,
        shape = RoundedCornerShape(20.dp),
        containerColor = TripRecordPalette.current.surface,
        titleContentColor = TripRecordPalette.current.text,
        textContentColor = TripRecordPalette.current.bodyText,
        title = {
            Text(if (isRestricted) stringResource(Res.string.editor_photo_restricted) else stringResource(Res.string.editor_full_photo_access))
        },
        text = {
            Text(
                if (isRestricted) {
                    stringResource(Res.string.editor_photo_device_restriction)
                } else {
                    stringResource(Res.string.editor_photo_access_hint)
                },
            )
        },
        confirmButton = {
            if (!isRestricted) {
                TextButton(onClick = onOpenSettings) {
                    Text(stringResource(Res.string.location_permission_settings), color = TripRecordPalette.current.accent)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onExit) {
                Text(stringResource(Res.string.editor_exit), color = TripRecordPalette.current.muted)
            }
        },
    )
}

@Composable
private fun EditorTitleField(
    value: String,
    onValueChange: (String) -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(
            color = TripRecordPalette.current.text,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        ),
        cursorBrush = SolidColor(TripRecordPalette.current.accent),
        decorationBox = { innerTextField ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isBlank()) {
                    Text(
                        text = stringResource(Res.string.editor_title_hint),
                        color = TripRecordPalette.current.muted,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                innerTextField()
            }
        },
        modifier = modifier
            .height(34.dp)
            .onFocusChanged { if (it.isFocused) onFocus() },
    )
}

@Composable
private fun DateFields(
    startDate: String,
    endDate: String,
    startDateError: String?,
    endDateError: String?,
    onStartDateClick: () -> Unit,
    onEndDateClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        DateField(
            label = stringResource(Res.string.editor_start),
            value = startDate,
            errorMessage = startDateError,
            onClick = onStartDateClick,
            modifier = Modifier.weight(1f),
        )
        DateField(
            label = stringResource(Res.string.editor_end_optional),
            value = endDate,
            errorMessage = endDateError,
            onClick = onEndDateClick,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DateField(
    label: String,
    value: String,
    errorMessage: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val date = localizedDateDisplay(value)
    Column(modifier) {
        Text(
            text = label,
            color = TripRecordPalette.current.muted,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = date ?: stringResource(Res.string.flow_choose_date),
                    color = if (date == null) TripRecordPalette.current.muted else TripRecordPalette.current.text,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "▦",
                    color = TripRecordPalette.current.muted,
                    fontSize = 16.sp,
                )
            }
        }
        EditorErrorMessage(
            message = errorMessage,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun EditorErrorMessage(
    message: String?,
    modifier: Modifier = Modifier,
) {
    val localizedMessage = localizedRecordMessage(message) ?: return
    Text(
        text = localizedMessage,
        color = TripRecordPalette.current.danger,
        fontSize = 11.sp,
        modifier = modifier,
    )
}

private fun TripRecordEditorUiState.errorMessageFor(target: TripRecordEditorErrorTarget): String? =
    fieldErrors[target]?.takeIf {
        target == TripRecordEditorErrorTarget.PHOTOS || isFieldDirty(target)
    }

@Composable
private fun EditorContentField(
    value: String,
    onValueChange: (String) -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = TextStyle(
            color = TripRecordPalette.current.text,
            fontSize = 12.sp,
            lineHeight = 18.sp,
        ),
        cursorBrush = SolidColor(TripRecordPalette.current.accent),
        decorationBox = { innerTextField ->
            Box {
                if (value.isBlank()) {
                    Text(
                        text = stringResource(Res.string.editor_note_hint),
                        color = TripRecordPalette.current.muted,
                        fontSize = 12.sp,
                    )
                }
                innerTextField()
            }
        },
        modifier = modifier
            .heightIn(min = 150.dp, max = 200.dp)
            .onFocusChanged { if (it.isFocused) onFocus() },
    )
}

@Composable
private fun EditorDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(TripRecordPalette.current.line.copy(alpha = 0.55f)),
    )
}

@Composable
private fun PhotoEditor(
    photos: List<TripRecordPhotoUiState>,
    onAddClick: () -> Unit,
    onRemoveClick: (String) -> Unit,
    isAddEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PhotoActionButton(onClick = onAddClick, enabled = isAddEnabled)
        photos.forEach { photo ->
            Box {
                PhotoPreview(photo = photo, modifier = Modifier.size(112.dp, 84.dp))
                Text(
                    text = "×",
                    color = TripRecordPalette.current.text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onRemoveClick(photo.id) }
                        .background(TripRecordPalette.current.background.copy(alpha = 0.8f))
                        .padding(horizontal = 7.dp, vertical = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun PhotoActionButton(onClick: () -> Unit, enabled: Boolean) {
    Column(
        modifier = Modifier
            .size(112.dp, 84.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .background(TripRecordPalette.current.photoGalleryBackground)
            .border(1.dp, TripRecordPalette.current.photoGalleryBorder, RoundedCornerShape(14.dp)),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(Res.string.editor_album),
            color = TripRecordPalette.current.text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(Res.string.editor_view_all),
            color = TripRecordPalette.current.muted,
            fontSize = 9.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun RecommendedPhoto(
    photo: SelectedPhoto,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .testTag("photo-recommendation-item-${photo.id}")
            .clickable(onClick = onClick),
    ) {
        PhotoPreview(photo, Modifier.fillMaxSize(), shape = RectangleShape)
        Text(
            text = localizedDateDisplay(photo.capturedAt) ?: photo.displayName,
            color = TripRecordPalette.current.contentOnMedia,
            fontSize = 10.sp,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(TripRecordPalette.current.mediaScrim)
                .padding(horizontal = 4.dp, vertical = 2.dp),
        )
        if (selected) {
            Text(
                "✓",
                color = TripRecordPalette.current.text,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .background(TripRecordPalette.current.accent, RoundedCornerShape(20.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun PhotoPreview(
    photo: SelectedPhoto,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
) {
    MapmoryAsyncImage(
        imageBytes = photo.previewBytes,
        shape = shape,
        contentDescription = photo.displayName,
        modifier = modifier,
    )
}

@Composable
private fun PhotoPreview(photo: TripRecordPhotoUiState, modifier: Modifier = Modifier) {
    MapmoryAsyncImage(
        imageBytes = photo.previewBytes?.bytesForDecoding(),
        imageUri = photo.previewUri ?: photo.localOriginalUri ?: photo.thumbnailUri ?: photo.fullResolutionUri,
        fallbackUri = photo.fullResolutionUri,
        contentDescription = photo.displayName,
        modifier = modifier,
    )
}
@Composable
private fun LocationSelector(
    selectedLocation: Location?,
    locations: List<Location>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Text(
            text = if (selectedLocation == null) {
                stringResource(Res.string.editor_destination)
            } else if (selectedLocation.countryId == KoreaCountryId) {
                stringResource(Res.string.editor_domestic_travel)
            } else {
                stringResource(Res.string.editor_international_travel)
            },
            color = TripRecordPalette.current.accent,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "⊙",
                color = TripRecordPalette.current.muted,
                fontSize = 12.sp,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = selectedLocation?.displayName(locations) ?: stringResource(Res.string.editor_choose_destination_hint),
                color = if (selectedLocation == null) TripRecordPalette.current.muted else TripRecordPalette.current.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "⌄",
                color = TripRecordPalette.current.muted,
                fontSize = 14.sp,
            )
        }
    }
}

private fun Location.displayName(locations: List<Location>): String {
    if (type != LocationType.DISTRICT) return name
    val parentName = locations.firstOrNull { it.id == parentId }?.name ?: return name
    return "$parentName $name"
}

@Composable
private fun LocationSearchResult(
    location: Location,
    locations: List<Location>,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .background(if (selected) TripRecordPalette.current.accentSoft else TripRecordPalette.current.surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = location.name,
                color = TripRecordPalette.current.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "${locationTypeLabel(location)} · ${locationContext(location, locations)}",
                color = TripRecordPalette.current.muted,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (selected) {
            Text(
                text = stringResource(Res.string.editor_selected),
                color = TripRecordPalette.current.accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Preview(
    name = "여행 기록 작성",
    showBackground = true,
    widthDp = 412,
    heightDp = 900,
)
@Composable
fun TripRecordEditorScreenPreview() {
    PreviewSurface {
        TripRecordEditorScreen(
            uiState = TripRecordEditorUiState(
                selectedLocation = previewLocations[1],
                title = "봄날의 서울",
                content = "천천히 걸으며 발견한 서울의 새로운 모습",
                startDate = "2026-04-12",
                endDate = "2026-04-14",
            ),
            locations = previewLocations,
            onLocationSelected = {},
            onTitleChanged = {},
            onContentChanged = {},
            onStartDateChanged = {},
            onEndDateChanged = {},
            onSaveClick = {},
            onBackClick = {},
        )
    }
}

@Preview(
    name = "여행 기록 작성 빈 상태",
    showBackground = true,
    widthDp = 412,
    heightDp = 900,
)
@Composable
fun EmptyTripRecordEditorScreenPreview() {
    PreviewSurface {
        TripRecordEditorScreen(
            uiState = TripRecordEditorUiState(),
            locations = previewLocations,
            onLocationSelected = {},
            onTitleChanged = {},
            onContentChanged = {},
            onStartDateChanged = {},
            onEndDateChanged = {},
            onSaveClick = {},
            onBackClick = {},
        )
    }
}

@Preview(
    name = "여행 기록 작성 오류",
    showBackground = true,
    widthDp = 412,
    heightDp = 900,
)
@Composable
fun ErrorTripRecordEditorScreenPreview() {
    PreviewSurface {
        TripRecordEditorScreen(
            uiState = TripRecordEditorUiState(
                dirtyFields = setOf(
                    TripRecordEditorErrorTarget.LOCATION,
                ),
                fieldErrors = mapOf(
                    TripRecordEditorErrorTarget.LOCATION to "여행 장소를 선택해 주세요.",
                ),
            ),
            locations = previewLocations,
            onLocationSelected = {},
            onTitleChanged = {},
            onContentChanged = {},
            onStartDateChanged = {},
            onEndDateChanged = {},
            onSaveClick = {},
            onBackClick = {},
        )
    }
}

@Composable
private fun locationTypeLabel(location: Location): String = when {
    location.countryId != KoreaCountryId -> stringResource(Res.string.editor_country)
    location.type == LocationType.PROVINCE -> stringResource(Res.string.editor_province)
    else -> stringResource(Res.string.editor_district)
}

@Composable
private fun locationContext(location: Location, locations: List<Location>): String = when {
    location.countryId != KoreaCountryId -> stringResource(Res.string.editor_world_map)
    location.type == LocationType.PROVINCE -> stringResource(Res.string.map_south_korea)
    else -> locations.firstOrNull { it.id == location.parentId }?.name ?: stringResource(Res.string.map_south_korea)
}

// Keep drags and flings at search-list boundaries from scrolling the surrounding form.
internal val consumeLocationListOverscrollConnection = object : NestedScrollConnection {
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = Offset(x = 0f, y = available.y)

    override suspend fun onPostFling(
        consumed: Velocity,
        available: Velocity,
    ): Velocity = Velocity(x = 0f, y = available.y)
}


private const val KoreaCountryId = 1L
