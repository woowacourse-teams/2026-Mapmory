package com.mapmory.shared.presentation.group

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapmory.shared.analytics.LocalMapmoryAnalytics
import com.mapmory.shared.navigation.LocalNavigationGestureMotion
import com.mapmory.shared.navigation.MapmoryBackHandlerRegistry
import com.mapmory.shared.navigation.PlatformBackHandler
import com.mapmory.shared.presentation.triprecord.screen.TripBottomBar
import com.mapmory.shared.presentation.triprecord.screen.TripBottomTab
import com.mapmory.shared.presentation.triprecord.screen.TripRecordBackground
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** UI integration only. No synthetic group memberships or invite tokens are persisted. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupRoute(
    onMapClick: () -> Unit,
    onRecordClick: () -> Unit,
    onProfileClick: () -> Unit,
    onSettingsClick: () -> Unit,
    previewEnabled: Boolean,
    backHandlerRegistry: MapmoryBackHandlerRegistry,
    backHandlerOwnerId: String,
    modifier: Modifier = Modifier,
) {
    val analytics = LocalMapmoryAnalytics.current
    val telemetry = remember(analytics) { GroupAnalytics(analytics) }
    val state = rememberSaveable(saver = GroupPreviewState.saver(analytics)) { GroupPreviewState() }
    val serverPending = stringResource(Res.string.group_feature_pending_help)
    val gestureMotion = LocalNavigationGestureMotion.current
    fun <T> act(action: GroupAction, block: () -> T): T = telemetry.action(action, state::analyticsContext, block)
    with(state) {
        LaunchedEffect(telemetry, preview, groupId, albumId, photoSession, sheet, pendingDeleteId, saveStage, gestureMotion.isActive) {
            if (!gestureMotion.isActive) telemetry.viewed(analyticsContext(), viewKey())
        }
        val sampleGroup = localizedPreviewGroup(visiblePreviewGroup)
        val group = if (preview && groupId != null) {
            sampleGroup.copy(name = createdName ?: sampleGroup.name,
                albums = if (emptyPreview) emptyList() else sampleGroup.albums)
        } else null
        val album = group?.albums?.firstOrNull { it.id == albumId }
        val screenStates = rememberSaveableStateHolder()
        val back = rememberUpdatedState<() -> Boolean> { act(GroupAction.SYSTEM_BACK) { state.back() } }
        val gestureBack = rememberUpdatedState<() -> Boolean> {
            act(if (backHandlerRegistry.isRestoringGesture) GroupAction.EDGE_FORWARD_CANCELLED else GroupAction.EDGE_BACK) { state.gestureBack() }
        }
        val gestureForward = rememberUpdatedState<() -> Boolean> {
            act(if (backHandlerRegistry.isRestoringGesture) GroupAction.EDGE_BACK_CANCELLED else GroupAction.EDGE_FORWARD) { state.gestureForward() }
        }
        DisposableEffect(backHandlerRegistry, backHandlerOwnerId) {
            val registration = backHandlerRegistry.register(backHandlerOwnerId,
                gestureBack = { gestureBack.value() }, gestureForward = { gestureForward.value() },
            ) { clearForward(); back.value() }
            onDispose { backHandlerRegistry.unregister(registration) }
        }
        PlatformBackHandler(enabled = sheet != null || groupId != null) { clearForward(); back.value() }
        fun previewAction(action: () -> Unit) {
            if (preview) action() else { error = serverPending; telemetry.blocked(analyticsContext()) }
        }

        TripRecordBackground(modifier = modifier) {
            if (album != null && photoIndex != null && album.photos.isNotEmpty()) {
                screenStates.SaveableStateProvider("photo/${group.id}/${album.id}/$photoSession") {
                    GroupPhotoScreen(album, photoIndex!!,
                        onBack = { act(GroupAction.PHOTO_CLOSED) { clearForward(); photoIndex = null } },
                        currentMemberId = "member-1",
                        onDelete = { act(GroupAction.PHOTO_DELETE_OPENED) { pendingDeleteId = it.id } },
                        onPageChanged = { _, _ -> act(GroupAction.PHOTO_PAGE_CHANGED) {} },
                    )
                }
            } else Column(Modifier.fillMaxSize()) {
                if (previewEnabled) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = {
                            act(GroupAction.PREVIEW_TOGGLED) {
                                clearForward(); preview = !preview; groupId = null; albumId = null; photoIndex = null
                            }
                        }) { Text(if (preview) stringResource(Res.string.group_preview_stop) else stringResource(Res.string.group_preview_start)) }
                        if (preview) TextButton(onClick = {
                            act(GroupAction.EMPTY_PREVIEW_TOGGLED) { clearForward(); emptyPreview = !emptyPreview; albumId = null }
                        }) { Text(if (emptyPreview) stringResource(Res.string.group_preview_with_albums) else stringResource(Res.string.group_preview_empty_albums)) }
                    }
                }
                if (!preview) Text(stringResource(Res.string.group_feature_in_preparation), Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelMedium)
                if (preview) Text(stringResource(Res.string.group_preview_sample_data), Modifier.padding(horizontal = 24.dp),
                    style = MaterialTheme.typography.labelSmall)
                Box(Modifier.weight(1f)) {
                    screenStates.SaveableStateProvider("screen/${groupId.orEmpty()}/${albumId.orEmpty()}") {
                        when {
                            album != null -> GroupAlbumScreen(
                                album = album,
                                onBack = { act(GroupAction.HEADER_BACK) { clearForward(); albumId = null } },
                                onScrolled = { act(GroupAction.ALBUM_SCROLLED) {} },
                                onAddPhotos = { act(GroupAction.PHOTOS_ADD_OPENED) { openSheet(GroupSheet.PHOTOS) } },
                                onPhoto = { act(GroupAction.PHOTO_OPENED) { clearForward(); photoSession++; photoIndex = it } },
                            )
                            group != null -> GroupHomeScreen(
                                group = group,
                                onBack = { act(GroupAction.HEADER_BACK) { clearForward(); groupId = null } },
                                onScrolled = { act(GroupAction.HOME_SCROLLED) {} },
                                onInvite = { act(GroupAction.INVITE_OPENED) { openSheet(GroupSheet.INVITE) } },
                                onAdd = { act(GroupAction.ALBUM_ADD_OPENED) { openSheet(GroupSheet.ADD) } },
                                onAlbum = { act(GroupAction.ALBUM_OPENED) { clearForward(); albumId = it } },
                            )
                            else -> GroupListScreen(
                                state = GroupListUiState.Content(
                                    if (preview) listOf(sampleGroup.copy(
                                        name = createdName ?: sampleGroup.name,
                                        albums = if (emptyPreview) emptyList() else sampleGroup.albums,
                                    )) else emptyList(),
                                ),
                                onCreate = { act(GroupAction.CREATE_OPENED) { openSheet(GroupSheet.CREATE) } },
                                onJoin = { act(GroupAction.JOIN_OPENED) { openSheet(GroupSheet.JOIN) } },
                                onGroup = { act(GroupAction.GROUP_OPENED) { clearForward(); groupId = it } },
                                onScrolled = { act(GroupAction.LIST_SCROLLED) {} },
                                onRetry = { act(GroupAction.LIST_RETRIED) {} },
                            )
                        }
                    }
                }
                TripBottomBar(selected = TripBottomTab.GROUP,
                    onMapClick = { telemetry.guard("group_tab_navigation", analyticsContext()) { onMapClick() } },
                    onRecordClick = { telemetry.guard("group_tab_navigation", analyticsContext()) { onRecordClick() } },
                    onProfileClick = { telemetry.guard("group_tab_navigation", analyticsContext()) { onProfileClick() } },
                    onSettingsClick = { telemetry.guard("group_tab_navigation", analyticsContext()) { onSettingsClick() } },
                    onGroupClick = { clearForward(); groupId = null; albumId = null; photoIndex = null })
            }
            val pendingPhoto = visiblePreviewGroup.albums.flatMap { it.photos }
                .firstOrNull { it.id == pendingDeleteId && it.uploaderId == "member-1" }
            if (pendingPhoto != null) {
                val lastPhoto = telemetry.guard("group_delete_prepare", analyticsContext()) {
                    removalResult(pendingPhoto) is com.mapmory.shared.domain.model.RecordPhotoRemoval.RecordDeleted
                }
                AlertDialog(
                    onDismissRequest = { act(GroupAction.PHOTO_DELETE_DISMISSED) { pendingDeleteId = null } },
                    title = { Text(if (lastPhoto) stringResource(Res.string.group_preview_delete_last_photo_title) else stringResource(Res.string.group_preview_delete_photo_title)) },
                    text = { Text(if (lastPhoto)
                        stringResource(Res.string.group_preview_delete_last_photo_warning)
                        else stringResource(Res.string.group_preview_delete_photo_warning)) },
                    confirmButton = { TextButton(onClick = {
                        act(GroupAction.PHOTO_DELETE_CONFIRMED) { deletePendingPhoto() }
                    }) { Text(stringResource(Res.string.group_delete)) } },
                    dismissButton = { TextButton(onClick = { act(GroupAction.PHOTO_DELETE_CANCELLED) { pendingDeleteId = null } }) { Text(stringResource(Res.string.group_cancel)) } },
                )
            }
            val editedFields = remember(sheet) { mutableSetOf<GroupAction>() }
            fun editField(action: GroupAction, update: () -> Unit) {
                telemetry.guard("group_input_change", analyticsContext(), action) {
                    if (editedFields.add(action)) act(action) {}
                    update()
                }
            }
            if (sheet != null) ModalBottomSheet(onDismissRequest = { act(GroupAction.SHEET_DISMISSED) { clearForward(); dismissSheet(); error = null } }) {
                val scrollState = rememberScrollState()
                GroupScrollObserver(scrollState, { scrollState.isScrollInProgress }) { act(GroupAction.SHEET_SCROLLED) {} }
                Column(Modifier.fillMaxWidth().imePadding().verticalScroll(scrollState).padding(horizontal = 24.dp).padding(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    Text(when (sheet) {
                        GroupSheet.CREATE -> stringResource(Res.string.group_create_title)
                        GroupSheet.JOIN -> stringResource(Res.string.group_join_by_code)
                        GroupSheet.INVITE -> stringResource(Res.string.group_invite_members)
                        GroupSheet.PHOTOS -> stringResource(Res.string.group_preview_add_photos)
                        GroupSheet.JOIN_PREVIEW -> stringResource(Res.string.group_preview_invited_group)
                        GroupSheet.JOINED -> stringResource(Res.string.group_preview_joined)
                        GroupSheet.INVITE_READY -> stringResource(Res.string.group_invitation_code)
                        GroupSheet.EXPIRED -> stringResource(Res.string.group_preview_expired_title)
                        GroupSheet.FULL -> stringResource(Res.string.group_preview_group_full)
                        GroupSheet.PLACE -> stringResource(Res.string.group_preview_album_place)
                        GroupSheet.RECORDS -> stringResource(Res.string.group_preview_share_my_record)
                        GroupSheet.PICK -> stringResource(Res.string.group_preview_select_photos)
                        GroupSheet.SAVING -> stringResource(Res.string.group_preview_saving)
                        GroupSheet.FAILED -> stringResource(Res.string.group_preview_save_failed)
                        GroupSheet.UNKNOWN -> stringResource(Res.string.group_preview_checking_save)
                        GroupSheet.DONE -> stringResource(Res.string.group_preview_saved)
                        else -> stringResource(Res.string.group_add_album)
                    }, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    when (sheet) {
                        GroupSheet.CREATE -> {
                            GroupMuted(stringResource(Res.string.group_preview_group_name_hint))
                            OutlinedTextField(value = name, onValueChange = { value -> editField(GroupAction.NAME_EDITED) { name = value; error = null } },
                                label = { Text(stringResource(Res.string.group_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                                isError = error != null)
                            GroupButton(stringResource(Res.string.group_create), { act(GroupAction.CREATE_SUBMITTED) { previewAction {
                                createdName = name.trim(); emptyPreview = true; groupId = previewGroup.id; dismissSheet()
                            } } }, Modifier.fillMaxWidth(),
                                enabled = name.isNotBlank(), tall = true)
                        }
                        GroupSheet.JOIN -> {
                            GroupMuted(stringResource(Res.string.group_preview_enter_code))
                            OutlinedTextField(value = code, onValueChange = { value ->
                                editField(GroupAction.CODE_EDITED) {
                                    code = value.filter(Char::isDigit).take(6); error = null
                                }
                            }, label = { Text(stringResource(Res.string.group_invitation_code)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                                isError = error != null)
                            GroupButton(stringResource(Res.string.group_invitation_check), { act(GroupAction.INVITATION_CHECKED) { previewAction { openSheet(GroupSheet.JOIN_PREVIEW) } } }, Modifier.fillMaxWidth(),
                                enabled = code.length == 6, tall = true)
                        }
                        GroupSheet.INVITE -> {
                            GroupCard {
                                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(group?.name.orEmpty(), fontWeight = FontWeight.Bold)
                                    GroupMuted(stringResource(Res.string.group_member_limit, group?.memberCount ?: 0))
                                }
                            }
                            GroupMuted(stringResource(Res.string.group_preview_invite_help))
                            GroupButton(stringResource(Res.string.group_preview_create_invitation), { act(GroupAction.INVITE_GENERATED) { previewAction { openSheet(GroupSheet.INVITE_READY) } } }, Modifier.fillMaxWidth(), tall = true)
                        }
                        GroupSheet.JOIN_PREVIEW -> {
                            Text(sampleGroup.name, fontWeight = FontWeight.Bold)
                            GroupMuted(stringResource(Res.string.group_preview_member_hint))
                            GroupButton(stringResource(Res.string.group_join), { act(GroupAction.JOIN_CONFIRMED) { groupId = previewGroup.id; emptyPreview = true; openSheet(GroupSheet.JOINED) } }, Modifier.fillMaxWidth())
                            TextButton(onClick = { act(GroupAction.EXPIRED_SIMULATED) { openSheet(GroupSheet.EXPIRED) } }) { Text(stringResource(Res.string.group_preview_show_expired)) }
                            TextButton(onClick = { act(GroupAction.FULL_SIMULATED) { openSheet(GroupSheet.FULL) } }) { Text(stringResource(Res.string.group_preview_show_full)) }
                        }
                        GroupSheet.JOINED -> {
                            GroupMuted(stringResource(Res.string.group_preview_joined_help))
                            GroupButton(stringResource(Res.string.group_preview_open_group), { act(GroupAction.JOINED_GROUP_OPENED) { dismissSheet() } }, Modifier.fillMaxWidth())
                        }
                        GroupSheet.INVITE_READY -> {
                            Text("284917", fontSize = 32.sp, fontWeight = FontWeight.Bold)
                            GroupMuted(stringResource(Res.string.group_preview_invitation_code_hint))
                            TextButton(onClick = { act(GroupAction.EXPIRED_SIMULATED) { openSheet(GroupSheet.EXPIRED) } }) { Text(stringResource(Res.string.group_preview_show_expired)) }
                        }
                        GroupSheet.EXPIRED, GroupSheet.FULL -> {
                            GroupMuted(if (sheet == GroupSheet.EXPIRED) stringResource(Res.string.group_preview_invitation_expired_help) else stringResource(Res.string.group_preview_capacity_hint))
                            GroupButton(stringResource(Res.string.group_back), { act(GroupAction.INVITATION_RETURNED) { openSheet(GroupSheet.JOIN) } }, Modifier.fillMaxWidth())
                        }
                        GroupSheet.PLACE -> {
                            GroupMuted(stringResource(Res.string.group_preview_location_help))
                            GroupCard(onClick = { act(GroupAction.PLACE_SELECTED) { selectedPhotos = emptyList(); openSheet(GroupSheet.PICK) } }) {
                                Text(stringResource(Res.string.group_preview_jeju_beach), Modifier.padding(20.dp))
                            }
                        }
                        GroupSheet.RECORDS -> {
                            GroupMuted(stringResource(Res.string.group_preview_share_help))
                            ownRecords.forEach { record ->
                                GroupCard(onClick = { act(GroupAction.RECORD_SELECTED) { shareRecord(record.recordId) } }) {
                                    Text(stringResource(Res.string.group_preview_my_record, record.recordId), Modifier.padding(20.dp))
                                }
                            }
                        }
                        GroupSheet.PICK -> {
                            GroupMuted(stringResource(Res.string.group_preview_selected_photo_count, selectedPhotos.size))
                            previewGroup.albums.first().photos.forEach { photo ->
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Checkbox(checked = photo.id in selectedPhotos, onCheckedChange = { checked ->
                                        act(if (checked) GroupAction.PHOTO_SELECTED else GroupAction.PHOTO_DESELECTED) {
                                            selectedPhotos = if (checked) selectedPhotos + photo.id else selectedPhotos - photo.id
                                        }
                                    })
                                    Text(stringResource(Res.string.group_preview_sample_photo, photo.id))
                                }
                            }
                            GroupButton(stringResource(Res.string.group_preview_add_count, selectedPhotos.size), { act(GroupAction.PHOTO_SAVE_SUBMITTED) { startUpload() } },
                                Modifier.fillMaxWidth(), enabled = selectedPhotos.isNotEmpty())
                        }
                        GroupSheet.SAVING -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(when (saveStage) { GroupSaveStage.UPLOAD -> stringResource(Res.string.group_preview_uploading); GroupSaveStage.RECORD -> stringResource(Res.string.group_preview_record_saving); else -> stringResource(Res.string.group_preview_linking_album) })
                            GroupMuted(stringResource(Res.string.group_preview_advance_help))
                            GroupButton(stringResource(Res.string.group_preview_next), {
                                act(GroupAction.SAVE_ADVANCED) { advanceSave() }
                            }, Modifier.fillMaxWidth())
                            TextButton(onClick = { act(GroupAction.FAILURE_SIMULATED) { openSheet(GroupSheet.FAILED) } }) { Text(stringResource(Res.string.group_preview_show_failure)) }
                            TextButton(onClick = { act(GroupAction.UNKNOWN_SIMULATED) { openSheet(GroupSheet.UNKNOWN) } }) { Text(stringResource(Res.string.group_preview_show_disconnect)) }
                        }
                        GroupSheet.FAILED, GroupSheet.UNKNOWN -> {
                            GroupMuted(if (sheet == GroupSheet.FAILED) when (saveStage) {
                                GroupSaveStage.UPLOAD -> stringResource(Res.string.group_preview_upload_error)
                                GroupSaveStage.RECORD -> stringResource(Res.string.group_preview_record_error)
                                else -> stringResource(Res.string.group_preview_link_error)
                            } else stringResource(Res.string.group_preview_disconnected_help))
                            GroupButton(if (sheet == GroupSheet.FAILED && saveStage == GroupSaveStage.UPLOAD) stringResource(Res.string.group_preview_retry_failed_photos) else if (sheet == GroupSheet.FAILED) stringResource(Res.string.group_retry) else stringResource(Res.string.group_preview_check_result), {
                                act(if (sheet == GroupSheet.FAILED) GroupAction.SAVE_RETRIED else GroupAction.RESULT_CHECKED) {
                                    if (sheet == GroupSheet.FAILED) retrySave() else showPreviewResult()
                                }
                            }, Modifier.fillMaxWidth())
                            if (sheet == GroupSheet.FAILED) TextButton(onClick = { act(GroupAction.SAVE_DISCARDED) { cancelSave() } }) { Text(stringResource(Res.string.group_preview_clear_selection)) }
                        }
                        GroupSheet.DONE -> {
                            GroupMuted(stringResource(Res.string.group_preview_completed_help))
                            GroupButton(stringResource(Res.string.group_preview_view_album), { act(GroupAction.SAVED_ALBUM_OPENED) { showSavedAlbum() } }, Modifier.fillMaxWidth())
                        }
                        GroupSheet.PHOTOS -> {
                            GroupMuted(stringResource(Res.string.group_preview_photo_add_help))
                            GroupButton(stringResource(Res.string.group_preview_select_photos), { act(GroupAction.PHOTO_PICKER_OPENED) { previewAction { selectedPhotos = emptyList(); openSheet(GroupSheet.PICK) } } }, Modifier.fillMaxWidth(), tall = true)
                        }
                        GroupSheet.ADD -> {
                            GroupMuted(stringResource(Res.string.group_preview_create_album_help))
                            GroupButton(stringResource(Res.string.group_preview_create_album), { act(GroupAction.NEW_ALBUM_SELECTED) { previewAction { openSheet(GroupSheet.PLACE) } } }, Modifier.fillMaxWidth(), tall = true)
                            GroupButton(stringResource(Res.string.group_preview_share_my_record), { act(GroupAction.RECORD_PICKER_OPENED) { previewAction { openSheet(GroupSheet.RECORDS) } } }, Modifier.fillMaxWidth(), outlined = true)
                        }
                        null -> Unit
                    }
                    if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
