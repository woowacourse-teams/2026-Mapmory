package com.mapmory.shared.presentation.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import com.mapmory.shared.presentation.triprecord.screen.TripRecordPalette
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mapmory.shared.data.auth.AccountSession
import com.mapmory.shared.data.auth.MemberProvider
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AccountSettingsPanel(session: AccountSession, controller: AccountLoginController) {
    val account by session.state.collectAsState()
    val ui by controller.state.collectAsState()
    val launcher = LocalSocialLoginLauncher.current
    var confirmWithdrawal by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var restoreFailed by remember { mutableStateOf(false) }
    LaunchedEffect(session) {
        restoreFailed = session.restore().isFailure
    }
    val palette = TripRecordPalette.current
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        val member = account.member
        if (member != null && member.provider != MemberProvider.GUEST) {
            Column(Modifier.fillMaxWidth().background(palette.surface, RoundedCornerShape(16.dp)).border(1.dp, palette.border, RoundedCornerShape(16.dp)).padding(16.dp)) {
                Text(stringResource(Res.string.auth_account_details), color = palette.headingText, style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(member.nickname, color = palette.headingText, style = MaterialTheme.typography.bodyMedium)
                        val provider = when (member.provider) {
                            MemberProvider.GOOGLE -> "Google"
                            MemberProvider.KAKAO -> stringResource(Res.string.auth_provider_kakao)
                            MemberProvider.APPLE -> "Apple"
                            else -> stringResource(Res.string.auth_guest)
                        }
                        Text(stringResource(Res.string.auth_signed_in_with, provider), color = palette.muted, style = MaterialTheme.typography.bodySmall)
                    }
                    val profilePlaceholder = stringResource(Res.string.auth_placeholder_image)
                    Canvas(Modifier.size(20.dp).background(palette.softSurface, CircleShape).semantics { contentDescription = profilePlaceholder }) {
                        drawCircle(palette.primary, radius = size.width * 0.17f, center = Offset(size.width / 2, size.height * 0.35f))
                        drawCircle(palette.primary, radius = size.width * 0.3f, center = Offset(size.width / 2, size.height * 0.85f))
                    }
                }
                Row {
                    TextButton(onClick = { confirm = true }, enabled = !ui.busy && !account.transitioning && !account.pendingLogin) {
                        Text(stringResource(Res.string.auth_sign_out))
                    }
                    TextButton(onClick = { confirmWithdrawal = true }, enabled = !ui.busy && !account.transitioning && !account.pendingLogin) {
                        Text(stringResource(Res.string.auth_delete_account))
                    }
                }
            }
            localizedAuthStatus(ui.message)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        } else if (account.recoveryRequired && !account.pendingLogin && !account.pendingLogout) {
            Text(stringResource(if (account.sessionProvider == MemberProvider.GUEST) Res.string.auth_guest_recovery_message
                else Res.string.auth_account_recovery_message), color = palette.muted, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = controller::requestRecoveryPrompt) { Text(stringResource(Res.string.group_account_recover)) }
        } else if (restoreFailed && !account.pendingLogin && !account.pendingLogout) {
            Text(stringResource(Res.string.auth_account_unavailable), color = palette.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (confirmWithdrawal) AlertDialog(
        onDismissRequest = { confirmWithdrawal = false },
        title = { Text(stringResource(Res.string.auth_delete_confirm)) },
        text = { Text(stringResource(Res.string.auth_delete_message)) },
        confirmButton = { TextButton(onClick = { confirmWithdrawal = false; controller.withdraw(launcher) }) { Text(stringResource(Res.string.auth_delete_account)) } },
        dismissButton = { TextButton(onClick = { confirmWithdrawal = false }) { Text(stringResource(Res.string.common_cancel)) } },
    )
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(Res.string.auth_sign_out_confirm)) },
        text = { Text(stringResource(Res.string.auth_sign_out_message)) },
        confirmButton = { TextButton(onClick = { confirm = false; controller.logout() }) { Text(stringResource(Res.string.auth_sign_out)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(Res.string.common_cancel)) } },
    )
}
