package com.mapmory.shared.presentation.triprecord.screen

import com.mapmory.shared.presentation.components.MapmoryPhotoExpansion
import com.mapmory.shared.presentation.components.ScrollToTopEffect
import com.mapmory.shared.presentation.components.MapmoryPhotoViewer
import com.mapmory.shared.presentation.components.MapmoryAsyncImage
import androidx.compose.animation.core.animateDpAsState
import com.mapmory.shared.presentation.components.PhotoListScrollBar
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.mapmory.shared.presentation.components.LocalMapmoryImageTransitionScope
import androidx.compose.ui.unit.sp
import com.mapmory.shared.LocalMapmoryTheme
import com.mapmory.shared.analytics.emit
import com.mapmory.shared.analytics.LocalMapmoryAnalytics
import com.mapmory.shared.analytics.MapmoryAnalyticsEvent
import com.mapmory.shared.domain.model.Location
import com.mapmory.shared.domain.model.LocationType
import com.mapmory.shared.domain.model.PlaceAttribution
import com.mapmory.shared.domain.model.PlaceCandidate
import com.mapmory.shared.domain.model.PlaceReference
import com.mapmory.shared.domain.model.PlaceRules
import com.mapmory.shared.domain.model.TripRecordPhotoRules
import com.mapmory.shared.presentation.map.data.GeneratedKoreaDistrictMapData
import com.mapmory.shared.presentation.map.data.GeneratedWorldMapData
import com.mapmory.shared.presentation.map.domain.findCurrentTripRecordLocation
import com.mapmory.shared.presentation.map.rememberCurrentLocationActions
import com.mapmory.shared.presentation.photo.CoverPreview
import com.mapmory.shared.presentation.photo.CoverPreviewEvent
import com.mapmory.shared.presentation.photo.CoverPreviewGraceMillis
import com.mapmory.shared.presentation.photo.CoverPreviewStage
import com.mapmory.shared.presentation.photo.after
import com.mapmory.shared.presentation.photo.initialCoverPreviewDisplay
import com.mapmory.shared.presentation.photo.layers
import com.mapmory.shared.presentation.photo.PhotoLibraryActionsFactory
import com.mapmory.shared.presentation.photo.PhotoLibraryPermissionIssue
import com.mapmory.shared.presentation.photo.PhotoLoadingProgress
import com.mapmory.shared.presentation.photo.PhotoRecommendationPagingState
import com.mapmory.shared.presentation.photo.RecommendationLoadKey
import com.mapmory.shared.presentation.photo.SelectedPhoto
import com.mapmory.shared.presentation.photo.accept
import com.mapmory.shared.presentation.photo.photoRecommendationDateRange
import com.mapmory.shared.presentation.photo.rememberPhotoLibraryActions
import com.mapmory.shared.presentation.photo.selectAllLoadedPhotos
import com.mapmory.shared.presentation.photo.setSelection
import com.mapmory.shared.presentation.photo.shouldLoadNextRecommendationPage
import com.mapmory.shared.presentation.photo.toggleSelection
import com.mapmory.shared.presentation.photo.withCoverPreview
import com.mapmory.shared.presentation.triprecord.selectableTripRecordDestinations
import com.mapmory.shared.presentation.triprecord.state.TripRecordEditorUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal enum class NewRecordFlowStep {
    LOCATION,
    PHOTO_LOADING,
    PHOTO_PICKER,
    COVER_SELECTION,
}

internal enum class NewRecordBackAction {
    IGNORE,
    CLOSE_PREVIEW,
    CONFIRM_PHOTO_LOADING,
    CONFIRM_PHOTO_PICKER,
    EXIT_FLOW,
}

internal fun newRecordBackAction(
    step: NewRecordFlowStep,
    isSaving: Boolean,
    hasOpenPhotoPreview: Boolean,
    isPhotoLoading: Boolean,
): NewRecordBackAction = when {
    isSaving -> NewRecordBackAction.IGNORE
    hasOpenPhotoPreview -> NewRecordBackAction.CLOSE_PREVIEW
    step == NewRecordFlowStep.PHOTO_LOADING && isPhotoLoading -> {
        NewRecordBackAction.CONFIRM_PHOTO_LOADING
    }
    step == NewRecordFlowStep.PHOTO_PICKER -> NewRecordBackAction.CONFIRM_PHOTO_PICKER
    else -> NewRecordBackAction.EXIT_FLOW
}

private const val KoreaCountryId = 1L
private const val PlaceSearchDebounceMillis = 350L
private const val PhotoListPrefetchItems = 4
private const val PhotoLimitMessageDurationMillis = 3_000L
private const val DragAutoScrollFrameMillis = 16L
private const val DefaultPhotoGridColumns = 2
private const val MinPhotoGridColumns = 1
private const val MaxPhotoGridColumns = 6
private const val PhotoGridZoomThreshold = 1.25f

internal data class PhotoGridPinchResult(
    val columnCount: Int,
    val accumulatedZoom: Float,
)

internal fun photoGridPinchResultAfterZoom(current: Int, accumulatedZoom: Float): PhotoGridPinchResult? {
    val nextColumns = when {
        accumulatedZoom >= PhotoGridZoomThreshold -> (current - 1).coerceAtLeast(MinPhotoGridColumns)
        accumulatedZoom <= 1f / PhotoGridZoomThreshold -> (current + 1).coerceAtMost(MaxPhotoGridColumns)
        else -> return null
    }
    val columnsChanged = nextColumns != current

    return PhotoGridPinchResult(
        columnCount = nextColumns,
        accumulatedZoom = when {
            !columnsChanged -> 1f
            accumulatedZoom >= PhotoGridZoomThreshold -> accumulatedZoom / PhotoGridZoomThreshold
            else -> accumulatedZoom * PhotoGridZoomThreshold
        },
    )
}

internal fun shouldShowPhotoPreviewButton(columnCount: Int): Boolean = columnCount < 5


internal fun photoDragAutoScrollVelocity(
    pointerY: Float,
    viewportTop: Float,
    viewportBottom: Float,
    edgeSize: Float,
    maximumStep: Float,
): Float {
    if (edgeSize <= 0f || viewportBottom <= viewportTop) return 0f
    return when {
        pointerY < viewportTop + edgeSize -> {
            val proximity = ((viewportTop + edgeSize - pointerY) / edgeSize).coerceIn(0f, 1f)
            -maximumStep * proximity * proximity
        }
        pointerY > viewportBottom - edgeSize -> {
            val proximity = ((pointerY - (viewportBottom - edgeSize)) / edgeSize).coerceIn(0f, 1f)
            maximumStep * proximity * proximity
        }
        else -> 0f
    }
}

internal class PhotoDragSelectionController(
    private val selectedIds: () -> Set<String>,
    private val onSelectionChanged: (photoId: String, selected: Boolean) -> Unit,
    private val orderedIds: () -> List<String> = { emptyList() },
    private val maxSelectionCount: Int = TripRecordPhotoRules.MaxPhotosPerRecord,
) {
    private val boundsByPhotoId = mutableMapOf<String, Rect>()
    private var initialSelectedIds = emptySet<String>()
    private var currentSelectedIds = mutableSetOf<String>()
    private var anchorId: String? = null
    private var selectionValue: Boolean? = null

    fun photoAt(position: Offset): String? = boundsByPhotoId.entries
        .firstOrNull { (_, bounds) -> bounds.contains(position) }?.key

    fun updateBounds(photoId: String, bounds: Rect) {
        boundsByPhotoId[photoId] = bounds
    }

    fun remove(photoId: String) {
        boundsByPhotoId.remove(photoId)
    }

    fun start(photoId: String, positionInRoot: Offset) {
        initialSelectedIds = selectedIds().toSet()
        currentSelectedIds = initialSelectedIds.toMutableSet()
        anchorId = photoId
        selectionValue = photoId !in currentSelectedIds
        moveTo(positionInRoot)
    }

    fun moveTo(positionInRoot: Offset) {
        val anchor = anchorId ?: return
        val selected = selectionValue ?: return
        val target = photoAt(positionInRoot) ?: boundsByPhotoId.entries.minByOrNull { (_, bounds) ->
            val dx = positionInRoot.x - positionInRoot.x.coerceIn(bounds.left, bounds.right)
            val dy = positionInRoot.y - positionInRoot.y.coerceIn(bounds.top, bounds.bottom)
            dx * dx + dy * dy
        }?.key ?: return
        val ids = orderedIds().ifEmpty { boundsByPhotoId.keys.toList() }
        val start = ids.indexOf(anchor)
        val end = ids.indexOf(target)
        if (start < 0 || end < 0) return
        val range = if (start <= end) start..end else start downTo end
        val rangeIds = range.map { ids[it] }
        val desired = if (selected) {
            initialSelectedIds + rangeIds.filterNot(initialSelectedIds::contains)
                .take((maxSelectionCount - initialSelectedIds.size).coerceAtLeast(0))
        } else {
            initialSelectedIds - rangeIds.toSet()
        }
        // Restore contracted ranges before adding new items so the limit never blocks restoration.
        (currentSelectedIds - desired).forEach { onSelectionChanged(it, false) }
        (desired - currentSelectedIds).forEach { onSelectionChanged(it, true) }
        currentSelectedIds = desired.toMutableSet()
    }

    fun finish() {
        anchorId = null
        selectionValue = null
        initialSelectedIds = emptySet()
        currentSelectedIds.clear()
    }
}

@Composable
internal fun NewTripRecordFlowScreen(
    uiState: TripRecordEditorUiState,
    locations: List<Location>,
    onLocationSelected: (Location) -> Unit,
    onLocationCleared: () -> Unit,
    onLocationTouched: () -> Unit,
    onPlaceSearchQueryChanged: () -> Unit,
    onSearchPlaces: suspend (String) -> Unit,
    onPlaceCandidateSelected: suspend (PlaceCandidate) -> Location?,
    onSelectedPlaceCleared: () -> Unit,
    onPhotosAdded: (List<SelectedPhoto>) -> Unit,
    onPhotoRemoved: (String) -> Unit,
    onPhotoLoadingChanged: (Boolean) -> Unit,
    onSaveClick: () -> Unit,
    onBackClick: () -> Unit,
    onCoverRegionRequested: suspend (List<SelectedPhoto>) -> Unit = {},
    /** 대표 사진 단계로 넘어갈 때 고른 사진 id를 업로드 순서(대표 사진 먼저)로 알린다. 원본 미리 받기에 쓴다. */
    onPhotoSelectionConfirmed: (List<String>) -> Unit = {},
    onConfirmedPhotoLoadingBackClick: () -> Unit = onBackClick,
    recordedPhotoIds: Set<String> = emptySet(),
    photoUsageReady: Boolean = true,
    startWithPhotoSearch: Boolean = false,
    saveActionLabel: String = stringResource(Res.string.flow_save_entry),
    onInternalBackHandlerChanged: (handler: (() -> Boolean)?) -> Unit = {},
    retainedState: RetainedPhotoFlowState = remember { RetainedPhotoFlowState() },
    onGestureHandlersChanged: ((() -> Boolean)?, (() -> Boolean)?) -> Unit = { _, _ -> },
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
    val keyboard = LocalSoftwareKeyboardController.current
    val placeSelectionScope = rememberCoroutineScope()
    val regionMissing = stringResource(Res.string.flow_location_region_missing)
    val currentLocationFailed = stringResource(Res.string.flow_current_location_failed)
    val checkingRecorded = stringResource(Res.string.flow_checking_recorded_photos)
    val allPhotosRecorded = stringResource(Res.string.flow_already_recorded_all)
    val placeRequired = stringResource(Res.string.flow_place_required)
    val noLocationSearch = stringResource(Res.string.flow_no_location_search)
    val photoRequired = stringResource(Res.string.flow_photo_required)
    val photoPermissionRationale = stringResource(Res.string.flow_photo_permission_rationale)
    val selectableLocations = remember(locations) {
        locations.selectableTripRecordDestinations()
    }
    var stepName by rememberSaveable(startWithPhotoSearch) {
        mutableStateOf(
            if (startWithPhotoSearch) {
                NewRecordFlowStep.PHOTO_LOADING.name
            } else {
                NewRecordFlowStep.LOCATION.name
            },
        )
    }
    val step = NewRecordFlowStep.valueOf(stepName)
    var excludeRecordedPhotos by rememberSaveable { mutableStateOf(true) }
    val interactedFields = remember { mutableSetOf<String>() }
    var locationSearchQuery by rememberSaveable { mutableStateOf("") }
    var detailsErrorMessage by remember { mutableStateOf<String?>(null) }
    var photoMessage by remember { mutableStateOf<String?>(null) }
    var transientPhotoMessage by remember { mutableStateOf<String?>(null) }
    var transientPhotoMessageVersion by remember { mutableStateOf(0) }
    var photoLoadingProgress by remember { mutableStateOf<PhotoLoadingProgress?>(null) }
    var isPreparingPhotoPreviews by remember { mutableStateOf(false) }
    var isRecommendationLoading by remember { mutableStateOf(false) }
    var photoPermissionIssue by remember { mutableStateOf<PhotoLibraryPermissionIssue?>(null) }
    var recommendationPagingState by retainedState.paging
    var selectedCoverPhotoId by rememberSaveable { mutableStateOf<String?>(null) }
    // Only the current cover's large preview is kept; switching photos replaces it.
    var coverPreview by remember { mutableStateOf<CoverPreview?>(null) }
    // Photo whose large preview request is in flight; cleared by its callback or cancellation.
    var coverPreviewLoadingId by remember { mutableStateOf<String?>(null) }
    // Photo whose large preview request ended (with or without an image); lets the cover image stop waiting.
    var coverPreviewFinishedId by remember { mutableStateOf<String?>(null) }
    var isWaitingForCoverPreview by remember { mutableStateOf(false) }
    val coverSaveScope = rememberCoroutineScope()
    var forwardStep by retainedState.forwardStep
    var forwardPreview by retainedState.forwardPreview
    var lastAutoLoadTriggerKey by remember { mutableStateOf<RecommendationLoadKey?>(null) }
    var lastSelectAllLoadTriggerKey by remember { mutableStateOf<RecommendationLoadKey?>(null) }
    var isSelectingAllPhotos by remember { mutableStateOf(false) }
    var isRefreshingRecordedPhotoFilter by remember { mutableStateOf(false) }
    var showPhotoLoadingBackConfirmation by remember { mutableStateOf(false) }
    var showPhotoPickerBackConfirmation by remember { mutableStateOf(false) }
    var previewPhotoId by rememberSaveable { mutableStateOf<String?>(null) }
    var fullResolutionPreviewBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pendingLocation by remember { mutableStateOf<Location?>(null) }
    var isResolvingCurrentLocation by remember { mutableStateOf(false) }
    var currentLocationError by remember { mutableStateOf<String?>(null) }
    var currentLocationRequestId by remember { mutableStateOf(0) }
    var currentLocationResolutionJob by remember { mutableStateOf<Job?>(null) }
    val currentLocationActions = rememberCurrentLocationActions(
        onLocation = { point ->
            if (stepName == NewRecordFlowStep.LOCATION.name) {
                currentLocationError = null
                currentLocationResolutionJob?.cancel()
                val requestId = ++currentLocationRequestId
                isResolvingCurrentLocation = true
                currentLocationResolutionJob = placeSelectionScope.launch {
                    try {
                        val location = findCurrentTripRecordLocation(
                            point = point,
                            districtBoundaries = GeneratedKoreaDistrictMapData.overviewDistricts(),
                            countryBoundaries = GeneratedWorldMapData.countries,
                            locations = locations,
                        )
                        if (requestId != currentLocationRequestId || stepName != NewRecordFlowStep.LOCATION.name) {
                            return@launch
                        }
                        if (location == null) {
                            currentLocationError = regionMissing
                            return@launch
                        }
                        keyboard?.hide()
                        onLocationTouched()
                        onPlaceSearchQueryChanged()
                        onSelectedPlaceCleared()
                        onLocationSelected(location)
                        pendingLocation = null
                        locationSearchQuery = location.flowDisplayName(locations)
                        currentLocationError = null
                        detailsErrorMessage = null
                        analytics.logEvent(
                            MapmoryAnalyticsEvent.RECORD_LOCATION_SELECTED,
                            mapOf(
                                "source" to "current_location",
                                "location_type" to location.type.name.lowercase(),
                            ),
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        if (requestId == currentLocationRequestId) {
                            currentLocationError = currentLocationFailed
                        }
                    } finally {
                        if (requestId == currentLocationRequestId) {
                            isResolvingCurrentLocation = false
                            currentLocationResolutionJob = null
                        }
                    }
                }
            }
        },
        onError = { message ->
            if (stepName == NewRecordFlowStep.LOCATION.name) currentLocationError = message
        },
    )
    fun cancelCurrentLocationLookup() {
        currentLocationRequestId += 1
        currentLocationActions.cancel()
        currentLocationResolutionJob?.cancel()
        currentLocationResolutionJob = null
        isResolvingCurrentLocation = false
    }
    LaunchedEffect(step) {
        if (step != NewRecordFlowStep.LOCATION) cancelCurrentLocationLookup()
    }
    var pendingSave by remember { mutableStateOf(false) }
    var hasStartedInitialPhotoSearch by rememberSaveable(startWithPhotoSearch) { mutableStateOf(false) }
    val photoListState = rememberLazyListState()
    ScrollToTopEffect(photoListState, enabled = step == NewRecordFlowStep.PHOTO_PICKER && previewPhotoId == null)
    var photoGridColumns by rememberSaveable { mutableStateOf(DefaultPhotoGridColumns) }
    val selectedPhotos = remember(recommendationPagingState.photos, recommendationPagingState.selectedIds) {
        recommendationPagingState.photos.filter { it.id in recommendationPagingState.selectedIds }
    }
    val preselectedLocalPhotoIds = remember(
        startWithPhotoSearch,
        uiState.recordId,
        uiState.selectedPhotos,
    ) {
        if (startWithPhotoSearch) {
            uiState.selectedPhotos
                .asSequence()
                .mapNotNull { photo -> photo.localPhotoId }
                .distinct()
                .take(TripRecordPhotoRules.MaxPhotosPerRecord)
                .toSet()
        } else {
            emptySet()
        }
    }

    fun logFieldInteraction(fieldName: String) {
        if (interactedFields.add(fieldName)) {
            analytics.logEvent(
                MapmoryAnalyticsEvent.RECORD_EDITOR_FIELD_INTERACTED,
                mapOf("field_name" to fieldName),
            )
        }
    }

    LaunchedEffect(step) {
        val stepName = when (step) {
            NewRecordFlowStep.LOCATION -> "location"
            NewRecordFlowStep.PHOTO_LOADING -> "photo_loading"
            NewRecordFlowStep.PHOTO_PICKER -> "photo_picker"
            NewRecordFlowStep.COVER_SELECTION -> "cover_selection"
        }
        analytics.logEvent(
            MapmoryAnalyticsEvent.RECORD_FLOW_STEP_VIEWED,
            mapOf("step_name" to stepName),
        )
    }

    fun showPhotoLimitMessage() {
        transientPhotoMessage = TripRecordPhotoRules.LimitMessage
        transientPhotoMessageVersion += 1
    }

    fun cancelSelectAllContinuation() {
        isSelectingAllPhotos = false
        lastSelectAllLoadTriggerKey = null
    }

    LaunchedEffect(transientPhotoMessageVersion) {
        if (transientPhotoMessage == null) return@LaunchedEffect
        delay(PhotoLimitMessageDurationMillis)
        transientPhotoMessage = null
    }

    fun replaceEditorPhotos(photos: List<SelectedPhoto>) {
        uiState.selectedPhotos.forEach { photo -> onPhotoRemoved(photo.id) }
        onPhotosAdded(photos)
    }

    val photoLibrary = photoLibraryActionsFactory(
        { photos ->
            val acceptedPhotos = photos.take(TripRecordPhotoRules.MaxPhotosPerRecord)
            if (photos.size > acceptedPhotos.size) showPhotoLimitMessage()
            if (acceptedPhotos.isNotEmpty()) {
                analytics.logEvent(
                    MapmoryAnalyticsEvent.PHOTOS_ADDED,
                    mapOf("source" to "gallery", "count" to acceptedPhotos.size.toString()),
                )
                if (startWithPhotoSearch) {
                    val current = recommendationPagingState
                    val combined = (current.photos + acceptedPhotos).distinctBy { it.id }
                    recommendationPagingState = current.copy(
                        photos = combined,
                        selectedIds = (current.selectedIds + acceptedPhotos.map { it.id })
                            .take(TripRecordPhotoRules.MaxPhotosPerRecord).toSet(),
                    )
                    if (current.selectedIds.size + acceptedPhotos.count { it.id !in current.selectedIds } >
                        TripRecordPhotoRules.MaxPhotosPerRecord
                    ) showPhotoLimitMessage()
                } else {
                    recommendationPagingState = PhotoRecommendationPagingState(
                        photos = acceptedPhotos,
                        selectedIds = acceptedPhotos.mapTo(mutableSetOf()) { it.id },
                    )
                    selectedCoverPhotoId = acceptedPhotos.first().id
                    stepName = NewRecordFlowStep.COVER_SELECTION.name
                    onPhotoSelectionConfirmed(acceptedPhotos.map(SelectedPhoto::id))
                }
                photoMessage = null
            }
        },
        { page ->
            val pagingStateToUpdate = if (isRefreshingRecordedPhotoFilter) {
                PhotoRecommendationPagingState()
            } else {
                recommendationPagingState
            }
            pagingStateToUpdate
                .accept(
                    page = page,
                    autoSelectNewPhotos = false,
                    preselectedIds = preselectedLocalPhotoIds,
                )
                ?.let { nextState ->
                    analytics.emit(MapmoryAnalyticsEvent.PHOTO_RECOMMENDATION_PAGE_LOADED, mapOf(
                        "result_count" to page.photos.size.toString(),
                        "has_more" to page.hasMore.toString(),
                    ))
                    recommendationPagingState = if (isSelectingAllPhotos) {
                        nextState.selectAllLoadedPhotos()
                    } else {
                        nextState
                    }
                    isRefreshingRecordedPhotoFilter = false
                    if (stepName == NewRecordFlowStep.PHOTO_LOADING.name) {
                        isPreparingPhotoPreviews = false
                        stepName = NewRecordFlowStep.PHOTO_PICKER.name
                    }
                    if (nextState.photos.isEmpty() && !page.hasMore) {
                        photoMessage = if (page.excludedCount > 0) {
                            allPhotosRecorded
                        } else {
                            null
                        }
                    } else if (nextState.photos.isNotEmpty()) {
                        photoMessage = null
                    }
                }
        },
        { message ->
            photoMessage = message
            isRefreshingRecordedPhotoFilter = false
        },
        { isLoading ->
            onPhotoLoadingChanged(isLoading)
        },
        { progress ->
            photoLoadingProgress = progress
            isPreparingPhotoPreviews = progress.total > 0 && progress.processed >= progress.total
        },
        { isLoading -> isRecommendationLoading = isLoading },
        { issue ->
            analytics.emit(MapmoryAnalyticsEvent.PHOTO_PERMISSION_REQUIRED, mapOf("permission_state" to issue.name.lowercase()))
            photoPermissionIssue = issue
        },
    )

    DisposableEffect(previewPhotoId) {
        onDispose { photoLibrary.cancelFullResolutionPreview() }
    }
    LaunchedEffect(previewPhotoId) {
        val photoId = previewPhotoId ?: run {
            fullResolutionPreviewBytes = null
            return@LaunchedEffect
        }
        val photo = recommendationPagingState.photos.firstOrNull { it.id == photoId }
            ?: return@LaunchedEffect
        fullResolutionPreviewBytes = null
        if (photo.fullResolutionUri == null) {
            photoLibrary.loadFullResolutionPreview(photo) { bytes ->
                if (previewPhotoId == photoId) fullResolutionPreviewBytes = bytes
            }
        }
    }

    // The grid preview is 256px; the cover screen shows one photo large, so request it separately.
    val coverPreviewPhoto = if (step == NewRecordFlowStep.COVER_SELECTION) {
        selectedPhotos.firstOrNull { it.id == selectedCoverPhotoId } ?: selectedPhotos.firstOrNull()
    } else {
        null
    }
    DisposableEffect(coverPreviewPhoto?.id) {
        onDispose {
            photoLibrary.cancelCoverPreview()
            coverPreviewLoadingId = null
            // A finished (failed) request for the photo being left must not skip the wait on return.
            coverPreviewFinishedId = null
        }
    }
    LaunchedEffect(coverPreviewPhoto?.id) {
        val photo = coverPreviewPhoto ?: return@LaunchedEffect
        if (coverPreview?.photoId == photo.id) return@LaunchedEffect
        coverPreviewLoadingId = photo.id
        if (coverPreviewFinishedId == photo.id) coverPreviewFinishedId = null
        // Platforms without a large preview (Android) answer null immediately, so nothing waits.
        photoLibrary.loadCoverPreview(photo) { bytes ->
            if (coverPreviewLoadingId == photo.id) coverPreviewLoadingId = null
            coverPreviewFinishedId = photo.id
            if (bytes != null) coverPreview = CoverPreview(photo.id, bytes)
        }
    }

    LaunchedEffect(
        isSelectingAllPhotos,
        recommendationPagingState.generation,
        recommendationPagingState.photos.size,
        recommendationPagingState.selectedIds.size,
        recommendationPagingState.hasMore,
        isRecommendationLoading,
    ) {
        if (!isSelectingAllPhotos) return@LaunchedEffect

        val selectedState = recommendationPagingState.selectAllLoadedPhotos()
        if (selectedState != recommendationPagingState) {
            recommendationPagingState = selectedState
            return@LaunchedEffect
        }
        if (
            selectedState.selectedIds.size >= selectedState.maxSelectionCount ||
            !selectedState.hasMore
        ) {
            isSelectingAllPhotos = false
            lastSelectAllLoadTriggerKey = null
            return@LaunchedEffect
        }
        if (isRecommendationLoading) return@LaunchedEffect

        val generation = selectedState.generation ?: return@LaunchedEffect
        val currentKey = RecommendationLoadKey(generation, selectedState.photos.size)
        if (lastSelectAllLoadTriggerKey != currentKey) {
            lastSelectAllLoadTriggerKey = currentKey
            photoLibrary.loadNextRecommendationPage()
        }
    }

    val filteredLocations = remember(locationSearchQuery, selectableLocations, locations) {
        val query = locationSearchQuery.trim()
        if (query.isEmpty()) {
            emptyList()
        } else {
            selectableLocations.filter { location ->
                location.name.contains(query, ignoreCase = true) ||
                    location.flowDisplayName(locations).contains(query, ignoreCase = true) ||
                    location.regionCode.contains(query, ignoreCase = true)
            }
        }
    }

    LaunchedEffect(uiState.selectedLocation?.id, uiState.selectedPlace?.placeId) {
        val selectedValue = uiState.selectedPlace?.name?.takeIf(String::isNotBlank)
            ?: uiState.selectedLocation?.flowDisplayName(locations)
        if (locationSearchQuery.isBlank() && selectedValue != null) {
            locationSearchQuery = selectedValue
        }
    }

    LaunchedEffect(
        locationSearchQuery,
        uiState.selectedLocation?.id,
        uiState.selectedPlace?.placeId,
        uiState.isSelectingPlace,
        uiState.manualRegionRequired,
    ) {
        val query = locationSearchQuery.trim()
        val selectedRegionName = uiState.selectedLocation?.flowDisplayName(locations)
        if (
            !uiState.isPlaceSearchAvailable ||
            !PlaceRules.isSearchableQuery(query) ||
            query.equals(uiState.selectedPlace?.name, ignoreCase = true) ||
            query.equals(selectedRegionName, ignoreCase = true) ||
            uiState.isSelectingPlace ||
            uiState.manualRegionRequired
        ) {
            return@LaunchedEffect
        }
        delay(PlaceSearchDebounceMillis)
        onSearchPlaces(query.take(PlaceRules.MaxQueryLength))
    }

    LaunchedEffect(
        step,
        recommendationPagingState.generation,
        recommendationPagingState.photos.size,
        recommendationPagingState.hasMore,
        isRecommendationLoading,
        isSelectingAllPhotos,
    ) {
        if (
            step != NewRecordFlowStep.PHOTO_PICKER ||
            isRecommendationLoading ||
            isSelectingAllPhotos
        ) {
            return@LaunchedEffect
        }
        snapshotFlow {
            val info = photoListState.layoutInfo
            val lastVisibleIndex = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 &&
                lastVisibleIndex >= info.totalItemsCount - PhotoListPrefetchItems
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

    fun returnToPreviousStep() {
        if (step == NewRecordFlowStep.COVER_SELECTION) {
            if (!uiState.isSaving && !pendingSave) stepName = NewRecordFlowStep.PHOTO_PICKER.name
            return
        }
        when (
            newRecordBackAction(
                step = step,
                isSaving = uiState.isSaving,
                hasOpenPhotoPreview = previewPhotoId != null,
                isPhotoLoading = uiState.isPhotoLoading ||
                    isRecommendationLoading ||
                    isPreparingPhotoPreviews ||
                    isRefreshingRecordedPhotoFilter,
            )
        ) {
            NewRecordBackAction.IGNORE -> Unit
            NewRecordBackAction.CLOSE_PREVIEW -> previewPhotoId = null
            NewRecordBackAction.CONFIRM_PHOTO_LOADING -> {
                showPhotoLoadingBackConfirmation = true
            }
            NewRecordBackAction.CONFIRM_PHOTO_PICKER -> {
                showPhotoPickerBackConfirmation = true
            }
            NewRecordBackAction.EXIT_FLOW -> {
                if (startWithPhotoSearch || step == NewRecordFlowStep.LOCATION) {
                    onBackClick()
                } else {
                    photoLibrary.cancelRecommendation()
                    isPreparingPhotoPreviews = false
                    isRefreshingRecordedPhotoFilter = false
                    onPhotoLoadingChanged(false)
                    stepName = NewRecordFlowStep.LOCATION.name
                }
            }
        }
    }

    val latestInternalBackHandler by rememberUpdatedState {
        returnToPreviousStep()
        true
    }
    DisposableEffect(step) {
        onInternalBackHandlerChanged(
            if (step == NewRecordFlowStep.LOCATION) null else ({ latestInternalBackHandler() }),
        )
        onDispose {
            onInternalBackHandlerChanged(null)
        }
    }

    fun beginPhotoSearch(
        keepPhotoPickerVisible: Boolean = false,
        shouldExcludeRecordedPhotos: Boolean = excludeRecordedPhotos,
        preserveLoadedPhotos: Boolean = false,
    ) {
        if (!preserveLoadedPhotos) {
            forwardStep = null
            forwardPreview = null
        }
        if (!photoUsageReady) {
            detailsErrorMessage = checkingRecorded
            return
        }
        photoLibrary.setExcludedPhotoIds(
            if (shouldExcludeRecordedPhotos && !startWithPhotoSearch) recordedPhotoIds else emptySet(),
        )
        if (!keepPhotoPickerVisible && !preserveLoadedPhotos) {
            val existingPhotos = if (startWithPhotoSearch) {
                uiState.selectedPhotos.map { photo ->
                    SelectedPhoto(
                        id = photo.localPhotoId ?: photo.id,
                        displayName = photo.displayName,
                        previewBytes = photo.previewBytes?.bytesForDecoding(),
                        previewUri = photo.previewUri,
                        fullResolutionUri = photo.fullResolutionUri ?: photo.previewUri,
                        latitude = photo.latitude,
                        longitude = photo.longitude,
                        capturedAt = photo.capturedAt,
                    )
                }
            } else emptyList()
            recommendationPagingState = PhotoRecommendationPagingState(
                photos = existingPhotos,
                selectedIds = existingPhotos.mapTo(mutableSetOf()) { it.id },
            )
        }
        val location = uiState.selectedLocation
        when {
            location == null -> {
                onLocationTouched()
                detailsErrorMessage = placeRequired
            }
            !photoLibrary.recommendationsAvailable -> {
                photoMessage = noLocationSearch
                stepName = NewRecordFlowStep.PHOTO_PICKER.name
            }
            else -> {
                logFieldInteraction("photos")
                detailsErrorMessage = null
                if (!keepPhotoPickerVisible) photoMessage = null
                photoLoadingProgress = null
                isPreparingPhotoPreviews = false
                lastAutoLoadTriggerKey = null
                lastSelectAllLoadTriggerKey = null
                isSelectingAllPhotos = false
                isRefreshingRecordedPhotoFilter = keepPhotoPickerVisible && !preserveLoadedPhotos
                if (!keepPhotoPickerVisible) {
                    stepName = NewRecordFlowStep.PHOTO_LOADING.name
                }
                analytics.logEvent(
                    MapmoryAnalyticsEvent.PHOTO_RECOMMENDATION_STARTED,
                    mapOf("location_type" to location.type.name.lowercase()),
                )
                val parentName = locations.firstOrNull { it.id == location.parentId }?.name
                val dateRange = if (startWithPhotoSearch) {
                    photoRecommendationDateRange(uiState.startDate, uiState.endDate)
                } else {
                    null
                }
                if (dateRange == null) {
                    photoLibrary.recommendForLocation(location, parentName)
                } else {
                    photoLibrary.recommendForLocationInDateRange(location, parentName, dateRange)
                }
            }
        }
    }

    fun resumePhotoSearch() {
        retainedState.resumeSearch = false
        recommendationPagingState = recommendationPagingState.copy(generation = null)
        beginPhotoSearch(
            keepPhotoPickerVisible = recommendationPagingState.photos.isNotEmpty(),
            preserveLoadedPhotos = true,
        )
    }

    val latestGestureBack by rememberUpdatedState<() -> Boolean> {
        when {
            uiState.isSaving || pendingSave || isPreparingPhotoPreviews -> true
            step == NewRecordFlowStep.COVER_SELECTION -> {
                stepName = NewRecordFlowStep.PHOTO_PICKER.name
                true
            }
            previewPhotoId != null -> {
                forwardPreview = previewPhotoId
                previewPhotoId = null
                true
            }
            step != NewRecordFlowStep.LOCATION -> {
                forwardStep = stepName
                retainedState.resumeSearch = isRecommendationLoading || recommendationPagingState.hasMore
                photoLibrary.cancelRecommendation()
                isRecommendationLoading = false
                isRefreshingRecordedPhotoFilter = false
                isSelectingAllPhotos = false
                onPhotoLoadingChanged(false)
                stepName = NewRecordFlowStep.LOCATION.name
                true
            }
            else -> false
        }
    }
    val latestGestureForward by rememberUpdatedState<() -> Boolean> {
        when {
            step == NewRecordFlowStep.PHOTO_PICKER && forwardPreview != null &&
                recommendationPagingState.photos.any { it.id == forwardPreview } -> {
                previewPhotoId = forwardPreview
                forwardPreview = null
                true
            }
            forwardStep != null && step == NewRecordFlowStep.LOCATION -> {
                stepName = forwardStep!!
                forwardStep = null
                if (retainedState.resumeSearch || step == NewRecordFlowStep.PHOTO_LOADING) resumePhotoSearch()
                true
            }
            else -> false
        }
    }
    DisposableEffect(Unit) {
        onGestureHandlersChanged({ latestGestureBack() }, { latestGestureForward() })
        onDispose { onGestureHandlersChanged(null, null) }
    }
    val latestResumeNeeded by rememberUpdatedState(isRecommendationLoading || recommendationPagingState.hasMore)
    DisposableEffect(retainedState) {
        onDispose {
            retainedState.resumeSearch = retainedState.resumeSearch || latestResumeNeeded
        }
    }
    LaunchedEffect(photoUsageReady) {
        if (photoUsageReady && retainedState.resumeSearch && step != NewRecordFlowStep.LOCATION) {
            resumePhotoSearch()
        }
    }

    LaunchedEffect(pendingLocation, uiState.selectedLocation) {
        if (pendingLocation != null && pendingLocation == uiState.selectedLocation) {
            pendingLocation = null
            beginPhotoSearch()
        }
    }

    LaunchedEffect(startWithPhotoSearch, uiState.recordId, uiState.selectedLocation, photoUsageReady) {
        if (
            startWithPhotoSearch &&
            photoUsageReady &&
            !hasStartedInitialPhotoSearch &&
            uiState.recordId != null &&
            uiState.selectedLocation != null
        ) {
            hasStartedInitialPhotoSearch = true
            beginPhotoSearch()
        }
    }

    LaunchedEffect(step, selectedCoverPhotoId) {
        if (step == NewRecordFlowStep.COVER_SELECTION) {
            val cover = selectedPhotos.firstOrNull { it.id == selectedCoverPhotoId }
                ?: selectedPhotos.firstOrNull()
            if (cover != null) onCoverRegionRequested(listOf(cover) + selectedPhotos.filterNot { it.id == cover.id })
        }
    }
    var showRegionPicker by remember { mutableStateOf(false) }
    var regionQuery by remember { mutableStateOf("") }
    if (showRegionPicker) {
        AlertDialog(
            onDismissRequest = { showRegionPicker = false },
            title = { Text(stringResource(Res.string.flow_change_region)) },
            text = {
                Column {
                    androidx.compose.material3.OutlinedTextField(
                        value = regionQuery,
                        onValueChange = { regionQuery = it },
                        label = { Text(stringResource(Res.string.flow_search_region)) },
                    )
                    LazyColumn(Modifier.heightIn(max = 280.dp)) {
                        items(selectableLocations.filter {
                            regionQuery.isNotBlank() && it.flowDisplayName(locations).contains(regionQuery.trim(), ignoreCase = true)
                        }, key = { it.id }) { location ->
                            TextButton(onClick = {
                                onLocationSelected(location)
                                showRegionPicker = false
                            }) { Text(location.flowDisplayName(locations)) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRegionPicker = false }) { Text(stringResource(Res.string.common_close)) } },
        )
    }

    // Gallery callbacks may arrive before their loading=false callback.
    LaunchedEffect(pendingSave, uiState.isPhotoLoading, uiState.selectedPhotos) {
        if (pendingSave && !uiState.isPhotoLoading && uiState.selectedPhotos.isNotEmpty()) {
            pendingSave = false
            if (startWithPhotoSearch) stepName = NewRecordFlowStep.PHOTO_PICKER.name
            onSaveClick()
        }
    }

    fun completePhotoSelection() {
        if (uiState.isSaving || pendingSave) return
        if (selectedPhotos.isEmpty()) {
            photoMessage = photoRequired
            return
        }
        analytics.logEvent(
            MapmoryAnalyticsEvent.PHOTOS_ADDED,
            mapOf("source" to "recommendation", "count" to selectedPhotos.size.toString()),
        )
        if (startWithPhotoSearch) {
            val retainedLocalPhotoIds = uiState.selectedPhotos
                .asSequence()
                .filter { photo -> photo.isUploaded }
                .map { photo -> photo.localPhotoId ?: photo.id }
                .filter(recommendationPagingState.selectedIds::contains)
                .toSet()
            uiState.selectedPhotos
                .filterNot { photo -> photo.isUploaded && (photo.localPhotoId ?: photo.id) in retainedLocalPhotoIds }
                .forEach { photo -> onPhotoRemoved(photo.id) }
            onPhotosAdded(selectedPhotos.filterNot { photo -> photo.id in retainedLocalPhotoIds })
        } else {
            val coverPhoto = selectedPhotos.firstOrNull { it.id == selectedCoverPhotoId }
                ?: selectedPhotos.first()
            selectedCoverPhotoId = coverPhoto.id
            stepName = NewRecordFlowStep.COVER_SELECTION.name
            // Download originals while the cover and text are being chosen, so saving does not wait on iCloud.
            onPhotoSelectionConfirmed(
                listOf(coverPhoto.id) + selectedPhotos.map(SelectedPhoto::id).filterNot { it == coverPhoto.id },
            )
            photoMessage = null
            return
        }
        photoMessage = null
        pendingSave = true
    }

    fun saveWithCoverPhoto(coverPhoto: SelectedPhoto) {
        // The saved cover's preview stays in the device cache for the record list and detail hero.
        replaceEditorPhotos(
            (listOf(coverPhoto) + selectedPhotos.filterNot { it.id == coverPhoto.id })
                .withCoverPreview(coverPhoto.id, coverPreview),
        )
        pendingSave = true
    }

    fun confirmCoverPhotoSelection() {
        if (uiState.isSaving || pendingSave || isWaitingForCoverPreview) return
        val coverPhoto = selectedPhotos.firstOrNull { it.id == selectedCoverPhotoId }
            ?: selectedPhotos.firstOrNull()
        if (coverPhoto == null) {
            stepName = NewRecordFlowStep.PHOTO_PICKER.name
            photoMessage = photoRequired
            return
        }
        if (coverPreviewLoadingId != coverPhoto.id) {
            saveWithCoverPhoto(coverPhoto)
            return
        }
        // Saving before the large preview arrives would cache the 256px grid preview as the cover.
        isWaitingForCoverPreview = true
        coverSaveScope.launch {
            try {
                withTimeoutOrNull(CoverPreviewSaveWaitMillis) {
                    snapshotFlow { coverPreviewLoadingId }.first { it != coverPhoto.id }
                }
            } finally {
                isWaitingForCoverPreview = false
            }
            if (stepName == NewRecordFlowStep.COVER_SELECTION.name) saveWithCoverPhoto(coverPhoto)
        }
    }

    TripRecordBackground(
        modifier = modifier,
        backgroundColor = TripRecordPalette.current.pageBackground,
    ) {
        MapmoryPhotoExpansion(
            previewPhotoId?.let { id -> recommendationPagingState.photos.firstOrNull { it.id == id } },
        ) { previewPhoto ->
            if (previewPhoto != null) {
                PhotoPreviewViewer(
                    photo = previewPhoto,
                    fullResolutionBytes = fullResolutionPreviewBytes,
                    selected = previewPhoto.id in recommendationPagingState.selectedIds,
                    onToggle = {
                        val next = recommendationPagingState.toggleSelection(previewPhoto.id)
                        if (next == recommendationPagingState && previewPhoto.id !in next.selectedIds) {
                            previewPhotoId = null
                            showPhotoLimitMessage()
                        }
                        recommendationPagingState = next
                    },
                    onDismiss = { previewPhotoId = null },
                )
            } else {
                Box(Modifier.fillMaxSize()) {
                    when (step) {
                        NewRecordFlowStep.LOCATION -> LocationStep(
                            uiState = uiState,
                            locations = locations,
                            searchQuery = locationSearchQuery,
                            searchResults = filteredLocations,
                            errorMessage = detailsErrorMessage,
                            currentLocationLoading = currentLocationActions.isLoading || isResolvingCurrentLocation,
                            currentLocationError = currentLocationError,
                            onCurrentLocationClick = {
                                cancelCurrentLocationLookup()
                                currentLocationError = null
                                currentLocationActions.request()
                            },
                            onSearchQueryChanged = {
                                cancelCurrentLocationLookup()
                                currentLocationError = null
                                onLocationTouched()
                                if (it.isNotBlank()) logFieldInteraction("location")
                                locationSearchQuery = it.take(PlaceRules.MaxQueryLength)
                                onPlaceSearchQueryChanged()
                                val selectedName = uiState.selectedLocation?.flowDisplayName(locations)
                                if (selectedName != null && it != selectedName) onLocationCleared()
                                detailsErrorMessage = null
                            },
                            onLocationSelected = { location ->
                                cancelCurrentLocationLookup()
                                logFieldInteraction("location")
                                analytics.logEvent(
                                    MapmoryAnalyticsEvent.RECORD_LOCATION_SELECTED,
                                    mapOf(
                                        "source" to "location_search",
                                        "location_type" to location.type.name.lowercase(),
                                    ),
                                )
                                keyboard?.hide()
                                onLocationSelected(location)
                                onPlaceSearchQueryChanged()
                                pendingLocation = location
                                locationSearchQuery = location.flowDisplayName(locations)
                                detailsErrorMessage = null
                            },
                            onPlaceCandidateSelected = { candidate ->
                                if (!uiState.isSelectingPlace) {
                                    cancelCurrentLocationLookup()
                                    logFieldInteraction("location")
                                    keyboard?.hide()
                                    onPlaceSearchQueryChanged()
                                    locationSearchQuery = candidate.name
                                    placeSelectionScope.launch {
                                        onPlaceCandidateSelected(candidate)?.let { location ->
                                            analytics.logEvent(
                                                MapmoryAnalyticsEvent.RECORD_LOCATION_SELECTED,
                                                mapOf(
                                                    "source" to "place_search",
                                                    "location_type" to location.type.name.lowercase(),
                                                ),
                                            )
                                            pendingLocation = location
                                        }
                                    }
                                }
                            },
                            onSelectedPlaceCleared = {
                                cancelCurrentLocationLookup()
                                onSelectedPlaceCleared()
                                locationSearchQuery = uiState.selectedLocation
                                    ?.flowDisplayName(locations)
                                    .orEmpty()
                            },
                            onBackClick = ::returnToPreviousStep,
                            onCompleteClick = ::beginPhotoSearch,
                        )

                        NewRecordFlowStep.PHOTO_LOADING -> PhotoLoadingStep(
                            locationName = uiState.selectedLocation?.name.orEmpty(),
                            progress = photoLoadingProgress,
                            isPreparingPreviews = isPreparingPhotoPreviews,
                            message = photoMessage,
                            onBackClick = ::returnToPreviousStep,
                            onPickFromGallery = {
                                logFieldInteraction("photos")
                                analytics.logEvent(MapmoryAnalyticsEvent.PHOTO_PICKER_OPENED)
                                photoLibrary.pickFromGallery()
                            },
                            onRetry = ::beginPhotoSearch,
                        )

                        NewRecordFlowStep.PHOTO_PICKER -> PhotoPickerStep(
                            locationName = uiState.selectedLocation?.name ?: stringResource(Res.string.flow_destination),
                            pagingState = recommendationPagingState,
                            listState = photoListState,
                            photoGridColumns = photoGridColumns,
                            onPhotoGridColumnsChange = { photoGridColumns = it },
                            message = uiState.errorMessage ?: photoMessage,
                            isLoadingMore = isRecommendationLoading,
                            isPreparing = uiState.isSaving || pendingSave,
                            isSelectingAll = isSelectingAllPhotos,
                            isRefreshingFilter = isRefreshingRecordedPhotoFilter,
                            actionLabel = if (startWithPhotoSearch) saveActionLabel else stringResource(Res.string.flow_next),
                            recordedPhotoIds = recordedPhotoIds,
                            excludeRecordedPhotos = excludeRecordedPhotos,
                            showRecordedFilter = !startWithPhotoSearch,
                            onRecordedFilterChanged = {
                                excludeRecordedPhotos = it
                                beginPhotoSearch(
                                    keepPhotoPickerVisible = true,
                                    shouldExcludeRecordedPhotos = it,
                                )
                            },
                            onBackClick = ::returnToPreviousStep,
                            onCompleteClick = ::completePhotoSelection,
                            onPickFromGallery = {
                                logFieldInteraction("photos")
                                analytics.logEvent(MapmoryAnalyticsEvent.PHOTO_PICKER_OPENED)
                                photoLibrary.pickFromGallery()
                            },
                            onPhotoPreview = {
                                forwardPreview = null
                                previewPhotoId = it.id
                            },
                            onPhotoToggle = { photo ->
                                if (isRefreshingRecordedPhotoFilter) return@PhotoPickerStep
                                cancelSelectAllContinuation()
                                val next = recommendationPagingState.toggleSelection(photo.id)
                                if (next == recommendationPagingState && photo.id !in next.selectedIds) {
                                    previewPhotoId = null
                                    showPhotoLimitMessage()
                                }
                                recommendationPagingState = next
                            },
                            onPhotoSelectionChange = { photoId, selected ->
                                if (isRefreshingRecordedPhotoFilter) return@PhotoPickerStep
                                cancelSelectAllContinuation()
                                val next = recommendationPagingState.setSelection(photoId, selected)
                                if (
                                    selected &&
                                    next == recommendationPagingState &&
                                    photoId !in recommendationPagingState.selectedIds
                                ) {
                                    showPhotoLimitMessage()
                                }
                                recommendationPagingState = next
                            },
                            onGroupToggle = { ids ->
                                if (isRefreshingRecordedPhotoFilter) return@PhotoPickerStep
                                cancelSelectAllContinuation()
                                val nextState = recommendationPagingState.toggleGroup(ids)
                                recommendationPagingState = nextState
                                if (
                                    ids.any { it !in nextState.selectedIds } &&
                                    nextState.selectedIds.size == nextState.maxSelectionCount
                                ) {
                                    showPhotoLimitMessage()
                                }
                            },
                            onAllToggle = {
                                if (isRefreshingRecordedPhotoFilter || isSelectingAllPhotos) {
                                    return@PhotoPickerStep
                                }
                                if (recommendationPagingState.isAllSelectionActive()) {
                                    cancelSelectAllContinuation()
                                    recommendationPagingState = recommendationPagingState.copy(selectedIds = emptySet())
                                } else {
                                    isSelectingAllPhotos = true
                                    recommendationPagingState = recommendationPagingState.selectAllLoadedPhotos()
                                    photoLibrary.loadRecommendationPagesForSelection(
                                        recommendationPagingState.maxSelectionCount,
                                    )
                                }
                            },
                        )

                        NewRecordFlowStep.COVER_SELECTION -> CoverPhotoSelectionStep(
                            photos = selectedPhotos,
                            selectedPhotoId = selectedCoverPhotoId,
                            largePreview = coverPreview,
                            largePreviewSupported = photoLibrary.coverPreviewSupported,
                            largePreviewFinishedId = coverPreviewFinishedId,
                            isSaving = uiState.isSaving || pendingSave || isWaitingForCoverPreview,
                            onBackClick = ::returnToPreviousStep,
                            // The pending save already captured its cover; changing it now would be ignored.
                            onPhotoSelected = { if (!isWaitingForCoverPreview) selectedCoverPhotoId = it },
                            onConfirm = ::confirmCoverPhotoSelection,
                            regionContent = {
                                TextButton(onClick = { regionQuery = ""; showRegionPicker = true }) {
                                    Text(
                                        stringResource(
                                            Res.string.flow_change_region_label,
                                            uiState.selectedLocation?.flowDisplayName(locations)
                                                ?: stringResource(Res.string.flow_choose_region),
                                        ),
                                    )
                                }
                                val attribution = uiState.photoRegionAttribution
                                if (attribution != null) {
                                    val uriHandler = LocalUriHandler.current
                                    TextButton(onClick = {
                                        uiState.photoRegionAttributionUrl?.let(uriHandler::openUri)
                                    }) { Text(attribution) }
                                }
                            },
                        )

                    }

                    transientPhotoMessage?.let { message ->
                        FlowToast(
                            message = message,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 24.dp, vertical = 24.dp),
                        )
                    }
                }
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
            onExit = {
                photoPermissionIssue = null
                photoMessage = photoPermissionRationale
            },
        )
    }


    if (showPhotoLoadingBackConfirmation) {
        AlertDialog(
            onDismissRequest = { showPhotoLoadingBackConfirmation = false },
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = true,
            ),
            shape = RoundedCornerShape(20.dp),
            containerColor = TripRecordPalette.current.surface,
            titleContentColor = TripRecordPalette.current.text,
            textContentColor = TripRecordPalette.current.bodyText,
            title = { Text(stringResource(Res.string.flow_loading_exit_title)) },
            text = {
                Text(stringResource(Res.string.flow_loading_exit_message))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPhotoLoadingBackConfirmation = false
                        photoLibrary.cancelRecommendation()
                        isPreparingPhotoPreviews = false
                        isRefreshingRecordedPhotoFilter = false
                        onPhotoLoadingChanged(false)
                        if (startWithPhotoSearch) {
                            onConfirmedPhotoLoadingBackClick()
                        } else {
                            stepName = NewRecordFlowStep.LOCATION.name
                        }
                    },
                ) {
                    Text(stringResource(Res.string.flow_back_step), color = TripRecordPalette.current.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPhotoLoadingBackConfirmation = false }) {
                    Text(stringResource(Res.string.flow_keep_loading), color = TripRecordPalette.current.accent)
                }
            },
        )
    }

    if (showPhotoPickerBackConfirmation) {
        AlertDialog(
            onDismissRequest = { showPhotoPickerBackConfirmation = false },
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = true,
            ),
            shape = RoundedCornerShape(20.dp),
            containerColor = TripRecordPalette.current.surface,
            titleContentColor = TripRecordPalette.current.text,
            textContentColor = TripRecordPalette.current.bodyText,
            title = { Text(stringResource(Res.string.flow_selection_exit_title)) },
            text = {
                Text(stringResource(Res.string.flow_selection_exit_message))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPhotoPickerBackConfirmation = false
                        photoLibrary.cancelRecommendation()
                        cancelSelectAllContinuation()
                        isPreparingPhotoPreviews = false
                        isRefreshingRecordedPhotoFilter = false
                        onPhotoLoadingChanged(false)
                        if (startWithPhotoSearch) {
                            onConfirmedPhotoLoadingBackClick()
                        } else {
                            stepName = NewRecordFlowStep.LOCATION.name
                        }
                    },
                ) {
                    Text(stringResource(Res.string.flow_back_step), color = TripRecordPalette.current.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPhotoPickerBackConfirmation = false }) {
                    Text(stringResource(Res.string.flow_keep_selecting), color = TripRecordPalette.current.accent)
                }
            },
        )
    }

}

@Composable
private fun LocationStep(
    uiState: TripRecordEditorUiState,
    locations: List<Location>,
    searchQuery: String,
    searchResults: List<Location>,
    errorMessage: String?,
    currentLocationLoading: Boolean,
    currentLocationError: String?,
    onCurrentLocationClick: () -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onLocationSelected: (Location) -> Unit,
    onPlaceCandidateSelected: (PlaceCandidate) -> Unit,
    onSelectedPlaceCleared: () -> Unit,
    onBackClick: () -> Unit,
    onCompleteClick: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val locationScrollState = rememberScrollState()
    ScrollToTopEffect(locationScrollState)
    val queryMatchesSelectedRegion = searchQuery.trim().equals(
        uiState.selectedLocation?.flowDisplayName(locations),
        ignoreCase = true,
    )
    var showSearchResults by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.manualRegionRequired) {
        if (uiState.manualRegionRequired) showSearchResults = true
    }
    var searchFieldWidth by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val popupGap = with(density) { 8.dp.roundToPx() }
    val popupPosition = remember(popupGap) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect,
                windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                popupContentSize: androidx.compose.ui.unit.IntSize,
            ): IntOffset {
                val below = anchorBounds.bottom + popupGap
                val above = anchorBounds.top - popupGap - popupContentSize.height
                val y = if (below + popupContentSize.height <= windowSize.height) below
                    else if (above >= 0) above
                    else below.coerceAtMost((windowSize.height - popupContentSize.height).coerceAtLeast(0))
                return IntOffset(
                    anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                    y,
                )
            }
        }
    }
    val showPlaceResults = uiState.isPlaceSearchAvailable &&
        PlaceRules.isSearchableQuery(searchQuery) &&
        !uiState.manualRegionRequired &&
        !queryMatchesSelectedRegion &&
        !searchQuery.trim().equals(uiState.selectedPlace?.name, ignoreCase = true)
    val showRegionResults = uiState.manualRegionRequired && searchQuery.isNotBlank()
    val canLoadPhotos = uiState.selectedLocation != null &&
        !uiState.isSelectingPlace && !uiState.manualRegionRequired
    Column(
        Modifier.fillMaxSize().pointerInput(focusManager, keyboardController) {
            detectTapGestures {
                showSearchResults = false
                focusManager.clearFocus(force = true)
                keyboardController?.hide()
            }
        },
    ) {
        FlowTopBar(
            onBackClick = onBackClick,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(locationScrollState)
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
        ) {
            Text(
                text = stringResource(Res.string.flow_photo_location_question),
                color = TripRecordPalette.current.headingText,
                fontSize = 26.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.SemiBold,
            )
            FlowSectionTitle(
                title = stringResource(Res.string.flow_place),
                modifier = Modifier.padding(top = 30.dp),
            )
            Box(
                Modifier.fillMaxWidth().padding(top = 12.dp)
                    .onGloballyPositioned { searchFieldWidth = it.size.width },
            ) {
                LocationSearchField(
                    value = searchQuery,
                    currentLocationLoading = currentLocationLoading,
                    onValueChange = {
                        showSearchResults = true
                        onSearchQueryChanged(it)
                    },
                    onFocused = { showSearchResults = true },
                    onCurrentLocationClick = {
                        showSearchResults = false
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        onCurrentLocationClick()
                    },
                )
                if (showSearchResults && searchFieldWidth > 0 && (showPlaceResults || showRegionResults)) {
                    Popup(
                        popupPositionProvider = popupPosition,
                        onDismissRequest = { showSearchResults = false },
                        // Let background taps reach the screen; input taps keep editing.
                        properties = PopupProperties(
                            focusable = false,
                            dismissOnClickOutside = false,
                        ),
                    ) {
                        Column(
                            Modifier.width(with(density) { searchFieldWidth.toDp() })
                                .shadow(8.dp, RoundedCornerShape(18.dp))
                                .background(TripRecordPalette.current.surface, RoundedCornerShape(18.dp))
                                .padding(12.dp),
                        ) {
                            Text(
                                text = if (showRegionResults) stringResource(Res.string.flow_regions_found) else stringResource(Res.string.flow_places_found),
                                color = TripRecordPalette.current.headingText,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (showRegionResults) {
                                LocationSearchResults(
                                    results = searchResults,
                                    locations = locations,
                                    selectedLocationId = uiState.selectedLocation?.id,
                                    onLocationSelected = {
                                        showSearchResults = false
                                        focusManager.clearFocus(force = true)
                                        keyboardController?.hide()
                                        onLocationSelected(it)
                                    },
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            } else {
                                PlaceSearchResults(
                                    results = uiState.placeSearchResults,
                                    isLoading = uiState.isSearchingPlaces,
                                    isSelecting = uiState.isSelectingPlace,
                                    hasSearched = uiState.hasSearchedPlaces,
                                    errorMessage = uiState.placeSearchErrorMessage,
                                    onPlaceSelected = {
                                        showSearchResults = false
                                        focusManager.clearFocus(force = true)
                                        keyboardController?.hide()
                                        onPlaceCandidateSelected(it)
                                    },
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                                uiState.placeSearchResults.firstOrNull()?.let { candidate ->
                                    PlaceAttributionLinks(
                                        attribution = candidate.attribution,
                                        attributionUrl = candidate.attributionUrl,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            currentLocationError?.let { message ->
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        text = localizedRecordMessage(message).orEmpty(),
                        color = TripRecordPalette.current.danger,
                        fontSize = 12.sp,
                    )
                    TextButton(
                        onClick = onCurrentLocationClick,
                        enabled = !currentLocationLoading,
                    ) {
                        Text(stringResource(Res.string.flow_retry_location), color = TripRecordPalette.current.primary)
                    }
                }
            }
            uiState.selectedPlace?.let { place ->
                SelectedPlaceCard(
                    place = place,
                    regionName = uiState.selectedLocation?.flowDisplayName(locations),
                    manualRegionRequired = uiState.manualRegionRequired,
                    onClear = onSelectedPlaceCleared,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            if (uiState.manualRegionRequired) {
                Text(
                    text = stringResource(Res.string.flow_area_lookup_failed),
                    color = TripRecordPalette.current.secondaryText,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            uiState.placeSelectionErrorMessage?.let { message ->
                Text(
                    text = localizedRecordMessage(message).orEmpty(),
                    color = TripRecordPalette.current.danger,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            errorMessage?.let { message ->
                Text(
                    text = localizedRecordMessage(message).orEmpty(),
                    color = TripRecordPalette.current.danger,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            Text(
                text = stringResource(Res.string.flow_load_photos),
                color = if (canLoadPhotos) {
                    TripRecordPalette.current.onPrimary
                } else {
                    TripRecordPalette.current.secondaryText
                },
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (canLoadPhotos) TripRecordPalette.current.primary
                        else TripRecordPalette.current.line,
                    )
                    .clickable(
                        enabled = canLoadPhotos,
                        role = Role.Button,
                        onClick = onCompleteClick,
                    )
                    .padding(vertical = 18.dp),
            )
        }
    }
}

@Composable
private fun SelectedPlaceCard(
    place: PlaceReference,
    regionName: String?,
    manualRegionRequired: Boolean,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(TripRecordPalette.current.surfaceElevated)
            .border(1.dp, TripRecordPalette.current.border, RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(Res.string.flow_chosen_place),
                    color = TripRecordPalette.current.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = place.name ?: place.address.orEmpty(),
                    color = TripRecordPalette.current.headingText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            TextButton(onClick = onClear) {
                Text(stringResource(Res.string.flow_clear_choice), color = TripRecordPalette.current.accent)
            }
        }
        place.address?.let { address ->
            Text(
                text = address,
                color = TripRecordPalette.current.secondaryText,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Text(
            text = when {
                manualRegionRequired -> stringResource(Res.string.flow_manually_choose_region)
                regionName != null -> stringResource(Res.string.flow_photo_search_region, regionName)
                else -> stringResource(Res.string.flow_checking_place_area)
            },
            color = TripRecordPalette.current.bodyText,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        PlaceAttributionLinks(
            attribution = place.attribution,
            attributionUrl = place.attributionUrl,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun PlaceSearchResults(
    results: List<PlaceCandidate>,
    isLoading: Boolean,
    isSelecting: Boolean,
    hasSearched: Boolean,
    errorMessage: String?,
    onPlaceSelected: (PlaceCandidate) -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        isLoading || isSelecting -> Row(
            modifier = modifier.padding(horizontal = 4.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = TripRecordPalette.current.accent,
                strokeWidth = 2.dp,
            )
            Text(
                text = if (isSelecting) stringResource(Res.string.flow_checking_place) else stringResource(Res.string.map_searching),
                color = TripRecordPalette.current.secondaryText,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
        errorMessage != null -> Text(
            text = localizedRecordMessage(errorMessage).orEmpty(),
            color = TripRecordPalette.current.danger,
            fontSize = 13.sp,
            modifier = modifier.padding(horizontal = 4.dp, vertical = 14.dp),
        )
        results.isEmpty() && hasSearched -> Text(
            text = stringResource(Res.string.flow_no_places),
            color = TripRecordPalette.current.secondaryText,
            fontSize = 13.sp,
            modifier = modifier.padding(horizontal = 4.dp, vertical = 14.dp),
        )
        results.isNotEmpty() -> LazyColumn(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(max = 64.dp * 3)
                .nestedScroll(consumeLocationListOverscrollConnection)
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, TripRecordPalette.current.border, RoundedCornerShape(18.dp)),
        ) {
            items(results, key = PlaceCandidate::placeId) { candidate ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            enabled = !isSelecting,
                            role = Role.Button,
                            onClick = { onPlaceSelected(candidate) },
                        )
                        .background(TripRecordPalette.current.surface)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = candidate.name,
                        color = TripRecordPalette.current.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    candidate.address?.let { address ->
                        Text(
                            text = address,
                            color = TripRecordPalette.current.secondaryText,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceAttributionLinks(
    attribution: String?,
    attributionUrl: String?,
    modifier: Modifier = Modifier,
) {
    if (PlaceAttribution.isGoogleMaps(attribution, attributionUrl)) {
        GoogleMapsAttributionText(modifier)
        return
    }
    val uriHandler = LocalUriHandler.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = attribution ?: "© OpenStreetMap contributors",
            color = TripRecordPalette.current.secondaryText,
            fontSize = 10.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .then(
                    if (attributionUrl.isNullOrBlank()) Modifier else Modifier.clickable(
                        onClick = { runCatching { uriHandler.openUri(attributionUrl) } },
                    ),
                ),
        )
        Text(
            text = "Powered by Geoapify",
            color = TripRecordPalette.current.accent,
            fontSize = 10.sp,
            maxLines = 1,
            modifier = Modifier.clickable(
                onClick = { runCatching { uriHandler.openUri(GeoapifyUrl) } },
            ),
        )
    }
}

// Google 지도 없이 Places 결과를 보여 줄 때의 출처 표기: 번역하지 않은 "Google Maps", 12~16sp, 줄바꿈 없음.
// 색은 밝은 배경에서 #5E5E5E, 어두운 배경에서 흰색이다. Geoapify 표기와 함께 두지 않는다.
// https://developers.google.com/maps/documentation/places/web-service/policies
@Composable
private fun GoogleMapsAttributionText(modifier: Modifier = Modifier) {
    Text(
        text = PlaceAttribution.GoogleMaps,
        color = if (LocalMapmoryTheme.current.isDark) Color.White else GoogleMapsAttributionColor,
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal,
        fontFamily = FontFamily.SansSerif,
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
    )
}

private const val GeoapifyUrl = "https://www.geoapify.com/"
private val GoogleMapsAttributionColor = Color(0xFF5E5E5E)

@Composable
private fun FlowTopBar(
    title: String = "",
    titleAlignedStart: Boolean = false,
    onBackClick: () -> Unit,
    actionLabel: String? = null,
    actionStatusLabel: String? = null,
    reserveActionStatusSlot: Boolean = false,
    actionEnabled: Boolean = true,
    onActionClick: () -> Unit = {},
) {
    Column {
        TripRecordTopBar(
            title = title,
            titleAlignedStart = titleAlignedStart,
            onBackClick = onBackClick,
            trailing = actionLabel?.let { label ->
                {
                    TextButton(
                        onClick = onActionClick,
                        modifier = Modifier.widthIn(min = 88.dp),
                        enabled = actionEnabled,
                        contentPadding = PaddingValues(horizontal = 10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = label,
                                color = if (actionEnabled || actionStatusLabel != null) {
                                    TripRecordPalette.current.accent
                                } else {
                                    TripRecordPalette.current.muted
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            if (reserveActionStatusSlot || actionStatusLabel != null) {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .then(
                                            if (actionStatusLabel != null) {
                                                Modifier.semantics {
                                                    contentDescription = actionStatusLabel
                                                }
                                            } else {
                                                Modifier
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (actionStatusLabel != null) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.fillMaxSize(),
                                            color = TripRecordPalette.current.accent,
                                            strokeWidth = 2.dp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun FlowSectionTitle(
    title: String,
    helper: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = title,
                color = TripRecordPalette.current.headingText,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )

        }
        helper?.let {
            Text(
                text = it,
                color = TripRecordPalette.current.secondaryText,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun LocationSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    currentLocationLoading: Boolean = false,
    onFocused: () -> Unit = {},
    onCurrentLocationClick: () -> Unit = {},
) {
    val locationActionLabel = stringResource(
        if (currentLocationLoading) Res.string.flow_locating else Res.string.flow_locate_region,
    )
    val latestOnFocused by rememberUpdatedState(onFocused)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    latestOnFocused()
                }
            }
            .height(58.dp)
            .background(TripRecordPalette.current.surfaceElevated, RoundedCornerShape(18.dp))
            .border(1.dp, TripRecordPalette.current.border, RoundedCornerShape(18.dp))
            .padding(start = 17.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchIcon(
            color = TripRecordPalette.current.muted,
            modifier = Modifier.size(20.dp),
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(
                color = TripRecordPalette.current.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            ),
            cursorBrush = SolidColor(TripRecordPalette.current.accent),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isBlank()) {
                        Text(
                            text = stringResource(Res.string.flow_search_place_or_area),
                            color = TripRecordPalette.current.muted,
                            fontSize = 15.sp,
                        )
                    }
                    innerTextField()
                }
            },
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
                .onFocusChanged { if (it.isFocused) onFocused() }
                .testTag("new-record-location-search"),
        )
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(
                    enabled = !currentLocationLoading,
                    role = Role.Button,
                    onClick = onCurrentLocationClick,
                )
                .semantics { contentDescription = locationActionLabel }
                .testTag("current-location-search-button"),
            contentAlignment = Alignment.Center,
        ) {
            if (currentLocationLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = TripRecordPalette.current.accent,
                    strokeWidth = 2.dp,
                )
            } else {
                CurrentLocationIcon(
                    color = TripRecordPalette.current.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun CurrentLocationIcon(
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension * 0.29f
        val gap = size.minDimension * 0.07f
        val stroke = 1.8.dp.toPx()
        drawCircle(color, radius, center, style = Stroke(stroke))
        drawCircle(color, size.minDimension * 0.08f, center)
        drawLine(
            color,
            Offset(center.x, 0f),
            Offset(center.x, center.y - radius - gap),
            stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color,
            Offset(center.x, center.y + radius + gap),
            Offset(center.x, size.height),
            stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color,
            Offset(0f, center.y),
            Offset(center.x - radius - gap, center.y),
            stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color,
            Offset(center.x + radius + gap, center.y),
            Offset(size.width, center.y),
            stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun SearchIcon(
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val stroke = 2.dp.toPx()
        val radius = size.minDimension * 0.28f
        val center = Offset(size.width * 0.43f, size.height * 0.43f)
        drawCircle(color, radius, center, style = Stroke(stroke))
        drawLine(
            color = color,
            start = center + Offset(radius * 0.72f, radius * 0.72f),
            end = Offset(size.width * 0.86f, size.height * 0.86f),
            strokeWidth = stroke,
        )
    }
}

@Composable
private fun LocationSearchResults(
    results: List<Location>,
    locations: List<Location>,
    selectedLocationId: Long?,
    onLocationSelected: (Location) -> Unit,
    modifier: Modifier = Modifier,
) {
    val itemHeight = 64.dp
    if (results.isEmpty()) {
        Text(
            text = stringResource(Res.string.editor_no_search_results),
            color = TripRecordPalette.current.secondaryText,
            fontSize = 13.sp,
            modifier = modifier.padding(horizontal = 4.dp, vertical = 14.dp),
        )
        return
    }
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = itemHeight * 3)
            .nestedScroll(consumeLocationListOverscrollConnection)
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, TripRecordPalette.current.border, RoundedCornerShape(18.dp)),
    ) {
        items(results, key = Location::id) { location ->
            val selected = location.id == selectedLocationId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .background(
                        if (selected) {
                            TripRecordPalette.current.primarySoft
                        } else {
                            TripRecordPalette.current.surface
                        },
                    )
                    .clickable { onLocationSelected(location) }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (location.countryId == KoreaCountryId) stringResource(Res.string.flow_domestic) else stringResource(Res.string.flow_international),
                    color = TripRecordPalette.current.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = location.flowDisplayName(locations),
                    color = TripRecordPalette.current.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 14.dp),
                )
                Text(
                    text = if (selected) "✓" else "›",
                    color = if (selected) {
                        TripRecordPalette.current.accent
                    } else {
                        TripRecordPalette.current.muted
                    },
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun PhotoLoadingStep(
    locationName: String,
    progress: PhotoLoadingProgress?,
    isPreparingPreviews: Boolean,
    message: String?,
    onBackClick: () -> Unit,
    onPickFromGallery: () -> Unit,
    onRetry: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        FlowTopBar(onBackClick = onBackClick)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .navigationBarsPadding()
                .padding(horizontal = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(64.dp),
                color = TripRecordPalette.current.accent,
                trackColor = TripRecordPalette.current.primarySoft,
                strokeWidth = 5.dp,
            )
            Text(
                text = "PHOTO LIBRARY",
                color = TripRecordPalette.current.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
                modifier = Modifier.padding(top = 28.dp),
            )
            Text(
                text = stringResource(Res.string.flow_organizing_photos),
                color = TripRecordPalette.current.headingText,
                fontSize = 25.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 18.dp),
            )
            Text(
                text = if (isPreparingPreviews) {
                    stringResource(Res.string.flow_preparing_photo_previews)
                } else {
                    progress?.let { stringResource(Res.string.flow_photos_processed, it.processed, it.total) }
                        ?: stringResource(Res.string.flow_browsing_photos)
                },
                color = TripRecordPalette.current.accent,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 26.dp),
            )
            val percentage = progress?.percentage
            PhotoLoadingBar(
                percentage = percentage,
                indeterminate = isPreparingPreviews,
                modifier = Modifier.padding(top = 18.dp),
            )
            Text(
                text = when {
                    isPreparingPreviews -> stringResource(Res.string.flow_preparing_first_photos)
                    percentage != null -> "$percentage%"
                    else -> stringResource(Res.string.flow_estimating_progress)
                },
                color = TripRecordPalette.current.accent,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 10.dp),
            )
            Text(
                text = if (isPreparingPreviews) {
                    stringResource(Res.string.flow_previews_for_place, locationName)
                } else {
                    stringResource(Res.string.flow_loading_for_place, locationName)
                },
                color = TripRecordPalette.current.secondaryText,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 18.dp),
            )
            message?.let {
                Text(
                    text = it,
                    color = TripRecordPalette.current.danger,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 18.dp),
                )
                Row(
                    modifier = Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FlowSmallButton(stringResource(Res.string.flow_search_again), onRetry)
                    FlowSmallButton(stringResource(Res.string.flow_choose_from_library), onPickFromGallery)
                }
            }
        }
    }
}

@Composable
private fun PhotoLoadingBar(
    percentage: Int?,
    indeterminate: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = TripRecordPalette.current
    val barModifier = modifier
        .fillMaxWidth()
        .height(8.dp)
        .clip(RoundedCornerShape(8.dp))
    if (indeterminate || percentage == null) {
        LinearProgressIndicator(
            modifier = barModifier,
            color = palette.primary,
            trackColor = palette.primarySoft,
        )
    } else {
        LinearProgressIndicator(
            progress = { percentage / 100f },
            modifier = barModifier,
            color = palette.primary,
            trackColor = palette.primarySoft,
        )
    }
}

@Composable
private fun FlowSmallButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(TripRecordPalette.current.primarySoft)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = TripRecordPalette.current.accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FlowToast(
    message: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = localizedRecordMessage(message).orEmpty(),
        color = TripRecordPalette.current.contentOnMedia,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        modifier = modifier
            .background(TripRecordPalette.current.mediaScrim, RoundedCornerShape(14.dp))
            .padding(horizontal = 18.dp, vertical = 13.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoPickerStep(
    locationName: String,
    pagingState: PhotoRecommendationPagingState,
    listState: androidx.compose.foundation.lazy.LazyListState,
    photoGridColumns: Int,
    onPhotoGridColumnsChange: (Int) -> Unit,
    message: String?,
    isLoadingMore: Boolean,
    isPreparing: Boolean,
    isSelectingAll: Boolean,
    isRefreshingFilter: Boolean,
    actionLabel: String,
    recordedPhotoIds: Set<String>,
    excludeRecordedPhotos: Boolean,
    showRecordedFilter: Boolean,
    onRecordedFilterChanged: (Boolean) -> Unit,
    onBackClick: () -> Unit,
    onCompleteClick: () -> Unit,
    onPickFromGallery: () -> Unit,
    onPhotoPreview: (SelectedPhoto) -> Unit,
    onPhotoToggle: (SelectedPhoto) -> Unit,
    onPhotoSelectionChange: (photoId: String, selected: Boolean) -> Unit,
    onGroupToggle: (List<String>) -> Unit,
    onAllToggle: () -> Unit,
) {
    var isGridPinching by remember { mutableStateOf(false) }
    val previewButtonSize by animateDpAsState(
        targetValue = when (photoGridColumns) {
            1 -> 48.dp
            2 -> 38.dp
            3 -> 32.dp
            else -> 27.dp
        },
        label = "photoPreviewButtonSize",
    )
    val previewIconSize by animateDpAsState(
        targetValue = when (photoGridColumns) {
            1 -> 24.dp
            2 -> 19.dp
            3 -> 16.dp
            else -> 14.dp
        },
        label = "photoPreviewIconSize",
    )
    val photoPickerItems = remember(pagingState.photos, photoGridColumns) {
        pagingState.photos.toPhotoPickerListItems(photoGridColumns)
    }
    val density = LocalDensity.current
    val autoScrollEdgeSize = with(density) { 104.dp.toPx() }
    val maximumAutoScrollStep = with(density) { 30.dp.toPx() }
    var listBounds by remember { mutableStateOf<Rect?>(null) }
    var dragPointerPosition by remember { mutableStateOf<Offset?>(null) }
    val latestSelectedIds by rememberUpdatedState(pagingState.selectedIds)
    val orderedPhotoIds = remember(photoPickerItems) {
        photoPickerItems
            .filterIsInstance<PhotoPickerListItem.PhotoRow>()
            .flatMap { row -> row.photos }
            .map(SelectedPhoto::id)
    }
    val latestOrderedIds by rememberUpdatedState(orderedPhotoIds)
    val latestSelectionChange by rememberUpdatedState(onPhotoSelectionChange)
    val dragSelectionController = remember {
        PhotoDragSelectionController(
            selectedIds = { latestSelectedIds },
            orderedIds = { latestOrderedIds },
            maxSelectionCount = pagingState.maxSelectionCount,
            onSelectionChanged = { photoId, selected ->
                latestSelectionChange(photoId, selected)
            },
        )
    }
    LaunchedEffect(listState, dragPointerPosition, listBounds) {
        val pointer = dragPointerPosition ?: return@LaunchedEffect
        val bounds = listBounds ?: return@LaunchedEffect
        while (isActive) {
            val velocity = photoDragAutoScrollVelocity(
                pointerY = pointer.y,
                viewportTop = bounds.top,
                viewportBottom = bounds.bottom,
                edgeSize = autoScrollEdgeSize,
                maximumStep = maximumAutoScrollStep,
            )
            if (velocity != 0f) listState.scrollBy(velocity)
            delay(DragAutoScrollFrameMillis)
            dragSelectionController.moveTo(
                Offset(pointer.x, pointer.y.coerceIn(bounds.top + 1f, bounds.bottom - 1f)),
            )
        }
    }
    Column(Modifier.fillMaxSize()) {
        FlowTopBar(
            title = stringResource(Res.string.flow_choose_photos),
            onBackClick = onBackClick,
            actionLabel = actionLabel,
            actionStatusLabel = when {
                isPreparing -> stringResource(Res.string.flow_requesting_save)
                isSelectingAll -> stringResource(Res.string.flow_loading_photos)
                isRefreshingFilter -> stringResource(Res.string.flow_applying_filter)
                else -> null
            },
            reserveActionStatusSlot = true,
            actionEnabled = pagingState.selectedIds.isNotEmpty() &&
                !isPreparing &&
                !isSelectingAll &&
                !isRefreshingFilter,
            onActionClick = onCompleteClick,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            LazyColumn(
                state = listState,
                userScrollEnabled = !isGridPinching,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("photo-picker-list")
                    .navigationBarsPadding()
                    .photoGridPinch(
                        columnCount = photoGridColumns,
                        onColumnCountChange = onPhotoGridColumnsChange,
                        onPinchingChange = {
                            isGridPinching = it
                            if (it) {
                                dragSelectionController.finish()
                                dragPointerPosition = null
                            }
                        },
                    )
                    .clipToBounds()
                    .onGloballyPositioned { coordinates -> listBounds = coordinates.boundsInRoot() }
                    .pointerInput(dragSelectionController) {
                        // The list owns the gesture even when its starting card leaves composition.
                        detectDragGesturesAfterLongPress(
                            onDragStart = { offset ->
                                val bounds = listBounds
                                if (bounds != null) {
                                    val position = bounds.topLeft + offset
                                    dragSelectionController.photoAt(position)?.let { id ->
                                        dragSelectionController.start(id, position)
                                        dragPointerPosition = position
                                    }
                                }
                            },
                            onDrag = { change, _ ->
                                if (dragPointerPosition != null) {
                                    change.consume()
                                    listBounds?.let { bounds ->
                                        val position = bounds.topLeft + change.position
                                        dragPointerPosition = position
                                        dragSelectionController.moveTo(position)
                                    }
                                }
                            },
                            onDragEnd = {
                                dragSelectionController.finish()
                                dragPointerPosition = null
                            },
                            onDragCancel = {
                                dragSelectionController.finish()
                                dragPointerPosition = null
                            },
                        )
                    },
                contentPadding = PaddingValues(top = 24.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                item {
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        PhotoPickerHeader(
                            locationName = locationName,
                        )
                        if (showRecordedFilter) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.Checkbox(
                                    checked = excludeRecordedPhotos,
                                    enabled = !isRefreshingFilter,
                                    onCheckedChange = onRecordedFilterChanged,
                                )
                                Text(
                                    text = stringResource(Res.string.flow_hide_recorded),
                                    color = TripRecordPalette.current.bodyText,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                            }
                        }
                    }
                }
                stickyHeader {
                    PhotoPickerActionsRow(
                        hasPhotos = pagingState.photos.isNotEmpty(),
                        selectedCount = pagingState.selectedIds.size,
                        allSelected = pagingState.isAllSelectionActive() && !isSelectingAll,
                        onAllToggle = onAllToggle,
                        onPickFromGallery = onPickFromGallery,
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(4.dp)
                            .background(TripRecordPalette.current.background)
                            .padding(start = 20.dp, top = 8.dp, end = 24.dp, bottom = 10.dp),
                    )
                }
                message?.let { currentMessage ->
                    item {
                        Text(
                            text = currentMessage,
                            color = if (pagingState.photos.isEmpty()) {
                                TripRecordPalette.current.secondaryText
                            } else {
                                TripRecordPalette.current.danger
                            },
                            fontSize = 12.sp,
                            modifier = Modifier.padding(start = 20.dp, top = 24.dp, end = 20.dp),
                        )
                    }
                }
                if (pagingState.photos.isEmpty()) {
                    item {
                        EmptyPhotoPicker(
                            onPickFromGallery = onPickFromGallery,
                            modifier = Modifier.padding(start = 20.dp, top = 24.dp, end = 20.dp),
                        )
                    }
                } else {
                    items(photoPickerItems, key = PhotoPickerListItem::key) { item ->
                        when (item) {
                            is PhotoPickerListItem.DateHeader -> PhotoDateHeader(
                                date = item.date,
                                photos = item.photos,
                                selectedIds = pagingState.selectedIds,
                                onGroupToggle = {
                                    onGroupToggle(item.photos.map(SelectedPhoto::id))
                                },
                                modifier = Modifier.animateItem().padding(start = 20.dp, top = 24.dp, end = 20.dp),
                            )

                            is PhotoPickerListItem.PhotoRow -> PhotoSelectionRow(
                                photos = item.photos,
                                columnCount = photoGridColumns,
                                showPreviewButton = shouldShowPhotoPreviewButton(photoGridColumns),
                                previewButtonSize = previewButtonSize,
                                previewIconSize = previewIconSize,
                                selectedIds = pagingState.selectedIds,
                                onPhotoPreview = onPhotoPreview,
                                onPhotoToggle = onPhotoToggle,
                                dragSelectionController = dragSelectionController,
                                recordedPhotoIds = recordedPhotoIds,
                                modifier = Modifier.animateItem().padding(
                                    start = 20.dp, end = 20.dp, top = if (item.isFirstRowInDate) 12.dp else 1.dp,
                                ),
                            )
                        }
                    }
                }
                if (isLoadingMore) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = TripRecordPalette.current.accent,
                                strokeWidth = 2.dp,
                            )
                            Text(
                                text = stringResource(Res.string.editor_load_more_photos),
                                color = TripRecordPalette.current.secondaryText,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
            PhotoListScrollBar(
                listState = listState,
                contentKey = photoPickerItems to photoGridColumns,
                testTag = "photo-picker-scrollbar",
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(top = 8.dp, bottom = 8.dp),
            )
        }
    }
}


@Composable
private fun CoverPhotoSelectionStep(
    photos: List<SelectedPhoto>,
    selectedPhotoId: String?,
    largePreview: CoverPreview?,
    largePreviewSupported: Boolean,
    largePreviewFinishedId: String?,
    isSaving: Boolean,
    onBackClick: () -> Unit,
    onPhotoSelected: (String) -> Unit,
    onConfirm: () -> Unit,
    regionContent: @Composable () -> Unit = {},
) {
    val selectedPhoto = photos.firstOrNull { it.id == selectedPhotoId } ?: photos.firstOrNull()
    val largePreviewBytes = largePreview?.takeIf { it.photoId == selectedPhoto?.id }?.bytes
    Column(Modifier.fillMaxSize()) {
        FlowTopBar(
            title = stringResource(Res.string.flow_choose_cover),
            onBackClick = onBackClick,
            actionLabel = stringResource(Res.string.flow_save_entry),
            actionStatusLabel = if (isSaving) stringResource(Res.string.journal_saving) else null,
            reserveActionStatusSlot = true,
            actionEnabled = selectedPhoto != null && !isSaving,
            onActionClick = onConfirm,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(Res.string.flow_choose_cover_instructions),
                color = TripRecordPalette.current.secondaryText,
                fontSize = 15.sp,
            )
            regionContent()
            if (selectedPhoto != null) {
                // Each photo gets its own wait, timer and crossfade state.
                key(selectedPhoto.id) {
                    CoverPreviewImage(
                        photo = selectedPhoto,
                        largePreviewBytes = largePreviewBytes,
                        largePreviewSupported = largePreviewSupported,
                        largePreviewUnavailable = largePreviewBytes == null &&
                            largePreviewFinishedId == selectedPhoto.id,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(Res.string.flow_chosen_photos),
                        color = TripRecordPalette.current.headingText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(Res.string.flow_choose_from_count, photos.size),
                        color = TripRecordPalette.current.secondaryText,
                        fontSize = 13.sp,
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(photos, key = { it.id }) { photo ->
                        val isSelected = photo.id == selectedPhoto.id
                        val shape = RoundedCornerShape(13.dp)
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(shape)
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) TripRecordPalette.current.primary
                                    else TripRecordPalette.current.border,
                                    shape = shape,
                                )
                                .selectable(
                                    selected = isSelected,
                                    role = Role.RadioButton,
                                    onClick = { onPhotoSelected(photo.id) },
                                ),
                            contentAlignment = Alignment.TopEnd,
                        ) {
                            MapmoryAsyncImage(
                                imageBytes = photo.previewBytes ?: photo.originalBytes,
                                imageUri = photo.previewUri,
                                fallbackUri = photo.fullResolutionUri,
                                contentDescription = stringResource(Res.string.flow_cover_candidate, photo.displayName),
                                cacheKey = "cover-candidate:${photo.id}",
                                modifier = Modifier.fillMaxSize(),
                                shape = shape,
                            )
                            if (isSelected) {
                                val checkColor = TripRecordPalette.current.contentOnMedia
                                Box(
                                    modifier = Modifier
                                        .padding(5.dp)
                                        .size(20.dp)
                                        .background(TripRecordPalette.current.primary, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Canvas(Modifier.size(12.dp)) {
                                        val check = androidx.compose.ui.graphics.Path().apply {
                                            moveTo(size.width * 0.18f, size.height * 0.5f)
                                            lineTo(size.width * 0.42f, size.height * 0.74f)
                                            lineTo(size.width * 0.82f, size.height * 0.26f)
                                        }
                                        drawPath(
                                            check,
                                            checkColor,
                                            style = Stroke(
                                                width = 1.8.dp.toPx(),
                                                cap = StrokeCap.Round,
                                                join = androidx.compose.ui.graphics.StrokeJoin.Round,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = stringResource(Res.string.flow_no_selection),
                    color = TripRecordPalette.current.secondaryText,
                    fontSize = 14.sp,
                )
            }
        }
    }
}


/**
 * Waits up to [CoverPreviewGraceMillis] for the large preview so a fast one replaces nothing.
 * A late one is shown over the 256px preview with a crossfade instead of a hard swap.
 * Without large previews (Android) it shows the small preview at once, as before.
 */
@Composable
private fun CoverPreviewImage(
    photo: SelectedPhoto,
    largePreviewBytes: ByteArray?,
    largePreviewSupported: Boolean,
    largePreviewUnavailable: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(22.dp)
    val description = stringResource(Res.string.flow_cover_preview, photo.displayName)
    var display by remember { mutableStateOf(initialCoverPreviewDisplay(largePreviewSupported)) }
    LaunchedEffect(Unit) {
        delay(CoverPreviewGraceMillis)
        display = display.after(CoverPreviewEvent.GRACE_EXPIRED)
    }
    LaunchedEffect(largePreviewUnavailable) {
        if (largePreviewUnavailable) display = display.after(CoverPreviewEvent.LARGE_UNAVAILABLE)
    }
    val crossfadeProgress by animateFloatAsState(
        targetValue = if (display.stage == CoverPreviewStage.LARGE && display.crossfade) 1f else 0f,
        animationSpec = tween(CoverPreviewCrossfadeMillis),
        label = "cover-preview-crossfade",
    )
    val layers = display.layers(crossfadeProgress)
    Box(modifier) {
        if (display.stage == CoverPreviewStage.WAITING) {
            TripPhotoPlaceholder(Modifier.fillMaxSize(), shape)
        }
        // Composed while waiting too, so it is already decoded if the grace period runs out.
        MapmoryAsyncImage(
            imageBytes = photo.previewBytes ?: photo.originalBytes,
            imageUri = photo.previewUri,
            fallbackUri = photo.fullResolutionUri,
            contentDescription = description,
            cacheKey = "cover-selection:${photo.id}",
            modifier = Modifier
                .fillMaxSize()
                .then(if (layers.smallVisible) Modifier else Modifier.alpha(0f))
                .then(if (display.stage == CoverPreviewStage.LARGE) Modifier.clearAndSetSemantics {} else Modifier),
            shape = shape,
        )
        if (largePreviewBytes != null) {
            // Stays transparent until decoded, so its loading placeholder never covers the small preview.
            MapmoryAsyncImage(
                imageBytes = largePreviewBytes,
                contentDescription = description,
                cacheKey = "cover-selection:${photo.id}:large",
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = layers.largeAlpha }
                    .then(if (display.stage != CoverPreviewStage.LARGE) Modifier.clearAndSetSemantics {} else Modifier),
                shape = shape,
                onReadyChanged = { ready ->
                    if (ready) display = display.after(CoverPreviewEvent.LARGE_READY)
                },
            )
        }
    }
}

private const val CoverPreviewCrossfadeMillis = 250

@Composable
private fun PhotoPickerHeader(
    locationName: String,
) {
    Column {
        Text(
            text = "PHOTO LIBRARY",
            color = TripRecordPalette.current.accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = stringResource(Res.string.flow_choose_place_photos, locationName),
                color = TripRecordPalette.current.headingText,
                fontSize = 25.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PhotoPickerActionsRow(
    hasPhotos: Boolean,
    selectedCount: Int,
    allSelected: Boolean,
    onAllToggle: () -> Unit,
    onPickFromGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(Res.string.flow_selected_count, selectedCount),
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(TripRecordPalette.current.primarySoft)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            color = TripRecordPalette.current.accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
        if (hasPhotos) {
            FlowSmallButton(
                label = if (allSelected) stringResource(Res.string.flow_unselect_recommendations) else stringResource(Res.string.flow_select_recommendations),
                onClick = onAllToggle,
                modifier = Modifier.weight(1f),
            )
        }
        GalleryPickerButton(onClick = onPickFromGallery)
    }
}

@Composable
private fun EmptyPhotoPicker(
    onPickFromGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(TripRecordPalette.current.surfaceElevated, RoundedCornerShape(20.dp))
            .padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(Res.string.flow_no_photos_found),
            color = TripRecordPalette.current.text,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = stringResource(Res.string.flow_choose_library_hint),
            color = TripRecordPalette.current.secondaryText,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = stringResource(Res.string.flow_choose_from_library),
            color = TripRecordPalette.current.onPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .padding(top = 18.dp)
                .background(TripRecordPalette.current.primary, RoundedCornerShape(12.dp))
                .clickable(onClick = onPickFromGallery)
                .padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun PhotoDateHeader(
    date: String,
    photos: List<SelectedPhoto>,
    selectedIds: Set<String>,
    onGroupToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val allSelected = photos.all { it.id in selectedIds }
    val formattedDate = date.toFlowDateDisplay()
    val selectDatePhotos = stringResource(Res.string.flow_select_date_photos, formattedDate)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formattedDate,
            color = TripRecordPalette.current.text,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
        )
        Box(
            modifier = Modifier
                .padding(start = 8.dp)
                .size(48.dp)
                .toggleable(value = allSelected, role = Role.Checkbox, onValueChange = { onGroupToggle() })
                .semantics { contentDescription = selectDatePhotos },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier.size(24.dp)
                    .background(if (allSelected) TripRecordPalette.current.accent else Color.Transparent, CircleShape)
                    .border(1.5.dp, TripRecordPalette.current.accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (allSelected) Text("✓", color = TripRecordPalette.current.contentOnMedia, fontSize = 16.sp)
            }
        }
    }
}

@Composable
private fun PhotoSelectionRow(
    photos: List<SelectedPhoto>,
    columnCount: Int,
    showPreviewButton: Boolean,
    previewButtonSize: Dp,
    previewIconSize: Dp,
    selectedIds: Set<String>,
    onPhotoPreview: (SelectedPhoto) -> Unit,
    onPhotoToggle: (SelectedPhoto) -> Unit,
    dragSelectionController: PhotoDragSelectionController,
    recordedPhotoIds: Set<String>,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        photos.forEach { photo ->
            PhotoSelectionCard(
                photo = photo,
                selected = photo.id in selectedIds,
                showPreviewButton = showPreviewButton,
                onPreview = { onPhotoPreview(photo) },
                onToggle = { onPhotoToggle(photo) },
                dragSelectionController = dragSelectionController,
                recorded = photo.id in recordedPhotoIds,
                previewButtonSize = previewButtonSize,
                previewIconSize = previewIconSize,
                modifier = Modifier.weight(1f),
            )
        }
        repeat((columnCount - photos.size).coerceAtLeast(0)) {
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun PhotoSelectionCard(
    photo: SelectedPhoto,
    showPreviewButton: Boolean,
    previewButtonSize: Dp,
    previewIconSize: Dp,
    selected: Boolean,
    onPreview: () -> Unit,
    onToggle: () -> Unit,
    dragSelectionController: PhotoDragSelectionController,
    recorded: Boolean,
    modifier: Modifier = Modifier,
) {
    DisposableEffect(photo.id, dragSelectionController) {
        onDispose { dragSelectionController.remove(photo.id) }
    }
    var imageReady by remember(photo.id, photo.previewUri, photo.previewBytes) { mutableStateOf(false) }
    val cardShape = RectangleShape
    val photoSelectionDescription = stringResource(
        if (selected) Res.string.flow_selected_photo_description else Res.string.flow_unselected_photo_description,
        photo.displayName,
    )
    val enlargePhotoDescription = stringResource(Res.string.flow_enlarge_photo, photo.displayName)
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(cardShape)
            .then(
                if (selected) Modifier.border(3.dp, TripRecordPalette.current.accent, cardShape)
                else Modifier,
            )
            .onGloballyPositioned { layoutCoordinates ->
                dragSelectionController.updateBounds(
                    photoId = photo.id,
                    bounds = Rect(
                        layoutCoordinates.positionInRoot(),
                        androidx.compose.ui.geometry.Size(
                            layoutCoordinates.size.width.toFloat(),
                            layoutCoordinates.size.height.toFloat(),
                        ),
                    ),
                )
            }
            .clickable(onClick = onToggle)
            .semantics { contentDescription = photoSelectionDescription }
            .testTag("new-record-photo-${photo.id}"),
    ) {
        MapmoryAsyncImage(
            imageBytes = photo.previewBytes,
            imageUri = photo.previewUri ?: photo.fullResolutionUri.takeIf { photo.previewBytes == null },
            sharedImageKey = "picker:${photo.id}",
            sharedCornerRadius = 0.dp,
            shape = RectangleShape,
            onReadyChanged = { imageReady = it },
            cacheKey = "picker-preview:${photo.id}",
            contentDescription = photo.displayName,
            modifier = Modifier.fillMaxSize(),
        )
        if (recorded) {
            Text(
                stringResource(Res.string.flow_already_recorded),
                color = TripRecordPalette.current.contentOnMedia,
                fontSize = 11.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                    .background(TripRecordPalette.current.mediaScrim, RoundedCornerShape(6.dp))
                    .padding(6.dp),
            )
        }
        if (showPreviewButton && imageReady) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(previewButtonSize)
                    .background(
                        if (selected) {
                            TripRecordPalette.current.accent
                        } else {
                            TripRecordPalette.current.mediaScrim
                        },
                        CircleShape,
                    )
                    .clickable(role = Role.Button, onClick = onPreview)
                    .semantics { contentDescription = enlargePhotoDescription },
                contentAlignment = Alignment.Center,
            ) {
                SearchIcon(
                    color = TripRecordPalette.current.contentOnMedia,
                    modifier = Modifier.size(previewIconSize),
                )
            }
        }
    }
}

@Composable
private fun PhotoPreviewViewer(
    photo: SelectedPhoto,
    fullResolutionBytes: ByteArray?,
    selected: Boolean,
    onToggle: () -> Unit,
    onDismiss: () -> Unit,
) {
    val usePreview = LocalMapmoryImageTransitionScope.current?.isTransitionActive == true
    val hasOriginal = fullResolutionBytes != null || photo.fullResolutionUri != null || photo.originalBytes != null
    val showOriginal = !usePreview && hasOriginal
    MapmoryPhotoViewer(
        title = photo.displayName,
        onClose = onDismiss,
        closeContentDescription = stringResource(Res.string.flow_back_to_photo_choice),
        bottomContent = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    photo.capturedAt?.toFlowDateDisplay() ?: stringResource(Res.string.flow_unknown_date),
                    color = Color.White, modifier = Modifier.weight(1f),
                )
                Text(
                    if (selected) stringResource(Res.string.flow_deselect_photo) else stringResource(Res.string.flow_add_to_album),
                    color = Color.White, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                        .clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        },
    ) {
        MapmoryAsyncImage(
            imageBytes = if (showOriginal) fullResolutionBytes ?: photo.originalBytes else photo.previewBytes,
            imageUri = if (!showOriginal) {
                photo.previewUri ?: photo.fullResolutionUri.takeIf { photo.previewBytes == null }
            } else photo.fullResolutionUri.takeIf { fullResolutionBytes == null },
            fallbackUri = photo.previewUri,
            fallbackBytes = photo.previewBytes,
            cacheKey = if (showOriginal) "picker-full:${photo.id}" else "picker-preview:${photo.id}",
            decodeOriginalSize = showOriginal,
            sharedImageKey = "picker:${photo.id}",
            sharedCornerRadius = 0.dp,
            contentDescription = stringResource(Res.string.flow_enlarged_photo, photo.displayName),
            blackLoadingBackground = true,
            modifier = Modifier.fillMaxSize(),
            shape = RectangleShape,
            contentScale = ContentScale.Fit,
        )
    }
}

private fun Location.flowDisplayName(locations: List<Location>): String {
    if (type != LocationType.DISTRICT) return name
    val parentName = locations.firstOrNull { it.id == parentId }?.name ?: return name
    return "$parentName $name"
}

@Composable
private fun String.toFlowDateDisplay(): String {
    if (isBlank()) return stringResource(Res.string.flow_choose_date)
    if (this == "촬영일 미상") return stringResource(Res.string.flow_unknown_date)
    val normalized = replace('-', '.').trimEnd('.')
    return normalized.split('.')
        .filter(String::isNotBlank)
        .joinToString(". ") + "."
}

internal sealed interface PhotoPickerListItem {
    val key: String

    data class DateHeader(
        val date: String,
        val photos: List<SelectedPhoto>,
    ) : PhotoPickerListItem {
        override val key: String = "date:$date"
    }

    data class PhotoRow(
        val photos: List<SelectedPhoto>,
        val isFirstRowInDate: Boolean,
    ) : PhotoPickerListItem {
        override val key: String = "row:${photos.first().id}"
    }
}

internal fun List<SelectedPhoto>.toPhotoPickerListItems(
    columnCount: Int = DefaultPhotoGridColumns,
): List<PhotoPickerListItem> =
    groupBy { photo -> photo.capturedAt ?: "촬영일 미상" }
        .entries
        .sortedByDescending { entry ->
            entry.key.takeUnless { it == "촬영일 미상" }.orEmpty()
        }
        .flatMap { entry ->
            buildList {
                add(PhotoPickerListItem.DateHeader(entry.key, entry.value))
                entry.value.chunked(columnCount.coerceAtLeast(1)).forEachIndexed { index, photos ->
                    add(PhotoPickerListItem.PhotoRow(photos, isFirstRowInDate = index == 0))
                }
            }
        }

private fun PhotoRecommendationPagingState.toggleGroup(
    photoIds: List<String>,
): PhotoRecommendationPagingState {
    val availableIds = photoIds.filter { id -> photos.any { it.id == id } }.distinct()
    if (availableIds.isEmpty()) return this
    val allSelected = availableIds.all(selectedIds::contains)
    if (allSelected) return copy(selectedIds = selectedIds - availableIds.toSet())

    val remainingSlots = (maxSelectionCount - selectedIds.size).coerceAtLeast(0)
    val idsToAdd = availableIds
        .filterNot(selectedIds::contains)
        .take(remainingSlots)
    return copy(selectedIds = selectedIds + idsToAdd)
}

internal fun PhotoRecommendationPagingState.isAllSelectionActive(): Boolean =
    photos.isNotEmpty() && selectedIds.isNotEmpty() &&
        (selectedIds.size >= maxSelectionCount || photos.all { photo -> photo.id in selectedIds })

internal fun PhotoRecommendationPagingState.toggleAllPhotos(): PhotoRecommendationPagingState {
    if (isAllSelectionActive()) return copy(selectedIds = emptySet())
    val selected = photos.asSequence()
        .map(SelectedPhoto::id)
        .distinct()
        .take(maxSelectionCount)
        .toSet()
    return copy(selectedIds = selected)
}

@Composable
private fun GalleryPickerButton(onClick: () -> Unit) {
    val chooseFromLibrary = stringResource(Res.string.flow_choose_from_library)
    val color = TripRecordPalette.current.accent
    Box(
        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
            .background(TripRecordPalette.current.primarySoft)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = chooseFromLibrary },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(24.dp)) {
            drawRoundRect(color, cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()), style = Stroke(2.dp.toPx()))
            drawCircle(color, radius = 2.dp.toPx(), center = Offset(size.width * .72f, size.height * .28f))
            val mountain = androidx.compose.ui.graphics.Path().apply {
                moveTo(size.width * .12f, size.height * .8f)
                lineTo(size.width * .4f, size.height * .45f)
                lineTo(size.width * .62f, size.height * .7f)
                lineTo(size.width * .76f, size.height * .55f)
                lineTo(size.width * .9f, size.height * .8f)
            }
            drawPath(mountain, color, style = Stroke(2.dp.toPx()))
        }
    }
}

/** Upper bound on how long saving waits for the cover's large preview before using the grid preview. */
private const val CoverPreviewSaveWaitMillis = 2_000L
