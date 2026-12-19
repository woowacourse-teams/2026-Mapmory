package com.mapmory.shared.presentation.map

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.mapmory.shared.presentation.map.domain.GeoPoint
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

data class CurrentLocationActions(
    val isLoading: Boolean,
    val request: () -> Unit,
    val cancel: () -> Unit,
)

@Composable
expect fun rememberCurrentLocationActions(
    onLocation: (GeoPoint) -> Unit,
    onError: (String) -> Unit,
    cachedLocationMaxAgeMillis: Long = DefaultCurrentLocationCacheMaxAgeMillis,
): CurrentLocationActions

@Composable
internal fun LocationSettingsDialog(
    title: String = stringResource(Res.string.location_permission_title),
    message: String = stringResource(Res.string.location_permission_message),
    openSettingsLabel: String = stringResource(Res.string.location_permission_settings),
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onOpenSettings) { Text(openSettingsLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.common_later)) }
        },
    )
}

internal const val DefaultCurrentLocationCacheMaxAgeMillis = 60_000L
internal const val MapCurrentLocationCacheMaxAgeMillis = 120_000L

internal fun isRecentCurrentLocation(
    nowNanos: Long,
    locationNanos: Long,
    maxAgeNanos: Long = DefaultCurrentLocationCacheMaxAgeMillis * 1_000_000L,
): Boolean = locationNanos > 0 && nowNanos - locationNanos in 0..maxAgeNanos
