package com.mapmory.shared.presentation.auth

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.mapmory.shared.data.auth.AccountSession
import com.mapmory.shared.data.auth.MemberProvider
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Overlays the current route so closing or cancelling recovery leaves its view-model and draft mounted. */
@Composable
internal fun AccountRecoveryDialog(
    session: AccountSession?,
    controller: AccountLoginController?,
    launcher: SocialLoginLauncher?,
) {
    val account = session?.state?.collectAsState()?.value
    val login = controller?.state?.collectAsState()?.value ?: LoginUiState()
    val currentAccount = account ?: return
    var dismissedPromptId by remember(session, currentAccount.generation) { mutableLongStateOf(0L) }
    val promptId = currentAccount.recoveryPromptId
    if (promptId == 0L || promptId <= dismissedPromptId) return

    if (!currentAccount.recoveryRequired) {
        AlertDialog(
            onDismissRequest = { dismissedPromptId = promptId },
            title = { Text(stringResource(Res.string.auth_connected_again)) },
            text = { Text(stringResource(Res.string.auth_recovered_message)) },
            confirmButton = {
                TextButton(onClick = { dismissedPromptId = promptId }) { Text(stringResource(Res.string.common_confirm)) }
            },
        )
        return
    }
    val provider = currentAccount.sessionProvider
    val guest = provider == MemberProvider.GUEST
    val retryStoredCredentials = guest || provider == null
    AlertDialog(
        onDismissRequest = { if (!login.busy) dismissedPromptId = promptId },
        title = { Text(if (retryStoredCredentials) stringResource(Res.string.auth_recovery_failed) else stringResource(Res.string.auth_reauthenticate)) },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(if (guest) {
                    stringResource(Res.string.auth_guest_recovery_message)
                } else if (retryStoredCredentials) {
                    stringResource(Res.string.auth_saved_recovery_message)
                } else {
                    stringResource(Res.string.auth_account_recovery_message)
                })
                localizedAuthStatus(login.message)?.let { Text(it) }
                if (login.busy) CircularProgressIndicator()
                if (!retryStoredCredentials && launcher?.providers?.none { it.name == provider.name } == true) {
                    Text(stringResource(Res.string.auth_recovery_provider_unavailable))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !login.busy && if (retryStoredCredentials) controller != null else launcher?.providers?.any { it.name == provider.name } == true,
                onClick = {
                    if (retryStoredCredentials) controller?.retryExistingCredentials()
                    else if (launcher != null && controller != null) {
                        controller.reauthenticateSameAccount(
                            launcher,
                            SocialProvider.valueOf(provider.name),
                            onCancelled = { dismissedPromptId = promptId },
                        )
                    }
                },
            ) { Text(if (retryStoredCredentials) stringResource(Res.string.auth_check_saved_connection) else stringResource(Res.string.auth_verify_same_account)) }
        },
        dismissButton = {
            TextButton(enabled = !login.busy, onClick = { dismissedPromptId = promptId }) { Text(stringResource(Res.string.common_cancel)) }
        },
    )
}
