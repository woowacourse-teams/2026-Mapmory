package com.mapmory.shared.presentation.group

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.style.TextOverflow
import com.mapmory.shared.presentation.triprecord.screen.JournalAlbumHero
import com.mapmory.shared.presentation.triprecord.screen.JournalAlbumPhotoRow
import com.mapmory.shared.presentation.triprecord.screen.TripIconButton
import com.mapmory.shared.presentation.triprecord.screen.photoGridPinch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.tooling.preview.Preview
import com.mapmory.shared.presentation.components.MapmoryAsyncImage
import com.mapmory.shared.presentation.components.MapmoryPhotoViewer
import com.mapmory.shared.presentation.components.PhotoListScrollBar
import com.mapmory.shared.presentation.triprecord.screen.TripRecordBackground
import com.mapmory.shared.presentation.triprecord.screen.TripRecordPalette

@Composable
internal fun GroupListScreen(
    state: GroupListUiState,
    onCreate: () -> Unit,
    onJoin: () -> Unit,
    onGroup: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onScrolled: () -> Unit = {},
    headerActions: (@Composable () -> Unit)? = null,
    onPhotoLoadFailed: (String) -> Unit = {},
    cacheScope: Long = 0,
) {
    val scrollState = rememberLazyListState()
    GroupScrollObserver(scrollState, { scrollState.isScrollInProgress }, onScrolled)
    Column(modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Column(Modifier.padding(top = 18.dp, bottom = 24.dp)) {
            Text("MY GROUPS", color = TripRecordPalette.current.primary, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
            Text(stringResource(Res.string.group_my_groups), color = TripRecordPalette.current.headingText, fontSize = 25.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GroupButton(stringResource(Res.string.group_new_group), onCreate, Modifier.weight(1f))
            GroupButton(stringResource(Res.string.group_join_by_code), onJoin, Modifier.weight(1f), outlined = true)
        }
        when (state) {
            GroupListUiState.Loading -> GroupListSkeleton()
            is GroupListUiState.Error -> GroupEmpty(
                stringResource(Res.string.group_groups_load_error), state.message, stringResource(Res.string.group_retry), onRetry)
            is GroupListUiState.Content -> if (state.groups.isEmpty()) {
                GroupEmpty(stringResource(Res.string.group_empty_groups), stringResource(Res.string.group_empty_groups_help))
            } else {
                LazyColumn(state = scrollState, contentPadding = PaddingValues(vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.groups, key = { it.id }) { group ->
                        GroupCard(onClick = { onGroup(group.id) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GroupImage(group.coverUri?.let { GroupPhoto("cover", 0, "", "", it) } ?: group.albums.firstOrNull()?.photos?.firstOrNull(),
                                    Modifier.size(88.dp), stringResource(Res.string.group_cover_photo, group.name), onPhotoLoadFailed, cacheScope)
                                Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(group.name, fontWeight = FontWeight.Bold, maxLines = 2)
                                    GroupMuted(stringResource(Res.string.group_member_album_counts, group.memberCount, group.albumCount))
                                }
                                Text("›", Modifier.padding(end = 16.dp), color = TripRecordPalette.current.muted)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun GroupHomeScreen(
    group: GroupSummary,
    onBack: () -> Unit,
    onInvite: () -> Unit,
    onAdd: () -> Unit,
    onAlbum: (String) -> Unit,
    modifier: Modifier = Modifier,
    onScrolled: () -> Unit = {},
    headerActions: (@Composable () -> Unit)? = null,
    albumsLoading: Boolean = false,
    albumsAvailable: Boolean = true,
    onPhotoLoadFailed: (String) -> Unit = {},
    cacheScope: Long = 0,
) {
    val scrollState = rememberLazyListState()
    GroupScrollObserver(scrollState, { scrollState.isScrollInProgress }, onScrolled)
    Column(modifier.fillMaxSize()) {
        GroupHeader(group.name, onBack, headerActions)
        LazyColumn(state = scrollState, modifier = Modifier.weight(1f), contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item { GroupMuted(stringResource(Res.string.group_member_count, group.memberCount)) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GroupButton(stringResource(Res.string.group_invite_members), onInvite, Modifier.weight(1f), outlined = true)
                    GroupButton(stringResource(Res.string.group_add_album), onAdd, Modifier.weight(1f))
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.group_shared_albums), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (albumsAvailable) GroupMuted(stringResource(Res.string.group_album_count, group.albumCount))
                }
            }
            if (albumsLoading) item {
                GroupAlbumSkeleton()
            }
            if (albumsAvailable && group.albums.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptySymbol()
                    Text(stringResource(Res.string.group_empty_shared_photos), fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 24.dp, bottom = 12.dp))
                    GroupMuted(stringResource(Res.string.group_empty_albums_help))
                }
            }
            items(group.albums, key = { it.id }) { album ->
                GroupCard(onClick = { onAlbum(album.id) }) {
                    Column {
                        GroupImage(album.photos.firstOrNull(), Modifier.fillMaxWidth().height(172.dp), stringResource(Res.string.group_cover_photo, album.name), onPhotoLoadFailed, cacheScope)
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(album.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            GroupMuted(stringResource(Res.string.group_album_date_and_photo_count, album.date, album.photoCount))
                            GroupMuted(stringResource(Res.string.group_contributors, album.contributors.joinToString(", ")))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun GroupAlbumScreen(
    album: GroupAlbum,
    onBack: () -> Unit,
    onAddPhotos: () -> Unit,
    onPhoto: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onScrolled: () -> Unit = {},
    headerActions: (@Composable () -> Unit)? = null,
    onPhotoLoadFailed: (String) -> Unit = {},
    cacheScope: Long = 0,
) {
    val scrollState = rememberLazyListState()
    var columns by rememberSaveable(album.id) { mutableStateOf(2) }
    var pinching by remember { mutableStateOf(false) }
    val rows = remember(album.photos, columns) { album.photos.chunked(columns) }
    GroupScrollObserver(scrollState, { scrollState.isScrollInProgress }, onScrolled)
    Column(modifier.fillMaxSize()) {
        GroupHeader("", onBack, headerActions)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val photoSize by animateDpAsState(
                ((maxWidth - 40.dp - 1.dp * (columns - 1)) / columns).coerceAtLeast(1.dp),
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow), label = "groupAlbumPhotoSize",
            )
            val heroHeight = (maxHeight * 0.34f).coerceIn(220.dp, 300.dp)
            LazyColumn(
                state = scrollState, userScrollEnabled = !pinching,
                modifier = Modifier.fillMaxSize().photoGridPinch(columns, { columns = it }, { pinching = it }),
                contentPadding = PaddingValues(bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                item(key = "cover") {
                    val cover = album.photos.firstOrNull()
                    if (cover != null) JournalAlbumHero(
                        title = album.name,
                        subtitle = "${album.place} · ${album.date.replace('-', '.')}",
                        height = heroHeight,
                        photo = {
                            MapmoryAsyncImage(imageBytes = null, imageUri = cover.gridImageUri,
                                contentDescription = stringResource(Res.string.group_cover_photo, album.name), modifier = Modifier.fillMaxSize(),
                                shape = RectangleShape, cacheKey = groupPhotoCacheKey(cover.gridImageUri, cacheScope), cacheOnDisk = false,
                                onLoadFailed = { cover.gridImageUri?.let(onPhotoLoadFailed) })
                        },
                    ) else Column(Modifier.padding(horizontal = 20.dp, vertical = 24.dp)) {
                        Text(album.name, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                        GroupMuted("${album.place} · ${album.date}")
                    }
                }
                item(key = "contributors") {
                    Column(Modifier.padding(horizontal = 20.dp).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(Res.string.group_shared_photos), color = TripRecordPalette.current.headingText,
                                fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text(stringResource(Res.string.group_photo_count_short, album.photoCount), color = TripRecordPalette.current.secondaryText, fontSize = 11.sp)
                        }
                        if (album.contributors.isNotEmpty()) Text(
                            stringResource(Res.string.group_contributors, album.contributors.joinToString(", ")),
                            color = TripRecordPalette.current.secondaryText, fontSize = 12.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (album.photos.isEmpty()) item(key = "empty") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 64.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(Res.string.group_empty_photos), fontWeight = FontWeight.Bold)
                        GroupMuted(stringResource(Res.string.group_empty_photos_help))
                    }
                }
                itemsIndexed(rows, key = { _, row -> "photos:${row.first().id}" }) { _, row ->
                    JournalAlbumPhotoRow(row, columns, { photoSize }, Modifier.animateItem().padding(horizontal = 20.dp)) { photo, cell ->
                        Box(cell.clickable { onPhoto(album.photos.indexOf(photo)) }) {
                            MapmoryAsyncImage(imageBytes = null, imageUri = photo.gridImageUri,
                                contentDescription = stringResource(Res.string.group_photo_uploaded_by, photo.uploaderName),
                                sharedImageKey = photo.id,
                                modifier = Modifier.fillMaxSize(), shape = RectangleShape,
                                sharedCornerRadius = 0.dp, cacheKey = groupPhotoCacheKey(photo.gridImageUri, cacheScope), cacheOnDisk = false,
                                onLoadFailed = { photo.gridImageUri?.let(onPhotoLoadFailed) })
                            GroupPhotoOwnerBadge(photo.uploaderName, columns < 5,
                                Modifier.align(Alignment.BottomStart))
                        }
                    }
                }
            }
            PhotoListScrollBar(listState = scrollState, contentKey = album.id to columns,
                testTag = "group-album-scrollbar",
                modifier = Modifier.align(Alignment.CenterEnd).padding(top = 8.dp, bottom = 8.dp))
            TripIconButton("+", stringResource(Res.string.group_add_photos_to_this_album), onAddPhotos,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = 33.dp),
                containerColor = TripRecordPalette.current.primary,
                contentColor = TripRecordPalette.current.onPrimary)
        }
    }
}

@Composable
private fun GroupPhotoOwnerBadge(name: String, visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible = visible, modifier = modifier,
        enter = fadeIn(tween(120)), exit = fadeOut(tween(120))) {
        Text(name, color = TripRecordPalette.current.contentOnMedia,
            fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.background(TripRecordPalette.current.mediaScrim)
                .padding(horizontal = 6.dp, vertical = 3.dp))
    }
}

@Composable
internal fun GroupPhotoScreen(
    album: GroupAlbum, initialPage: Int, onBack: () -> Unit,
    currentMemberId: String? = null, onDelete: (GroupPhoto) -> Unit = {},
    onPageChanged: (Int, Int) -> Unit = { _, _ -> },
    onPhotoLoadFailed: (String) -> Unit = {},
    cacheScope: Long = 0,
) {
    val pager = rememberPagerState(initialPage = initialPage.coerceIn(album.photos.indices)) { album.photos.size }
    var zoom by remember(album.id, pager.currentPage) { mutableStateOf(1f) }
    var pan by remember(album.id, pager.currentPage) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var multiTouch by remember { mutableStateOf(false) }
    val transform = rememberTransformableState { _, zoomChange, panChange, _ ->
        zoom = (zoom * zoomChange).coerceIn(1f, 4f)
        val maxX = viewport.width * (zoom - 1f) / 2f
        val maxY = viewport.height * (zoom - 1f) / 2f
        pan = if (zoom <= 1f) Offset.Zero else Offset((pan.x + panChange.x).coerceIn(-maxX, maxX), (pan.y + panChange.y).coerceIn(-maxY, maxY))
    }
    val latestPageChanged = rememberUpdatedState(onPageChanged)
    LaunchedEffect(pager) {
        var previous = pager.settledPage
        snapshotFlow { pager.settledPage }.distinctUntilChanged().drop(1).collect { page ->
            if (page != previous) latestPageChanged.value(previous, page)
            previous = page
        }
    }
    MapmoryPhotoViewer(title = "${pager.currentPage + 1} / ${album.photos.size}", onClose = onBack,
        canDragDown = { zoom <= 1f && !multiTouch && !pager.isScrollInProgress },
        closeContentDescription = stringResource(Res.string.group_close_photo), bottomContent = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
                val photo = album.photos[pager.currentPage]
                Text(stringResource(Res.string.group_photo_uploaded_by, photo.uploaderName), color = Color.White,
                    modifier = Modifier.padding(bottom = 4.dp))
                if (photo.uploaderId == currentMemberId) {
                    TextButton(onClick = { onDelete(photo) }) { Text(stringResource(Res.string.group_delete_photo), color = Color.White) }
                }
            }
        }) {
        HorizontalPager(state = pager, userScrollEnabled = zoom <= 1f && !multiTouch, modifier = Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.count { it.pressed } >= 2) multiTouch = true
                } while (event.changes.any { it.pressed })
                multiTouch = false
            }
        }) { page ->
            MapmoryAsyncImage(imageBytes = null, imageUri = album.photos[page].imageUri,
                contentDescription = stringResource(Res.string.group_photo_uploaded_by, album.photos[page].uploaderName), shape = RoundedCornerShape(0.dp),
                sharedImageKey = album.photos[page].id.takeIf { page == pager.currentPage },
                imageIdentity = album.photos[page].id, sharedCornerRadius = 0.dp,
                cacheKey = groupPhotoCacheKey(album.photos[page].imageUri, cacheScope), cacheOnDisk = false,
                onLoadFailed = { album.photos[page].imageUri?.let(onPhotoLoadFailed) },
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().clipToBounds().onSizeChanged { viewport = it }
                    .transformable(state = transform, canPan = { zoom > 1f }, lockRotationOnZoomPan = true)
                    .pointerInput(album.photos[page].id) { detectTapGestures(onDoubleTap = { if (zoom > 1f) { zoom = 1f; pan = Offset.Zero } else zoom = 2f }) }
                    .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y })
        }
    }
}

@Composable
internal fun GroupHeader(title: String, onBack: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    com.mapmory.shared.presentation.triprecord.screen.TripRecordTopBar(
        title = title,
        onBackClick = onBack,
        trailing = trailing,
    )
}

@Composable
internal fun GroupButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    outlined: Boolean = false, enabled: Boolean = true, tall: Boolean = false,
) {
    val shape = RoundedCornerShape(14.dp)
    val palette = TripRecordPalette.current
    if (outlined) OutlinedButton(onClick, modifier.heightIn(min = if (tall) 56.dp else 48.dp),
        enabled = enabled, shape = shape, border = BorderStroke(1.dp, TripRecordPalette.current.border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = palette.surface, contentColor = palette.primary,
            disabledContentColor = palette.muted,
        )) {
        Text(text, fontSize = 16.sp, textAlign = TextAlign.Center)
    } else Button(onClick, modifier.heightIn(min = if (tall) 56.dp else 48.dp), enabled = enabled, shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.primary, contentColor = palette.onPrimary,
            disabledContainerColor = palette.softSurface, disabledContentColor = palette.muted,
        )) {
        Text(text, fontSize = 16.sp, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun GroupCard(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val colors = TripRecordPalette.current
    if (onClick == null) {
        Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
            color = colors.surface, border = BorderStroke(1.dp, colors.border), content = content)
    } else {
        Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
            color = colors.surface, border = BorderStroke(1.dp, colors.border), content = content)
    }
}

@Composable
private fun GroupImage(photo: GroupPhoto?, modifier: Modifier, description: String,
                       onPhotoLoadFailed: (String) -> Unit = {}, cacheScope: Long = 0) {
    MapmoryAsyncImage(imageBytes = null, imageUri = photo?.imageUri, contentDescription = description,
        modifier = modifier, shape = RoundedCornerShape(0.dp), cacheKey = groupPhotoCacheKey(photo?.imageUri, cacheScope), cacheOnDisk = false,
        onLoadFailed = { photo?.imageUri?.let(onPhotoLoadFailed) })
}

internal fun groupPhotoCacheKey(url: String?, cacheScope: Long = 0): String? =
    url?.substringBefore('?')?.let { "group-photo:$cacheScope:$it" }

@Composable
internal fun GroupMuted(text: String) {
    Text(text, color = TripRecordPalette.current.muted, fontSize = 14.sp, lineHeight = 22.sp)
}

@Composable
private fun EmptySymbol() {
    Surface(shape = RoundedCornerShape(20.dp), color = TripRecordPalette.current.surface,
        border = BorderStroke(1.dp, TripRecordPalette.current.border)) {
        val color = TripRecordPalette.current.primary
        Canvas(Modifier.padding(24.dp).size(48.dp)) {
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())
            drawRect(color = color, style = stroke)
            val mountains = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, size.height * 0.8f)
                lineTo(size.width * 0.3f, size.height * 0.42f)
                lineTo(size.width * 0.55f, size.height * 0.68f)
                lineTo(size.width * 0.76f, size.height * 0.5f)
                lineTo(size.width, size.height * 0.82f)
            }
            drawPath(mountains, color, style = stroke)
        }
    }
}

@Composable
private fun GroupEmpty(title: String, message: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        EmptySymbol()
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 24.dp, bottom = 12.dp))
        Text(message, color = TripRecordPalette.current.muted, fontSize = 14.sp,
            lineHeight = 22.sp, textAlign = TextAlign.Center)
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Preview
@Composable
private fun GroupListPreview() = TripRecordBackground {
    GroupListScreen(GroupListUiState.Content(listOf(localizedPreviewGroup(previewGroup))), {}, {}, {}, {})
}

@Preview
@Composable
private fun GroupEmptyPreview() = TripRecordBackground {
    GroupListScreen(GroupListUiState.Content(), {}, {}, {}, {})
}

@Preview
@Composable
private fun GroupHomePreview() = TripRecordBackground { GroupHomeScreen(localizedPreviewGroup(previewGroup), {}, {}, {}, {}) }

@Preview
@Composable
private fun GroupEmptyHomePreview() = TripRecordBackground {
    GroupHomeScreen(localizedPreviewGroup(previewGroup).copy(albums = emptyList()), {}, {}, {}, {})
}

@Preview
@Composable
private fun GroupAlbumPreview() = TripRecordBackground { GroupAlbumScreen(localizedPreviewGroup(previewGroup).albums.first(), {}, {}, {}) }

/** One semantic scroll event after settling, never per frame or during state restoration. */
@Composable
internal fun GroupScrollObserver(key: Any, isScrolling: () -> Boolean, onScrolled: () -> Unit) {
    val latest = rememberUpdatedState(onScrolled)
    LaunchedEffect(key) {
        var wasScrolling = false
        snapshotFlow(isScrolling).collect { scrolling ->
            if (wasScrolling && !scrolling) latest.value()
            wasScrolling = scrolling
        }
    }
}
