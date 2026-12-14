package com.mapmory.shared.presentation.map

import mapmoryclient.shared.generated.resources.Res
import mapmoryclient.shared.generated.resources.platform_desktop_location
import org.jetbrains.compose.resources.stringResource
import androidx.compose.runtime.Composable
import com.mapmory.shared.presentation.map.domain.GeoPoint

@Composable
actual fun rememberCurrentLocationActions(
    onLocation: (GeoPoint) -> Unit,
    onError: (String) -> Unit,
    cachedLocationMaxAgeMillis: Long,
): CurrentLocationActions {
    val unavailableMessage = stringResource(Res.string.platform_desktop_location)
    return CurrentLocationActions(
        isLoading = false,
        request = { onError(unavailableMessage) },
        cancel = {},
    )
}
