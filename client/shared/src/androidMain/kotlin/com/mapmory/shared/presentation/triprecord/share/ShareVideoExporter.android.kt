package com.mapmory.shared.presentation.triprecord.share

import com.mapmory.shared.R
import androidx.compose.runtime.LaunchedEffect
import com.mapmory.shared.analytics.LocalMapmoryAnalytics
import com.mapmory.shared.analytics.ShareVideoPreviewAnalytics
import kotlinx.coroutines.delay

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.net.ssl.HttpsURLConnection

@Composable
internal actual fun TripTimelineVideoSurface(
    video: ShareVideoFile,
    controller: TripTimelineVideoPlaybackController,
    modifier: Modifier,
) {
    val analytics = LocalMapmoryAnalytics.current
    val previewAnalytics = remember(video.path, analytics) { ShareVideoPreviewAnalytics(analytics) }
    DisposableEffect(previewAnalytics) {
        previewAnalytics.opened()
        onDispose { previewAnalytics.closed() }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val videoView = remember { arrayOfNulls<VideoView>(1) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) videoView[0]?.pause()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            videoView[0]?.pause()
        }
    }
    LaunchedEffect(video.path, controller) {
        controller.connect(
            toggle = {
                videoView[0]?.let { view ->
                    if (view.isPlaying) view.pause() else {
                        if (view.duration > 0 && view.currentPosition >= view.duration) view.seekTo(0)
                        view.start()
                    }
                }
            },
            seek = { position -> videoView[0]?.seekTo(position.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) },
        )
        while (true) {
            videoView[0]?.let { view ->
                val duration = view.duration.coerceAtLeast(0).toLong()
                controller.update(
                    isPlaying = view.isPlaying,
                    positionMillis = view.currentPosition.coerceAtLeast(0).toLong(),
                    durationMillis = duration,
                )
            }
            delay(250)
        }
    }

    LaunchedEffect(video.path, previewAnalytics, lifecycle) {
        while (true) {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                videoView[0]?.let { previewAnalytics.playbackChanged(it.isPlaying) }
            }
            delay(250)
        }
    }
    androidx.compose.runtime.key(video.path) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                VideoView(context).apply {
                    setMediaController(null)
                    setOnPreparedListener {
                        previewAnalytics.ready()
                        controller.update(isPlaying = false, positionMillis = 0L, durationMillis = it.duration.toLong())
                    }
                    setOnCompletionListener {
                        previewAnalytics.completed()
                        val duration = it.duration.coerceAtLeast(0).toLong()
                        controller.update(isPlaying = false, positionMillis = duration, durationMillis = duration)
                    }
                    setOnErrorListener { _, what, extra ->
                        previewAnalytics.failed(ShareVideoPlaybackException(what.toLong(), extra.toLong()))
                        false // Preserve VideoView's native error handling.
                    }
                    setVideoURI(Uri.fromFile(File(video.path)))
                    videoView[0] = this
                }
            },
            onRelease = { releasedView ->
                releasedView.stopPlayback()
                if (videoView[0] === releasedView) videoView[0] = null
            },
        )
    }
}

@Composable
internal actual fun rememberShareVideoExporter(): ShareVideoExporter {
    val context = LocalContext.current
    val permission = remember { arrayOfNulls<CompletableDeferred<Boolean>>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permission[0]?.complete(it)
    }
    return remember(context, launcher) {
        AndroidShareVideoExporter(context) { request ->
            val result = CompletableDeferred<Boolean>()
            permission[0] = result
            try {
                launcher.launch(request)
                result.await()
            } finally {
                permission[0] = null
            }
        }
    }
}

private class AndroidShareVideoExporter(
    private val context: Context,
    private val requestPermission: suspend (String) -> Boolean,
) : ShareVideoExporter {
    override suspend fun download(url: String, jobId: Long, protectedJobId: Long?): ShareVideoFile = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "shared-videos").apply { mkdirs() }
        directory.listFiles()?.filter {
            val cachedJobId = it.name.removePrefix("Mapmory-").removeSuffix(".mp4").toLongOrNull()
            cachedJobId != null && cachedJobId != protectedJobId &&
                System.currentTimeMillis() - it.lastModified() > 86_400_000L
        }
            ?.forEach { it.delete() }
        val file = File(directory, "Mapmory-$jobId.mp4")
        if (file.isFile && file.length() > 0L) return@withContext ShareVideoFile(file.absolutePath)
        file.delete()
        val connection = (URL(url).openConnection() as? HttpsURLConnection)
            ?: error(context.getString(R.string.platform_video_download_insecure))
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.connect()
            check(connection.url.protocol.equals("https", ignoreCase = true)) {
                context.getString(R.string.platform_video_download_insecure)
            }
            check(connection.responseCode in 200..299) { context.getString(R.string.platform_video_download_failed) }
            connection.inputStream.use { input -> file.outputStream().use { output -> input.copyTo(output) } }
            check(file.length() > 0L) { context.getString(R.string.platform_video_download_empty) }
            ShareVideoFile(file.absolutePath)
        } catch (error: Throwable) {
            file.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    override suspend fun save(video: ShareVideoFile) {
        if (Build.VERSION.SDK_INT <= 28 && ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            if (!requestPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                throw ShareMediaPermissionDeniedException(context.getString(R.string.platform_video_save_permission))
            }
        }
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "Mapmory-${UUID.randomUUID()}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= 29) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Mapmory")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error(context.getString(R.string.platform_video_storage_setup_failed_android))
            try {
                val source = File(video.path)
                check(source.isFile && source.length() > 0L) { context.getString(R.string.platform_video_download_missing) }
                val output = resolver.openOutputStream(uri) ?: error(context.getString(R.string.platform_video_file_open_failed))
                source.inputStream().use { input -> output.use { target -> input.copyTo(target) } }
                if (Build.VERSION.SDK_INT >= 29) {
                    resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                }
            } catch (error: Throwable) {
                resolver.delete(uri, null, null)
                throw error
            }
        }
    }

    override suspend fun share(video: ShareVideoFile) {
        val file = File(video.path)
        check(file.isFile && file.length() > 0L) { context.getString(R.string.platform_video_download_missing) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.share-images", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        withContext(Dispatchers.Main) {
            context.startActivity(Intent.createChooser(intent, context.getString(R.string.platform_video_share_title)))
        }
    }
}
