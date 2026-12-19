@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.mapmory.shared.presentation.triprecord.share

import com.mapmory.shared.localization.localizedPlatformString
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusNotDetermined
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import com.mapmory.shared.data.settings.isTravelVideoCompletionNotificationEnabled

@Composable
internal actual fun rememberTripTimelineVideoNotifier(): TripTimelineVideoNotifier =
    remember { IosTripTimelineVideoNotifier() }

private class IosTripTimelineVideoNotifier : TripTimelineVideoNotifier {
    private val center = UNUserNotificationCenter.currentNotificationCenter()

    override suspend fun requestPermissionIfNeeded() {
        if (isTravelVideoCompletionNotificationEnabled()) {
            suspendCancellableCoroutine<Unit> { continuation ->
                center.getNotificationSettingsWithCompletionHandler { settings ->
                    if (settings?.authorizationStatus == UNAuthorizationStatusNotDetermined) {
                        center.requestAuthorizationWithOptions(
                            UNAuthorizationOptionAlert or UNAuthorizationOptionSound,
                        ) { _, _ ->
                            if (continuation.isActive) continuation.resume(Unit)
                        }
                    } else if (continuation.isActive) {
                        continuation.resume(Unit)
                    }
                }
            }
        }
        com.mapmory.shared.awaitIosPushPermissionRefresh()
    }

    override fun showProgress(jobId: Long) {
        if (!isTravelVideoCompletionNotificationEnabled()) return
        clearProgress(jobId)
        val content = UNMutableNotificationContent().apply {
            setTitle(localizedPlatformString("notification_trip_video_creating"))
            setBody(localizedPlatformString("notification_trip_video_creating_check_body"))
        }
        center.addNotificationRequest(
            UNNotificationRequest.requestWithIdentifier(progressIdentifier(jobId), content, null),
        ) { _ -> }
    }

    override fun clearProgress(jobId: Long) {
        val identifier = progressIdentifier(jobId)
        center.removeDeliveredNotificationsWithIdentifiers(listOf(identifier))
        center.removePendingNotificationRequestsWithIdentifiers(listOf(identifier))
    }

    override suspend fun showReady(jobId: Long): Boolean {
        if (!isTravelVideoCompletionNotificationEnabled()) return false
        return suspendCancellableCoroutine { continuation ->
            center.getNotificationSettingsWithCompletionHandler { settings ->
                val authorized = settings?.authorizationStatus == UNAuthorizationStatusAuthorized ||
                    settings?.authorizationStatus == UNAuthorizationStatusProvisional
                if (!authorized) {
                    continuation.resume(false)
                    return@getNotificationSettingsWithCompletionHandler
                }

                clearProgress(jobId)
                val content = UNMutableNotificationContent().apply {
                    setUserInfo(mapOf("type" to "VIDEO_COMPLETED", "jobId" to jobId.toString()))
                    setTitle(localizedPlatformString("notification_trip_video_ready"))
                    setBody(localizedPlatformString("notification_trip_video_ready_body"))
                    setSound(platform.UserNotifications.UNNotificationSound.defaultSound())
                }
                center.addNotificationRequest(
                    UNNotificationRequest.requestWithIdentifier("share-video-$jobId", content, null),
                ) { error ->
                    if (continuation.isActive) continuation.resume(error == null)
                }
            }
        }
    }

    private fun progressIdentifier(jobId: Long) = "share-video-progress-$jobId"
}
