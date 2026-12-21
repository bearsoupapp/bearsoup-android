package app.bearsoup.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.bearsoup.sdk.Bearsoup
import java.io.Closeable

class MainActivity : ComponentActivity() {
    private var unread: Closeable? = null
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        title = "Início"

        val support = button("Falar com o suporte") { Bearsoup.present(this) }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 48, 48, 48)
            addView(TextView(this@MainActivity).apply {
                text = "Exemplo"
                textSize = 28f
                setPadding(0, 0, 0, 32)
            })
            addView(support)
            addView(button("Perguntar sobre exportação") {
                Bearsoup.present(this@MainActivity, message = "Como exporto meus relatórios?", screen = "Relatórios")
            })
            addView(button("Ativar notificações") {
                if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                Bearsoup.createChannel(this@MainActivity)
            })
            addView(button("Sair") { Bearsoup.logout() })
        }
        ViewCompat.setOnApplyWindowInsetsListener(layout) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(48, bars.top + 48, 48, bars.bottom + 48)
            insets
        }
        setContentView(layout)

        // The unread count shows up in the button's text and accessibility label.
        fun show(count: Int) {
            support.text = if (count > 0) "Falar com o suporte, $count" else "Falar com o suporte"
        }
        show(Bearsoup.unreadCount)
        unread = Bearsoup.addUnreadListener(::show)

        Bearsoup.handleNotification(this, intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Bearsoup.handleNotification(this, intent)
    }

    override fun onDestroy() {
        unread?.close()
        super.onDestroy()
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }
}
