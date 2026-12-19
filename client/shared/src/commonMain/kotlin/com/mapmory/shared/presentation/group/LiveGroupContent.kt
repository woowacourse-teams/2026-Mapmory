package com.mapmory.shared.presentation.group

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mapmory.shared.analytics.LocalMapmoryAnalytics
import com.mapmory.shared.domain.repository.GroupRepository
import com.mapmory.shared.navigation.MapmoryBackHandlerRegistry
import com.mapmory.shared.navigation.PlatformBackHandler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveGroupContent(
    repository: GroupRepository,
    albumRepository: com.mapmory.shared.domain.repository.AlbumRepository?,
    shareCoordinator: AlbumShareCoordinator?,
    tripRecordRepository: com.mapmory.shared.domain.repository.TripRecordRepository,
    backHandlerRegistry: MapmoryBackHandlerRegistry,
    backHandlerOwnerId: String,
    refresh: Int,
    cacheScope: Long,
    onBusyChanged: (Boolean) -> Unit,
    onPhotoVisibilityChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    leaveCoordinator: GroupLeaveCoordinator? = null,
    recordRevision: Long = 0,
    initialGroupId: Long? = null,
    initialAlbumId: Long? = null,
    onCreateRecord: (Long, Long?) -> Unit = { _, _ -> },
) {
    val analytics = LocalMapmoryAnalytics.current
    val issuedInvitations = rememberSaveable(
        repository,
        saver = androidx.compose.runtime.saveable.listSaver<
            MutableMap<Long, com.mapmory.shared.domain.group.IssuedGroupInvitation>, String>(
            save = { entries ->
                entries.flatMap { (id, invite) ->
                    listOf(id.toString(), invite.token, invite.code, invite.expiresAt.toString(), invite.inviteUrl.orEmpty())
                }
            },
            restore = { values ->
                values.chunked(5).associate { fields ->
                    fields[0].toLong() to com.mapmory.shared.domain.group.IssuedGroupInvitation(
                        fields[1], fields[2], kotlinx.datetime.LocalDateTime.parse(fields[3]),
                        fields[4].takeIf { it.isNotEmpty() },
                    )
                }.toMutableMap()
            },
        ),
    ) { mutableMapOf<Long, com.mapmory.shared.domain.group.IssuedGroupInvitation>() }
    val retainedNavigation = androidx.lifecycle.viewmodel.compose.viewModel(key = "group:$cacheScope") {
        RetainedGroupNavigationState(
            LiveGroupState(repository, analytics, issuedInvitations) { leaveCoordinator?.membershipConfirmed(it) },
        )
    }
    val state = retainedNavigation.group
    LaunchedEffect(state, state.sheet, state.group?.id) {
        if (state.sheet == LiveGroupSheet.INVITE) state.validateIssuedInvitation()
    }
    val scope = rememberCoroutineScope()
    val failedCoverUrls = remember { mutableSetOf<String>() }
    val clipboard = LocalClipboardManager.current
    val shareInvitation = rememberInvitationShare()
    val invitationInbox = LocalGroupInvitationInbox.current
    val pendingInvitationUrl = invitationInbox?.pendingUrl
    var openedInvitationUrl by remember(state) { mutableStateOf<String?>(null) }
    val linkToken = state.invitationToken
    var name by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    val snackbar = remember { SnackbarHostState() }
    var noticeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun clearNotice() {
        noticeJob?.cancel()
        snackbar.currentSnackbarData?.dismiss()
    }
    fun showNotice(message: String) {
        clearNotice()
        noticeJob = scope.launch { snackbar.showSnackbar(message) }
    }
    var refreshing by remember { mutableStateOf(false) }
    val leaveResult = leaveCoordinator?.state?.collectAsState()?.value
    val leaving = leaveResult?.status == GroupLeaveStatus.RUNNING
    var returnTargetRestored by remember(state) { mutableStateOf(false) }
    LaunchedEffect(state, refresh, recordRevision, initialGroupId) {
        state.loadIfNeeded(recordRevision, force = refresh != retainedNavigation.lastRefresh)
        retainedNavigation.lastRefresh = refresh
        if (!returnTargetRestored && initialGroupId != null) {
            state.openGroup(initialGroupId)
            returnTargetRestored = true
        }
    }
    LaunchedEffect(state, pendingInvitationUrl) {
        val url = pendingInvitationUrl ?: return@LaunchedEffect
        val token = groupInvitationToken(url) ?: return@LaunchedEffect
        snapshotFlow { state.busy }.first { !it }
        openedInvitationUrl = url
        state.openInvitation(token)
    }
    LaunchedEffect(state.sheet, state.busy) {
        if (!state.busy && state.sheet != LiveGroupSheet.JOIN) {
            openedInvitationUrl?.let { invitationInbox?.dismiss(it) }
            openedInvitationUrl = null
        }
    }
    val leftNotice = stringResource(Res.string.group_left)
    LaunchedEffect(leaveResult) {
        if (leaveResult?.status == GroupLeaveStatus.LEFT) {
            retainedNavigation.removeGroup(leaveResult.groupId)
            if (leaveCoordinator.takeDepartureNotice() != null) {
                showNotice(leftNotice)
            }
        }
    }
    LaunchedEffect(state.busy) { onBusyChanged(state.busy) }
    DisposableEffect(Unit) { onDispose { onBusyChanged(false) } }
    val albumNavigation = retainedNavigation.album(state.group?.id)
    var albumReturnRestored by remember(state) { mutableStateOf(false) }
    LaunchedEffect(state.group?.id, initialAlbumId) {
        if (!albumReturnRestored && state.group?.id == initialGroupId && initialAlbumId != null) {
            albumReturnRestored = true
            val revision = albumNavigation.beginAlbumRequest()
            albumRepository?.detail(checkNotNull(initialGroupId), initialAlbumId)?.onSuccess {
                if (albumNavigation.revision == revision) albumNavigation.showAlbum(it)
            }
        }
    }
    val back = rememberUpdatedState {
        albumNavigation.clearForward()
        state.clearForward()
        if (leaving && state.sheet == LiveGroupSheet.LEAVE) true
        else if (state.sheet != null || state.busy) state.back()
        else albumNavigation.back() || state.back()
    }
    var lastGestureWasAlbum by remember(state) { mutableStateOf(false) }
    val gestureBack = rememberUpdatedState {
        if (leaving && state.sheet == LiveGroupSheet.LEAVE) true
        else if (backHandlerRegistry.isRestoringGesture) {
            if (lastGestureWasAlbum) albumNavigation.gestureBack() else state.gestureBack()
        } else if (state.sheet != null || state.busy) {
            lastGestureWasAlbum = false
            state.gestureBack()
        } else {
            lastGestureWasAlbum = albumNavigation.gestureBack()
            lastGestureWasAlbum || state.gestureBack()
        }
    }
    val gestureForward = rememberUpdatedState {
        if (leaving && state.sheet == LiveGroupSheet.LEAVE) true
        else if (backHandlerRegistry.isRestoringGesture) {
            if (lastGestureWasAlbum) albumNavigation.gestureForward() else state.gestureForward()
        } else if (state.busy) true
        else {
            lastGestureWasAlbum = state.sheet == null && albumNavigation.gestureForward()
            lastGestureWasAlbum || state.gestureForward()
        }
    }
    DisposableEffect(backHandlerRegistry, backHandlerOwnerId) {
        val registration = backHandlerRegistry.register(
            backHandlerOwnerId,
            gestureBack = { gestureBack.value() },
            gestureForward = { gestureForward.value() },
            handler = { back.value() },
        )
        onDispose { backHandlerRegistry.unregister(registration) }
    }
    PlatformBackHandler(enabled = state.busy || state.group != null || state.sheet != null) { back.value() }
    fun open(sheet: LiveGroupSheet) {
        clearNotice()
        albumNavigation.clearForward()
        state.openSheet(sheet)
    }
    val errorMessage = state.error?.let { stringResource(it) }
    val retryLabel = stringResource(Res.string.group_retry)
    LaunchedEffect(errorMessage, state.sheet) {
        if (state.sheet == null && state.groups != null) errorMessage?.let {
            if (snackbar.showSnackbar(it, actionLabel = retryLabel) == SnackbarResult.ActionPerformed) scope.launch { state.load() }
        }
    }
    Box(modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        val group = state.group
        Box(Modifier.weight(1f)) {
            if (group == null) {
                GroupRefreshContainer(refreshing, !state.busy, {
                    scope.launch {
                        refreshing = true
                        try { state.load() } finally { refreshing = false }
                    }
                }, Modifier.fillMaxSize()) {
                GroupListScreen(
                    state = when {
                        state.groups == null && errorMessage != null -> GroupListUiState.Error(errorMessage)
                        state.groups == null -> GroupListUiState.Loading
                        else -> GroupListUiState.Content(state.groups.orEmpty().map {
                            GroupSummary(it.id.toString(), it.name, it.memberCount.toInt(), albumCount = it.albumCount.toInt(), coverUri = it.coverPhoto?.viewUrl)
                        })
                    },
                    onCreate = { open(LiveGroupSheet.CREATE) },
                    onJoin = { open(LiveGroupSheet.JOIN) },
                    onGroup = { clearNotice(); scope.launch { state.openGroup(it.toLong()) } },
                    onRetry = { failedCoverUrls.clear(); scope.launch { state.load() } },
                    onPhotoLoadFailed = { url ->
                        if (failedCoverUrls.add(groupPhotoCacheKey(url, cacheScope) ?: url)) scope.launch { state.load() }
                    },
                    cacheScope = cacheScope,
                )
                }
            } else if (albumRepository != null && shareCoordinator != null) {
                key(group.id) {
                    LiveAlbumContent(group.id, albumRepository, tripRecordRepository, shareCoordinator, albumNavigation,
                        groupName = group.name, memberCount = group.members.size, cachedList = retainedNavigation.albumList(group.id),
                        onBack = { back.value() }, onInvite = { open(LiveGroupSheet.INVITE) },
                        onManageGroup = { name = group.name; open(LiveGroupSheet.RENAME) },
                        onLeaveGroup = leaveCoordinator?.let { { open(LiveGroupSheet.LEAVE) } },
                        membershipBusy = leaving,
                        recordRevision = recordRevision,
                        onCreateRecord = { onCreateRecord(group.id, albumNavigation.detail.value?.id) },
                        onGroupUnavailable = { retainedNavigation.removeGroup(group.id) },
                        onPhotoVisibilityChanged = onPhotoVisibilityChanged, cacheScope = cacheScope)
                }
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.sheet != LiveGroupSheet.LEAVE && leaveResult != null && leaveResult.status != GroupLeaveStatus.LEFT) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                Text(when (leaveResult.status) {
                    GroupLeaveStatus.RUNNING -> stringResource(Res.string.group_leave_running)
                    GroupLeaveStatus.LEFT -> stringResource(Res.string.group_left)
                    GroupLeaveStatus.STILL_MEMBER -> stringResource(Res.string.group_leave_still_member)
                    GroupLeaveStatus.FAILED -> stringResource(Res.string.group_leave_failed)
                    GroupLeaveStatus.UNKNOWN -> stringResource(Res.string.group_leave_unknown)
                })
                if (leaveResult.status in listOf(GroupLeaveStatus.UNKNOWN, GroupLeaveStatus.FAILED)) {
                    TextButton(onClick = { leaveCoordinator?.check(leaveResult.groupId) }) { Text(stringResource(Res.string.group_check_membership)) }
                } else if (!leaving) TextButton(onClick = { leaveCoordinator?.dismiss() }) { Text(stringResource(Res.string.group_ok)) }
            }
        }
    }
    SnackbarHost(snackbar, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(16.dp))
    }
    state.sheet?.let { sheet ->
        ModalBottomSheet(onDismissRequest = { if (!leaving) state.dismissSheet() }) {
            Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(when (sheet) {
                    LiveGroupSheet.CREATE -> stringResource(Res.string.group_create_title)
                    LiveGroupSheet.RENAME -> stringResource(Res.string.group_rename_group)
                    LiveGroupSheet.JOIN -> if (linkToken == null) stringResource(Res.string.group_join_by_code) else stringResource(Res.string.group_invitation_title)
                    LiveGroupSheet.INVITE -> stringResource(Res.string.group_invite_members)
                    LiveGroupSheet.LEAVE -> stringResource(Res.string.group_leave_title)
                }, style = MaterialTheme.typography.headlineSmall)
                when (sheet) {
                    LiveGroupSheet.CREATE, LiveGroupSheet.RENAME -> {
                        OutlinedTextField(name, { name = it }, enabled = !state.busy && !(sheet == LiveGroupSheet.CREATE && state.creationUncertain),
                            label = { Text(stringResource(Res.string.group_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        GroupMuted(stringResource(Res.string.group_name_hint))
                        if (sheet == LiveGroupSheet.CREATE && state.creationUncertain) {
                            GroupButton(stringResource(Res.string.group_review_list), { scope.launch { state.reviewCreationResult() } }, Modifier.fillMaxWidth(), enabled = !state.busy)
                        } else GroupButton(if (sheet == LiveGroupSheet.CREATE) stringResource(Res.string.group_create) else stringResource(Res.string.group_save_name), {
                            clearNotice()
                            scope.launch {
                                if (sheet == LiveGroupSheet.CREATE) state.create(name) else state.rename(name)
                                if (state.sheet == null) name = ""
                            }
                        }, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && !state.busy)
                    }
                    LiveGroupSheet.JOIN -> {
                        if (linkToken == null) {
                            OutlinedTextField(code, { value ->
                                code = value.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }.take(6).uppercase()
                                state.resetPreview()
                            }, label = { Text(stringResource(Res.string.group_invitation_six_digit_code)) }, enabled = !state.busy, singleLine = true, modifier = Modifier.fillMaxWidth())
                            GroupButton(stringResource(Res.string.group_invitation_check), { scope.launch { state.checkInvitation(code) } }, Modifier.fillMaxWidth(), enabled = code.length == 6 && !state.busy)
                        } else if (state.preview == null) {
                            GroupButton(stringResource(Res.string.group_invitation_check_again), { scope.launch { state.checkInvitation(checkNotNull(linkToken)) } }, Modifier.fillMaxWidth(), enabled = !state.busy)
                        }
                        state.preview?.let { preview ->
                            Text(preview.groupName, style = MaterialTheme.typography.titleMedium)
                            GroupMuted(stringResource(Res.string.group_member_limit, preview.memberCount))
                            GroupButton(if (preview.alreadyMember) stringResource(Res.string.group_open) else stringResource(Res.string.group_join), {
                                scope.launch { state.acceptInvitation(linkToken ?: code) }
                            }, Modifier.fillMaxWidth(), enabled = !state.busy && (!preview.full || preview.alreadyMember))
                        }
                    }
                    LiveGroupSheet.INVITE -> {
                        GroupMuted(stringResource(Res.string.group_invitation_duration))
                        val invitation = state.invitation
                        if (invitation == null) GroupButton(stringResource(Res.string.group_create_invitation), { scope.launch { state.issueInvitation() } }, Modifier.fillMaxWidth(), enabled = !state.busy)
                        else {
                            invitation.inviteUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                val message = stringResource(Res.string.group_invitation_share_message, url, invitation.code)
                                val shareError = stringResource(Res.string.group_share_sheet_error)
                                val linkCopied = stringResource(Res.string.group_invitation_link_copied)
                                GroupButton(stringResource(Res.string.group_share_invitation_link), {
                                    runCatching { shareInvitation(message) }.onFailure { showNotice(shareError) }
                                }, Modifier.fillMaxWidth())
                                Row(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .clickable(role = Role.Button, onClickLabel = stringResource(Res.string.group_copy_invitation_link)) {
                                            clipboard.setText(AnnotatedString(url))
                                            if (needsClipboardConfirmation()) showNotice(linkCopied)
                                        },
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("🔗", modifier = Modifier.clearAndSetSemantics {})
                                    Text(url, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            val codeCopied = stringResource(Res.string.group_invitation_code_copied)
                            val copyCodeLabel = stringResource(Res.string.group_copy_invitation_code)
                            val copyInvitation = {
                                clipboard.setText(AnnotatedString(invitation.code))
                                if (needsClipboardConfirmation()) showNotice(codeCopied)
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                                Text(invitation.code, style = MaterialTheme.typography.headlineLarge,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = copyCodeLabel, onClick = copyInvitation).wrapContentHeight())
                                val iconColor = MaterialTheme.colorScheme.primary
                                val backgroundColor = MaterialTheme.colorScheme.surfaceContainerLow
                                Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = copyInvitation)
                                    .semantics { contentDescription = copyCodeLabel }, contentAlignment = Alignment.Center) {
                                    Canvas(Modifier.size(24.dp)) {
                                        val stroke = 1.8.dp.toPx()
                                        drawRoundRect(iconColor, topLeft = Offset(size.width * .2f, size.height * .12f), size = Size(size.width * .55f, size.height * .65f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()), style = Stroke(stroke))
                                        drawRoundRect(backgroundColor, topLeft = Offset(size.width * .35f - stroke, size.height * .27f - stroke), size = Size(size.width * .55f + stroke * 2, size.height * .65f + stroke * 2), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
                                        drawRoundRect(iconColor, topLeft = Offset(size.width * .35f, size.height * .27f), size = Size(size.width * .55f, size.height * .65f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()), style = Stroke(stroke))
                                    }
                                }
                            }
                            GroupMuted(stringResource(Res.string.group_invitation_expires_at, invitation.expiresAt.date, invitation.expiresAt.hour.toString().padStart(2, '0'), invitation.expiresAt.minute.toString().padStart(2, '0')))
                        }
                    }
                    LiveGroupSheet.LEAVE -> {
                        GroupMuted(stringResource(Res.string.group_leave_effect_mine))
                        GroupMuted(stringResource(Res.string.group_leave_effect_others))
                        val currentResult = leaveResult?.takeIf { it.groupId == state.group?.id }
                        val unknown = currentResult?.status == GroupLeaveStatus.UNKNOWN
                        when (currentResult?.status) {
                            GroupLeaveStatus.FAILED -> Text(stringResource(Res.string.group_leave_error))
                            GroupLeaveStatus.UNKNOWN -> Text(stringResource(Res.string.group_leave_check_before_retry))
                            GroupLeaveStatus.STILL_MEMBER -> Text(stringResource(Res.string.group_still_member_confirmed))
                            else -> Unit
                        }
                        val shareRunning = shareCoordinator?.operations?.collectAsState()?.value?.any { it.status == AlbumShareStatus.RUNNING } == true
                        if (shareRunning) Text(stringResource(Res.string.group_leave_share_running))
                        GroupButton(if (unknown) stringResource(Res.string.group_check_membership) else stringResource(Res.string.group_leave), {
                            state.group?.id?.let { id ->
                                if (unknown) leaveCoordinator?.check(id) else leaveCoordinator?.leave(id)
                            }
                        }, Modifier.fillMaxWidth(), enabled = !leaving && !shareRunning && !state.busy)
                        if (leaving) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                SnackbarHost(snackbar)
            }
        }
    }
}
