package app.bearsoup.sdk

import org.json.JSONObject

/**
 * The person using your app, without proof of identity.
 *
 * Anyone can make these values up on a device, so your team sees this person
 * as "unverified", and they don't see conversations from other devices. To
 * prove who they are, sign an identity token on your server and call
 * [Bearsoup.identify] with it instead.
 */
data class BearsoupUser @JvmOverloads constructor(
    /** The person's id in your system. */
    val id: String? = null,
    val email: String? = null,
    val name: String? = null,
    val phone: String? = null,
    /** The person's language, such as "pt-BR". */
    val locale: String? = null,
) {
    internal fun toJson(): JSONObject = JSONObject().apply {
        id?.let { put("id", it) }
        email?.let { put("email", it) }
        name?.let { put("name", it) }
        phone?.let { put("phone", it) }
        locale?.let { put("locale", it) }
    }
}
