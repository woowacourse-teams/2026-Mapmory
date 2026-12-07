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
            title = { Text("연결을 복구했어요") },
            text = { Text("원래 화면으로 돌아왔어요. 중단된 작업은 자동 실행되지 않으니 다시 눌러 주세요.") },
            confirmButton = {
                TextButton(onClick = { dismissedPromptId = promptId }) { Text("확인") }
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
        guest -> "게스트 연결을 복구할 수 없어요"
        provider == null -> "그룹 연결을 복구해 주세요"
        else -> "같은 계정으로 다시 로그인해 주세요"
    }

    AlertDialog(
        onDismissRequest = { if (!login.busy) dismissedPromptId = promptId },
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(if (guest) {
                    "게스트 연결은 만료된 뒤 다시 인증할 수 없어요. 기록과 작성 내용은 이 기기에 보관되어 있어요."
                } else {
                    "기록과 작성 내용은 이 기기에 보관되어 있어요. 이전에 사용한 소셜 계정으로 다시 로그인해 주세요. 다른 계정의 기록과 합쳐지지 않아요. 확인 후 원래 작업을 다시 눌러 주세요."
                })
                login.message?.let { Text(it) }
                if (login.busy) CircularProgressIndicator()
                if (!guest && availableProviders.isEmpty()) {
                    Text("이 기기에서 사용할 수 있는 로그인 방법을 찾지 못했어요.")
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
            TextButton(enabled = !login.busy, onClick = { dismissedPromptId = promptId }) { Text("취소") }
        },
    )
}
