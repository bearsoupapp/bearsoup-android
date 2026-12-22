package app.bearsoup.sdk

import org.json.JSONObject

// The chat is the help center's /widget page, the same one websites embed.
// This file is the protocol with it, with no Android views, so the JVM tests
// can run it. The page side is apps/helpcenter/app/widget/protocol.ts; the
// iOS SDK's Protocol.swift and the React Native SDK's protocol.ts mirror it:
// change them together.

/** Where the chat lives and in which language. */
internal data class ChatAddress(
    /** Scheme, host and port, no trailing slash: "https://acme.bearsoup.app". */
    val origin: String,
    /** The chat page in SDK mode. */
    val chatUrl: String,
) {
    /** Whether the address is on the project's own help center. */
    fun isOwn(url: String?): Boolean = url != null && parseUrl(url)?.origin == origin

    /** The same decision the iOS SDK makes for each WebView navigation. */
    fun linkPolicy(url: String, isMainFrame: Boolean): LinkPolicy {
        val scheme = Regex("^([a-z][a-z0-9+.-]*):", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.get(1)?.lowercase()
        return when (scheme) {
            "about", "blob", "data" -> LinkPolicy.ALLOW
            "mailto", "tel", "sms" -> LinkPolicy.OPEN_OUTSIDE
            "http", "https" -> {
                val parsed = parseUrl(url) ?: return LinkPolicy.IGNORE
                when {
                    parsed.origin != origin ->
                        if (isMainFrame) LinkPolicy.OPEN_OUTSIDE else LinkPolicy.IGNORE
                    // The rest of the help center (articles, for example)
                    // opens in the browser.
                    !isMainFrame || parsed.path.startsWith("/widget") -> LinkPolicy.ALLOW
                    else -> LinkPolicy.OPEN_OUTSIDE
                }
            }
            // A scheme that leads nowhere for someone in the chat.
            else -> LinkPolicy.IGNORE
        }
    }

    companion object {
        private val slug = Regex("^[a-z0-9-]{1,63}$")
        private val languageTag = Regex("^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$")

        /** Null if the slug or the host won't do. */
        fun of(project: String, host: String? = null, locale: String? = null): ChatAddress? {
            if (!slug.matches(project)) return null
            val parsed = parseUrl(host ?: "https://$project.bearsoup.app") ?: return null
            if (parsed.scheme != "https" && parsed.scheme != "http") return null
            val query = buildList {
                add("app=android")
                if (locale != null && languageTag.matches(locale)) add("locale=$locale")
            }
            return ChatAddress(parsed.origin, "${parsed.origin}/widget?${query.joinToString("&")}")
        }
    }
}

internal enum class LinkPolicy { ALLOW, OPEN_OUTSIDE, IGNORE }

internal data class ParsedUrl(val scheme: String, val origin: String, val path: String)

private val defaultPorts = mapOf("http" to "80", "https" to "443")

/** A small parser that agrees with the other SDKs on what an origin is. */
internal fun parseUrl(url: String): ParsedUrl? {
    val match = Regex("^([a-z][a-z0-9+.-]*)://([^/?#]*)([^?#]*)", RegexOption.IGNORE_CASE)
        .find(url.trim()) ?: return null
    val scheme = match.groupValues[1].lowercase()
    val authority = match.groupValues[2].lowercase()
    // With a user and password in the address, we don't even try: it's a
    // phishing trick.
    if (authority.isEmpty() || '@' in authority) return null
    val port = Regex(":(\\d+)$").find(authority)?.groupValues?.get(1)
    val host = if (port != null) authority.dropLast(port.length + 1) else authority
    val keepPort = port != null && port != defaultPorts[scheme]
    return ParsedUrl(
        scheme = scheme,
        origin = "$scheme://$host" + if (keepPort) ":$port" else "",
        path = match.groupValues[3].ifEmpty { "/" },
    )
}

/** Messages from the page to the app. */
internal sealed interface PageMessage {
    data object Ready : PageMessage
    data object Close : PageMessage
    data class Unread(val count: Int) : PageMessage
    /** Has chatted on this device: worth loading the chat on the next launch. */
    data class Known(val known: Boolean) : PageMessage
    data class Warning(val text: String) : PageMessage
    /** Whether the page is dark, for the system bars around it. */
    data class Theme(val isDark: Boolean) : PageMessage
    /** An attachment to open outside: a short-lived link the page asked for. */
    data class File(val url: String) : PageMessage

    companion object {
        /** Null for anything we don't recognize. Nothing in here becomes code. */
        fun read(json: String): PageMessage? {
            val raw = runCatching { JSONObject(json) }.getOrNull() ?: return null
            val data = raw.opt("data")
            return when (raw.opt("bearsoup")) {
                "ready" -> Ready
                "close" -> Close
                "unread" -> (data as? Number)?.toDouble()
                    ?.takeIf { it.isFinite() }
                    ?.let { Unread(it.toInt().coerceAtLeast(0)) }
                "known" -> (data as? Boolean)?.let { Known(it) }
                "warning" -> (data as? String)?.let { Warning(it.take(100)) }
                "theme" -> if (data == "dark" || data == "light") Theme(data == "dark") else null
                "file" -> (data as? String)
                    ?.takeIf { Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(it) }
                    ?.let { File(it) }
                else -> null
            }
        }
    }
}

/** What to open along with the chat. */
internal data class OpenTarget(
    val conversation: String? = null,
    val article: String? = null,
    val about: String? = null,
    val message: String? = null,
    /** Where the person is in the app, for the team and the AI. */
    val page: Map<String, String> = emptyMap(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        conversation?.let { put("conversation", it) }
        article?.let { put("article", it) }
        about?.let { put("about", it) }
        message?.let { put("message", it) }
        if (page.isNotEmpty()) put("page", JSONObject(page))
    }
}

/** Who the person is: verified with a token from the app's server, or unverified. */
internal sealed interface Identity {
    data class Token(val token: String) : Identity
    data class User(val user: BearsoupUser) : Identity
}

/** The phone, as the page registers it with the API. */
internal data class PushDevice(val token: String) {
    companion object {
        private val fcmToken = Regex("^[A-Za-z0-9_:-]{32,400}$")

        /** FCM tokens are case-sensitive: kept as they are. */
        fun of(token: String): PushDevice? = token.trim().takeIf { fcmToken.matches(it) }?.let(::PushDevice)
    }
}

/** Messages from the app to the page. */
internal sealed interface AppMessage {
    data class Open(val target: OpenTarget) : AppMessage
    data object Closed : AppMessage
    data class Identify(val identity: Identity) : AppMessage
    data class Push(val device: PushDevice) : AppMessage
    data object Logout : AppMessage

    fun toJson(): JSONObject = when (this) {
        is Open -> envelope("open", target.toJson())
        Closed -> envelope("closed")
        is Identify -> envelope(
            "identify",
            when (identity) {
                is Identity.Token -> JSONObject().put("identityToken", identity.token)
                is Identity.User -> JSONObject().put("user", identity.user.toJson())
            },
        )
        is Push -> envelope(
            "push",
            JSONObject().put("platform", "android").put("token", device.token),
        )
        Logout -> envelope("logout")
    }

    /**
     * A JavaScript call. JSON is a valid JavaScript literal, so the person's
     * text never becomes code; U+2028 and U+2029 are escaped to be safe.
     */
    fun script(): String {
        val json = toJson().toString()
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029")
        return "window.bearsoupApp && window.bearsoupApp($json);"
    }
}

private fun envelope(type: String, data: Any? = null): JSONObject =
    JSONObject().put("bearsoup", type).apply { if (data != null) put("data", data) }

private val uuid = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$", RegexOption.IGNORE_CASE)

/**
 * The conversation of a Bearsoup push, or null. FCM data values are strings,
 * so the "bearsoup" value is the same object the iOS push carries, as JSON.
 */
internal fun conversationOf(bearsoup: String?): String? {
    if (bearsoup == null) return null
    val id = runCatching { JSONObject(bearsoup).optString("conversation") }.getOrNull()
    return id?.takeIf { uuid.matches(it) }?.lowercase()
}

/** The page's warnings, explained for whoever is integrating, in English. */
internal fun explain(warning: String): String = when (warning) {
    "plan_required" ->
        "This project's plan does not include the mobile SDK. See Settings > Plan in the Bearsoup dashboard."
    "not_found" ->
        "Project not found. Check the project passed to Bearsoup.configure."
    "invalid_identity" ->
        "The identity token was rejected: check its signature and expiry (exp). The person continued as an anonymous visitor."
    else -> warning
}
