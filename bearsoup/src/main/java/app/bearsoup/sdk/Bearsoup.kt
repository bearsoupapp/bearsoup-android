package app.bearsoup.sdk

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.io.Closeable
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The Bearsoup chat inside your app: your help center's AI and your team, in
 * the same conversation as on your website.
 *
 * ```kotlin
 * Bearsoup.configure(this, project = "acme")
 * Bearsoup.identify(BearsoupUser(id = "42", email = "ana@acme.com", name = "Ana"))
 * Bearsoup.present(activity)
 * ```
 *
 * Call it from the main thread; push methods can be called from any thread.
 */
object Bearsoup {
    const val VERSION = "0.1.0"

    /** The notification channel replies arrive on. Created by [showNotification]. */
    const val NOTIFICATION_CHANNEL = "bearsoup"

    /** The data key of Bearsoup pushes and of the intents they open. */
    private const val DATA_KEY = "bearsoup"

    internal var session: ChatSession? = null
        private set
    internal var screen: ChatActivity? = null

    private val main = Handler(Looper.getMainLooper())
    private val unreadListeners = CopyOnWriteArraySet<UnreadListener>()

    /** Follows the number of replies the person hasn't seen. */
    fun interface UnreadListener {
        fun onUnreadCountChanged(count: Int)
    }

    /**
     * Sets up the chat for your project. Call it once, in `Application.onCreate`.
     *
     * @param project Your project's slug, as in `acme.bearsoup.app`.
     * @param host Your help center's address, if it has a custom domain, such
     *   as "https://help.acme.com".
     * @param locale The chat's language, such as "pt-BR". By default, the
     *   device's.
     */
    @JvmStatic
    @JvmOverloads
    fun configure(context: Context, project: String, host: String? = null, locale: String? = null) {
        val address = ChatAddress.of(project, host, locale ?: Locale.getDefault().toLanguageTag())
        if (address == null) {
            Log.e(TAG, "[Bearsoup] invalid project or host: use the slug, as in acme.bearsoup.app, and an http(s) address.")
            return
        }
        if (session?.address == address) return
        session?.webView?.destroy()
        val created = ChatSession(context.applicationContext, address)
        created.onUnreadChange = { count -> unreadListeners.forEach { it.onUnreadCountChanged(count) } }
        session = created
        unreadListeners.forEach { it.onUnreadCountChanged(0) }
        created.restore()
    }

    /** Identifies the person with a token your server signed: their history follows them. */
    @JvmStatic
    fun identify(token: String) {
        configured()?.identify(Identity.Token(token))
    }

    /** Identifies the person without proof: see [BearsoupUser]. */
    @JvmStatic
    fun identify(user: BearsoupUser) {
        configured()?.identify(Identity.User(user))
    }

    /** Forgets the person on this device, and stops their pushes here. Call it when they sign out. */
    @JvmStatic
    fun logout() {
        configured()?.logout()
    }

    /**
     * Opens the chat.
     *
     * @param context Where to open it from; an activity, ideally.
     * @param article The slug of a help center article to show.
     * @param message Text to put in the message field for the person to send.
     * @param about The slug of the article that a new conversation is about.
     * @param screen Where the person is in your app, for your team and the AI.
     *   By default, the activity's title.
     */
    @JvmStatic
    @JvmOverloads
    fun present(
        context: Context,
        article: String? = null,
        message: String? = null,
        about: String? = null,
        screen: String? = null,
    ) {
        open(context, OpenTarget(article = article, about = about, message = message), screen)
    }

    /** Closes the chat, if it's open. */
    @JvmStatic
    fun dismiss() {
        screen?.finish()
    }

    /** Whether the chat is on screen. */
    @JvmStatic
    val isPresented: Boolean get() = screen != null

    /** Replies the person hasn't seen yet. */
    @JvmStatic
    val unreadCount: Int get() = session?.unreadCount ?: 0

    /** Calls [listener] on the main thread when [unreadCount] changes. Close the result to stop. */
    @JvmStatic
    fun addUnreadListener(listener: UnreadListener): Closeable {
        unreadListeners += listener
        return Closeable { unreadListeners -= listener }
    }

    private fun open(context: Context, target: OpenTarget, screenName: String?) {
        val session = configured() ?: return
        // Already open: only change what it shows, such as another push's
        // conversation.
        if (isPresented) {
            if (target.conversation != null) session.send(AppMessage.Open(target))
            return
        }
        val title = screenName ?: (context as? Activity)?.title?.toString()
        session.willPresent(
            target.copy(page = title?.takeIf { it.isNotBlank() }?.let { mapOf("screen" to it.take(500)) } ?: emptyMap()),
        )
        val intent = Intent(context, ChatActivity::class.java)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    // region Push notifications

    /**
     * Sends replies from the AI and your team to this device as push
     * notifications. Pass the FCM registration token, from
     * `FirebaseMessagingService.onNewToken` or `FirebaseMessaging.getToken()`.
     */
    @JvmStatic
    fun setPushToken(token: String) {
        onMain {
            val device = PushDevice.of(token)
            if (device == null) Log.w(TAG, "[Bearsoup] that isn't an FCM registration token.")
            else configured()?.setPushDevice(device)
        }
    }

    /** Whether a push's data (`RemoteMessage.data`) came from Bearsoup. */
    @JvmStatic
    fun isBearsoupNotification(data: Map<String, String>): Boolean = conversationOf(data[DATA_KEY]) != null

    /**
     * Shows a Bearsoup push that arrived with the app in the foreground, from
     * `FirebaseMessagingService.onMessageReceived` (in the background, the
     * system shows it). Hidden while the chat is on screen, which already
     * shows the reply. Returns false, doing nothing, for other pushes.
     *
     * Needs the POST_NOTIFICATIONS permission on Android 13 and later.
     */
    @JvmStatic
    fun showNotification(context: Context, title: String?, body: String?, data: Map<String, String>): Boolean {
        val bearsoup = data[DATA_KEY]
        if (conversationOf(bearsoup) == null) return false
        if (isPresented) return true
        val app = context.applicationContext
        createChannel(app)
        val launch = app.packageManager.getLaunchIntentForPackage(app.packageName)
            ?.putExtra(DATA_KEY, bearsoup)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            ?: return true
        val notification = NotificationCompat.Builder(app, NOTIFICATION_CHANNEL)
            .setSmallIcon(notificationIcon(app))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(
                PendingIntent.getActivity(
                    app,
                    bearsoup.hashCode(),
                    launch,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()
        try {
            NotificationManagerCompat.from(app).notify(DATA_KEY, bearsoup.hashCode(), notification)
        } catch (_: SecurityException) {
            Log.w(TAG, "[Bearsoup] no permission to show notifications (POST_NOTIFICATIONS).")
        }
        return true
    }

    /**
     * Opens the conversation of a Bearsoup notification the person tapped.
     * Call it with your launcher activity's intent, in `onCreate` and
     * `onNewIntent`. Returns false, doing nothing, for other intents.
     */
    @JvmStatic
    fun handleNotification(context: Context, intent: Intent?): Boolean {
        val conversation = conversationOf(intent?.getStringExtra(DATA_KEY)) ?: return false
        // Handled once: not again when the activity is recreated.
        intent?.removeExtra(DATA_KEY)
        open(context, OpenTarget(conversation = conversation), null)
        return true
    }

    /** Creates the "Support replies" channel; [showNotification] does it for you. */
    @JvmStatic
    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(NOTIFICATION_CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                NOTIFICATION_CHANNEL,
                context.getString(R.string.bearsoup_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
    }

    /** The icon Firebase uses for the app's notifications, or the app's icon. */
    private fun notificationIcon(context: Context): Int {
        val meta = runCatching {
            context.packageManager
                .getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
                .metaData
                ?.getInt("com.google.firebase.messaging.default_notification_icon")
        }.getOrNull()
        return meta?.takeIf { it != 0 } ?: context.applicationInfo.icon
    }

    // endregion

    private fun configured(): ChatSession? {
        val current = session
        if (current == null) Log.e(TAG, "[Bearsoup] call Bearsoup.configure(context, project) first.")
        return current
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}
