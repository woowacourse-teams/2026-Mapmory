package com.mapmory.shared.presentation.triprecord.share

import mapmoryclient.shared.generated.resources.Res
import mapmoryclient.shared.generated.resources.platform_desktop_video_preview
import mapmoryclient.shared.generated.resources.platform_desktop_video_download
import mapmoryclient.shared.generated.resources.platform_desktop_video_save
import mapmoryclient.shared.generated.resources.platform_desktop_external_share
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp

@Composable
internal actual fun TripTimelineVideoSurface(
    video: ShareVideoFile,
    controller: TripTimelineVideoPlaybackController,
    modifier: Modifier,
) {
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        Text(stringResource(Res.string.platform_desktop_video_preview), color = Color.White, fontSize = 12.sp)
    }
}

@Composable
internal actual fun rememberShareVideoExporter(): ShareVideoExporter = remember {
    object : ShareVideoExporter {
        override suspend fun download(url: String, jobId: Long, protectedJobId: Long?): ShareVideoFile =
            error(getString(Res.string.platform_desktop_video_download))

        override suspend fun save(video: ShareVideoFile) {
            error(getString(Res.string.platform_desktop_video_save))
        }

        override suspend fun share(video: ShareVideoFile) {
            error(getString(Res.string.platform_desktop_external_share))
        }
    }
}
