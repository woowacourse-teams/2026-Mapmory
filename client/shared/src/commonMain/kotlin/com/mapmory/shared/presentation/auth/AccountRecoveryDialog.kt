package com.mapmory.shared.presentation.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mapmory.shared.data.auth.AccountSession
import com.mapmory.shared.data.auth.MemberProvider
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Overlays the current route so cancelling recovery leaves its view-model and draft mounted. */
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
    val availableProviders = when {
        guest -> emptyList()
        provider == null -> launcher?.providers.orEmpty()
        else -> launcher?.providers.orEmpty().filter { it.name == provider.name }
    }
    val title = when {
        guest -> Res.string.auth_guest_recovery_unavailable
        provider == null -> Res.string.auth_restore_group_connection
        else -> Res.string.auth_reauthenticate
    }

    AlertDialog(
        onDismissRequest = { if (!login.busy) dismissedPromptId = promptId },
        title = { Text(stringResource(title)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(if (guest) Res.string.auth_guest_recovery_message else Res.string.auth_account_recovery_message))
                localizedAuthStatus(login.message)?.let { Text(it) }
                if (login.busy) CircularProgressIndicator()
                if (!guest && availableProviders.isEmpty()) {
                    Text(stringResource(Res.string.auth_recovery_provider_unavailable))
                }
                availableProviders.forEach { socialProvider ->
                    SocialLoginButton(
                        provider = socialProvider,
                        onClick = {
                            if (launcher != null && controller != null) {
                                controller.reauthenticateSameAccount(launcher, socialProvider, onCancelled = {})
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !login.busy && controller != null,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !login.busy, onClick = { dismissedPromptId = promptId }) { Text(stringResource(Res.string.common_cancel)) }
        },
    )
}
