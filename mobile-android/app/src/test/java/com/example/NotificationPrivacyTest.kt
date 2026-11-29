package com.example

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import com.example.util.NotificationHelper
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotificationPrivacyTest {
    @Test
    fun sensitiveNotificationKeepsDetailsInPrivateVersion() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
        val title = "Sentetik öğrenci bildirimi"
        val details = "Sentetik sağlık bilgisi"
        val notificationId = 4321

        NotificationHelper.showPushNotification(
            context = context,
            title = title,
            message = details,
            channelId = NotificationHelper.CHANNEL_HEALTH_DAILY,
            targetScreen = "MEDICINE",
            payloadId = "synthetic-record",
            notificationId = notificationId,
        )

        val notification = manager.activeNotifications.single { it.id == notificationId }.notification
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertEquals(title, notification.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertEquals(details, notification.extras.getCharSequence(Notification.EXTRA_TEXT))
        val publicVersion = requireNotNull(notification.publicVersion)
        assertEquals(context.getString(R.string.app_name), publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertEquals(
            context.getString(R.string.notification_public_message),
            publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT),
        )
        assertEquals(notification.contentIntent, publicVersion.contentIntent)
        val navigation = requireNotNull(shadowOf(requireNotNull(notification.contentIntent)).savedIntent)
        assertEquals("MEDICINE", navigation.getStringExtra(NotificationHelper.EXTRA_TARGET_SCREEN))
        assertEquals("synthetic-record", navigation.getStringExtra(NotificationHelper.EXTRA_PAYLOAD_ID))
        val channels = listOf(
            NotificationHelper.CHANNEL_ANNOUNCEMENT,
            NotificationHelper.CHANNEL_ATTENDANCE,
            NotificationHelper.CHANNEL_FINANCE,
            NotificationHelper.CHANNEL_MESSAGES,
            NotificationHelper.CHANNEL_HEALTH_DAILY,
            NotificationHelper.CHANNEL_ACADEMIC,
        )
        for (channel in channels) {
            val createdChannel = requireNotNull(manager.getNotificationChannel(channel))
            assertEquals(Notification.VISIBILITY_PRIVATE, createdChannel.lockscreenVisibility)
        }
    }
}
