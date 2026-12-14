package com.mapmory.shared.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.mapmory.shared.presentation.triprecord.screen.TripRecordPalette
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Only a confirmed update restriction covers the splash or current navigation state. */
@Composable
internal fun ForceUpdateGate(state: ForceUpdateState, onRetry: () -> Unit) {
    if (state.isChecking) return

    val palette = TripRecordPalette.current
    val uriHandler = LocalUriHandler.current
    var storeError by remember { mutableStateOf(false) }
    if (state.isUpdateRequired) {
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
            containerColor = palette.surface,
            titleContentColor = palette.headingText,
            textContentColor = palette.bodyText,
            title = { Text(stringResource(Res.string.update_required)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(Res.string.update_required_message))
                    Text(stringResource(Res.string.update_minimum_version, state.currentVersion, state.minimumVersion.toString()))
                    if (storeError) Text(stringResource(Res.string.update_store_error), color = palette.danger)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        storeError = runCatching { uriHandler.openUri(state.storeUrl) }.isFailure
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primary,
                        contentColor = palette.onPrimary,
                    ),
                ) {
                    Text(stringResource(Res.string.update_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onRetry,
                    colors = ButtonDefaults.textButtonColors(contentColor = palette.secondaryAccent),
                ) { Text(stringResource(Res.string.update_check_again)) }
            },
        )
    } else if (state.isStoreUpdateAvailable || state.isRecommendedUpdateAvailable) {
        AlertDialog(
            onDismissRequest = state::dismissOptionalUpdate,
            containerColor = palette.surface,
            titleContentColor = palette.headingText,
            textContentColor = palette.bodyText,
            title = { Text(stringResource(Res.string.update_available)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(Res.string.update_available_message))
                    state.recommendedVersion?.let { version ->
                        Text(stringResource(Res.string.update_recommended_version, state.currentVersion, version))
                    }
                    if (storeError) Text(stringResource(Res.string.update_store_error), color = palette.danger)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        storeError = runCatching { uriHandler.openUri(state.storeUrl) }.isFailure
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = palette.primary),
                ) {
                    Text(stringResource(Res.string.update_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = state::dismissOptionalUpdate,
                    colors = ButtonDefaults.textButtonColors(contentColor = palette.secondaryAccent),
                ) { Text(stringResource(Res.string.common_later)) }
            },
        )
    }
}
