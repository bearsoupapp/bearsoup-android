package app.bearsoup.sdk

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {
    private val acme = ChatAddress.of("acme", locale = "pt-BR")!!

    @Test
    fun usesTheProjectSubdomain() {
        assertEquals("https://acme.bearsoup.app", acme.origin)
        assertEquals("https://acme.bearsoup.app/widget?app=android&locale=pt-BR", acme.chatUrl)
    }

    @Test
    fun acceptsACustomDomainAndRejectsTricks() {
        val custom = ChatAddress.of("acme", "https://Help.Acme.com:443/anything")!!
        assertEquals("https://help.acme.com", custom.origin)
        assertEquals("http://acme.localhost:3002", ChatAddress.of("acme", "http://acme.localhost:3002")!!.origin)
        assertNull(ChatAddress.of("Acme Inc"))
        assertNull(ChatAddress.of("acme", "https://user:pass@evil.com"))
        assertNull(ChatAddress.of("acme", "ftp://acme.com"))
        // A locale that could break the query is left out.
        assertEquals("https://acme.bearsoup.app/widget?app=android", ChatAddress.of("acme", locale = "pt&x=1")!!.chatUrl)
    }

    @Test
    fun keepsTheChatInsideAndEverythingElseOutside() {
        assertEquals(LinkPolicy.ALLOW, acme.linkPolicy("https://acme.bearsoup.app/widget/c/1", true))
        // The help center itself too: it's for reading in the browser.
        assertEquals(LinkPolicy.OPEN_OUTSIDE, acme.linkPolicy("https://acme.bearsoup.app/articles/x", true))
        assertEquals(LinkPolicy.ALLOW, acme.linkPolicy("https://acme.bearsoup.app/embed", false))
        assertEquals(LinkPolicy.OPEN_OUTSIDE, acme.linkPolicy("https://acme.com/pricing", true))
        assertEquals(LinkPolicy.IGNORE, acme.linkPolicy("https://ads.example/frame", false))
        assertEquals(LinkPolicy.OPEN_OUTSIDE, acme.linkPolicy("mailto:help@acme.com", true))
        assertEquals(LinkPolicy.ALLOW, acme.linkPolicy("about:blank", false))
        assertEquals(LinkPolicy.IGNORE, acme.linkPolicy("intent://scan#Intent;end", true))
        assertTrue(acme.isOwn("https://acme.bearsoup.app/widget"))
        assertFalse(acme.isOwn("https://acme.bearsoup.app.evil.com/widget"))
    }

    @Test
    fun readsOnlyWhatItKnows() {
        assertEquals(PageMessage.Ready, PageMessage.read("""{"bearsoup":"ready"}"""))
        assertEquals(PageMessage.Unread(2), PageMessage.read("""{"bearsoup":"unread","data":2}"""))
        assertEquals(PageMessage.Unread(0), PageMessage.read("""{"bearsoup":"unread","data":-3}"""))
        assertEquals(PageMessage.Known(true), PageMessage.read("""{"bearsoup":"known","data":true}"""))
        assertEquals(
            PageMessage.File("https://acme.bearsoup.app/api/files/x"),
            PageMessage.read("""{"bearsoup":"file","data":"https://acme.bearsoup.app/api/files/x"}"""),
        )
        assertEquals(PageMessage.Theme(isDark = true), PageMessage.read("""{"bearsoup":"theme","data":"dark"}"""))
        assertNull(PageMessage.read("""{"bearsoup":"theme","data":"sepia"}"""))
        assertNull(PageMessage.read("""{"bearsoup":"file","data":"javascript:alert(1)"}"""))
        assertNull(PageMessage.read("""{"bearsoup":"unread","data":"2"}"""))
        assertNull(PageMessage.read("""{"bearsoup":"eval","data":"x"}"""))
        assertNull(PageMessage.read("not json"))
        assertNull(PageMessage.read("[1]"))
    }

    @Test
    fun deliversMessagesAsDataNotCode() {
        val script = AppMessage.Open(
            OpenTarget(message = "\"); alert(1); (\"\u2028", page = mapOf("screen" to "Relatórios")),
        ).script()
        assertTrue(script.startsWith("window.bearsoupApp && window.bearsoupApp({"))
        assertFalse(script.contains("\u2028"))
        val json = JSONObject(script.removePrefix("window.bearsoupApp && window.bearsoupApp(").removeSuffix(");"))
        assertEquals("open", json.getString("bearsoup"))
        assertEquals("\"); alert(1); (\"\u2028", json.getJSONObject("data").getString("message"))
        assertEquals("Relatórios", json.getJSONObject("data").getJSONObject("page").getString("screen"))
    }

    @Test
    fun sendsIdentityAndDeviceInThePageFormat() {
        val user = AppMessage.Identify(Identity.User(BearsoupUser(id = "42", name = "Bia"))).toJson()
        val fields = user.getJSONObject("data").getJSONObject("user")
        assertEquals(setOf("id", "name"), fields.keys().asSequence().toSet())
        assertEquals("42", fields.getString("id"))
        assertEquals("Bia", fields.getString("name"))
        val token = AppMessage.Identify(Identity.Token("abc")).toJson()
        assertEquals("abc", token.getJSONObject("data").getString("identityToken"))

        val fcm = "fGx1:APA91bH-Token_" + "Ab".repeat(20)
        val push = AppMessage.Push(PushDevice.of(" $fcm ")!!).toJson().getJSONObject("data")
        assertEquals("android", push.getString("platform"))
        assertEquals(fcm, push.getString("token"))
        assertNull(PushDevice.of("ExponentPushToken[abc]"))
        assertEquals("""{"bearsoup":"logout"}""", AppMessage.Logout.toJson().toString())
    }

    @Test
    fun findsTheConversationOfABearsoupPush() {
        val id = "0B5C4A9E-1D2F-4E3A-9B8C-7D6E5F4A3B2C"
        assertEquals(id.lowercase(), conversationOf("""{"conversation":"$id"}"""))
        assertNull(conversationOf("""{"conversation":"../admin"}"""))
        assertNull(conversationOf("{not json"))
        assertNull(conversationOf(null))
    }

    @Test
    fun explainsThePageWarnings() {
        assertTrue(explain("plan_required").contains("mobile SDK"))
        assertEquals("something_new", explain("something_new"))
    }
}
