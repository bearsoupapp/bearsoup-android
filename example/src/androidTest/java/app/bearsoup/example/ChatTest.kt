package app.bearsoup.example

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * Needs the help center at bearsoupHost, with a project whose plan includes
 * the SDK. Locally: adb reverse tcp:3002 tcp:3002 and tcp:4000 tcp:4000, then
 * ./gradlew :example:connectedDebugAndroidTest -PbearsoupProject=... -PbearsoupHost=http://<project>.localhost:3002
 */
@RunWith(AndroidJUnit4::class)
class ChatTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val support = Pattern.compile("Falar com o suporte.*")

    @Test
    fun opensSendsClosesAndCountsTheReply() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.startActivity(
            context.packageManager.getLaunchIntentForPackage(context.packageName)!!
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        assertNotNull("the app didn't open", device.wait(Until.findObject(By.text(support)), 30_000))

        // The example opens the chat with the question in the field: the person sends it.
        device.findObject(By.text("Perguntar sobre exportação")).click()
        // The chat follows the device's language.
        val send = device.wait(Until.findObject(By.text(Pattern.compile("Enviar|Send"))), 30_000)
        assertNotNull("the chat didn't load", send)
        send.click()
        assertNotNull(
            "the message didn't show up",
            device.wait(Until.findObject(By.text("Como exporto meus relatórios?")), 15_000),
        )

        close()
        // The AI replies with the chat closed: the count arrives through the hidden page.
        assertNotNull(
            "no unread count",
            device.wait(Until.findObject(By.text(Pattern.compile("Falar com o suporte, \\d+"))), 60_000),
        )

        // Again, in the same WebView: the conversation is still there.
        device.findObject(By.text(support)).click()
        assertNotNull(device.wait(Until.findObject(By.text("Como exporto meus relatórios?")), 15_000))
        close()
        assertNotNull("the count didn't reset", device.wait(Until.findObject(By.text("Falar com o suporte")), 15_000))
    }

    private fun close() {
        val button = device.wait(Until.findObject(By.text(Pattern.compile("Fechar|Close"))), 5_000)
        if (button != null) button.click() else device.pressBack()
        device.wait(Until.findObject(By.text(support)), 10_000)
    }
}
