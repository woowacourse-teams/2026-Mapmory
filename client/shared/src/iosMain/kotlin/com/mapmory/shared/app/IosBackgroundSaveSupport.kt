@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.mapmory.shared.app

import com.mapmory.shared.localization.localizedPlatformString
import platform.UserNotifications.*
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationState.UIApplicationStateBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import com.mapmory.shared.data.settings.isPhotoRecordCompletionNotificationEnabled

internal var iosBackgroundSaves: kotlinx.coroutines.flow.StateFlow<List<BackgroundTripRecordSave>>? = null

class IosBackgroundSaveExecution(namespace: String) : BackgroundSaveExecution {
    override fun attach(saver: BackgroundTripRecordSaver) { iosBackgroundSaves = saver.saves }
    private var lastNotificationBucket = -1
    override fun onProgress(save: BackgroundTripRecordSave) {
        if (!isPhotoRecordCompletionNotificationEnabled() ||
            !shouldSendUploadNotification(UIApplication.sharedApplication.applicationState)
        ) return
        val bucket = save.progressPercent / 20
        if (bucket == lastNotificationBucket) return
        lastNotificationBucket = bucket
        val content = UNMutableNotificationContent().apply {
            setTitle(save.title)
            setBody(localizedPlatformString("photo_upload_progress", save.progressPercent.toString()))
        }
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(
            UNNotificationRequest.requestWithIdentifier("record-progress", content, null),
        ) { _ -> }
    }
    override val store = IosBackgroundSaveStore(namespace)
    override fun onQueued() {
        if (!isPhotoRecordCompletionNotificationEnabled()) return
        val center = UNUserNotificationCenter.currentNotificationCenter()
        center.getNotificationSettingsWithCompletionHandler { settings ->
            if (settings?.authorizationStatus == UNAuthorizationStatusNotDetermined) {
                center.requestAuthorizationWithOptions(
                    UNAuthorizationOptionAlert or UNAuthorizationOptionSound,
                ) { _, _ -> com.mapmory.shared.refreshIosPushPermission() }
            }
        }
    }
    override fun onCompleted(save: BackgroundTripRecordSave, recordId: Long, serverPushRequested: Boolean) {
        lastNotificationBucket = -1
        UNUserNotificationCenter.currentNotificationCenter().removeDeliveredNotificationsWithIdentifiers(listOf("record-progress"))
        if (serverPushRequested || !isPhotoRecordCompletionNotificationEnabled() ||
            !shouldSendUploadNotification(UIApplication.sharedApplication.applicationState)
        ) return
        val content = UNMutableNotificationContent().apply {
            setUserInfo(mapOf("type" to "PHOTO_RECORD_COMPLETED", "recordId" to recordId.toString()))
            setTitle(localizedPlatformString("photo_upload_complete"))
            setBody(localizedPlatformString("photo_upload_record_saved", save.locationName))
            setSound(UNNotificationSound.defaultSound())
        }
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(
            UNNotificationRequest.requestWithIdentifier("record-${save.id}", content, null),
        ) { _ -> }
    }

    override suspend fun <T> run(block: suspend () -> T): T = withContext(Dispatchers.Main) {
        val application = UIApplication.sharedApplication
        var taskIdentifier = UIBackgroundTaskInvalid
        taskIdentifier = application.beginBackgroundTaskWithName(
            taskName = "Mapmory trip record upload",
            expirationHandler = {
                if (taskIdentifier != UIBackgroundTaskInvalid) {
                    application.endBackgroundTask(taskIdentifier)
                    taskIdentifier = UIBackgroundTaskInvalid
                }
            },
        )
        try {
            block()
        } finally {
            if (taskIdentifier != UIBackgroundTaskInvalid) {
                application.endBackgroundTask(taskIdentifier)
            }
        }
    }
}

// Permission prompts and the app switcher can make a still-visible app inactive.
internal fun shouldSendUploadNotification(state: UIApplicationState): Boolean =
    state == UIApplicationStateBackground
