package com.mapmory.shared.presentation.triprecord.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.mapmory.shared.domain.model.TripRecordQuery
import com.mapmory.shared.domain.model.TripRecordSort
import com.mapmory.shared.domain.model.TripRecordSummary
import com.mapmory.shared.domain.model.Tag
import com.mapmory.shared.domain.region.RegionCatalog
import com.mapmory.shared.domain.usecase.GetTripRecordUseCase
import com.mapmory.shared.domain.usecase.GetTripRecordsUseCase
import com.mapmory.shared.domain.usecase.GetTagsUseCase
import com.mapmory.shared.presentation.localizedFailureMessage
import com.mapmory.shared.presentation.triprecord.state.TripRecordListUiState
import com.mapmory.shared.presentation.triprecord.state.TripRecordItemUiState
import com.mapmory.shared.presentation.triprecord.state.TripRecordPhotoCollectionIndexState
import com.mapmory.shared.presentation.triprecord.state.TripRecordPhotoCollectionLoadState
import com.mapmory.shared.presentation.triprecord.state.TripRecordPhotoUiState
import com.mapmory.shared.presentation.triprecord.state.toTripRecordItemUiState
import com.mapmory.shared.presentation.triprecord.thumbnail.TripRecordThumbnailLoadResult
import com.mapmory.shared.presentation.triprecord.thumbnail.TripRecordThumbnailLoader
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** 여행 기록 목록 화면의 상태와 조회 동작을 관리한다. */
class TripRecordListViewModel(
    private val getTripRecords: GetTripRecordsUseCase,
    private val getTripRecord: GetTripRecordUseCase,
    private val regionCatalog: RegionCatalog? = null,
    private val thumbnailLoader: TripRecordThumbnailLoader? = null,
    private val getTags: GetTagsUseCase? = null,
) : ViewModel() {
    private var isRouteInitialized = false
    private var loadGeneration = 0L
    private var collectionLoadGeneration = 0L
    private var collectionIndexGeneration = 0L
    private var loadedQuery: TripRecordQuery? = null
    private var loadedRevision: Long? = null
    private var loadedCollectionIndexQuery: TripRecordQuery? = null
    private var loadingCollectionIndexQuery: TripRecordQuery? = null

    var uiState by mutableStateOf<TripRecordListUiState>(TripRecordListUiState.Idle)
        private set

    var query by mutableStateOf(TripRecordQuery())
        private set

    val selectedLocationName: String?
        get() = query.locationId?.let { regionCatalog?.findById(it)?.name }

    var availableTags by mutableStateOf<List<Tag>>(emptyList())
        private set

    var photoCollectionLoadState by mutableStateOf<TripRecordPhotoCollectionLoadState>(
        TripRecordPhotoCollectionLoadState.Idle,
    )
        private set

    var photoCollectionIndexState by mutableStateOf<TripRecordPhotoCollectionIndexState>(
        TripRecordPhotoCollectionIndexState.Idle,
    )
        private set

    fun filterByLocation(locationId: Long?) {
        if (query.locationId != locationId) {
            collectionLoadGeneration++
            photoCollectionLoadState = TripRecordPhotoCollectionLoadState.Idle
            invalidatePhotoCollectionIndex()
            query = query.copy(locationId = locationId, page = 0)
        }
    }

    private fun filterByTag(tagId: Long?) {
        if (query.tagId != tagId) {
            collectionLoadGeneration++
            photoCollectionLoadState = TripRecordPhotoCollectionLoadState.Idle
            invalidatePhotoCollectionIndex()
            query = query.copy(tagId = tagId, page = 0)
        }
    }

    suspend fun initialize(locationId: Long?) {
        if (isRouteInitialized) return
        isRouteInitialized = true
        filterByLocation(locationId)
        load(refreshTagsFirst = true)
    }

    suspend fun refreshIfNeeded(
        locationId: Long?,
        dataRevision: Long,
        sort: TripRecordSort = query.sort,
    ) {
        val sortChanged = query.sort != sort
        if (sortChanged) {
            collectionLoadGeneration++
            photoCollectionLoadState = TripRecordPhotoCollectionLoadState.Idle
            invalidatePhotoCollectionIndex()
            query = query.copy(sort = sort, page = 0)
        }
        if (!sortChanged && loadedRevision == dataRevision && loadedQuery == query && query.locationId == locationId &&
            (uiState as? TripRecordListUiState.Success)?.refreshError == null &&
            uiState is TripRecordListUiState.Success
        ) return
        if (loadedRevision != dataRevision) {
            collectionLoadGeneration++
            photoCollectionLoadState = TripRecordPhotoCollectionLoadState.Idle
            invalidatePhotoCollectionIndex()
        }
        refresh(locationId)
        if ((uiState as? TripRecordListUiState.Success)?.let { !it.isRefreshing && it.refreshError == null } == true) {
            loadedRevision = dataRevision
        }
    }

    suspend fun refresh(locationId: Long?) {
        if (!isRouteInitialized) {
            initialize(locationId)
            return
        }
        if (query.locationId != locationId) {
            filterByLocation(locationId)
        }
        load(refreshTagsFirst = true)
    }

    suspend fun selectTag(tagId: Long?) {
        if (tagId != null && availableTags.none { it.id == tagId }) return
        if (query.tagId == tagId) return
        filterByTag(tagId)
        load()
    }

    private suspend fun refreshTags(generation: Long) {
        val loadTags = getTags ?: return
        loadTags().onSuccess { tags ->
            if (generation != loadGeneration) return@onSuccess
            availableTags = tags
            if (query.tagId != null && tags.none { it.id == query.tagId }) {
                filterByTag(null)
            }
        }
    }

    suspend fun load(query: TripRecordQuery = this.query, refreshTagsFirst: Boolean = false) {
        val generation = ++loadGeneration
        if (this.query.locationId != query.locationId || this.query.tagId != query.tagId ||
            this.query.sort != query.sort
        ) {
            invalidatePhotoCollectionIndex()
        }
        var previousSuccess = (uiState as? TripRecordListUiState.Success)
            ?.takeIf { loadedQuery == query }
        this.query = query
        uiState = previousSuccess
            ?.copy(isRefreshing = true, refreshError = null)
            ?: TripRecordListUiState.Loading
        if (previousSuccess == null) {
            val cached = getTripRecords.cached(query)
            if (generation != loadGeneration) return
            if (cached != null) {
                loadedQuery = query
                previousSuccess = TripRecordListUiState.Success(
                    records = cached.records.map(::toUiState),
                    page = cached.page,
                    totalPages = cached.totalPages,
                    totalElements = cached.totalElements,
                    isRefreshing = true,
                )
                uiState = previousSuccess
            }
        }
        if (refreshTagsFirst) {
            refreshTags(generation)
            if (generation != loadGeneration) return
            if (this.query != query) {
                load(this.query)
                return
            }
        }
        val page = getTripRecords(query).getOrElse { error ->
            val message = error.localizedFailureMessage()
            if (generation == loadGeneration) {
                uiState = previousSuccess?.copy(
                    isRefreshing = false,
                    refreshError = message ?: "목록 갱신 실패",
                ) ?: TripRecordListUiState.Error(
                    message ?: "여행 기록을 불러오지 못했습니다.",
                )
            }
            return
        }
        if (generation != loadGeneration) return

        loadedQuery = query
        uiState = TripRecordListUiState.Success(
            records = page.records.map(::toUiState),
            page = page.page,
            totalPages = page.totalPages,
            totalElements = page.totalElements,
        )

        val expiredRecordIds = loadThumbnails(page.records, generation)
        if (expiredRecordIds.isEmpty() || generation != loadGeneration) return

        // Presigned URL 만료 시 목록 GET을 한 번만 다시 호출해 해당 사진들만 재시도한다.
        val refreshedById = getTripRecords(query).getOrNull()
            ?.records
            ?.associateBy(TripRecordSummary::id)
            ?: return
        val expiredRecords = expiredRecordIds.mapNotNull(refreshedById::get)
        loadThumbnails(expiredRecords, generation)
    }

    private suspend fun loadThumbnails(
        records: List<TripRecordSummary>,
        generation: Long,
    ): List<Long> {
        val loader = thumbnailLoader ?: return emptyList()
        val semaphore = Semaphore(MaxConcurrentThumbnailLoads)
        return coroutineScope {
            records
                .filter { it.thumbnailUrl != null }
                .map { record ->
                    async {
                        val result = semaphore.withPermit { loader.load(record) }
                        when (result) {
                            is TripRecordThumbnailLoadResult.Success -> {
                                applyThumbnail(record, result.previewBytes, generation)
                                null
                            }
                            TripRecordThumbnailLoadResult.UrlExpired -> record.id
                            TripRecordThumbnailLoadResult.Unavailable -> null
                        }
                    }
                }
                .awaitAll()
                .filterNotNull()
        }
    }

    private fun applyThumbnail(
        record: TripRecordSummary,
        previewBytes: ByteArray,
        generation: Long,
    ) {
        if (generation != loadGeneration) return
        val state = uiState as? TripRecordListUiState.Success ?: return
        val current = state.records.firstOrNull { it.id == record.id } ?: return
        val updated = record
            .copy(thumbnailPreviewBytes = previewBytes)
            .toTripRecordItemUiState(locationName = current.locationName)
        uiState = state.copy(
            records = state.records.map { item -> if (item.id == record.id) updated else item },
        )
    }

    private fun toUiState(record: TripRecordSummary) = record.toTripRecordItemUiState(
        locationName = record.resolvedLocationName(),
    )

    private fun TripRecordSummary.resolvedLocationName(): String = regionName
        ?: locationId?.let { regionCatalog?.findById(it)?.name }
        ?: "여행지"

    suspend fun loadPhotoCollectionIndex() {
        val indexQuery = query.copy(page = 0, size = CollectionPageSize)
        if (loadedCollectionIndexQuery == indexQuery && photoCollectionIndexState is TripRecordPhotoCollectionIndexState.Loaded) {
            return
        }
        if (loadingCollectionIndexQuery == indexQuery && photoCollectionIndexState is TripRecordPhotoCollectionIndexState.Loading) {
            return
        }

        val generation = ++collectionIndexGeneration
        loadingCollectionIndexQuery = indexQuery
        photoCollectionIndexState = TripRecordPhotoCollectionIndexState.Loading
        val records = try {
            val firstPage = getTripRecords(indexQuery).getOrThrow()
            buildList {
                addAll(firstPage.records)
                for (page in 1 until firstPage.totalPages) {
                    addAll(getTripRecords(indexQuery.copy(page = page)).getOrThrow().records)
                }
            }.distinctBy(TripRecordSummary::id)
                .map { summary -> summary.toCollectionItemUiState() }
        } catch (cancelled: CancellationException) {
            if (generation == collectionIndexGeneration) {
                loadingCollectionIndexQuery = null
                photoCollectionIndexState = TripRecordPhotoCollectionIndexState.Idle
            }
            throw cancelled
        } catch (error: Exception) {
            val message = error.localizedFailureMessage()
            if (generation == collectionIndexGeneration) {
                loadingCollectionIndexQuery = null
                photoCollectionIndexState = TripRecordPhotoCollectionIndexState.Error(
                    message ?: "여행지별 기록을 불러오지 못했습니다.",
                )
            }
            return
        }
        if (generation == collectionIndexGeneration) {
            loadedCollectionIndexQuery = indexQuery
            loadingCollectionIndexQuery = null
            photoCollectionIndexState = TripRecordPhotoCollectionIndexState.Loaded(records)
        }
    }

    private fun TripRecordSummary.toCollectionItemUiState(): TripRecordItemUiState {
        val item = toUiState(this)
        val thumbnail = thumbnailUrl ?: return item
        return item.copy(
            photos = listOf(
                TripRecordPhotoUiState(
                    id = "thumbnail-$id",
                    displayName = "thumbnail-$id",
                    previewBytes = null,
                    previewUri = thumbnail,
                    sortOrder = 0,
                    isUploaded = true,
                ),
            ),
        )
    }

    private fun invalidatePhotoCollectionIndex() {
        collectionIndexGeneration++
        loadedCollectionIndexQuery = null
        loadingCollectionIndexQuery = null
        photoCollectionIndexState = TripRecordPhotoCollectionIndexState.Idle
    }

    suspend fun loadPhotoCollection(locationId: Long?, locationName: String) {
        val currentState = photoCollectionLoadState
        val collectionKey = locationId?.let { "region:$it" } ?: "name:$locationName"
        if ((currentState is TripRecordPhotoCollectionLoadState.Loading && currentState.key == collectionKey) ||
            (currentState is TripRecordPhotoCollectionLoadState.Loaded && currentState.key == collectionKey)
        ) return

        val generation = ++collectionLoadGeneration
        photoCollectionLoadState = TripRecordPhotoCollectionLoadState.Loading(locationName, locationId)
        val records = try {
            val firstQuery = query.copy(
                locationId = locationId ?: query.locationId,
                page = 0,
                size = CollectionPageSize,
            )
            val firstPage = getTripRecords(firstQuery).getOrThrow()
            val summaries = buildList {
                addAll(firstPage.records)
                for (page in 1 until firstPage.totalPages) {
                    addAll(getTripRecords(firstQuery.copy(page = page)).getOrThrow().records)
                }
            }.distinctBy(TripRecordSummary::id)
                .filter { summary ->
                    if (locationId != null && summary.locationId != null) {
                        summary.locationId == locationId
                    } else {
                        summary.resolvedLocationName() == locationName
                    }
                }
            val semaphore = Semaphore(MaxConcurrentCollectionDetailLoads)
            coroutineScope {
                summaries.map { summary ->
                    async {
                        semaphore.withPermit {
                            getTripRecord(summary.id).getOrThrow()
                                .toTripRecordItemUiState(summary.resolvedLocationName())
                        }
                    }
                }.awaitAll()
            }
        } catch (cancelled: CancellationException) {
            if (generation == collectionLoadGeneration) {
                photoCollectionLoadState = TripRecordPhotoCollectionLoadState.Idle
            }
            throw cancelled
        } catch (error: Exception) {
            val message = error.localizedFailureMessage()
            if (generation == collectionLoadGeneration) {
                photoCollectionLoadState = TripRecordPhotoCollectionLoadState.Error(
                    locationName = locationName,
                    message = message ?: "지역 사진을 불러오지 못했습니다.",
                    locationId = locationId,
                )
            }
            return
        }
        if (generation == collectionLoadGeneration) {
            photoCollectionLoadState = TripRecordPhotoCollectionLoadState.Loaded(locationName, records, locationId)
        }
    }

    suspend fun loadNextPage() {
        val state = uiState as? TripRecordListUiState.Success ?: return
        if (state.isLoadingMore || state.page + 1 >= state.totalPages) return

        val generation = loadGeneration
        val nextQuery = query.copy(page = state.page + 1)
        uiState = state.copy(isLoadingMore = true, loadMoreError = null)
        val page = getTripRecords(nextQuery).getOrElse { error ->
            val message = error.localizedFailureMessage()
            if (generation == loadGeneration) {
                (uiState as? TripRecordListUiState.Success)?.let { current ->
                    uiState = current.copy(
                        isLoadingMore = false,
                        loadMoreError = message ?: "기록을 더 불러오지 못했습니다.",
                    )
                }
            }
            return
        }
        if (generation != loadGeneration) return

        val current = uiState as? TripRecordListUiState.Success ?: return
        uiState = current.copy(
            records = (current.records + page.records.map(::toUiState)).distinctBy(TripRecordItemUiState::id),
            page = page.page,
            totalPages = page.totalPages,
            isLoadingMore = false,
            loadMoreError = null,
        )

        val expiredRecordIds = loadThumbnails(page.records, generation)
        if (expiredRecordIds.isEmpty() || generation != loadGeneration) return
        val refreshedById = getTripRecords(nextQuery).getOrNull()
            ?.records
            ?.associateBy(TripRecordSummary::id)
            ?: return
        loadThumbnails(expiredRecordIds.mapNotNull(refreshedById::get), generation)
    }
}

private const val MaxConcurrentThumbnailLoads = 3
private const val MaxConcurrentCollectionDetailLoads = 3
private const val CollectionPageSize = 100
