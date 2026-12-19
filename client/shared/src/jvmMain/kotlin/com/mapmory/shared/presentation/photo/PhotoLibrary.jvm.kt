package com.mapmory.shared.presentation.photo

import mapmoryclient.shared.generated.resources.Res
import mapmoryclient.shared.generated.resources.platform_desktop_photo_picker
import org.jetbrains.compose.resources.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
actual fun rememberPhotoLibraryActions(
    onPhotosPicked: (List<SelectedPhoto>) -> Unit,
    onPhotosRecommended: (PhotoRecommendationPage) -> Unit,
    onMessage: (String) -> Unit,
    onLoadingChanged: (Boolean) -> Unit,
    onLoadingProgressChanged: (PhotoLoadingProgress) -> Unit,
    onRecommendationLoadingChanged: (Boolean) -> Unit,
    onPermissionRequired: (PhotoLibraryPermissionIssue) -> Unit,
): PhotoLibraryActions {
    val unavailableMessage = stringResource(Res.string.platform_desktop_photo_picker)
    return remember(onMessage, onLoadingChanged, onLoadingProgressChanged, unavailableMessage) {
        PhotoLibraryActions(
            pickFromGallery = { onMessage(unavailableMessage) },
            recommendForLocation = { _, _ -> },
            recommendationsAvailable = false,
        )
    }
}
