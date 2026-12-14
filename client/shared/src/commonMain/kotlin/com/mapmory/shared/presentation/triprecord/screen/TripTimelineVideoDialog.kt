package com.mapmory.shared.presentation.triprecord.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.core.animateFloatAsState
import com.mapmory.shared.analytics.LocalMapmoryAnalytics
import com.mapmory.shared.analytics.ShareMediaAction
import com.mapmory.shared.analytics.ShareMediaAnalytics
import com.mapmory.shared.analytics.ShareMediaOperation
import com.mapmory.shared.analytics.ShareMediaSource
import com.mapmory.shared.analytics.videoAction
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mapmory.shared.data.remote.MapmoryApiException
import com.mapmory.shared.data.remote.MapmoryConnectionException
import com.mapmory.shared.data.remote.toUserFriendlyRemoteFailure
import com.mapmory.shared.data.settings.ShareVideoJobStore
import com.mapmory.shared.domain.model.ShareVideoStatus
import com.mapmory.shared.domain.model.ShareVideoStyle
import com.mapmory.shared.domain.repository.ShareVideoRepository
import com.mapmory.shared.presentation.triprecord.share.ShareVideoFile
import com.mapmory.shared.presentation.triprecord.share.TripTimelineVideoPreview
import com.mapmory.shared.presentation.triprecord.share.rememberAnalyticsTripTimelineVideoNotifier
import com.mapmory.shared.presentation.triprecord.share.rememberShareVideoExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Clock
import mapmoryclient.shared.generated.resources.Res
import mapmoryclient.shared.generated.resources.video_change_style
import mapmoryclient.shared.generated.resources.video_check_now
import mapmoryclient.shared.generated.resources.video_close
import mapmoryclient.shared.generated.resources.video_country_count_failed
import mapmoryclient.shared.generated.resources.video_country_count_loading
import mapmoryclient.shared.generated.resources.video_country_count_required
import mapmoryclient.shared.generated.resources.video_country_count_requirement
import mapmoryclient.shared.generated.resources.video_country_count_unlock
import mapmoryclient.shared.generated.resources.video_create_new_style
import mapmoryclient.shared.generated.resources.video_create_style
import mapmoryclient.shared.generated.resources.video_creation_continues
import mapmoryclient.shared.generated.resources.video_creation_failed_retry
import mapmoryclient.shared.generated.resources.video_download_failed
import mapmoryclient.shared.generated.resources.video_elapsed
import mapmoryclient.shared.generated.resources.video_export_failed
import mapmoryclient.shared.generated.resources.video_failed
import mapmoryclient.shared.generated.resources.video_job_already_running
import mapmoryclient.shared.generated.resources.video_job_missing
import mapmoryclient.shared.generated.resources.video_not_ready
import mapmoryclient.shared.generated.resources.video_notification_job_unavailable
import mapmoryclient.shared.generated.resources.video_pending
import mapmoryclient.shared.generated.resources.video_preview
import mapmoryclient.shared.generated.resources.video_preview_failed
import mapmoryclient.shared.generated.resources.video_preview_preparing
import mapmoryclient.shared.generated.resources.video_reload_new_preview
import mapmoryclient.shared.generated.resources.video_reload_preview
import mapmoryclient.shared.generated.resources.video_rendering
import mapmoryclient.shared.generated.resources.video_replacement_failed
import mapmoryclient.shared.generated.resources.video_replacement_keep_current
import mapmoryclient.shared.generated.resources.video_replacement_pending
import mapmoryclient.shared.generated.resources.video_replacement_preview_loading
import mapmoryclient.shared.generated.resources.video_replacement_rendering
import mapmoryclient.shared.generated.resources.video_replacement_requesting
import mapmoryclient.shared.generated.resources.video_request_failed
import mapmoryclient.shared.generated.resources.video_request_wait
import mapmoryclient.shared.generated.resources.video_requesting
import mapmoryclient.shared.generated.resources.video_requesting_short
import mapmoryclient.shared.generated.resources.video_restoring_job
import mapmoryclient.shared.generated.resources.video_retry
import mapmoryclient.shared.generated.resources.video_retry_check
import mapmoryclient.shared.generated.resources.video_retry_style
import mapmoryclient.shared.generated.resources.video_save_to_photos
import mapmoryclient.shared.generated.resources.video_saved
import mapmoryclient.shared.generated.resources.video_share
import mapmoryclient.shared.generated.resources.video_style
import mapmoryclient.shared.generated.resources.video_style_choose_description
import mapmoryclient.shared.generated.resources.video_style_classic
import mapmoryclient.shared.generated.resources.video_style_horizon
import mapmoryclient.shared.generated.resources.video_style_orbit
import mapmoryclient.shared.generated.resources.video_style_select
import mapmoryclient.shared.generated.resources.video_style_zoom
import mapmoryclient.shared.generated.resources.video_title_sample
import mapmoryclient.shared.generated.resources.video_title_timeline
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

internal fun shouldExpandTripTimelineVideoDialog(
    hasPreview: Boolean,
    status: ShareVideoStatus?,
): Boolean = hasPreview || status == ShareVideoStatus.COMPLETED

internal data class TripTimelineDownloadedPreview(
    val video: ShareVideoFile,
    val jobId: Long,
)

internal suspend fun downloadTripTimelineVideoPreview(
    currentPreview: TripTimelineDownloadedPreview?,
    jobId: Long,
    download: suspend (protectedJobId: Long?) -> ShareVideoFile,
): TripTimelineDownloadedPreview = TripTimelineDownloadedPreview(
    video = download(currentPreview?.jobId),
    jobId = jobId,
)

internal fun shouldShowTripTimelineVideoRetryButton(
    jobId: Long?,
    status: ShareVideoStatus?,
    videoJobId: Long?,
    previewAttemptedJobId: Long?,
    busy: Boolean,
    hasFailureMessage: Boolean,
): Boolean = jobId != null && status == ShareVideoStatus.COMPLETED && videoJobId != jobId &&
    previewAttemptedJobId == jobId && !busy && hasFailureMessage

internal fun tripTimelineVideoDialogHeightFraction(expanded: Boolean): Float =
    if (expanded) 0.82f else 0.44f

internal fun canCreateTripTimelineVideo(countryCount: Int?): Boolean = countryCount != null && countryCount >= 2

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TripTimelineVideoDialog(
    repository: ShareVideoRepository,
    jobStore: ShareVideoJobStore,
    creationScope: CoroutineScope,
    countryCount: Int?,
    retryCountryCount: (() -> Unit)?,
    onDismiss: () -> Unit,
    notificationOnly: Boolean = false,
) {
    val analytics = LocalMapmoryAnalytics.current
    val telemetry = remember(analytics) { ShareMediaAnalytics(analytics, ShareMediaSource.TRAVEL_TIMELINE) }
    LaunchedEffect(telemetry) { telemetry.action(ShareMediaAction.OPENED) }
    val exporter = rememberShareVideoExporter()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val notifier = rememberAnalyticsTripTimelineVideoNotifier()
    val jobState by jobStore.state.collectAsState()
    val jobId = jobState.jobId
    val status = jobState.status
    val creationInProgress = jobState.isCreationRequestInProgress
    var downloadedPreview by remember { mutableStateOf<TripTimelineDownloadedPreview?>(null) }
    val video = downloadedPreview?.video
    val videoJobId = downloadedPreview?.jobId
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var previewAttemptedJobId by remember { mutableStateOf<Long?>(null) }
    var selectedStyle by remember { mutableStateOf(ShareVideoStyle.CLASSIC) }
    var showStyleSheet by remember { mutableStateOf(false) }
    var showFullscreenPreview by remember { mutableStateOf(false) }
    val previewLayout = video != null || status == ShareVideoStatus.COMPLETED
    val startedAtEpochMillis = jobState.startedAtEpochMillis
    val activeJob = jobState.isTracking
    val canCreate = canCreateTripTimelineVideo(countryCount)
    val showSample = !notificationOnly && !previewLayout && !creationInProgress && !activeJob
    val expanded = shouldExpandTripTimelineVideoDialog(video != null, status)
    val dialogHeightFraction by animateFloatAsState(
        targetValue = if (showSample) 0.94f else tripTimelineVideoDialogHeightFraction(expanded),
        label = "trip timeline video dialog height",
    )
    var nowEpochMillis by remember { mutableStateOf(Clock.System.now().toEpochMilliseconds()) }

    LaunchedEffect(startedAtEpochMillis, activeJob) {
        if (!activeJob || startedAtEpochMillis == null) return@LaunchedEffect
        while (true) {
            nowEpochMillis = Clock.System.now().toEpochMilliseconds()
            delay(1_000L)
        }
    }

    fun dismissDialog() {
        val current = jobStore.state.value
        if (current.isTracking) current.jobId?.let(notifier::showProgress)
        telemetry.action(ShareMediaAction.CLOSED)
        onDismiss()
    }

    val requestInProgressMessage = stringResource(Res.string.video_request_wait)
    val existingJobMessage = stringResource(Res.string.video_job_already_running)

    fun createVideo() {
        if (!canCreate || busy || activeJob) return
        if (!jobStore.tryStartCreationRequest()) {
            message = if (jobStore.state.value.isCreationRequestInProgress) {
                requestInProgressMessage
            } else {
                existingJobMessage
            }
            return
        }
        telemetry.action(ShareMediaAction.CREATE_CLICKED)
        busy = true
        creationScope.launch {
            message = null
            try {
                notifier.requestPermissionIfNeeded()
                val requestStartedAt = Clock.System.now().toEpochMilliseconds()
                val job = repository.createTravelTimeline(selectedStyle).getOrThrow()
                jobStore.saveJobId(job.jobId, requestStartedAt, job.serverPushRequested)
                jobStore.updateStatus(job.status)
                if (job.status == ShareVideoStatus.FAILED) {
                    message = if (video != null) {
                        getString(Res.string.video_replacement_failed)
                    } else {
                        getString(Res.string.video_creation_failed_retry)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message ?: getString(Res.string.video_request_failed)
            } finally {
                jobStore.finishCreationRequest()
                busy = false
            }
        }
    }

    fun regenerateVideo() {
        if (!canCreate || busy || creationInProgress || activeJob) return
        jobId?.let(notifier::clearProgress)
        telemetry.action(ShareMediaAction.REGENERATE_CLICKED)
        jobStore.clear()
        previewAttemptedJobId = null
        message = null
        createVideo()
    }

    fun downloadVideoFor(activeJobId: Long) {
        if (busy) return
        scope.launch {
            busy = true
            message = null
            try {
                val nextPreview = analytics.videoAction("preview_download", reportErrors = false) {
                    downloadTripTimelineVideoPreview(downloadedPreview, activeJobId) { protectedJobId ->
                        val download = repository.getDownloadUrl(activeJobId).getOrThrow()
                        telemetry.observe(ShareMediaOperation.DOWNLOAD) {
                            exporter.download(download.downloadUrl, activeJobId, protectedJobId)
                        }
                    }
                }
                downloadedPreview = nextPreview
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                when ((error as? MapmoryApiException)?.code) {
                    "SHARE_VIDEO_NOT_READY" -> {
                        jobStore.updateStatus(ShareVideoStatus.RENDERING)
                        message = getString(Res.string.video_not_ready)
                    }
                    "SHARE_VIDEO_GENERATION_FAILED", "SHARE_VIDEO_JOB_NOT_FOUND" -> {
                        if (notificationOnly) {
                            message = getString(Res.string.video_notification_job_unavailable)
                        } else {
                            notifier.clearProgress(activeJobId)
                            jobStore.clear()
                            message = error.message ?: getString(Res.string.video_job_missing)
                        }
                    }
                    else -> {
                        val friendlyError = error.toUserFriendlyRemoteFailure()
                        message = if (friendlyError is MapmoryConnectionException) {
                            friendlyError.message
                        } else {
                            friendlyError.message ?: getString(Res.string.video_download_failed)
                        }
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    fun downloadVideo() {
        val activeJobId = jobId ?: return
        downloadVideoFor(activeJobId)
    }

    fun exportVideo(save: Boolean) {
        val downloadedVideo = video ?: return
        if (busy) return
        telemetry.action(if (save) ShareMediaAction.SAVE_CLICKED else ShareMediaAction.SHARE_CLICKED)
        scope.launch {
            busy = true
            message = null
            try {
                if (save) {
                    analytics.videoAction("save", reportErrors = false) {
                        telemetry.observe(ShareMediaOperation.SAVE) { exporter.save(downloadedVideo) }
                    }
                    snackbarHostState.showSnackbar(getString(Res.string.video_saved))
                } else {
                    analytics.videoAction("share_sheet", reportErrors = false) {
                        telemetry.observe(ShareMediaOperation.SHARE_SHEET) { exporter.share(downloadedVideo) }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message ?: getString(Res.string.video_export_failed)
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(jobId, status, busy) {
        if (status != ShareVideoStatus.COMPLETED) {
            if (previewAttemptedJobId == jobId) previewAttemptedJobId = null
        } else if (jobId != null && !busy && videoJobId != jobId && previewAttemptedJobId != jobId) {
            previewAttemptedJobId = jobId
            downloadVideoFor(jobId)
        }
    }

    Dialog(
        onDismissRequest = {
            when {
                showFullscreenPreview -> showFullscreenPreview = false
                !creationInProgress -> dismissDialog()
            }
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !creationInProgress,
            dismissOnClickOutside = false,
        ),
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(
                modifier = if (showFullscreenPreview) {
                    Modifier.fillMaxSize().background(Color.Black)
                } else {
                    Modifier.align(Alignment.Center).fillMaxWidth(0.92f).fillMaxHeight(dialogHeightFraction)
                        .then(if (showSample) Modifier.wrapContentHeight() else Modifier)
                        .background(TripRecordPalette.current.surface, RoundedCornerShape(28.dp))
                        .padding(horizontal = 16.dp, vertical = 18.dp)
                },
            ) {
                if (!showFullscreenPreview) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            stringResource(if (showSample) Res.string.video_title_sample else Res.string.video_title_timeline),
                            color = TripRecordPalette.current.headingText,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        TextButton(onClick = ::dismissDialog, enabled = !creationInProgress) {
                            Text(
                                stringResource(if (creationInProgress) Res.string.video_requesting_short else Res.string.video_close),
                                color = TripRecordPalette.current.secondaryText,
                            )
                        }
                    }
                }
                if (previewLayout) {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!showFullscreenPreview) {
                            Text(
                                stringResource(Res.string.video_preview),
                                color = TripRecordPalette.current.headingText,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        val preview = video
                        if (preview != null) {
                            if (!showFullscreenPreview && videoJobId != jobId && (busy || activeJob || creationInProgress)) {
                                Text(
                                    when {
                                        creationInProgress -> stringResource(Res.string.video_replacement_requesting)
                                        status == ShareVideoStatus.PENDING -> stringResource(Res.string.video_replacement_pending)
                                        status == ShareVideoStatus.RENDERING -> stringResource(Res.string.video_replacement_rendering)
                                        else -> stringResource(Res.string.video_replacement_preview_loading)
                                    },
                                    color = TripRecordPalette.current.secondaryText,
                                    fontSize = 12.sp,
                                )
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().height(4.dp),
                                    color = TripRecordPalette.current.primary,
                                    trackColor = TripRecordPalette.current.primary.copy(alpha = 0.16f),
                                )
                            }
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                TripTimelineVideoPreview(
                                    video = preview,
                                    modifier = Modifier.fillMaxSize(),
                                    onExpand = if (showFullscreenPreview) null else ({ showFullscreenPreview = true }),
                                    cornerRadius = if (showFullscreenPreview) 0.dp else 16.dp,
                                )
                                if (showFullscreenPreview) {
                                    TextButton(
                                        onClick = { showFullscreenPreview = false },
                                        modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                                    ) { Text(stringResource(Res.string.video_close), color = Color.White) }
                                }
                            }
                            if (!showFullscreenPreview) {
                                message?.let {
                                    Text(it, color = TripRecordPalette.current.secondaryText, fontSize = 12.sp)
                                }
                                if (
                                    shouldShowTripTimelineVideoRetryButton(
                                        jobId = jobId,
                                        status = status,
                                        videoJobId = videoJobId,
                                        previewAttemptedJobId = previewAttemptedJobId,
                                        busy = busy,
                                        hasFailureMessage = message != null,
                                    )
                                ) {
                                    OutlinedButton(
                                        onClick = { telemetry.action(ShareMediaAction.DOWNLOAD_RETRY_CLICKED); downloadVideo() },
                                        modifier = Modifier.fillMaxWidth().height(48.dp),
                                        shape = RoundedCornerShape(14.dp),
                                    ) { Text(stringResource(Res.string.video_reload_new_preview)) }
                                }
                                if (message == null && videoJobId != jobId && status == ShareVideoStatus.FAILED) {
                                    Text(
                                        stringResource(Res.string.video_replacement_failed),
                                        color = TripRecordPalette.current.secondaryText,
                                        fontSize = 12.sp,
                                    )
                                }
                                jobState.statusCheckError?.let {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(it, color = TripRecordPalette.current.secondaryText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                        TextButton(
                                            onClick = { telemetry.action(ShareMediaAction.STATUS_RETRY_CLICKED); jobStore.retryStatusCheck() },
                                        ) { Text(stringResource(Res.string.video_retry_check)) }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(
                                        onClick = { exportVideo(save = true) },
                                        enabled = !busy,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(14.dp),
                                    ) { Text(stringResource(Res.string.video_save_to_photos)) }
                                    Button(
                                        onClick = { exportVideo(save = false) },
                                        enabled = !busy,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = TripRecordPalette.current.primary),
                                    ) { Text(stringResource(Res.string.video_share), color = Color.White) }
                                }
                                if (!notificationOnly) {
                                    TextButton(
                                        onClick = { showStyleSheet = true },
                                        enabled = !busy && !creationInProgress && !activeJob,
                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                    ) { Text(stringResource(Res.string.video_change_style), color = TripRecordPalette.current.primary) }
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                if (busy) {
                                    LinearProgressIndicator(
                                        modifier = Modifier.fillMaxWidth().height(4.dp),
                                        color = TripRecordPalette.current.primary,
                                        trackColor = TripRecordPalette.current.primary.copy(alpha = 0.16f),
                                    )
                                }
                                Text(
                                    message ?: stringResource(if (busy) Res.string.video_preview_preparing else Res.string.video_preview_failed),
                                    color = TripRecordPalette.current.secondaryText,
                                    fontSize = 13.sp,
                                )
                                jobState.statusCheckError?.let {
                                    Text(it, color = TripRecordPalette.current.secondaryText, fontSize = 12.sp)
                                    TextButton(
                                        onClick = { telemetry.action(ShareMediaAction.STATUS_RETRY_CLICKED); jobStore.retryStatusCheck() },
                                    ) { Text(stringResource(Res.string.video_check_now)) }
                                }
                                if (!busy) {
                                    OutlinedButton(
                                        onClick = { telemetry.action(ShareMediaAction.DOWNLOAD_RETRY_CLICKED); downloadVideo() },
                                        modifier = Modifier.fillMaxWidth().height(48.dp),
                                        shape = RoundedCornerShape(14.dp),
                                    ) { Text(stringResource(Res.string.video_reload_preview)) }
                                }
                            }
                            if (status == ShareVideoStatus.COMPLETED && !notificationOnly) {
                                TextButton(
                                    onClick = { showStyleSheet = true },
                                    enabled = !busy && !creationInProgress && !activeJob,
                                    modifier = Modifier.fillMaxWidth().height(44.dp),
                                ) { Text(stringResource(Res.string.video_change_style), color = TripRecordPalette.current.primary) }
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.weight(1f, fill = !showSample).fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Spacer(Modifier.height(12.dp))
                        if (showSample) {
                            TripTimelineStyleSample(selectedStyle)
                            ShareVideoStyleSelector(
                                selectedStyle = selectedStyle,
                                enabled = !busy,
                                onSelect = { selectedStyle = it },
                                modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
                            )
                            if (!canCreate) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    when {
                                        retryCountryCount != null -> stringResource(Res.string.video_country_count_failed)
                                        countryCount == null -> stringResource(Res.string.video_country_count_loading)
                                        else -> stringResource(Res.string.video_country_count_unlock, countryCount)
                                    },
                                    color = TripRecordPalette.current.secondaryText,
                                    fontSize = 13.sp,
                                )
                                if (retryCountryCount != null) {
                                    TextButton(onClick = retryCountryCount) { Text(stringResource(Res.string.video_retry_check)) }
                                }
                            }
                        }
                        val statusMessage = when (status) {
                            ShareVideoStatus.PENDING -> stringResource(Res.string.video_pending)
                            ShareVideoStatus.RENDERING -> stringResource(Res.string.video_rendering)
                            ShareVideoStatus.COMPLETED -> null
                            ShareVideoStatus.FAILED -> stringResource(Res.string.video_failed)
                            null -> when {
                                creationInProgress -> stringResource(Res.string.video_requesting)
                                jobId != null -> stringResource(Res.string.video_restoring_job)
                                else -> null
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            statusMessage?.let {
                                Text(it, color = TripRecordPalette.current.secondaryText, fontSize = 14.sp)
                            }
                            if (busy || activeJob) {
                                if (activeJob && startedAtEpochMillis != null) {
                                    val elapsedSeconds = ((nowEpochMillis - startedAtEpochMillis).coerceAtLeast(0L) / 1_000L)
                                    Text(
                                        stringResource(
                                            Res.string.video_elapsed,
                                            "${elapsedSeconds / 60}:${(elapsedSeconds % 60).toString().padStart(2, '0')}",
                                        ),
                                        color = TripRecordPalette.current.secondaryText,
                                        fontSize = 12.sp,
                                    )
                                }
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().height(4.dp),
                                    color = TripRecordPalette.current.primary,
                                    trackColor = TripRecordPalette.current.primary.copy(alpha = 0.16f),
                                )
                            }
                        }
                        message?.let {
                            Text(it, color = TripRecordPalette.current.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
                        }
                        jobState.statusCheckError?.let {
                            Text(it, color = TripRecordPalette.current.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
                            OutlinedButton(
                                onClick = { telemetry.action(ShareMediaAction.STATUS_RETRY_CLICKED); jobStore.retryStatusCheck() },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                            ) { Text(stringResource(Res.string.video_check_now)) }
                        }
                        if (status == ShareVideoStatus.PENDING || status == ShareVideoStatus.RENDERING) {
                            Text(
                                stringResource(Res.string.video_creation_continues),
                                color = TripRecordPalette.current.secondaryText,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                    if (showSample) {
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = ::createVideo,
                            enabled = canCreate && !busy,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TripRecordPalette.current.primary),
                        ) {
                            Text(
                                when {
                                    status == ShareVideoStatus.FAILED -> stringResource(Res.string.video_retry_style)
                                    jobId == null -> stringResource(Res.string.video_create_style)
                                    else -> stringResource(Res.string.video_retry)
                                },
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
            if (!showFullscreenPreview) {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(horizontal = 24.dp).navigationBarsPadding(),
                )
            }
        }
    }

    if (showStyleSheet && !notificationOnly) {
        ModalBottomSheet(
            onDismissRequest = { showStyleSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = TripRecordPalette.current.surface,
            contentColor = TripRecordPalette.current.headingText,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp).padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(Res.string.video_style), color = TripRecordPalette.current.headingText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(Res.string.video_replacement_keep_current),
                    color = TripRecordPalette.current.secondaryText,
                    fontSize = 13.sp,
                )
                TripTimelineStyleSample(selectedStyle)
                ShareVideoStyleSelector(
                    selectedStyle = selectedStyle,
                    enabled = !busy && !creationInProgress && !activeJob,
                    onSelect = { selectedStyle = it },
                    compact = true,
                )
                if (!canCreate) {
                    Text(
                        if (countryCount == null) stringResource(Res.string.video_country_count_required)
                        else stringResource(Res.string.video_country_count_requirement),
                        color = TripRecordPalette.current.secondaryText,
                        fontSize = 13.sp,
                    )
                    if (retryCountryCount != null) TextButton(onClick = retryCountryCount) { Text(stringResource(Res.string.video_retry_check)) }
                }
                Button(
                    onClick = {
                        showStyleSheet = false
                        regenerateVideo()
                    },
                    enabled = canCreate && !busy && !creationInProgress && !activeJob,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TripRecordPalette.current.primary),
                ) {
                    Text(stringResource(Res.string.video_create_new_style), color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

internal val ShareVideoStyle.previewLabel: String
    @Composable get() = stringResource(
        when (this) {
            ShareVideoStyle.CLASSIC -> Res.string.video_style_classic
            ShareVideoStyle.ZOOM -> Res.string.video_style_zoom
            ShareVideoStyle.ORBIT -> Res.string.video_style_orbit
            ShareVideoStyle.HORIZON -> Res.string.video_style_horizon
        },
    )

@Composable
private fun ShareVideoStyleSelector(
    selectedStyle: ShareVideoStyle,
    enabled: Boolean,
    onSelect: (ShareVideoStyle) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
        Text(
            stringResource(if (compact) Res.string.video_style else Res.string.video_style_select),
            color = TripRecordPalette.current.headingText,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShareVideoStyleOption(ShareVideoStyle.CLASSIC, selectedStyle, enabled, onSelect, Modifier.weight(1f))
            ShareVideoStyleOption(ShareVideoStyle.ZOOM, selectedStyle, enabled, onSelect, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShareVideoStyleOption(ShareVideoStyle.ORBIT, selectedStyle, enabled, onSelect, Modifier.weight(1f))
            ShareVideoStyleOption(ShareVideoStyle.HORIZON, selectedStyle, enabled, onSelect, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ShareVideoStyleOption(
    style: ShareVideoStyle,
    selectedStyle: ShareVideoStyle,
    enabled: Boolean,
    onSelect: (ShareVideoStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    val selected = style == selectedStyle
    val styleLabel = style.previewLabel
    val chooseStyleLabel = stringResource(Res.string.video_style_choose_description, styleLabel)
    Box(
        modifier = modifier.height(48.dp)
            .clip(shape)
            .background(if (selected) TripRecordPalette.current.primary else TripRecordPalette.current.surface)
            .border(
                BorderStroke(1.dp, if (selected) TripRecordPalette.current.primary else TripRecordPalette.current.border),
                shape,
            )
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = { onSelect(style) },
            )
            .semantics { contentDescription = chooseStyleLabel },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            styleLabel,
            color = if (selected) Color.White else TripRecordPalette.current.headingText,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}
