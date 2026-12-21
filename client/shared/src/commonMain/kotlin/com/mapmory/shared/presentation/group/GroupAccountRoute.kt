package com.mapmory.shared.presentation.group

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mapmory.shared.app.AppContainer
import com.mapmory.shared.data.auth.MemberProvider
import com.mapmory.shared.navigation.MapmoryBackHandlerRegistry
import com.mapmory.shared.presentation.auth.SocialLoginPanel
import com.mapmory.shared.presentation.triprecord.screen.*
import kotlinx.coroutines.flow.first
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun GroupAccountRoute(
    container: AppContainer,
    onMapClick: () -> Unit,
    onRecordClick: () -> Unit,
    onProfileClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
    initialGroupId: Long? = null,
    initialAlbumId: Long? = null,
    notificationLoginMessage: String? = null,
    onCreateRecord: (Long, Long?) -> Unit = { _, _ -> },
    backHandlerRegistry: MapmoryBackHandlerRegistry,
    backHandlerOwnerId: String,
) {
    val session = container.accountSession
    val account = session?.state?.collectAsState()?.value
    val recordRevision by container.tripRecordRevision.collectAsState()
    var photoVisible by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    var restoring by remember { mutableStateOf(account?.member == null) }
    var restoreError by remember { mutableStateOf<StringResource?>(null) }
    val invitationInbox = LocalGroupInvitationInbox.current
    val invitationUrl = invitationInbox?.pendingUrl
    var invitationPreview by remember(invitationUrl) { mutableStateOf<com.mapmory.shared.domain.group.GroupInvitationPreview?>(null) }
    var invitationError by remember(invitationUrl) { mutableStateOf<StringResource?>(null) }
    var invitationLoading by remember(invitationUrl) { mutableStateOf(false) }
    var invitationCode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    LaunchedEffect(invitationUrl, restoring, account?.generation, retry) {
        val token = invitationUrl?.let(::groupInvitationToken) ?: return@LaunchedEffect
        if (restoring || restoreError != null || account?.transitioning == true ||
            account?.member?.provider != MemberProvider.GUEST || account.pendingLogin || account.recoveryRequired
        ) return@LaunchedEffect
        val repository = container.groupRepository ?: return@LaunchedEffect
        invitationLoading = true
        invitationError = null
        try {
            repository.previewInvitation(token).onSuccess { invitationPreview = it }.onFailure {
                invitationError = if ((it as? com.mapmory.shared.data.remote.MapmoryApiException)?.code == "INVITATION_NOT_FOUND")
                    Res.string.group_invitation_missing
                else Res.string.group_invitation_load_error
            }
        } finally { invitationLoading = false }
    }
    LaunchedEffect(session, account?.generation, account?.recoveryRequired, retry) {
        session?.state?.first { !it.transitioning }
        restoring = account?.member == null; restoreError = null
        val result = session?.restore()
        val member = result?.getOrNull()
        restoring = false
        if (member == null) {
            if (account?.pendingLogin != true) restoreError = Res.string.group_account_load_error
            return@LaunchedEffect
        }
    }
    TripRecordBackground(modifier) {
        GroupTheme {
        Column(Modifier.fillMaxSize()) {
            val needsLogin = account?.pendingLogin == true || account?.member?.provider == MemberProvider.GUEST
            when {
                restoring -> GroupListScreen(
                    state = GroupListUiState.Loading,
                    onCreate = {}, onJoin = {}, onGroup = {}, onRetry = {},
                    modifier = Modifier.weight(1f),
                )
                account?.recoveryRequired == true -> Column(Modifier.weight(1f).fillMaxWidth().padding(20.dp)) {
                    Text(stringResource(Res.string.group_account_reconnect_title), style = MaterialTheme.typography.headlineMedium)
                    Text(stringResource(Res.string.group_account_reconnect_help))
                    TextButton(
                        onClick = { container.accountLoginController?.requestRecoveryPrompt() },
                        enabled = container.accountLoginController != null,
                    ) { Text(stringResource(Res.string.group_account_recover)) }
                }
                restoreError != null || needsLogin -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                    Text(stringResource(Res.string.group_title), style = MaterialTheme.typography.headlineMedium)
                    invitationInbox?.pendingUrl?.let { url ->
                        invitationPreview?.let { preview ->
                            Text(stringResource(Res.string.group_invitation_received, preview.groupName), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(Res.string.group_member_limit, preview.memberCount))
                        }
                        if (invitationLoading) CircularProgressIndicator()
                        invitationError?.let { message ->
                            Text(stringResource(message))
                            TextButton(onClick = { retry++ }) { Text(stringResource(Res.string.group_invitation_check_again)) }
                        }
                        Text(stringResource(Res.string.group_account_sign_in_to_join))
                        TextButton(onClick = { invitationInbox.dismiss(url) }) { Text(stringResource(Res.string.group_invitation_dismiss)) }
                    }
                    if (invitationInbox != null && invitationUrl == null) {
                        OutlinedTextField(
                            value = invitationCode,
                            onValueChange = { value -> invitationCode = value.filter { it.isLetterOrDigit() && it.code < 128 }.take(6).uppercase() },
                            label = { Text(stringResource(Res.string.group_invitation_six_digit_code)) },
                            supportingText = { Text(stringResource(Res.string.group_invitation_paste_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextButton(onClick = {
                            invitationInbox.receive("https://map-mory.com/invite/$invitationCode")
                            invitationCode = ""
                        }, enabled = invitationCode.length == 6) { Text(stringResource(Res.string.group_invitation_check)) }
                    }
                    notificationLoginMessage?.let { Text(it, modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)) }
                    restoreError?.let { Text(stringResource(it)) }
                    SocialLoginPanel(session, container.accountLoginController)
                }
                container.groupRepository != null -> key(account?.generation) {
                    LiveGroupContent(
                        repository = checkNotNull(container.groupRepository),
                        albumRepository = container.albumRepository,
                        shareCoordinator = container.albumShareCoordinator,
                        leaveCoordinator = container.groupLeaveCoordinator,
                        recordRevision = recordRevision,
                        initialGroupId = initialGroupId,
                        initialAlbumId = initialAlbumId,
                        onCreateRecord = onCreateRecord,
                        tripRecordRepository = container.tripRecordRepository,
                        backHandlerRegistry = backHandlerRegistry,
                        backHandlerOwnerId = backHandlerOwnerId,
                        refresh = retry,
                        cacheScope = account?.generation ?: 0,
                        onBusyChanged = { busy = it },
                        onPhotoVisibilityChanged = { photoVisible = it },
                        modifier = Modifier.weight(1f),
                    )
                }
                else -> Box(Modifier.weight(1f).padding(24.dp)) { Text(stringResource(Res.string.group_server_unavailable)) }
            }
            if (!photoVisible) TripBottomBar(selected = TripBottomTab.GROUP, onMapClick = onMapClick,
                onRecordClick = onRecordClick, onProfileClick = onProfileClick,
                onSettingsClick = onSettingsClick, onGroupClick = { retry++ })
        }

        }
    }
}
