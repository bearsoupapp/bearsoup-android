package app.bearsoup.sdk

import android.content.ActivityNotFoundException
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * The chat screen: the session's WebView, with a spinner until it loads. The
 * WebView goes back to the session on close and stays alive for next time.
 * Opened by [Bearsoup.present]; not meant to be started directly.
 */
class ChatActivity : ComponentActivity() {
    private var session: ChatSession? = null
    private lateinit var container: FrameLayout
    private lateinit var spinner: ProgressBar
    private var pendingFiles: ValueCallback<Array<Uri>>? = null

    private val pickFiles = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        pendingFiles?.onReceiveValue(FileChooserParams.parseResult(result.resultCode, result.data))
        pendingFiles = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The page draws its own header: dark icons on it, edge to edge.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val session = Bearsoup.session
        if (session == null) {
            finish()
            return
        }
        this.session = session

        container = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        spinner = ProgressBar(this).apply { isIndeterminate = true }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(container, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(spinner, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        }
        // Keeps the page clear of the bars, the cutout and the keyboard: with
        // edge to edge, adjustResize alone no longer shrinks the window.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard.bottom))
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)

        Bearsoup.screen = this
        show(session)
        onBackPressedDispatcher.addCallback(this) { finish() }
        // Only once on screen: opening, the page focuses the message field.
        if (savedInstanceState == null) root.post { session.didPresent() }
    }

    /** Puts the session's WebView on this screen (again, if the page restarted). */
    internal fun show(session: ChatSession) {
        val view = session.mount()
        session.attach(this)
        container.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        session.onReadyChange = { ready -> spinner.visibility = if (ready) View.GONE else View.VISIBLE }
        session.onClose = { finish() }
        spinner.visibility = if (session.isReady) View.GONE else View.VISIBLE
    }

    internal fun chooseFiles(callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
        pendingFiles?.onReceiveValue(null)
        pendingFiles = callback
        return try {
            pickFiles.launch(params.createIntent())
            true
        } catch (_: ActivityNotFoundException) {
            pendingFiles = null
            false
        }
    }

    override fun onDestroy() {
        pendingFiles?.onReceiveValue(null)
        pendingFiles = null
        session?.let { session ->
            if (session.screen == this) {
                session.onReadyChange = null
                session.onClose = null
                session.attach(null)
            }
            if (isFinishing) session.didDismiss()
        }
        if (Bearsoup.screen == this) Bearsoup.screen = null
        super.onDestroy()
    }
}
