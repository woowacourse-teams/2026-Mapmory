package com.mapmory.android

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.mapmory.shared.app.*
import com.mapmory.shared.data.settings.isPhotoRecordCompletionNotificationEnabled
import kotlinx.coroutines.flow.first

/** The process-wide container is shared by the worker and UI to avoid duplicate upload queues. */
internal class AndroidBackgroundSaveExecution(private val context: Context, namespace: String) : BackgroundSaveExecution {
    override val store = AndroidBackgroundSaveStore(context, namespace)
    override fun attach(saver: BackgroundTripRecordSaver) {
        if (saver.saves.value.any { it.status == BackgroundSaveStatus.QUEUED }) onQueued()
    }
    override fun onQueued() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "trip-record-uploads", ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<UploadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }
    override suspend fun <T> run(block: suspend () -> T): T = block()
    override fun onProgress(save: BackgroundTripRecordSave) {
        if (isPhotoRecordCompletionNotificationEnabled(context) && canNotify() && !isMapmoryAppInForeground(context)) {
            manager().notify(UploadNotificationId, notification(context, save.title, context.getString(R.string.platform_photo_upload_progress, save.progressPercent.toString()), save.progressPercent))
        }
    }
    override fun onCompleted(save: BackgroundTripRecordSave, recordId: Long, serverPushRequested: Boolean) {
        if (serverPushRequested) return
        if (isPhotoRecordCompletionNotificationEnabled(context) && canNotify() && !isMapmoryAppInForeground(context)) manager().notify(
            save.id.hashCode(),
            notification(context, context.getString(R.string.platform_photo_upload_complete), context.getString(R.string.platform_photo_upload_record_saved, save.locationName), null, recordId),
        )
    }
    private fun manager() = context.getSystemService(NotificationManager::class.java)
    private fun canNotify() = Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}

internal fun isMapmoryAppInForeground(context: Context): Boolean {
    val process = ActivityManager.RunningAppProcessInfo()
    ActivityManager.getMyMemoryState(process)
    // A foreground service has IMPORTANCE_FOREGROUND_SERVICE, not FOREGROUND.
    return process.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ||
        process.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
}

class UploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        setForeground(ForegroundInfo(
            UploadNotificationId,
            notification(applicationContext, applicationContext.getString(R.string.platform_photo_upload_title), applicationContext.getString(R.string.platform_photo_upload_record_in_progress), 0),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        ))
        val saver = UploadContainer.get(applicationContext).backgroundTripRecordSaver
        val terminal = saver.saves.first { saves -> saves.all { it.status == BackgroundSaveStatus.FAILED } }
        return if (terminal.isEmpty()) Result.success() else Result.failure()
    }
}

private const val UploadNotificationId = 31001
private const val UploadChannel = "trip-record-uploads"
private fun notification(
    context: Context,
    title: String,
    text: String,
    progress: Int?,
    recordId: Long? = null,
): Notification {
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(UploadChannel, context.getString(R.string.platform_photo_upload_title), NotificationManager.IMPORTANCE_LOW),
    )
    val launchIntent = Intent(context, MainActivity::class.java)
    if (recordId != null) {
        launchIntent.action = com.mapmory.shared.MapmoryNotificationIntent.ACTION_OPEN_RECORD
        launchIntent.putExtra(com.mapmory.shared.MapmoryNotificationIntent.EXTRA_RECORD_ID, recordId)
        launchIntent.data = Uri.parse("mapmory://notification/record/$recordId")
    }
    val intent = PendingIntent.getActivity(
        context,
        recordId?.hashCode() ?: 0,
        launchIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    return NotificationCompat.Builder(context, UploadChannel)
        .setSmallIcon(android.R.drawable.stat_sys_upload)
        .setContentTitle(title).setContentText(text).setContentIntent(intent)
        .setOnlyAlertOnce(true).setOngoing(progress != null).setAutoCancel(progress == null)
        .apply { if (progress != null) setProgress(100, progress, progress == 0) }
        .build()
}
