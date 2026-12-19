package com.mapmory.shared.presentation.triprecord.share

import mapmoryclient.shared.generated.resources.Res
import mapmoryclient.shared.generated.resources.platform_desktop_image_save
import mapmoryclient.shared.generated.resources.platform_desktop_external_share
import com.mapmory.shared.localization.getString
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap

@Composable
internal actual fun rememberShareImageExporter(): ShareImageExporter = remember {
    object : ShareImageExporter {
        override suspend fun save(image: ImageBitmap) {
            error(getString(Res.string.platform_desktop_image_save))
        }
        override suspend fun share(image: ImageBitmap) {
            error(getString(Res.string.platform_desktop_external_share))
        }
    }
}
