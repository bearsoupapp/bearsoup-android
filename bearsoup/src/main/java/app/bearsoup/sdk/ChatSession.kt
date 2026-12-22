package app.bearsoup.sdk

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

internal const val TAG = "Bearsoup"

/**
 * A project's chat: a single WebView, created when first needed and kept
 * alive, so the unread counter keeps working while the chat is closed. Like
 * the iOS SDK, it holds what the app sent until the page is ready and resends
 * identity and device on every load. Main thread only.
 */
internal class ChatSession(private val app: Context, val address: ChatAddress) {
    private val prefs = app.getSharedPreferences("bearsoup", Context.MODE_PRIVATE)

    /** One per project: if the app switches projects, the flag doesn't carry over. */
    private val knownKey = "known.${address.origin}"

    /** Resent on every page load, as the website does on every page it opens. */
    var identity: Identity? = null
        private set

    /** Also on every load: the page registers the device with its session. */
    var pushDevice: PushDevice? = null
        private set

    var unreadCount = 0
        private set

    /** Called when the count changes. */
    var onUnreadChange: ((Int) -> Unit)? = null

    /** The page asked to close (its close button, or the back gesture). */
    var onClose: (() -> Unit)? = null

    /** The page loaded and answered: the screen hides its spinner. */
    var onReadyChange: ((Boolean) -> Unit)? = null

    /** The page is dark: the screen matches it, with light icons on the bars. */
    var isDark = false
        private set(value) {
            field = value
            onThemeChange?.invoke(value)
        }

    var onThemeChange: ((Boolean) -> Unit)? = null

    /** Where things that need a screen go: the file picker. */
    var screen: ChatActivity? = null

    var isReady = false
        private set(value) {
            field = value
            onReadyChange?.invoke(value)
        }

    private val waiting = mutableListOf<AppMessage>()
    private var opening: OpenTarget? = null

    /** The WebView's context: the app's while hidden, the screen's when shown. */
    private val context = MutableContextWrapper(app)
    var webView: WebView? = null
        private set

    /** Has chatted on this device before. */
    private val isKnown get() = prefs.getBoolean(knownKey, false)

    // region Page

    /** People who chatted before get the page at launch, for the unread counter. */
    fun restore() {
        if (isKnown) mount()
    }

    /** Creates the WebView and loads the chat, if it isn't there yet. */
    fun mount(): WebView = webView ?: createWebView().also {
        webView = it
        isReady = false
        it.loadUrl(address.chatUrl)
    }

    fun send(message: AppMessage) {
        val view = webView
        if (isReady && view != null) view.evaluateJavascript(message.script(), null)
        else waiting += message
        mount()
    }

    fun identify(identity: Identity) {
        this.identity = identity
        waiting.removeAll { it is AppMessage.Identify }
        send(AppMessage.Identify(identity))
    }

    /** Doesn't load the chat by itself: goes with the next load, if any. */
    fun setPushDevice(device: PushDevice) {
        val same = device == pushDevice
        pushDevice = device
        if (!same && webView != null) send(AppMessage.Push(device))
    }

    fun logout() {
        identity = null
        waiting.removeAll { it is AppMessage.Identify }
        // No page and no past conversation: nothing to forget in there.
        if (webView != null) send(AppMessage.Logout)
        prefs.edit().remove(knownKey).apply()
        setUnread(0)
    }

    /** Called before the screen opens: sent once it's on screen. */
    fun willPresent(target: OpenTarget) {
        opening = target
        mount()
    }

    /** The screen is up: now the page can focus the message field. */
    fun didPresent() {
        val target = opening ?: return
        opening = null
        send(AppMessage.Open(target))
    }

    fun didDismiss() {
        send(AppMessage.Closed)
    }

    /** Moves the WebView into a screen, or back to the app's context. */
    fun attach(activity: ChatActivity?) {
        screen = activity
        context.baseContext = activity ?: app
        (webView?.parent as? ViewGroup)?.removeView(webView)
    }

    // endregion

    // region Bridge to the page

    /** A page message, already checked to come from the project's help center. */
    fun receive(json: String) {
        when (val message = PageMessage.read(json)) {
            PageMessage.Ready -> {
                isReady = true
                // The page reloaded: what it knew about the person stayed in
                // the previous one.
                val pending = waiting.filter { it !is AppMessage.Identify && it !is AppMessage.Push }
                waiting.clear()
                identity?.let { send(AppMessage.Identify(it)) }
                pushDevice?.let { send(AppMessage.Push(it)) }
                pending.forEach(::send)
            }
            PageMessage.Close -> onClose?.invoke()
            is PageMessage.Unread -> setUnread(message.count)
            is PageMessage.Known -> prefs.edit().apply {
                if (message.known) putBoolean(knownKey, true) else remove(knownKey)
            }.apply()
            is PageMessage.Warning -> Log.w(TAG, "[Bearsoup] ${explain(message.text)}")
            is PageMessage.Theme -> isDark = message.isDark
            is PageMessage.File -> openOutside(message.url)
            null -> Unit
        }
    }

    private fun setUnread(count: Int) {
        if (count == unreadCount) return
        unreadCount = count
        onUnreadChange?.invoke(count)
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun createWebView(): WebView {
        val view = WebView(context)
        view.settings.apply {
            javaScriptEnabled = true
            // The visitor's token lives in the page's localStorage: it must last.
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            // target="_blank" and window.open navigate here instead, where
            // the link policy sends them to the browser.
            setSupportMultipleWindows(false)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            // Only our page talks to the app, never a site opened by mistake.
            WebViewCompat.addWebMessageListener(view, "BearsoupAndroid", setOf(address.origin)) { _, message, _, isMainFrame, _ ->
                val data = message.data
                if (isMainFrame && data != null) receive(data)
            }
        } else {
            // Old WebViews: same name and shape, checked against the page's
            // address on the main thread.
            view.addJavascriptInterface(LegacyBridge(this), "BearsoupAndroid")
        }
        view.webViewClient = Client()
        view.webChromeClient = Chrome()
        view.setDownloadListener { url, _, _, _, _ -> openOutside(url) }
        WebView.setWebContentsDebuggingEnabled(app.isDebuggable())
        return view
    }

    /** The system ended the page (memory): load it again, keeping the queue. */
    private fun reload() {
        val old = webView ?: return
        (old.parent as? ViewGroup)?.removeView(old)
        old.destroy()
        webView = null
        mount()
        screen?.show(this)
    }

    private fun openOutside(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            (screen ?: app).startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Log.w(TAG, "[Bearsoup] no app can open $url")
        }
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            when (address.linkPolicy(request.url.toString(), request.isForMainFrame)) {
                LinkPolicy.ALLOW -> false
                LinkPolicy.OPEN_OUTSIDE -> {
                    openOutside(request.url.toString())
                    true
                }
                LinkPolicy.IGNORE -> true
            }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            // A new page: everything waits for its "ready".
            if (view == webView) isReady = false
        }

        override fun onPageFinished(view: WebView, url: String?) {
            // onPageStarted can arrive after the page already said "ready", and
            // would wipe it out: ask again. The page sets bearsoupApp right
            // before sending "ready", so it can only answer once it is listening.
            if (view != webView || isReady || !address.isOwn(url)) return
            view.evaluateJavascript("!!window.bearsoupApp") { listening ->
                if (listening == "true" && view == webView && !isReady) receive("""{"bearsoup":"ready"}""")
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame)
                Log.w(TAG, "[Bearsoup] couldn't load the chat: ${error.description}")
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view == webView) reload() else view.destroy()
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onShowFileChooser(
            webView: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams,
        ): Boolean = screen?.chooseFiles(callback, params) ?: false
    }

    private class LegacyBridge(private val session: ChatSession) {
        @JavascriptInterface
        fun postMessage(json: String) {
            val view = session.webView ?: return
            view.post {
                if (session.address.isOwn(view.url)) session.receive(json)
            }
        }
    }
}

private fun Context.isDebuggable(): Boolean =
    applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
