@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.experimental.ExperimentalNativeApi::class,
)

package com.mapmory.shared.presentation.photo

import com.mapmory.shared.localization.localizedPlatformString
import com.mapmory.shared.analytics.LocalMapmoryAnalytics
import com.mapmory.shared.analytics.MapmoryAnalytics
import com.mapmory.shared.analytics.NoOpMapmoryAnalytics
import com.mapmory.shared.analytics.reportFailure
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.mapmory.shared.data.media.originalPhotoDate
import com.mapmory.shared.data.media.photoDisplayJpeg
import com.mapmory.shared.data.media.iosPhotoData
import com.mapmory.shared.data.media.loadIosAssetPhotoPreview
import com.mapmory.shared.data.media.IosLocalPhotoDataSource
import com.mapmory.shared.data.media.LocalPhotoDataSource
import platform.Foundation.NSError
import platform.Photos.PHImageErrorKey
import platform.Photos.PHImageCancelledKey
import platform.Photos.PHImageResultIsDegradedKey
import platform.Photos.PHImageResultIsInCloudKey
import com.mapmory.shared.data.media.IosPhotoPreviewCache
import com.mapmory.shared.data.media.cacheIosPickerPhoto
import com.mapmory.shared.data.media.isIosLocalPhotoAvailable
import com.mapmory.shared.domain.model.Location
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLog
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSPredicate
import platform.Foundation.NSTimeIntervalSince1970
import platform.Foundation.NSURL
import platform.Foundation.getBytes
import platform.Foundation.NSSortDescriptor
import platform.Photos.PHAccessLevelReadWrite
import platform.Photos.PHAsset
import platform.Photos.PHAssetMediaTypeImage
import platform.Photos.PHAssetMediaSubtypePhotoScreenshot
import platform.Photos.PHAssetResource
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHAuthorizationStatusNotDetermined
import platform.Photos.PHFetchOptions
import platform.Photos.PHImageManager
import platform.Photos.PHImageContentModeAspectFit
import platform.Photos.PHImageRequestOptions
import platform.Photos.PHImageRequestOptionsDeliveryModeHighQualityFormat
import platform.Photos.PHImageRequestOptionsDeliveryModeOpportunistic
import platform.Photos.PHImageRequestOptionsResizeModeExact
import platform.Photos.PHImageRequestOptionsVersionCurrent
import platform.Photos.PHPhotoLibrary
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.native.Platform

private val lastRecommendationSearch = LastPhotoSearchCache<List<PHAsset>>()

@Composable
actual fun rememberPhotoLibraryActions(
    onPhotosPicked: (List<SelectedPhoto>) -> Unit,
    onPhotosRecommended: (PhotoRecommendationPage) -> Unit,
    onMessage: (String) -> Unit,
    onLoadingChanged: (Boolean) -> Unit,
    onLoadingProgressChanged: (PhotoLoadingProgress) -> Unit,
    onRecommendationLoadingChanged: (Boolean) -> Unit,
    onPermissionRequired: (PhotoLibraryPermissionIssue) -> Unit,
): PhotoLibraryActions {
    val scope = rememberCoroutineScope()
    val controller = remember(scope) { IosPhotoLibraryController(scope) }
    controller.analytics = LocalMapmoryAnalytics.current
    controller.onPhotosPicked = onPhotosPicked
    controller.onPhotosRecommended = onPhotosRecommended
    controller.onMessage = onMessage
    controller.onLoadingChanged = onLoadingChanged
    controller.onLoadingProgressChanged = onLoadingProgressChanged
    controller.onRecommendationLoadingChanged = onRecommendationLoadingChanged
    controller.onPermissionRequired = onPermissionRequired
    DisposableEffect(controller) {
        controller.startObservingAppActivity()
        onDispose {
            controller.stopObservingAppActivity()
            controller.cancelFullResolutionPreview()
            controller.cancelCoverPreview()
        }
    }

    return remember(controller) {
        PhotoLibraryActions(
            setExcludedPhotoIds = { controller.excludedPhotoIds = it },
            pickFromGallery = controller::presentPicker,
            recommendForLocation = controller::recommend,
            recommendForLocationInDateRange = controller::recommendInDateRange,
            loadNextRecommendationPage = controller::loadNextRecommendationPage,
            loadRecommendationPagesForSelection = controller::loadRecommendationPagesForSelection,
            prepareForAdding = controller::prepareForAdding,
            loadFullResolutionPreview = controller::loadFullResolutionPreview,
            cancelFullResolutionPreview = controller::cancelFullResolutionPreview,
            loadCoverPreview = controller::loadCoverPreview,
            cancelCoverPreview = controller::cancelCoverPreview,
            coverPreviewSupported = true,
            cancelRecommendation = controller::cancelRecommendation,
            openAppSettings = controller::openAppSettings,
        )
    }
}

private data class IosRecommendationSession(
    val generation: Int,
    val assets: List<PHAsset>,
    val nextIndex: Int = 0,
) {
    val hasMore: Boolean
        get() = nextIndex < assets.size
}

private data class IosRecommendationPage(
    val generation: Int,
    val photos: List<SelectedPhoto>,
    val nextIndex: Int,
    val hasMore: Boolean,
) {
    fun asPublicPage(): PhotoRecommendationPage = PhotoRecommendationPage(
        generation = generation,
        photos = photos,
        hasMore = hasMore,
    )
}

private data class PendingIosRecommendation(
    val location: Location,
    val dateRange: PhotoRecommendationDateRange?,
)

internal class IosPhotoLibraryController(
    private val scope: CoroutineScope,
    private val localPhotoDataSource: LocalPhotoDataSource = IosLocalPhotoDataSource(),
) : NSObject(), PHPickerViewControllerDelegateProtocol {
    var analytics: MapmoryAnalytics = NoOpMapmoryAnalytics
    var onPhotosPicked: (List<SelectedPhoto>) -> Unit = {}
    var onPhotosRecommended: (PhotoRecommendationPage) -> Unit = {}
    var onMessage: (String) -> Unit = {}
    var onLoadingChanged: (Boolean) -> Unit = {}
    var onLoadingProgressChanged: (PhotoLoadingProgress) -> Unit = {}
    var onRecommendationLoadingChanged: (Boolean) -> Unit = {}
    var onPermissionRequired: (PhotoLibraryPermissionIssue) -> Unit = {}
    private var recommendationJob: Job? = null
    private var fullResolutionRequestId: Int? = null
    private var fullResolutionJob: Job? = null
    private var fullResolutionGeneration = 0
    private var coverRequestId: Int? = null
    private var coverJob: Job? = null
    private var coverGeneration = 0
    private var recommendationGeneration = 0
    private var recommendationSession: IosRecommendationSession? = null
    var excludedPhotoIds: Set<String> = emptySet()
    private var totalMatchingCount = 0
    private var excludedCount = 0
    private var isRecommendationPageLoading = false
    private var pendingRecommendation: PendingIosRecommendation? = null
    private var appActiveObserver: Any? = null
    private val previewCache = IosPhotoPreviewCache()

    private var pickerStartedAtMillis: Long? = null

    fun presentPicker() {
        val presenter = topViewController() ?: run {
            analytics.reportFailure("photo_picker_open", IllegalStateException())
            onMessage(localizedPlatformString("photo_picker_open_failed"))
            return
        }
        val configuration = PHPickerConfiguration(PHPhotoLibrary.sharedPhotoLibrary()).apply {
            filter = PHPickerFilter.imagesFilter
            selectionLimit = 0
        }
        val picker = PHPickerViewController(configuration)
        pickerStartedAtMillis = nowMillis()
        onLoadingChanged(true)
        picker.delegate = this
        presenter.presentViewController(picker, animated = true, completion = null)
    }

    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        val results = didFinishPicking.filterIsInstance<PHPickerResult>()
        val startedAtMillis = pickerStartedAtMillis
        pickerStartedAtMillis = null
        if (results.isEmpty()) {
            logPhotoPerformance(
                "pick_total_ms=${startedAtMillis?.let(::elapsedMillis) ?: 0} " +
                    "requested_photos=0 loaded_photos=0",
            )
            onLoadingChanged(false)
            return
        }

        val loaded = mutableListOf<SelectedPhoto>()
        fun loadNext(index: Int) {
            if (index >= results.size) {
                logPhotoPerformance(
                    "pick_total_ms=${startedAtMillis?.let(::elapsedMillis) ?: 0} " +
                        "requested_photos=${results.size} loaded_photos=${loaded.size}",
                )
                analytics.logEvent("photo_load_completed", mapOf(
                    "requested" to results.size.toString(),
                    "succeeded" to loaded.size.toString(),
                    "failed" to (results.size - loaded.size).toString(),
                ))
                if (loaded.size < results.size) {
                    analytics.reportFailure("photo_import", kotlinx.io.IOException())
                }
                if (loaded.isEmpty()) {
                    onMessage(localizedPlatformString("photo_selection_read_failed"))
                } else {
                    onPhotosPicked(loaded)
                }
                onLoadingChanged(false)
                return
            }
            loadPickerResult(results[index]) { photo ->
                photo?.let(loaded::add)
                loadNext(index + 1)
            }
        }
        loadNext(0)
    }

    @Suppress("UNUSED_PARAMETER")
    fun recommend(location: Location, parentName: String?) {
        requestRecommendation(location, dateRange = null)
    }

    @Suppress("UNUSED_PARAMETER")
    fun recommendInDateRange(
        location: Location,
        parentName: String?,
        dateRange: PhotoRecommendationDateRange,
    ) {
        requestRecommendation(location, dateRange)
    }

    private fun requestRecommendation(
        location: Location,
        dateRange: PhotoRecommendationDateRange?,
    ) {
        val request = PendingIosRecommendation(location, dateRange)
        val status = PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelReadWrite)
        when (status) {
            PHAuthorizationStatusAuthorized -> {
                pendingRecommendation = null
                findRecommendations(location, dateRange)
            }
            PHAuthorizationStatusLimited -> {
                pendingRecommendation = request
                onPermissionRequired(PhotoLibraryPermissionIssue.LIMITED)
            }
            PHAuthorizationStatusNotDetermined -> {
                PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelReadWrite) { newStatus ->
                    onMain {
                        when (newStatus) {
                            PHAuthorizationStatusAuthorized -> {
                                pendingRecommendation = null
                                findRecommendations(location, dateRange)
                            }
                            PHAuthorizationStatusLimited -> {
                                pendingRecommendation = request
                                onPermissionRequired(PhotoLibraryPermissionIssue.LIMITED)
                            }
                            else -> {
                                pendingRecommendation = request
                                onPermissionRequired(newStatus.toPermissionIssue())
                            }
                        }
                    }
                }
            }
            else -> {
                pendingRecommendation = request
                onPermissionRequired(status.toPermissionIssue())
            }
        }
    }

    fun openAppSettings() {
        val settingsUrl = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(
            url = settingsUrl,
            options = emptyMap<Any?, Any>(),
            completionHandler = { opened ->
                if (!opened) onMessage(localizedPlatformString("settings_open_failed"))
            },
        )
    }

    fun startObservingAppActivity() {
        if (appActiveObserver != null) return
        appActiveObserver = NSNotificationCenter.defaultCenter.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = null,
        ) {
            val target = pendingRecommendation
            if (
                target != null &&
                PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelReadWrite) ==
                PHAuthorizationStatusAuthorized
            ) {
                pendingRecommendation = null
                findRecommendations(target.location, target.dateRange)
            }
        }
    }

    fun stopObservingAppActivity() {
        appActiveObserver?.let(NSNotificationCenter.defaultCenter::removeObserver)
        appActiveObserver = null
    }

    private fun findRecommendations(
        location: Location,
        dateRange: PhotoRecommendationDateRange?,
    ) {
        recommendationJob?.cancel()
        val generation = ++recommendationGeneration
        recommendationSession = null
        isRecommendationPageLoading = true
        onRecommendationLoadingChanged(true)
        val startedAtMillis = nowMillis()
        onLoadingChanged(true)
        recommendationJob = scope.launch {
            val region = try {
                withContext(Dispatchers.Default) {
                    location.photoRecommendationRegion()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: PhotoRecommendationRegionNotFoundException) {
                if (generation == recommendationGeneration) {
                    logPhotoPerformance(
                        "recommend_total_ms=${elapsedMillis(startedAtMillis)} recommended_photos=0",
                    )
                    onMessage(PhotoRecommendationRegionNotFoundMessage)
                    finishRecommendationLoading()
                }
                return@launch
            } catch (error: Exception) {
                analytics.reportFailure("photo_recommendation", error)
                if (generation == recommendationGeneration) {
                    logPhotoPerformance(
                        "recommend_total_ms=${elapsedMillis(startedAtMillis)} recommended_photos=0",
                    )
                    onMessage(localizedPlatformString("photo_recommendations_failed"))
                    finishRecommendationLoading()
                }
                return@launch
            }
            val matchingAssets = withContext(Dispatchers.Default) {
                lastRecommendationSearch.get(location.id, dateRange)
                    ?: findAssetsInRegion(region, dateRange).also {
                        lastRecommendationSearch.put(location.id, dateRange, it)
                    }
            }
            if (generation != recommendationGeneration) return@launch

            val session = IosRecommendationSession(generation, matchingAssets.filterNot { it.localIdentifier in excludedPhotoIds })
            totalMatchingCount = matchingAssets.size
            excludedCount = matchingAssets.size - session.assets.size
            recommendationSession = session
            loadRecommendationPage(session) { page ->
                if (generation == recommendationGeneration) {
                    recommendationSession = session.copy(nextIndex = page.nextIndex)
                    logPhotoPerformance(
                        "recommend_total_ms=${elapsedMillis(startedAtMillis)} " +
                            "recommended_photos=${page.photos.size}",
                    )
                    onPhotosRecommended(page.asPublicPage().copy(
                        totalMatchingCount = totalMatchingCount,
                        excludedCount = excludedCount,
                    ))
                    finishRecommendationLoading()
                }
            }
        }
    }

    fun loadNextRecommendationPage() {
        val session = recommendationSession ?: return
        if (!session.hasMore || isRecommendationPageLoading) return

        val generation = session.generation
        isRecommendationPageLoading = true
        onRecommendationLoadingChanged(true)
        recommendationJob = scope.launch {
            loadRecommendationPage(session) { page ->
                if (generation == recommendationGeneration) {
                    recommendationSession = session.copy(nextIndex = page.nextIndex)
                    onPhotosRecommended(page.asPublicPage().copy(
                        totalMatchingCount = totalMatchingCount,
                        excludedCount = excludedCount,
                    ))
                    finishRecommendationLoading()
                }
            }
        }
    }

    fun loadRecommendationPagesForSelection(maxPhotos: Int) {
        val initialSession = recommendationSession ?: return
        onPhotosRecommended(PhotoRecommendationPage(
            generation = initialSession.generation,
            photos = initialSession.assets.take(maxPhotos).map { it.toSelectedPhoto(null) },
            hasMore = initialSession.hasMore,
            totalMatchingCount = totalMatchingCount,
            excludedCount = excludedCount,
        ))
        if (!initialSession.hasMore) return
        if (isRecommendationPageLoading) {
            scope.launch {
                while (isRecommendationPageLoading && initialSession.generation == recommendationGeneration) {
                    kotlinx.coroutines.delay(50)
                }
                if (initialSession.generation == recommendationGeneration) {
                    loadRecommendationPagesForSelection(maxPhotos)
                }
            }
            return
        }

        val generation = initialSession.generation
        isRecommendationPageLoading = true
        onRecommendationLoadingChanged(true)
        recommendationJob = scope.launch {
            try {
                var session = initialSession
                while (session.hasMore && session.nextIndex < maxPhotos) {
                    val page = loadRecommendationPageSuspending(session)
                    if (generation != recommendationGeneration) return@launch
                    session = session.copy(nextIndex = page.nextIndex)
                    recommendationSession = session
                    onPhotosRecommended(page.asPublicPage().copy(
                        totalMatchingCount = totalMatchingCount,
                        excludedCount = excludedCount,
                    ))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                analytics.reportFailure("photo_recommendation", error)
                if (generation == recommendationGeneration) {
                    onMessage(localizedPlatformString("photo_recommendations_failed"))
                }
            } finally {
                if (generation == recommendationGeneration) finishRecommendationLoading()
            }
        }
    }

    fun cancelRecommendation() {
        ++recommendationGeneration
        recommendationJob?.cancel()
        recommendationJob = null
        recommendationSession = null
        finishRecommendationLoading()
    }

    private fun finishRecommendationLoading() {
        isRecommendationPageLoading = false
        recommendationJob = null
        onRecommendationLoadingChanged(false)
        onLoadingChanged(false)
    }

    private fun findAssetsInRegion(
        region: PhotoRecommendationRegion,
        dateRange: PhotoRecommendationDateRange?,
    ): List<PHAsset> {
        val options = PHFetchOptions().apply {
            sortDescriptors = listOf(NSSortDescriptor("creationDate", ascending = false))
            if (dateRange != null) {
                val fromDate = NSDate(
                    timeIntervalSinceReferenceDate =
                        dateRange.fromInclusiveMillis / 1_000.0 - NSTimeIntervalSince1970,
                )
                val untilDate = NSDate(
                    timeIntervalSinceReferenceDate =
                        dateRange.untilExclusiveMillis / 1_000.0 - NSTimeIntervalSince1970,
                )
                predicate = NSPredicate.predicateWithFormat(
                    "creationDate >= %@ AND creationDate < %@",
                    argumentArray = listOf(fromDate, untilDate),
                )
            }
        }
        val result = PHAsset.fetchAssetsWithMediaType(PHAssetMediaTypeImage, options)
        val total = result.count.toInt()
        onMain { onLoadingProgressChanged(PhotoLoadingProgress(processed = 0, total = total)) }
        val candidates = buildList {
            for (index in 0 until total) {
                val asset = result.objectAtIndex(index.toULong()) as? PHAsset
                val coordinate = asset?.location?.coordinate
                val isScreenshot = asset != null &&
                    (asset.mediaSubtypes and PHAssetMediaSubtypePhotoScreenshot) != 0UL
                if (asset != null && !isScreenshot) {
                    add(TripPhotoCandidate(
                        value = asset,
                        capturedAtMillis = asset.creationDate?.let {
                            ((it.timeIntervalSinceReferenceDate + NSTimeIntervalSince1970) * 1_000).toLong()
                        },
                        matchesRegion = coordinate?.useContents {
                            region.contains(latitude = latitude, longitude = longitude)
                        },
                    ))
                }
                val processed = index + 1
                if (processed == total || processed % IosProgressUpdateInterval == 0) {
                    onMain {
                        onLoadingProgressChanged(
                            PhotoLoadingProgress(processed = processed, total = total),
                        )
                    }
                }
            }
        }
        return selectTripPhotos(candidates)
    }

    private fun loadRecommendationPage(
        session: IosRecommendationSession,
        completion: (IosRecommendationPage) -> Unit,
    ) {
        val startIndex = session.nextIndex
        val endIndex = (startIndex + PhotoRecommendationPageSize).coerceAtMost(session.assets.size)
        val startedAtMillis = nowMillis()
        loadAssetPreviews(session.assets.subList(startIndex, endIndex)) { photos ->
            logPhotoPerformance(
                "page_ms=${elapsedMillis(startedAtMillis)} photos=${photos.size} " +
                    "page_index=${startIndex / PhotoRecommendationPageSize}",
            )
            completion(
                IosRecommendationPage(
                    generation = session.generation,
                    photos = photos,
                    nextIndex = endIndex,
                    hasMore = endIndex < session.assets.size,
                ),
            )
        }
    }

    private suspend fun loadRecommendationPageSuspending(
        session: IosRecommendationSession,
    ): IosRecommendationPage = suspendCancellableCoroutine { continuation ->
        loadRecommendationPage(session, continuation::resume)
    }

    private fun loadPickerResult(result: PHPickerResult, completion: (SelectedPhoto?) -> Unit) {
        val asset = result.assetIdentifier?.let(::assetForIdentifier)
        if (asset != null) {
            loadAssetPreview(asset) { photo ->
                if (photo != null) completion(photo) else loadPickerData(result, completion)
            }
            return
        }
        loadPickerData(result, completion)
    }

    private fun photoFailure(stage: String, error: NSError? = null) {
        val parameters = mapOf("stage" to stage, "error_domain" to (error?.domain ?: "mapmory"),
            "error_code" to (error?.code?.toString() ?: "missing_result"))
        println("Mapmory photo_load_failed: $parameters")
        onMain { analytics.logEvent("photo_load_failed", parameters) }
    }

    private fun loadPickerData(result: PHPickerResult, completion: (SelectedPhoto?) -> Unit) {
        result.itemProvider.loadDataRepresentationForTypeIdentifier("public.image") { data, error ->
            if (data == null || data.length == 0UL) {
                photoFailure("picker_data", error)
                onMain { completion(null) }
                return@loadDataRepresentationForTypeIdentifier
            }
            val date = data.originalPhotoDate()
            if (date == null) photoFailure("capture_date_missing")
            // The picker already delivered the data, so a smaller preview would cost quality for no speed.
            val previewBytes = data.photoDisplayJpeg(PickerDataPreviewSizePx)
            val localId = if (previewBytes != null) cacheIosPickerPhoto(data) else null
            if (previewBytes != null && localId == null) photoFailure("original_cache")
            if (previewBytes == null) photoFailure("picker_thumbnail")
            onMain {
                completion(
                    if (localId != null && previewBytes != null) SelectedPhoto(
                        id = localId,
                        displayName = result.itemProvider.suggestedName ?: "여행 사진",
                        previewBytes = previewBytes,
                        originalBytes = null,
                        capturedAt = date,
                    ) else null,
                )
            }
        }
    }

    private fun loadAssetPreviews(
        assets: List<PHAsset>,
        completion: (List<SelectedPhoto>) -> Unit,
    ) {
        if (assets.isEmpty()) {
            completion(emptyList())
            return
        }
        val loaded = MutableList<SelectedPhoto?>(assets.size) { null }
        var remaining = assets.size
        assets.forEachIndexed { index, asset ->
            loadAssetPreview(asset) { photo ->
                loaded[index] = photo
                remaining -= 1
                val available = loaded.filterNotNull()
                if (remaining == 0) {
                    analytics.logEvent("photo_load_completed", mapOf(
                        "requested" to assets.size.toString(), "succeeded" to available.size.toString(),
                        "failed" to (assets.size - available.size).toString(),
                    ))
                    completion(available)
                }
            }
        }
    }

    private fun loadAssetPreview(asset: PHAsset, completion: (SelectedPhoto?) -> Unit) {
        val cacheKey = asset.localRecommendationPreviewCacheKey()
        val startedAtMillis = nowMillis()
        scope.launch {
            val cachedPreview = withContext(Dispatchers.Default) {
                previewCache.read(cacheKey)
            }
            if (cachedPreview != null) {
                logPhotoPerformance("preview_ms=${elapsedMillis(startedAtMillis)} source=cache")
                onMain { completion(asset.toSelectedPhoto(cachedPreview)) }
            } else {
                requestAssetPreview(asset, cacheKey, startedAtMillis, completion)
            }
        }
    }

    private fun requestAssetPreview(
        asset: PHAsset,
        cacheKey: String,
        startedAtMillis: Long,
        completion: (SelectedPhoto?) -> Unit,
    ) {
        // Opportunistic lets Photos answer from the on-device thumbnail instead of downloading
        // the iCloud original that HighQualityFormat at 640px required (#681). Without network
        // access the list never waits on iCloud: an optimized photo's final call has no image or is
        // marked InCloud, and the local degraded thumbnail held from the earlier call is used.
        val options = PHImageRequestOptions().apply {
            version = PHImageRequestOptionsVersionCurrent
            deliveryMode = PHImageRequestOptionsDeliveryModeOpportunistic
            networkAccessAllowed = false
        }
        var didComplete = false
        // Handler calls arrive on the main thread (the first may run synchronously on the calling
        // main thread), so this needs no extra synchronization.
        var heldDegraded: UIImage? = null
        PHImageManager.defaultManager().requestImageForAsset(
            asset = asset,
            targetSize = CGSizeMake(
                RecommendationPreviewSizePx.toDouble(),
                RecommendationPreviewSizePx.toDouble(),
            ),
            contentMode = PHImageContentModeAspectFit,
            options = options,
        ) { image, info ->
            val isCancelled = info?.get(PHImageCancelledKey) == true
            val isDegraded = info?.get(PHImageResultIsDegradedKey) == true
            if (isDegraded && image != null) heldDegraded = image
            val result = classifyPhotoImageResult(
                isDegraded = isDegraded,
                isCancelled = isCancelled,
                hasImage = image != null,
                isInCloud = info?.get(PHImageResultIsInCloudKey) == true,
                hasHeldDegraded = heldDegraded != null,
            )
            if (result == PhotoImageResult.WAIT) return@requestImageForAsset
            if (result == PhotoImageResult.FAIL) {
                photoFailure(
                    if (isCancelled) "preview_cancelled" else "asset_preview",
                    info?.get(PHImageErrorKey) as? NSError,
                )
            }
            val finalImage = when (result) {
                PhotoImageResult.DELIVER -> image
                PhotoImageResult.DELIVER_DEGRADED -> heldDegraded
                else -> null
            }
            val isDegradedPreview = result == PhotoImageResult.DELIVER_DEGRADED
            onMain {
                if (didComplete) return@onMain
                didComplete = true
                scope.launch {
                    val previewBytes = finalImage?.let { encodePreviewJpeg(it) }
                    if (finalImage != null && previewBytes == null) photoFailure("jpeg_encode")
                    // Recommendation results have no PHPicker provider; retry their original resource.
                    val availablePreview = previewBytes ?: loadAssetOriginalPreview(asset)
                    val source = when {
                        previewBytes == null -> "original_retry"
                        isDegradedPreview -> "degraded"
                        else -> "photokit"
                    }
                    logPhotoPerformance("preview_ms=${elapsedMillis(startedAtMillis)} source=$source")
                    completion(availablePreview?.let(asset::toSelectedPhoto))
                    // A degraded thumbnail is not cached under the 256px key, so a later request
                    // can still get the full preview once the photo is available locally.
                    if (availablePreview != null && !isDegradedPreview) withContext(Dispatchers.Default) {
                        previewCache.write(cacheKey, availablePreview)
                    }
                }
            }
        }
    }

    /** JPEG encoding stays off the main thread; Photos delivers async results on the main queue. */
    private suspend fun encodePreviewJpeg(image: UIImage): ByteArray? = withContext(Dispatchers.Default) {
        UIImageJPEGRepresentation(image, PreviewJpegQuality)?.toByteArray()
    }

    private suspend fun loadAssetOriginalPreview(asset: PHAsset): ByteArray? = try {
        withContext(Dispatchers.Default) {
            loadIosAssetPhotoPreview(asset, RecommendationPreviewSizePx)
        }.also { if (it == null) photoFailure("asset_original_preview") }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        analytics.reportFailure("photo_original_preview", error)
        null
    }

    fun prepareForAdding(
        photos: List<SelectedPhoto>,
        completion: (List<SelectedPhoto>) -> Unit,
    ) {
        val available = photos.filter { photo -> isIosLocalPhotoAvailable(photo.id) }
        completion(available)
        if (available.size != photos.size) {
            analytics.reportFailure("photo_prepare", kotlinx.io.IOException())
            onMessage(localizedPlatformString("photo_originals_read_failed"))
        }
    }

    fun loadFullResolutionPreview(
        photo: SelectedPhoto,
        completion: (ByteArray?) -> Unit,
    ) {
        cancelFullResolutionPreview()
        val generation = fullResolutionGeneration
        // Picker fallback IDs point at our original cache, not at PHAsset identifiers.
        if (photo.id.startsWith("mapmory-cache://")) {
            fullResolutionJob = scope.launch {
                val bytes = try {
                    withContext(Dispatchers.Default) { localPhotoDataSource.read(photo.id) }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    analytics.reportFailure("photo_cached_original", error)
                    null
                }
                if (generation == fullResolutionGeneration) {
                    if (bytes == null) photoFailure("cached_full_resolution")
                    completion(bytes ?: photo.originalBytes)
                }
            }
            return
        }
        val asset = assetForIdentifier(photo.id)
        if (asset == null) {
            completion(photo.originalBytes)
            return
        }
        val options = PHImageRequestOptions().apply {
            version = PHImageRequestOptionsVersionCurrent
            deliveryMode = PHImageRequestOptionsDeliveryModeHighQualityFormat
            networkAccessAllowed = true
        }
        // Only requested for the opened photo. Preserve original pixels and metadata
        // instead of resizing to 2048px and re-encoding another JPEG preview.
        fullResolutionRequestId = PHImageManager.defaultManager().requestImageDataAndOrientationForAsset(
            asset = asset,
            options = options,
        ) { data, _, _, info ->
            if (data == null) photoFailure("full_resolution", info?.get(PHImageErrorKey) as? NSError)
            val bytes = data?.toByteArray()
            onMain {
                if (generation == fullResolutionGeneration) completion(bytes)
            }
        }
    }

    fun cancelFullResolutionPreview() {
        ++fullResolutionGeneration
        fullResolutionJob?.cancel()
        fullResolutionJob = null
        fullResolutionRequestId?.let { PHImageManager.defaultManager().cancelImageRequest(it) }
        fullResolutionRequestId = null
    }

    /**
     * Requests only the chosen cover photo at [CoverPreviewSizePx]. A newer request or
     * [cancelCoverPreview] invalidates older results, so a late photo never replaces the current one.
     */
    fun loadCoverPreview(
        photo: SelectedPhoto,
        completion: (ByteArray?) -> Unit,
    ) {
        cancelCoverPreview()
        val generation = coverGeneration
        val startedAtMillis = nowMillis()
        fun deliver(bytes: ByteArray?) {
            if (generation != coverGeneration) return
            coverRequestId = null
            coverJob = null
            logPhotoPerformance(
                "cover_preview_ms=${elapsedMillis(startedAtMillis)} loaded=${bytes != null}",
            )
            completion(bytes)
        }
        // Picker fallback IDs point at our original cache, not at PHAsset identifiers.
        if (photo.id.startsWith("mapmory-cache://")) {
            coverJob = scope.launch {
                val bytes = try {
                    withContext(Dispatchers.Default) {
                        localPhotoDataSource.read(photo.id)
                            ?.iosPhotoData()
                            ?.photoDisplayJpeg(CoverPreviewSizePx)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    analytics.reportFailure("photo_cover_preview", error)
                    null
                }
                if (bytes == null) photoFailure("cached_cover_preview")
                deliver(bytes)
            }
            return
        }
        val asset = assetForIdentifier(photo.id) ?: run {
            deliver(null)
            return
        }
        // One photo only, so HighQualityFormat's single callback is worth an iCloud download.
        // Exact keeps the result within 1080px; Fast may deliver a larger subsampled original.
        val options = PHImageRequestOptions().apply {
            version = PHImageRequestOptionsVersionCurrent
            deliveryMode = PHImageRequestOptionsDeliveryModeHighQualityFormat
            resizeMode = PHImageRequestOptionsResizeModeExact
            networkAccessAllowed = true
        }
        coverRequestId = PHImageManager.defaultManager().requestImageForAsset(
            asset = asset,
            targetSize = CGSizeMake(CoverPreviewSizePx.toDouble(), CoverPreviewSizePx.toDouble()),
            contentMode = PHImageContentModeAspectFit,
            options = options,
        ) { image, info ->
            val isCancelled = info?.get(PHImageCancelledKey) == true
            val result = classifyPhotoImageResult(
                isDegraded = info?.get(PHImageResultIsDegradedKey) == true,
                isCancelled = isCancelled,
                hasImage = image != null,
            )
            if (result == PhotoImageResult.WAIT) return@requestImageForAsset
            // Our own cancellations already bumped coverGeneration and are dropped below. A cancel
            // from Photos itself still completes with null so the screen stops waiting for it.
            if (result == PhotoImageResult.FAIL && !isCancelled) {
                photoFailure("cover_preview", info?.get(PHImageErrorKey) as? NSError)
            }
            val finalImage = image.takeIf { result == PhotoImageResult.DELIVER }
            onMain {
                if (generation != coverGeneration) return@onMain
                coverJob = scope.launch {
                    val bytes = finalImage?.let { encodePreviewJpeg(it) }
                    if (finalImage != null && bytes == null) photoFailure("cover_jpeg_encode")
                    deliver(bytes)
                }
            }
        }
    }

    fun cancelCoverPreview() {
        ++coverGeneration
        coverJob?.cancel()
        coverJob = null
        coverRequestId?.let { PHImageManager.defaultManager().cancelImageRequest(it) }
        coverRequestId = null
    }

    private fun assetForIdentifier(identifier: String): PHAsset? =
        PHAsset.fetchAssetsWithLocalIdentifiers(listOf(identifier), null).firstObject as? PHAsset
}

private fun PHAsset.displayName(): String =
    (PHAssetResource.assetResourcesForAsset(this).firstOrNull() as? PHAssetResource)
        ?.originalFilename
        ?: "여행 사진"

private fun NSDate.formattedPhotoDate(): String = NSDateFormatter().run {
    // 기기 달력이 불기·일본력이어도 서버와 같은 서기 연도로 적는다.
    locale = platform.Foundation.NSLocale(localeIdentifier = "en_US_POSIX")
    calendar = platform.Foundation.NSCalendar.calendarWithIdentifier(platform.Foundation.NSCalendarIdentifierGregorian)
    dateFormat = "yyyy.MM.dd"
    stringFromDate(this@formattedPhotoDate)
}

private fun PHAsset.localRecommendationPreviewCacheKey(): String {
    val version = modificationDate?.timeIntervalSinceReferenceDate
        ?: creationDate?.timeIntervalSinceReferenceDate
        ?: 0.0
    return "local-ios:$localIdentifier:$version:$RecommendationPreviewSizePx"
}

private fun PHAsset.toSelectedPhoto(previewBytes: ByteArray?): SelectedPhoto {
    val coordinate = location?.coordinate
    return SelectedPhoto(
        id = localIdentifier,
        displayName = displayName(),
        previewBytes = previewBytes,
        latitude = coordinate?.useContents { latitude },
        longitude = coordinate?.useContents { longitude },
        capturedAt = creationDate?.formattedPhotoDate(),
    )
}

private fun NSData.toByteArray(): ByteArray {
    if (length == 0UL) return ByteArray(0)
    return ByteArray(length.toInt()).also { bytes ->
        bytes.usePinned { pinned -> getBytes(pinned.addressOf(0), length) }
    }
}

private fun topViewController(): UIViewController? {
    val application = UIApplication.sharedApplication
    val window = application.keyWindow
        ?: application.windows.filterIsInstance<UIWindow>().firstOrNull { it.isKeyWindow() }
    var controller = window?.rootViewController
    while (controller?.presentedViewController != null) {
        controller = controller.presentedViewController
    }
    return controller
}

private fun onMain(block: () -> Unit) {
    dispatch_async(dispatch_get_main_queue(), block)
}

private fun nowMillis(): Long = (NSDate().timeIntervalSinceReferenceDate * 1000.0).toLong()

private fun elapsedMillis(startedAtMillis: Long): Long =
    (nowMillis() - startedAtMillis).coerceAtLeast(0L)

private fun logPhotoPerformance(message: String) {
    if (Platform.isDebugBinary) {
        NSLog("MapmoryPhotoPerf $message")
    }
}

// Grid cells only need the on-device thumbnail; 640px forced iCloud downloads (#681).
private const val RecommendationPreviewSizePx = 256
private const val CoverPreviewSizePx = 1080
private const val PickerDataPreviewSizePx = 640
private const val PreviewJpegQuality = 0.85
private const val IosProgressUpdateInterval = 25
private fun Long.toPermissionIssue(): PhotoLibraryPermissionIssue =
    if (this == platform.Photos.PHAuthorizationStatusRestricted) {
        PhotoLibraryPermissionIssue.RESTRICTED
    } else {
        PhotoLibraryPermissionIssue.DENIED
    }
