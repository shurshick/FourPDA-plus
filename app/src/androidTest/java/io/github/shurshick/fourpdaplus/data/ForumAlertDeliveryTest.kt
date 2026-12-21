package io.github.shurshick.fourpdaplus.data

import android.app.Notification
import android.app.NotificationManager
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import io.github.shurshick.fourpdaplus.FourPdaApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test

class ForumAlertDeliveryTest {
    @Test
    fun deliversPrivateNotificationsOnSeparateChannels() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("notificationDelivery") == "true")
        val app = instrumentation.targetContext.applicationContext as FourPdaApp
        assumeTrue(app.canPostForumAlerts())
        val manager = app.getSystemService(NotificationManager::class.java)
        val targets = mapOf(
            AlertSource.Qms to qmsPage(),
            AlertSource.Mentions to Site.mentions,
            AlertSource.Favorites to PageKey(PageKind.Favorites, favoritesUrl.toString()),
        )
        try {
            targets.forEach { (source, target) -> app.alerts.post(source, listOf(AlertEvent("1", target))) }
            SystemClock.sleep(550)
            for ((source, _) in targets) {
                val delivered = requireNotNull(manager.activeNotifications.firstOrNull { it.id == source.id })
                assertEquals(Notification.VISIBILITY_PRIVATE, delivered.notification.visibility)
                assertNotNull(delivered.notification.contentIntent)
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    assertNotNull(manager.getNotificationChannel(delivered.notification.channelId))
                }
            }
        } finally {
            targets.keys.forEach { manager.cancel(it.id) }
        }
    }
}
