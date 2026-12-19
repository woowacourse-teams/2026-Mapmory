package com.mapmory.shared.presentation.group

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mapmory.shared.analytics.LocalMapmoryAnalytics
import com.mapmory.shared.analytics.emit
import com.mapmory.shared.data.remote.MapmoryApiException
import com.mapmory.shared.domain.group.AlbumDetail
import com.mapmory.shared.domain.group.AlbumSummary
import com.mapmory.shared.domain.model.TripRecordQuery
import com.mapmory.shared.domain.model.TripRecordSummary
import com.mapmory.shared.domain.repository.AlbumRepository
import com.mapmory.shared.domain.repository.TripRecordRepository
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.launch
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LiveAlbumContent(groupId: Long, albums: AlbumRepository, records: TripRecordRepository, shares: AlbumShareCoordinator, navigation: AlbumNavigationState, cachedList: RetainedAlbumList, groupName: String, memberCount: Int, onBack: () -> Unit, onInvite: () -> Unit, onManageGroup: () -> Unit, onPhotoVisibilityChanged: (Boolean) -> Unit, onLeaveGroup: (() -> Unit)? = null, membershipBusy: Boolean = false, recordRevision: Long = 0, onGroupUnavailable: () -> Unit = {}, onCreateRecord: () -> Unit = {}, cacheScope: Long = 0) {
    val analytics = LocalMapmoryAnalytics.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember(groupId) { SnackbarHostState() }
    var list by cachedList::items
    var page by cachedList::page
    var more by cachedList::more
    var detail by navigation.detail
    var selectedPhoto by navigation.selectedPhoto
    var loading by remember(groupId) { mutableStateOf(false) }
    var refreshing by remember(groupId) { mutableStateOf(false) }
    var renameError by remember(groupId) { mutableStateOf<StringResource?>(null) }
    var error by remember(groupId) { mutableStateOf<StringResource?>(null) }
    var pick by navigation.pick
    var add by navigation.add
    var ownRecords by remember(groupId) { mutableStateOf<List<TripRecordSummary>?>(null) }
    var recordPage by remember(groupId) { mutableIntStateOf(0) }
    var recordMore by remember(groupId) { mutableStateOf(false) }
    val operations by shares.operations.collectAsState()
    val storageError by shares.storageError.collectAsState()
    var acknowledge by remember(groupId) { mutableStateOf<AlbumShareOperation?>(null) }
    val addedToAlbum = stringResource(Res.string.group_share_success)
    val retryLabel = stringResource(Res.string.group_retry)
    val alreadyAddedLabel = stringResource(Res.string.group_already_added)
    val pendingShareLabel = stringResource(Res.string.group_share_pending_record)
    val busy = loading || membershipBusy || operations.any { it.status == AlbumShareStatus.RUNNING }
    var loadedRecordRevision by cachedList::loadedRecordRevision
    var rename by navigation.rename
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(selectedPhoto != null) { onPhotoVisibilityChanged(selectedPhoto != null) }
    DisposableEffect(Unit) { onDispose { onPhotoVisibilityChanged(false) } }
    var name by remember(groupId) { mutableStateOf("") }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var detailUrlFetchedAt by remember(groupId) { mutableStateOf<TimeMark?>(null) }
    var detailUrlLifetime by remember(groupId) { mutableStateOf(Duration.INFINITE) }
    val failedPhotoUrls = remember(groupId) { mutableSetOf<String>() }

    suspend fun load(next: Int = 0) {
        if (loading || shares.isRunning) return
        loading = true; error = null
        try { albums.list(groupId, next).onSuccess {
            list = if (next == 0) it.items else list.orEmpty() + it.items
            page = it.page; more = it.hasNext
            if (next == 0) {
                cachedList.fetchedAt = TimeSource.Monotonic.markNow()
                loadedRecordRevision = recordRevision
            }
        }.onFailure {
            if (it.isMissingGroup()) onGroupUnavailable()
            else error = Res.string.group_album_load_error
        } } finally { loading = false }
    }
    suspend fun open(id: Long) {
        if (loading || shares.isRunning) return
        loading = true; error = null
        val revision = navigation.beginAlbumRequest()
        try { albums.detail(groupId, id).onSuccess {
            if (revision == navigation.revision) {
                detailUrlFetchedAt = TimeSource.Monotonic.markNow()
                detailUrlLifetime = it.shortestPhotoUrlLifetime()
                if (navigation.showAlbum(it)) analytics.emit("album_viewed", mapOf("execution_mode" to "live"))
            }
        }.onFailure {
            if (revision != navigation.revision) return@onFailure
            when {
                it.isMissingGroup() -> onGroupUnavailable()
                it is MapmoryApiException && it.statusCode == 404 && it.code == "ALBUM_NOT_FOUND" -> {
                    navigation.showList()
                    list = list?.filterNot { album -> album.id == id }
                    error = Res.string.group_album_unavailable
                }
                else -> error = Res.string.group_album_load_error
            }
        } } finally { loading = false }
    }
    suspend fun loadRecords(next: Int = 0) {
        if (loading || shares.isRunning) return
        loading = true; error = null
        try { records.getTripRecords(TripRecordQuery(page = next)).onSuccess {
            ownRecords = mergeAlbumRecordPage(if (next == 0) emptyList() else ownRecords.orEmpty(), it.records)
            recordPage = it.page; recordMore = it.page + 1 < it.totalPages
        }.onFailure { error = Res.string.group_records_load_error } } finally { loading = false }
    }
    val successful = operations.lastOrNull { it.groupId == groupId && it.status == AlbumShareStatus.SUCCESS }
    LaunchedEffect(successful) {
        if (successful != null) {
            pick = false
            load()
            successful.resultAlbumId?.let { open(it) }
            shares.acknowledge(successful)
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(addedToAlbum, duration = SnackbarDuration.Short)
            }
        }
    }
    LaunchedEffect(groupId, recordRevision, operations.any { it.status == AlbumShareStatus.RUNNING }, membershipBusy) {
        if (!shares.isRunning && !membershipBusy && (list == null || loadedRecordRevision != recordRevision ||
                cachedList.fetchedAt?.elapsedNow()?.let { it >= 60.seconds } != false)) {
            load()
            detail?.id?.let { open(it) }
        }
    }
    DisposableEffect(lifecycle, groupId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START && detail != null &&
                detailUrlFetchedAt?.elapsedNow()?.let { it >= detailUrlLifetime } == true) {
                scope.launch { detail?.id?.let { open(it) } }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    fun photoLoadFailed(url: String) {
        if (!failedPhotoUrls.add(groupPhotoCacheKey(url, cacheScope) ?: url)) return
        scope.launch { detail?.id?.let { open(it) } ?: load() }
    }

    suspend fun refreshContent() {
        if (busy) return
        failedPhotoUrls.clear()
        refreshing = true
        try {
            when {
                pick -> loadRecords()
                detail != null -> open(checkNotNull(detail).id)
                else -> load()
            }
        } finally { refreshing = false }
    }
    val errorMessage = error?.let { stringResource(it) }
    LaunchedEffect(errorMessage, list, ownRecords, pick) {
        val message = errorMessage ?: return@LaunchedEffect
        val hasContent = if (pick) ownRecords != null else list != null
        if (hasContent) {
            val result = snackbarHostState.showSnackbar(message, actionLabel = retryLabel, duration = SnackbarDuration.Short)
            error = null
            if (result == SnackbarResult.ActionPerformed) scope.launch { refreshContent() }
        }
    }
    val scrollStates = rememberSaveableStateHolder()
    GroupRefreshContainer(
        refreshing = refreshing, enabled = !busy && selectedPhoto == null && !add && !rename,
        onRefresh = { scope.launch { refreshContent() } }, modifier = Modifier.fillMaxSize(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            storageError?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            operations.filter { it.groupId == groupId && selectedPhoto == null }.forEach { operation ->
                when (operation.status) {
                    AlbumShareStatus.RUNNING -> Text(stringResource(Res.string.group_share_running))
                    AlbumShareStatus.SUCCESS -> Unit
                    AlbumShareStatus.FAILURE, AlbumShareStatus.UNKNOWN -> {
                        Text(if (operation.status == AlbumShareStatus.UNKNOWN) stringResource(Res.string.group_share_unknown) else stringResource(Res.string.group_share_failure))
                        TextButton(onClick = { navigation.showList(); scope.launch { load() } }, enabled = !busy) { Text(stringResource(Res.string.group_check_album_list)) }
                        if (operation.targetAlbumId != null || operation.status == AlbumShareStatus.FAILURE) {
                            TextButton(onClick = { shares.start(operation.groupId, operation.recordId, operation.targetAlbumId) }, enabled = !busy) { Text(stringResource(Res.string.group_share_retry)) }
                        }
                        TextButton(onClick = { acknowledge = operation }, enabled = !busy) { Text(stringResource(Res.string.group_share_finish)) }
                    }
                }
            }
            val actions: @Composable () -> Unit = {
                Box {
                    com.mapmory.shared.presentation.triprecord.screen.TripIconButton(
                        label = "•••", contentDescription = stringResource(Res.string.group_menu), onClick = { menu = true },
                    )
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(Res.string.group_rename)) }, enabled = !busy, onClick = {
                            menu = false; renameError = null
                            detail?.let { name = it.name; rename = true } ?: onManageGroup()
                        })
                        if (detail == null && onLeaveGroup != null) DropdownMenuItem(
                            text = { Text(stringResource(Res.string.group_leave), color = MaterialTheme.colorScheme.error) },
                            enabled = !busy,
                            onClick = { menu = false; onLeaveGroup() },
                        )
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                val album = detail?.let { value ->
                    GroupAlbum(value.id.toString(), value.name, value.region.name,
                        listOfNotNull(value.startDate, value.endDate).distinct().joinToString(" – "),
                        value.entries.flatMap { entry -> entry.photos.map { photo ->
                            GroupPhoto(
                                photo.id.toString(), entry.travelRecordId, entry.owner.memberId.toString(), entry.owner.nickname,
                                imageUri = photo.viewUrl, thumbnailUri = photo.thumbnailUrl,
                            )
                        } }, contributorNames = value.entries.distinctBy { it.owner.memberId }.map { it.owner.nickname })
                }
                com.mapmory.shared.presentation.components.MapmoryPhotoExpansion(selectedPhoto) { targetPhoto ->
                when {
                    pick -> AlbumRecordPicker(
                        records = ownRecords.orEmpty(), loading = loading, error = errorMessage.takeIf { ownRecords == null },
                        hasMore = recordMore, enabled = !busy && storageError == null,
                        status = { record ->
                            when {
                                detail?.myTravelRecordIds?.contains(record.id) == true -> alreadyAddedLabel
                                operations.any { it.groupId == groupId && it.recordId == record.id && it.targetAlbumId == detail?.id && it.status in listOf(AlbumShareStatus.RUNNING, AlbumShareStatus.UNKNOWN, AlbumShareStatus.SUCCESS) } -> pendingShareLabel
                                else -> null
                            }
                        },
                        onBack = { pick = false },
                        onSelect = { shares.start(groupId, it.id, detail?.id) },
                        onMore = { scope.launch { loadRecords(recordPage + 1) } },
                        onRetry = { scope.launch { loadRecords() } },
                    )
                    album != null && targetPhoto != null && album.photos.isNotEmpty() -> {
                        GroupPhotoScreen(album, album.photos.indexOfFirst { it.imageUri == targetPhoto }.coerceAtLeast(0),
                            onBack = { selectedPhoto = null },
                            onPageChanged = { _, index -> selectedPhoto = album.photos[index].imageUri },
                            onPhotoLoadFailed = ::photoLoadFailed, cacheScope = cacheScope)
                    }
                    album != null -> scrollStates.SaveableStateProvider("album:$groupId:${album.id}") { GroupAlbumScreen(album,
                        headerActions = actions,
                        onBack = { navigation.showList(); scope.launch { load() } },
                        onAddPhotos = { if (!busy) { snackbarHostState.currentSnackbarData?.dismiss(); add = true } },
                        onPhoto = { index -> selectedPhoto = album.photos[index].imageUri; analytics.emit("album_photo_viewed", mapOf("execution_mode" to "live")) },
                        onPhotoLoadFailed = ::photoLoadFailed, cacheScope = cacheScope) }
                    else -> scrollStates.SaveableStateProvider("group:$groupId") { GroupHomeScreen(
                        group = GroupSummary(groupId.toString(), groupName, memberCount, list.orEmpty().map { item ->
                            GroupAlbum(item.id.toString(), item.name, item.region.name,
                                listOfNotNull(item.startDate, item.endDate).distinct().joinToString(" – "),
                                item.coverPhoto?.let { listOf(GroupPhoto("cover-${item.id}", 0, "", "", it.viewUrl)) }.orEmpty(),
                                photoCount = item.photoCount, contributorNames = item.contributors.map { it.nickname })
                        }),
                        headerActions = actions,
                        albumsLoading = list == null && error == null,
                        albumsAvailable = list != null,
                        onBack = onBack, onInvite = onInvite,
                        onAdd = { if (!busy) { snackbarHostState.currentSnackbarData?.dismiss(); add = true } },
                        onAlbum = { scope.launch { open(it.toLong()) } },
                        onPhotoLoadFailed = ::photoLoadFailed, cacheScope = cacheScope,
                    ) }
                }
                }
            }
            if (!pick && detail == null && more) TextButton(onClick = { scope.launch { load(page + 1) } }, enabled = !busy) { Text(stringResource(Res.string.group_show_more)) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!pick && list == null) error?.let {
                Text(stringResource(it), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { scope.launch { load() } }, enabled = !busy) { Text(stringResource(Res.string.group_retry)) }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(16.dp),
        )
    }
    if (add) androidx.compose.ui.window.Dialog(
        onDismissRequest = { add = false },
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = true,
        ),
    ) {
        Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(12.dp)) {
                com.mapmory.shared.presentation.components.MapmoryCloseButton(
                    onClick = { add = false },
                    modifier = Modifier.align(androidx.compose.ui.Alignment.End),
                    label = stringResource(Res.string.group_close_add_album),
                )
                Column(
                    Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GroupButton(stringResource(Res.string.group_import), onClick = {
                        add = false
                        pick = true
                        scope.launch { loadRecords() }
                    }, modifier = Modifier.fillMaxWidth(), outlined = true, enabled = !busy)
                    GroupButton(stringResource(Res.string.group_create_new), onClick = {
                        add = false
                        onCreateRecord()
                    }, modifier = Modifier.fillMaxWidth(), outlined = true, enabled = !busy && storageError == null)
                }
            }
        }
    }
    acknowledge?.let { operation ->
        AlertDialog(onDismissRequest = { acknowledge = null }, title = { Text(stringResource(Res.string.group_share_finish_title)) },
            text = { Text(stringResource(Res.string.group_share_finish_help)) },
            confirmButton = { TextButton(onClick = { shares.acknowledge(operation); acknowledge = null }) { Text(stringResource(Res.string.group_share_confirm_finish)) } },
            dismissButton = { TextButton(onClick = { acknowledge = null }) { Text(stringResource(Res.string.group_back)) } })
    }
    if (rename) AlertDialog(onDismissRequest = { if (!busy) rename = false }, title = { Text(stringResource(Res.string.group_rename_album)) },
        text = { OutlinedTextField(name, { name = it; renameError = null }, enabled = !busy,
            isError = renameError != null, supportingText = { renameError?.let { Text(stringResource(it)) } }) },
        confirmButton = { TextButton(enabled = !busy && name.isNotBlank(), onClick = { scope.launch {
            val id = detail?.id ?: return@launch
            loading = true; renameError = null
            try { albums.update(groupId, id, name = name.trim()).onSuccess { detail = it; rename = false }.onFailure { renameError = Res.string.group_rename_error } } finally { loading = false }
        } }) { Text(stringResource(Res.string.group_save)) } }, dismissButton = { TextButton(onClick = { rename = false }, enabled = !busy) { Text(stringResource(Res.string.group_cancel)) } })
}

internal fun AlbumDetail.shortestPhotoUrlLifetime(): Duration = entries.flatMap { entry ->
    entry.photos.flatMap { photo -> listOfNotNull(photo.thumbnailUrlExpiresIn?.seconds, photo.viewUrlExpiresIn.seconds) }
}.minOrNull() ?: Duration.INFINITE
