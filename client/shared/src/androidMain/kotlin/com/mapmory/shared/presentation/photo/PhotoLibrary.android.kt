package com.mapmory.shared.presentation.photo

import com.mapmory.shared.R
import android.Manifest
import android.content.ContentUris
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.Trace
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.mapmory.shared.analytics.LocalMapmoryAnalytics
import com.mapmory.shared.analytics.reportFailure
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.mapmory.shared.data.media.AndroidPhotoPreviewCache
import com.mapmory.shared.data.local.photo.PhotoMetadataDatabase
import com.mapmory.shared.domain.model.Location
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import com.mapmory.shared.data.local.photo.PhotoMetadataEntity

internal class LocationAwarePhotoPicker : ActivityResultContracts.PickMultipleVisualMedia() {
    override fun createIntent(context: Context, input: PickVisualMediaRequest): Intent =
        super.createIntent(context, input).apply {
            if (action == MediaStore.ACTION_PICK_IMAGES) {
                // compileSdk 36에는 상수가 없으며, 지원하지 않는 선택기는 이 요청을 무시한다.
                putExtra("android.provider.extra.REQUEST_LOCATION_METADATA_ACCESS", true)
            }
        }
}

internal fun Uri.forPhotoMetadata(requireOriginal: Boolean): Uri {
    // 선택기 URI는 사용자가 허용한 메타데이터를 그대로 제공하며 원본 요청을 거부할 수 있다.
    val isPickerUri = authority == MediaStore.AUTHORITY &&
        pathSegments.firstOrNull() in listOf("picker", "picker_get_content", "picker_transcoded")
    return if (requireOriginal && !isPickerUri) MediaStore.setRequireOriginal(this) else this
}

private data class PendingAndroidRecommendation(
    val location: Location,
    val parentName: String?,
    val dateRange: PhotoRecommendationDateRange?,
)

private val lastRecommendationSearch = LastPhotoSearchCache<AndroidRecommendationSession>()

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
    val analytics by rememberUpdatedState(LocalMapmoryAnalytics.current)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestPicked by rememberUpdatedState(onPhotosPicked)
    val latestRecommended by rememberUpdatedState(onPhotosRecommended)
    val latestMessage by rememberUpdatedState(onMessage)
    val latestLoadingChanged by rememberUpdatedState(onLoadingChanged)
    val latestLoadingProgressChanged by rememberUpdatedState(onLoadingProgressChanged)
    val latestRecommendationLoadingChanged by rememberUpdatedState(onRecommendationLoadingChanged)
    val latestPermissionRequired by rememberUpdatedState(onPermissionRequired)
    var pendingRecommendation by remember { mutableStateOf<PendingAndroidRecommendation?>(null) }
    val recommendationJob = remember { mutableStateOf<Job?>(null) }
    val recommendationGeneration = remember { mutableStateOf(0) }
    val recommendationSession = remember { mutableStateOf<AndroidRecommendationSession?>(null) }
    val excludedPhotoIds = remember { mutableStateOf<Set<String>>(emptySet()) }
    val searchCounts = remember { mutableStateOf(0 to 0) }

    fun cancelRecommendations() {
        recommendationGeneration.value += 1
        recommendationJob.value?.cancel()
        recommendationJob.value = null
        recommendationSession.value = null
        latestRecommendationLoadingChanged(false)
        latestLoadingChanged(false)
    }

    fun loadRecommendations(
        target: Location,
        parentName: String?,
        dateRange: PhotoRecommendationDateRange?,
    ) {
        recommendationJob.value?.cancel()
        val generation = recommendationGeneration.value + 1
        recommendationGeneration.value = generation
        recommendationSession.value = null
        latestRecommendationLoadingChanged(true)
        latestLoadingChanged(true)
        recommendationJob.value = scope.launch {
            try {
                val unfilteredSession = withContext(Dispatchers.IO) {
                    val cached = lastRecommendationSearch.get(target.id, dateRange)
                    cached?.copy(generation = generation, nextIndex = 0)
                        ?: context.prepareRecommendationSession(
                            target, parentName, dateRange, generation,
                        ) { progress -> latestLoadingProgressChanged(progress) }
                            ?.also { lastRecommendationSearch.put(target.id, dateRange, it) }
                }
                val session = unfilteredSession?.let { found ->
                    found.copy(candidates = found.candidates.filterNot { it.contentUri in excludedPhotoIds.value })
                }
                if (generation != recommendationGeneration.value) return@launch
                searchCounts.value = (unfilteredSession?.candidates?.size ?: 0) to
                    ((unfilteredSession?.candidates?.size ?: 0) - (session?.candidates?.size ?: 0))
                if (session == null) {
                    latestRecommended(PhotoRecommendationPage(generation, emptyList(), hasMore = false))
                    return@launch
                }
                recommendationSession.value = session
                val page = withContext(Dispatchers.IO) {
                    context.loadRecommendationPage(session)
                }
                if (generation == recommendationGeneration.value) {
                    recommendationSession.value = session.copy(nextIndex = page.nextIndex)
                    latestRecommended(page.asPublicPage().copy(
                        totalMatchingCount = searchCounts.value.first,
                        excludedCount = searchCounts.value.second,
                    ))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                analytics.reportFailure("photo_recommendation", error)
                Log.e("PhotoRecommendation", "Failed to load recommendation", error)
                if (generation == recommendationGeneration.value) {
                    latestMessage(context.getString(R.string.platform_photo_recommendations_failed))
                }
            } finally {
                if (generation == recommendationGeneration.value) {
                    latestRecommendationLoadingChanged(false)
                    latestLoadingChanged(false)
                    recommendationJob.value = null
                }
            }
        }
    }

    fun loadNextRecommendationPage() {
        val session = recommendationSession.value ?: return
        if (!session.hasMore || recommendationJob.value?.isActive == true) return
        val generation = session.generation
        latestRecommendationLoadingChanged(true)
        recommendationJob.value = scope.launch {
            try {
                val page = withContext(Dispatchers.IO) {
                    context.loadRecommendationPage(session)
                }
                if (
                    generation == recommendationGeneration.value &&
                    recommendationSession.value?.generation == generation
                ) {
                    recommendationSession.value = session.copy(nextIndex = page.nextIndex)
                    latestRecommended(page.asPublicPage().copy(
                        totalMatchingCount = searchCounts.value.first,
                        excludedCount = searchCounts.value.second,
                    ))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                analytics.reportFailure("photo_recommendation", error)
                Log.e("PhotoRecommendation", "Failed to load recommendation", error)
                if (generation == recommendationGeneration.value) {
                    latestMessage(context.getString(R.string.platform_photo_recommendations_failed))
                }
            } finally {
                if (generation == recommendationGeneration.value) {
                    latestRecommendationLoadingChanged(false)
                    latestLoadingChanged(false)
                    recommendationJob.value = null
                }
            }
        }
    }

    fun loadRecommendationPagesForSelection(maxPhotos: Int) {
        val initialSession = recommendationSession.value ?: return
        latestRecommended(PhotoRecommendationPage(
            generation = initialSession.generation,
            photos = initialSession.candidates.take(maxPhotos).map { it.toSelectedPhoto(null) },
            hasMore = initialSession.hasMore,
            totalMatchingCount = searchCounts.value.first,
            excludedCount = searchCounts.value.second,
        ))
        if (!initialSession.hasMore) return
        val activeJob = recommendationJob.value
        if (activeJob?.isActive == true) {
            scope.launch {
                activeJob.join()
                if (initialSession.generation == recommendationGeneration.value) {
                    loadRecommendationPagesForSelection(maxPhotos)
                }
            }
            return
        }

        val generation = initialSession.generation
        latestRecommendationLoadingChanged(true)
        recommendationJob.value = scope.launch {
            try {
                var session = initialSession
                while (session.hasMore && session.nextIndex < maxPhotos) {
                    val page = withContext(Dispatchers.IO) {
                        context.loadRecommendationPage(session)
                    }
                    if (generation != recommendationGeneration.value) return@launch
                    session = session.copy(nextIndex = page.nextIndex)
                    recommendationSession.value = session
                    latestRecommended(page.asPublicPage().copy(
                        totalMatchingCount = searchCounts.value.first,
                        excludedCount = searchCounts.value.second,
                    ))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                analytics.reportFailure("photo_recommendation", error)
                if (generation == recommendationGeneration.value) {
                    latestMessage(context.getString(R.string.platform_photo_recommendations_failed))
                }
            } finally {
                if (generation == recommendationGeneration.value) {
                    latestRecommendationLoadingChanged(false)
                    latestLoadingChanged(false)
                    recommendationJob.value = null
                }
            }
        }
    }

    val galleryPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val hasGalleryAccess = context.canReadGallery()
        val canRecommend = context.canRecommendPhotos()
        val target = pendingRecommendation
        when {
            target == null -> Unit
            !context.hasFullGalleryAccess() && hasGalleryAccess -> {
                latestPermissionRequired(PhotoLibraryPermissionIssue.LIMITED)
            }
            canRecommend -> {
                pendingRecommendation = null
                loadRecommendations(target.location, target.parentName, target.dateRange)
            }
            else -> latestPermissionRequired(PhotoLibraryPermissionIssue.DENIED)
        }
    }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        val target = pendingRecommendation
        if (target != null && context.canRecommendPhotos()) {
            pendingRecommendation = null
            loadRecommendations(target.location, target.parentName, target.dateRange)
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(
        contract = remember { LocationAwarePhotoPicker() },
    ) { uris ->
        if (uris.isEmpty()) {
            latestLoadingChanged(false)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
            val photos = withContext(Dispatchers.IO) {
                Trace.beginAsyncSection("photo.pick.total", TraceCookie.Pick)
                val startedAt = SystemClock.elapsedRealtime()
                try {
                    val result = traceSection("photo.pick.read") {
                        uris.mapNotNull { uri ->
                            runCatching {
                                context.contentResolver.takePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                                )
                            }
                            context.readPhoto(uri, includeOriginalBytes = false)
                        }
                    }
                    logPhotoPickPerformance(
                        totalMillis = SystemClock.elapsedRealtime() - startedAt,
                        requestedPhotoCount = uris.size,
                        loadedPhotoCount = result.size,
                    )
                    result
                } finally {
                    Trace.endAsyncSection("photo.pick.total", TraceCookie.Pick)
                }
            }
                if (photos.size < uris.size) {
                    analytics.reportFailure("photo_import", kotlinx.io.IOException())
                }
                if (photos.isEmpty()) {
                    latestMessage(context.getString(R.string.platform_photo_selection_read_failed))
                } else {
                    latestPicked(photos)
                }
            } finally {
                latestLoadingChanged(false)
            }
        }
    }

    return remember(context, galleryPicker, galleryPermissionLauncher, settingsLauncher) {
        PhotoLibraryActions(
            setExcludedPhotoIds = { excludedPhotoIds.value = it },
            pickFromGallery = {
                latestLoadingChanged(true)
                galleryPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            loadNextRecommendationPage = ::loadNextRecommendationPage,
            loadRecommendationPagesForSelection = ::loadRecommendationPagesForSelection,
            prepareForAdding = { photos, onReady ->
                scope.launch {
                    val preparedPhotos = withContext(Dispatchers.IO) {
                        photos.mapNotNull { photo ->
                            photo.takeIf { context.canOpenPhoto(Uri.parse(photo.id)) }
                        }
                    }
                    if (preparedPhotos.size < photos.size) {
                        analytics.reportFailure("photo_prepare", kotlinx.io.IOException())
                    }
                    onReady(preparedPhotos)
                }
            },
            recommendForLocation = { location, parentName ->
                val request = PendingAndroidRecommendation(location, parentName, dateRange = null)
                if (!context.hasFullGalleryAccess() && context.canReadGallery()) {
                    pendingRecommendation = request
                    latestPermissionRequired(PhotoLibraryPermissionIssue.LIMITED)
                } else if (context.canRecommendPhotos()) {
                    pendingRecommendation = null
                    loadRecommendations(location, parentName, dateRange = null)
                } else {
                    pendingRecommendation = request
                    galleryPermissionLauncher.launch(requiredRecommendationPermissions())
                }
            },
            recommendForLocationInDateRange = { location, parentName, dateRange ->
                val request = PendingAndroidRecommendation(location, parentName, dateRange)
                if (!context.hasFullGalleryAccess() && context.canReadGallery()) {
                    pendingRecommendation = request
                    latestPermissionRequired(PhotoLibraryPermissionIssue.LIMITED)
                } else if (context.canRecommendPhotos()) {
                    pendingRecommendation = null
                    loadRecommendations(location, parentName, dateRange)
                } else {
                    pendingRecommendation = request
                    galleryPermissionLauncher.launch(requiredRecommendationPermissions())
                }
            },
            cancelRecommendation = ::cancelRecommendations,
            openAppSettings = {
                settingsLauncher.launch(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}"),
                    ),
                )
            },
        )
    }
}

private fun Context.canReadGallery(): Boolean {
    val permissions = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> listOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> listOf(Manifest.permission.READ_MEDIA_IMAGES)
        else -> listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    return permissions.any { permission ->
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }
}

private fun Context.hasFullGalleryAccess(): Boolean = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_MEDIA_IMAGES,
        ) == PackageManager.PERMISSION_GRANTED

    else -> ContextCompat.checkSelfPermission(
        this,
        Manifest.permission.READ_EXTERNAL_STORAGE,
    ) == PackageManager.PERMISSION_GRANTED
}

private fun Context.canRecommendPhotos(): Boolean =
    canReadGallery() && (
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
        )

private fun requiredRecommendationPermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Manifest.permission.READ_MEDIA_IMAGES)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        }
    } else {
        add(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        add(Manifest.permission.ACCESS_MEDIA_LOCATION)
    }
}.toTypedArray()

@Suppress("UNUSED_PARAMETER")
private suspend fun Context.prepareRecommendationSession(
    target: Location,
    parentName: String?,
    dateRange: PhotoRecommendationDateRange?,
    generation: Int,
    onProgress: (PhotoLoadingProgress) -> Unit,
): AndroidRecommendationSession? {
    val totalStartedAt = SystemClock.elapsedRealtime()
    val boundaryStartedAt = SystemClock.elapsedRealtime()
    val region = traceSuspendSection(
        name = "photo.recommend.boundary_load",
        cookie = TraceCookie.BoundaryLoad,
    ) {
        target.photoRecommendationRegion()
    } ?: return null
    val boundaryLoadMillis = SystemClock.elapsedRealtime() - boundaryStartedAt
    val syncStartedAt = SystemClock.elapsedRealtime()
    val syncResult = syncPhotoMetadata(dateRange, onProgress)
    val syncMillis = SystemClock.elapsedRealtime() - syncStartedAt
    val regionFilterStartedAt = SystemClock.elapsedRealtime()
    val matchedPhotos = traceSection("photo.recommend.region_filter") {
        selectTripPhotos(syncResult.photos
            .sortedByDescending { photo -> photo.capturedAtMillis ?: 0L }
            .map { photo ->
                TripPhotoCandidate(
                    value = photo,
                    capturedAtMillis = photo.capturedAtMillis,
                    matchesRegion = if (photo.latitude != null && photo.longitude != null) {
                        region.contains(photo.latitude, photo.longitude)
                    } else null,
                )
            })
    }
    val regionFilterMillis = SystemClock.elapsedRealtime() - regionFilterStartedAt
    return AndroidRecommendationSession(
        generation = generation,
        candidates = matchedPhotos,
        syncResult = syncResult,
        boundaryLoadMillis = boundaryLoadMillis,
        syncMillis = syncMillis,
        regionFilterMillis = regionFilterMillis,
        discoveryMillis = SystemClock.elapsedRealtime() - totalStartedAt,
    )
}

private suspend fun Context.loadRecommendationPage(
    session: AndroidRecommendationSession,
): RecommendationPreviewPage {
    val startIndex = session.nextIndex
    val endIndex = (startIndex + PhotoRecommendationPageSize).coerceAtMost(session.candidates.size)
    val previewStartedAt = SystemClock.elapsedRealtime()
    val previewCache = AndroidPhotoPreviewCache(this)
    val result = traceSection("photo.recommend.preview") {
        buildList {
            session.candidates.subList(startIndex, endIndex).forEach { photo ->
                coroutineContext.ensureActive()
                val cacheKey = photo.localRecommendationPreviewCacheKey()
                val cachedPreview = previewCache.read(cacheKey)
                val selectedPhoto = if (cachedPreview != null) {
                    photo.toSelectedPhoto(cachedPreview)
                } else {
                    readPhoto(
                        uri = Uri.parse(photo.contentUri),
                        knownName = photo.displayName,
                        knownCoordinates = photo.latitude?.let { latitude ->
                            photo.longitude?.let { longitude -> latitude to longitude }
                        },
                        knownCapturedAtMillis = photo.capturedAtMillis,
                        includeOriginalBytes = false,
                    )?.also { loaded ->
                        loaded.previewBytes?.let { previewCache.write(cacheKey, it) }
                    }
                }
                selectedPhoto?.let(::add)
            }
        }
    }
    val previewMillis = SystemClock.elapsedRealtime() - previewStartedAt
    logPerformance(
        totalMillis = session.discoveryMillis + previewMillis,
        boundaryLoadMillis = session.boundaryLoadMillis,
        syncMillis = session.syncMillis,
        regionFilterMillis = session.regionFilterMillis,
        previewMillis = previewMillis,
        syncResult = session.syncResult,
        recommendedPhotoCount = result.size,
    )
    return RecommendationPreviewPage(
        generation = session.generation,
        photos = result,
        nextIndex = endIndex,
        hasMore = endIndex < session.candidates.size,
    )
}

private fun PhotoMetadataEntity.localRecommendationPreviewCacheKey(): String =
    "local-android:$contentUri:$modifiedAtSeconds:$RecommendationPreviewSizePx"

private fun PhotoMetadataEntity.toSelectedPhoto(previewBytes: ByteArray?): SelectedPhoto =
    SelectedPhoto(
        id = contentUri,
        displayName = displayName,
        previewBytes = previewBytes,
        fullResolutionUri = contentUri,
        latitude = latitude,
        longitude = longitude,
        capturedAt = formatDate(capturedAtMillis),
    )

private suspend fun Context.syncPhotoMetadata(
    dateRange: PhotoRecommendationDateRange?,
    onProgress: (PhotoLoadingProgress) -> Unit,
): PhotoMetadataSyncResult {
    val dao = PhotoMetadataDatabase.getInstance(this).photoMetadataDao()
    return PhotoMetadataSync(
        readPrevious = {
            traceSuspendSection("photo.sync.room.read", TraceCookie.RoomRead) {
                if (dateRange == null) {
                    dao.getAll()
                } else {
                    dao.getPhotosCapturedBetween(
                        dateRange.fromInclusiveMillis,
                        dateRange.untilExclusiveMillis - 1,
                    )
                }
            }
        },
        readCurrent = { queryPhotoMetadataSnapshot(dateRange) },
        readCoordinates = { contentUri -> readCoordinates(Uri.parse(contentUri)) },
        writeSnapshot = { photos, scanId ->
            traceSuspendSection("photo.sync.room.write", TraceCookie.RoomWrite) {
                if (dateRange == null) {
                    dao.replaceSnapshot(photos, scanId)
                } else {
                    dao.upsertAll(photos)
                }
            }
        },
    ).sync { processed, total ->
        onProgress(PhotoLoadingProgress(processed, total))
    }
}

internal fun Context.queryPhotoMetadataSnapshot(
    dateRange: PhotoRecommendationDateRange? = null,
): List<PhotoMetadataCandidate>? {
    val projection = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DISPLAY_NAME,
        MediaStore.Images.Media.DATE_TAKEN,
        MediaStore.Images.Media.DATE_ADDED,
        MediaStore.Images.Media.DATE_MODIFIED,
        MediaStore.Images.Media.MIME_TYPE,
        MediaStore.Images.Media.SIZE,
        MediaStore.Images.Media.WIDTH,
        MediaStore.Images.Media.HEIGHT,
    )
    return traceSection("photo.sync.mediastore") {
        val dateSelection = dateRange?.let {
            "((${MediaStore.Images.Media.DATE_TAKEN} >= ? AND " +
                "${MediaStore.Images.Media.DATE_TAKEN} < ?) OR " +
                "((${MediaStore.Images.Media.DATE_TAKEN} IS NULL OR " +
                "${MediaStore.Images.Media.DATE_TAKEN} <= 0) AND " +
                "${MediaStore.Images.Media.DATE_ADDED} >= ? AND " +
                "${MediaStore.Images.Media.DATE_ADDED} < ?))"
        }
        val screenshotSelection =
            "((${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} IS NULL OR " +
                "(${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} NOT LIKE ? AND " +
                "${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} NOT LIKE ?)) AND " +
                "(${MediaStore.Images.Media.DISPLAY_NAME} IS NULL OR " +
                "(${MediaStore.Images.Media.DISPLAY_NAME} NOT LIKE ? AND " +
                "${MediaStore.Images.Media.DISPLAY_NAME} NOT LIKE ?)))"
        val selection = listOfNotNull(dateSelection, screenshotSelection)
            .joinToString(separator = " AND ") { "($it)" }
        val selectionArgs = buildList {
            dateRange?.let {
                add(it.fromInclusiveMillis.toString())
                add(it.untilExclusiveMillis.toString())
                add((it.fromInclusiveMillis / 1_000L).toString())
                add((it.untilExclusiveMillis / 1_000L).toString())
            }
            addAll(
                listOf(
                    "%screenshot%",
                    "%스크린샷%",
                    "%screenshot%",
                    "%스크린샷%",
                ),
            )
        }.toTypedArray()
        val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val queryArgs = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs)
                putString(
                    ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                    "${MediaStore.Images.Media.DATE_TAKEN} DESC",
                )
                putInt(MediaStore.QUERY_ARG_MATCH_FAVORITE, MediaStore.MATCH_INCLUDE)
            }
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                queryArgs,
                null,
            )
        } else {
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Images.Media.DATE_TAKEN} DESC",
            )
        }
        cursor?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            buildList {
                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idColumn)
                    val uri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        mediaId,
                    )
                    add(
                        PhotoMetadataCandidate(
                            mediaId = mediaId,
                            contentUri = uri.toString(),
                            displayName = cursor.getStringOrNull(MediaStore.Images.Media.DISPLAY_NAME)
                                ?: "여행 사진",
                            capturedAtMillis = cursor.getLongOrNull(MediaStore.Images.Media.DATE_TAKEN)
                                ?.takeIf { it > 0L }
                                ?: cursor.getLongOrNull(MediaStore.Images.Media.DATE_ADDED)
                                    ?.takeIf { it > 0L }
                                    ?.times(1_000L),
                            modifiedAtSeconds = cursor.getLongOrNull(MediaStore.Images.Media.DATE_MODIFIED) ?: 0L,
                            mimeType = cursor.getStringOrNull(MediaStore.Images.Media.MIME_TYPE),
                            sizeBytes = cursor.getLongOrNull(MediaStore.Images.Media.SIZE) ?: 0L,
                            width = cursor.getIntOrNull(MediaStore.Images.Media.WIDTH) ?: 0,
                            height = cursor.getIntOrNull(MediaStore.Images.Media.HEIGHT) ?: 0,
                        ),
                    )
                }
            }
        }
    }
}

private inline fun <T> traceSection(name: String, block: () -> T): T {
    Trace.beginSection(name)
    return try {
        block()
    } finally {
        Trace.endSection()
    }
}

private suspend inline fun <T> traceSuspendSection(
    name: String,
    cookie: Int,
    crossinline block: suspend () -> T,
): T {
    Trace.beginAsyncSection(name, cookie)
    return try {
        block()
    } finally {
        Trace.endAsyncSection(name, cookie)
    }
}

private fun logPerformance(
    totalMillis: Long,
    boundaryLoadMillis: Long,
    syncMillis: Long,
    regionFilterMillis: Long,
    previewMillis: Long,
    syncResult: PhotoMetadataSyncResult,
    recommendedPhotoCount: Int,
) {
    if (!Log.isLoggable(PhotoPerformanceTag, Log.DEBUG)) return
    Log.d(
        PhotoPerformanceTag,
        "recommend_total_ms=$totalMillis " +
            "boundary_load_ms=$boundaryLoadMillis " +
            "metadata_sync_ms=$syncMillis " +
            "region_filter_ms=$regionFilterMillis " +
            "preview_ms=$previewMillis " +
            "previous_photos=${syncResult.previousPhotoCount} " +
            "media_store_photos=${syncResult.photos.size} " +
            "exif_reads=${syncResult.exifReadCount} " +
            "reused_coordinates=${syncResult.reusedCoordinateCount} " +
            "recommended_photos=$recommendedPhotoCount",
    )
}

private fun logPhotoPickPerformance(
    totalMillis: Long,
    requestedPhotoCount: Int,
    loadedPhotoCount: Int,
) {
    if (!Log.isLoggable(PhotoPerformanceTag, Log.DEBUG)) return
    Log.d(
        PhotoPerformanceTag,
        "pick_total_ms=$totalMillis " +
            "requested_photos=$requestedPhotoCount " +
            "loaded_photos=$loadedPhotoCount",
    )
}

internal fun Context.readPhoto(
    uri: Uri,
    knownName: String? = null,
    knownCoordinates: Pair<Double, Double>? = null,
    knownCapturedAtMillis: Long? = null,
    includeOriginalBytes: Boolean = false,
): SelectedPhoto? = try {

    val metadata = traceSection("photo.read.metadata") {
        if (knownName == null && knownCapturedAtMillis == null) {
            queryPhotoMetadata(uri)
        } else {
            null to null
        }
    }
    val coordinates = knownCoordinates ?: traceSection("photo.read.exif") {
        readCoordinates(uri)
    }
    val displayName = knownName ?: metadata.first ?: "여행 사진"
    val capturedAt = formatDate(knownCapturedAtMillis ?: metadata.second)
    if (!includeOriginalBytes) {
        val previewBytes = traceSection("photo.read.preview_source") {
            readPreviewBytes(uri, RecommendationPreviewSizePx)
        } ?: return null
        return SelectedPhoto(
            id = uri.toString(),
            displayName = displayName,
            previewBytes = previewBytes,
            fullResolutionUri = uri.toString(),
            latitude = coordinates?.first,
            longitude = coordinates?.second,
            capturedAt = capturedAt,
            originalBytes = null,
        )
    }
    val encodedBytes = traceSection("photo.read.original") {
        contentResolver.openInputStream(uri)?.use { input -> input.readBytes() }
    }?.takeIf(ByteArray::isNotEmpty) ?: return null
    val displayOrientedBytes = traceSection("photo.read.orientation") {
        encodedBytes.normalizeOrientation()
    }
    val previewBytes = traceSection("photo.read.preview") {
        displayOrientedBytes.toPreviewByteArray() ?: displayOrientedBytes
    }
    SelectedPhoto(
        id = uri.toString(),
        displayName = displayName,
        previewBytes = previewBytes,
        fullResolutionUri = uri.toString(),
        latitude = coordinates?.first,
        longitude = coordinates?.second,
        capturedAt = capturedAt,
        originalBytes = encodedBytes,
    )
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    null
}

private fun Context.canOpenPhoto(uri: Uri): Boolean = runCatching {
    contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
}.getOrDefault(false)

private fun Context.readPreviewBytes(uri: Uri, maxDimension: Int): ByteArray? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    val bitmap = ImageDecoder.decodeBitmap(
        ImageDecoder.createSource(contentResolver, uri),
    ) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val sourceMaxDimension = maxOf(info.size.width, info.size.height)
        if (sourceMaxDimension > maxDimension) {
            val scale = maxDimension.toFloat() / sourceMaxDimension
            decoder.setTargetSize(
                (info.size.width * scale).toInt().coerceAtLeast(1),
                (info.size.height * scale).toInt().coerceAtLeast(1),
            )
        }
    }
    return try {
        ByteArrayOutputStream().use { output ->
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, PreviewJpegQuality, output)) {
                null
            } else {
                output.toByteArray()
            }
        }
    } finally {
        bitmap.recycle()
    }
}

private fun ByteArray.normalizeOrientation(): ByteArray {
    val orientation = try {
        ExifInterface(ByteArrayInputStream(this)).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }
    if (orientation == ExifInterface.ORIENTATION_NORMAL ||
        orientation == ExifInterface.ORIENTATION_UNDEFINED
    ) {
        return this
    }

    val matrix = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                setRotate(180f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                setRotate(90f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                setRotate(-90f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
            else -> return this@normalizeOrientation
        }
    }
    val bitmap = BitmapFactory.decodeByteArray(this, 0, size) ?: return this
    val normalizedBitmap = Bitmap.createBitmap(
        bitmap,
        0,
        0,
        bitmap.width,
        bitmap.height,
        matrix,
        true,
    )
    return try {
        ByteArrayOutputStream().use { output ->
            if (!normalizedBitmap.compress(Bitmap.CompressFormat.JPEG, OriginalJpegQuality, output)) {
                return@use this
            }
            output.toByteArray()
        }
    } finally {
        if (normalizedBitmap !== bitmap) normalizedBitmap.recycle()
        bitmap.recycle()
    }
}

private fun ByteArray.toPreviewByteArray(): ByteArray? {
    val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        decodeWithImageDecoder()
    } else {
        decodeWithBitmapFactory()
    } ?: return null

    val maxDimension = maxOf(bitmap.width, bitmap.height)
    val previewBitmap = if (maxDimension > PreviewSizePx) {
        val scale = PreviewSizePx.toFloat() / maxDimension
        Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    } else {
        bitmap
    }

    return try {
        ByteArrayOutputStream().use { output ->
            previewBitmap.compress(Bitmap.CompressFormat.JPEG, PreviewJpegQuality, output)
            output.toByteArray()
        }
    } finally {
        if (previewBitmap !== bitmap) previewBitmap.recycle()
        bitmap.recycle()
    }
}

private fun ByteArray.decodeWithImageDecoder(): Bitmap? {
    val source = ImageDecoder.createSource(ByteBuffer.wrap(this))
    return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val maxDimension = maxOf(info.size.width, info.size.height)
        if (maxDimension > PreviewSizePx) {
            val scale = PreviewSizePx.toFloat() / maxDimension
            decoder.setTargetSize(
                (info.size.width * scale).toInt().coerceAtLeast(1),
                (info.size.height * scale).toInt().coerceAtLeast(1),
            )
        }
    }
}

private fun ByteArray.decodeWithBitmapFactory(): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(this, 0, size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    val options = BitmapFactory.Options().apply {
        inSampleSize = calculatePreviewSampleSize(bounds.outWidth, bounds.outHeight)
    }
    return BitmapFactory.decodeByteArray(this, 0, size, options)
}

private fun calculatePreviewSampleSize(width: Int, height: Int): Int {
    val maxDimension = maxOf(width, height)
    var sampleSize = 1
    while (maxDimension / sampleSize > PreviewSizePx * 2) {
        sampleSize *= 2
    }
    return sampleSize
}

private fun Context.queryPhotoMetadata(uri: Uri): Pair<String?, Long?> {
    val projection = arrayOf(
        MediaStore.Images.Media.DISPLAY_NAME,
        MediaStore.Images.Media.DATE_TAKEN,
    )
    return contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null to null
        val name = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
            .takeIf { it >= 0 }
            ?.let(cursor::getString)
        val date = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
            .takeIf { it >= 0 }
            ?.let(cursor::getLong)
            ?.takeIf { it > 0L }
        name to date
    } ?: (null to null)
}

internal fun Context.readCoordinates(uri: Uri): Pair<Double, Double>? = try {
    val metadataUri = uri.forPhotoMetadata(
        requireOriginal = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED,
    )
    contentResolver.openInputStream(metadataUri)?.use { input ->
        ExifInterface(input).latLong?.let { it[0] to it[1] }
    }
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    null
}

private fun Cursor.getStringOrNull(columnName: String): String? =
    getColumnIndex(columnName).takeIf { it >= 0 }?.let(::getString)

private fun Cursor.getLongOrNull(columnName: String): Long? =
    getColumnIndex(columnName).takeIf { it >= 0 && !isNull(it) }?.let(::getLong)

private fun Cursor.getIntOrNull(columnName: String): Int? =
    getColumnIndex(columnName).takeIf { it >= 0 && !isNull(it) }?.let(::getInt)

private fun formatDate(epochMillis: Long?): String? = epochMillis?.let {
    SimpleDateFormat("yyyy.MM.dd", Locale.KOREA).format(Date(it))
}

private const val PreviewSizePx = 1280
internal const val RecommendationPreviewSizePx = 640
private const val PreviewJpegQuality = 85
private const val OriginalJpegQuality = 100
private const val PhotoPerformanceTag = "MapmoryPhotoPerf"
private object TraceCookie {
    const val Recommend = 1
    const val RoomRead = 2
    const val RoomWrite = 3
    const val Pick = 4
    const val BoundaryLoad = 5
}
