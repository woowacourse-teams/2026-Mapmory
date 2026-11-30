package com.mapmory.shared.presentation.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.mapmory.shared.data.auth.canReauthenticateWith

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
            title = { Text("연결을 복구했어요") },
            text = { Text("원래 화면으로 돌아왔어요. 중단된 작업은 자동 실행되지 않으니 다시 눌러 주세요.") },
            confirmButton = {
                TextButton(onClick = { dismissedPromptId = promptId }) { Text("확인") }
            },
        )
        return
    }
    val provider = currentAccount.member?.provider ?: currentAccount.sessionProvider
    val canRetryStoredCredentials = currentAccount.canRetryStoredCredentials &&
        (provider == null || provider == MemberProvider.GUEST) && controller != null
    val providers = launcher?.providers.orEmpty().filter {
        currentAccount.canReauthenticateWith(MemberProvider.valueOf(it.name))
    }
    AlertDialog(
        onDismissRequest = { if (!login.busy) dismissedPromptId = promptId },
        title = { Text("계정 연결을 복구해 주세요") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("복구 중에도 기존 기록과 작성 중인 내용은 유지돼요.")
                if (providers.isNotEmpty() && launcher != null && controller != null) {
                    Text("처음 로그인할 때 사용한 계정으로 다시 인증해 주세요.")
                    providers.forEach { method ->
                        SocialLoginButton(method, modifier = Modifier.fillMaxWidth(), enabled = !login.busy, onClick = {
                            controller.reauthenticateSameAccount(launcher, method, onCancelled = { dismissedPromptId = promptId })
                        })
                    }
                } else if (!canRetryStoredCredentials && provider == MemberProvider.GUEST) {
                    Text("게스트 연결이 만료되었거나 더 이상 사용할 수 없어요.")
                } else if (!canRetryStoredCredentials) {
                    Text("현재 계정의 로그인 방식을 이 기기에서 사용할 수 없어요.")
                }
                login.message?.let { Text(it) }
                if (login.busy) CircularProgressIndicator()
            }
        },
        confirmButton = {
            if (canRetryStoredCredentials) {
                TextButton(enabled = !login.busy, onClick = controller::retryExistingCredentials) {
                    Text("저장된 연결 다시 확인")
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !login.busy, onClick = { dismissedPromptId = promptId }) { Text("취소") }
        },
    )
}
