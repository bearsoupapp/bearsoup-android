# Bearsoup Android SDK

The [Bearsoup](https://bearsoup.app) chat inside your Android app: your help
center's AI and your team, in the same conversation the person has on your
website. Replies arrive as push notifications, even with the app closed.

The chat is your help center's own page, so it follows your dashboard
settings (colors, assistant name, business hours, languages) without an app
update.

Requires Android 7.0 (API 24) or later, and a plan that includes the mobile
SDK.

## Installation

The SDK is distributed through [JitPack](https://jitpack.io). In
`settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

In your app's `build.gradle.kts`:

```kotlin
dependencies {
    implementation("com.github.bearsoupapp:bearsoup-android:0.1.1")
}
```

## Usage

Configure it once, in your `Application`:

```kotlin
class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Bearsoup.configure(this, project = "acme") // as in acme.bearsoup.app
    }
}
```

Open the chat from anywhere:

```kotlin
Bearsoup.present(activity)

// With a question ready to send, or an article:
Bearsoup.present(activity, message = "How do I export my reports?")
Bearsoup.present(activity, article = "export-reports")
```

`present` also tells your team and the AI where the person is in your app
(the activity's title, or `screen = "Reports"`).

### Who the person is

Without identification, each install is an anonymous visitor. When the
person signs in:

```kotlin
// Verified: an identity token signed on your server. Their history follows
// them across devices and the website.
Bearsoup.identify(token)

// Or unverified, with what the app knows:
Bearsoup.identify(BearsoupUser(id = "42", email = "ana@acme.com", name = "Ana"))
```

When they sign out, call `Bearsoup.logout()`. See **Settings › Chat ›
Identity** in the dashboard for how to sign identity tokens.

### Unread replies

```kotlin
val unread = Bearsoup.addUnreadListener { count -> badge.text = "$count" }
// Later: unread.close()
```

`Bearsoup.unreadCount` has the current value. The count keeps working with
the chat closed once the person has a conversation.

### Push notifications

Replies from the AI and your team are sent through Firebase Cloud Messaging,
with your Firebase project.

1. Add Firebase Messaging to your app, if it doesn't have it yet.
2. In the Firebase console, open **Project settings › Service accounts**,
   click **Generate new private key**, and upload that file in the Bearsoup
   dashboard, under **Settings › Channels › Android app**.
3. Hand the token and the pushes to the SDK:

```kotlin
class MessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        Bearsoup.setPushToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // In the foreground, the app shows it; hidden while the chat is open.
        if (Bearsoup.showNotification(this, message.notification?.title, message.notification?.body, message.data)) return
        // Your own pushes go here.
    }
}
```

Also pass the current token once the person is identified, for example with
`FirebaseMessaging.getInstance().token.addOnSuccessListener(Bearsoup::setPushToken)`,
and ask for the `POST_NOTIFICATIONS` permission on Android 13 and later.

Tapping a notification opens your launcher activity. Let the SDK open the
conversation:

```kotlin
override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    Bearsoup.handleNotification(this, intent)
}

override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    Bearsoup.handleNotification(this, intent)
}
```

Notifications use the "bearsoup" channel ("Support replies"), created by
`showNotification` or `Bearsoup.createChannel(context)`. Until it exists,
Android uses your app's default channel.

### Custom domain

If your help center has its own domain, pass it as `host`:

```kotlin
Bearsoup.configure(this, project = "acme", host = "https://help.acme.com")
```

## Troubleshooting

The SDK logs with the `Bearsoup` tag, for example when the plan doesn't
include the mobile SDK or an identity token is rejected.

If pushes don't arrive, the Android app card in the dashboard shows the last
error Google returned, such as a deleted service account key or a disabled
FCM API.

## Development

```sh
./gradlew :bearsoup:testDebugUnitTest
# Against a local help center (adb reverse tcp:3002 tcp:3002 and tcp:4000 tcp:4000):
./gradlew :example:connectedDebugAndroidTest -PbearsoupProject=acme -PbearsoupHost=http://acme.localhost:3002
```

## License

MIT
