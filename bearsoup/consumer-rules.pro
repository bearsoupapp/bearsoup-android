# The page calls this by name on WebViews without WebMessageListener.
-keepclassmembers class app.bearsoup.sdk.ChatSession$LegacyBridge {
    @android.webkit.JavascriptInterface <methods>;
}
