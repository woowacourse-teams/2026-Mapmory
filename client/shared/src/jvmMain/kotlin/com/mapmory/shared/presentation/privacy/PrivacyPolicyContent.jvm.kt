package com.mapmory.shared.presentation.privacy

import mapmoryclient.shared.generated.resources.Res
import mapmoryclient.shared.generated.resources.platform_desktop_privacy_policy
import org.jetbrains.compose.resources.stringResource
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
actual fun PrivacyPolicyContent(
    url: String,
    modifier: Modifier,
) {
    Text(stringResource(Res.string.platform_desktop_privacy_policy), modifier = modifier)
}
