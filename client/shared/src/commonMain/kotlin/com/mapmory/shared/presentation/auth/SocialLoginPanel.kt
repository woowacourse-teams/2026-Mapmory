package com.mapmory.shared.presentation.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mapmory.shared.analytics.LocalMapmoryAnalytics
import com.mapmory.shared.presentation.triprecord.screen.TripRecordPalette
import com.mapmory.shared.data.auth.AccountSession
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SocialLoginPanel(
    session: AccountSession? = null,
    controller: AccountLoginController? = null,
) {
    val palette = TripRecordPalette.current
    val launcher = LocalSocialLoginLauncher.current
    val analytics = LocalMapmoryAnalytics.current
    val measured = remember(launcher, analytics) { launcher?.let { AnalyticsSocialLoginLauncher(it, analytics, "group_tab") } }
    LaunchedEffect(measured) { measured?.panelViewed() }
    val ui = controller?.state?.collectAsState()?.value ?: LoginUiState()
    val account = session?.state?.collectAsState()?.value
    var previewMessage by remember { mutableStateOf<String?>(null) }
    val recentSignIn = stringResource(Res.string.auth_recent_sign_in)
    val serverUnavailable = stringResource(Res.string.auth_server_unavailable)
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp).background(palette.surface, RoundedCornerShape(16.dp)).border(1.dp, palette.border, RoundedCornerShape(16.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.auth_groups_sign_in), color = palette.headingText, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(Res.string.auth_groups_description), color = palette.muted, style = MaterialTheme.typography.bodyMedium)
        if (account?.pendingLogin == true) {
            Text(stringResource(Res.string.auth_previous_sign_in))
            if (account.needsProviderProof.not()) {
                Button(onClick = { controller?.resume() }, enabled = !ui.busy) { Text(stringResource(Res.string.auth_check_sign_in)) }
            }
        }
        measured?.providers?.filter { account?.recoveryProvider == null || it.name == account.recoveryProvider.name }?.forEach { provider ->
            val recent = account?.recentLoginProvider?.name == provider.name
            Column(Modifier.fillMaxWidth()) {
                if (recent) {
                    Text(recentSignIn, color = palette.onPrimary, style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.align(Alignment.End).padding(end = 12.dp).background(palette.primary, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp))
                    Box(Modifier.align(Alignment.End).padding(end = 20.dp).size(width = 8.dp, height = 4.dp).background(palette.primary))
                }
                Box(if (recent) Modifier.fillMaxWidth().semantics { stateDescription = recentSignIn }.border(2.dp, palette.primary, RoundedCornerShape(12.dp)).padding(4.dp) else Modifier.fillMaxWidth()) {
            SocialLoginButton(provider = provider, onClick = {
                if (controller != null) {
                    controller.launch(measured, provider)
                }
                else measured.launch(provider) { result ->
                    previewMessage = when (result) {
                        is SocialLoginFailure -> result.message
                        is SocialLoginSuccess -> serverUnavailable
                        else -> null
                    }
                }
            }, enabled = !ui.busy && account?.transitioning != true &&
                    (account?.pendingLogin != true || account.needsProviderProof),
                modifier = Modifier.fillMaxWidth())
                }
            }
        }
        Text(stringResource(Res.string.auth_account_switch_description), color = palette.muted, style = MaterialTheme.typography.bodySmall)
        if (measured == null) Text(stringResource(Res.string.auth_provider_unavailable))
        if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        (localizedAuthStatus(ui.message) ?: previewMessage)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
