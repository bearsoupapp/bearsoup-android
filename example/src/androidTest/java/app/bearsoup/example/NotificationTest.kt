package app.bearsoup.example

import android.app.NotificationManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.bearsoup.sdk.Bearsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A push that arrives with the app open, as FirebaseMessagingService hands it over. */
@RunWith(AndroidJUnit4::class)
class NotificationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Test
    fun showsBearsoupPushesOnItsChannelAndIgnoresOthers() {
        if (Build.VERSION.SDK_INT >= 33)
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, "android.permission.POST_NOTIFICATIONS")
        manager.cancelAll()

        val data = mapOf("bearsoup" to """{"conversation":"0b5c4a9e-1d2f-4e3a-9b8c-7d6e5f4a3b2c"}""")
        assertTrue(Bearsoup.isBearsoupNotification(data))
        assertTrue(Bearsoup.showNotification(context, "Lia", "Pelo menu Relatórios.", data))

        // Posting reaches the system asynchronously.
        val shown = (1..30).firstNotNullOfOrNull {
            manager.activeNotifications.firstOrNull { it.tag == "bearsoup" } ?: run { Thread.sleep(100); null }
        }!!
        assertEquals(Bearsoup.NOTIFICATION_CHANNEL, shown.notification.channelId)
        assertEquals("Lia", shown.notification.extras.getString("android.title"))

        // Someone else's push: left for the app.
        assertFalse(Bearsoup.showNotification(context, "Promo", "50% off", mapOf("campaign" to "x")))
        assertEquals(1, manager.activeNotifications.count { it.packageName == context.packageName })
        manager.cancelAll()
    }
}
