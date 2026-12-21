package io.github.shurshick.fourpdaplus.data

import java.nio.charset.Charset
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForumAuthTest {
    @Test
    fun sendsOfficialHiddenFieldsAndManualCaptchaWithFormEncoding() {
        val form = requireNotNull(parseLoginForm(login, forumLogin))
        assertEquals("4pda.to", form.image.host)
        assertEquals(Charset.forName("windows-1251"), form.charset)
        val body = form.body("Тест", "a &=+!", "0231", remember = true)
        val fields = (0 until body.size).associate { body.name(it) to body.value(it) }
        assertEquals("1700000000", fields["captcha-time"])
        assertEquals("fixture-signature", fields["captcha-sig"])
        assertEquals("0231", fields["captcha"])
        assertEquals("a &=+!", fields["password"])
        assertEquals(forumHome.toString(), fields["return"])
        assertEquals("1", fields["remember"])
        assertFalse(fields.containsKey("nocaptcha"))
        val index = (0 until body.size).first { body.name(it) == "login" }
        assertEquals("%D2%E5%F1%F2", body.encodedValue(index))
        val transient = form.body("example", "example", "1234", remember = false)
        assertTrue((0 until transient.size).none { transient.name(it) == "remember" })
    }

    @Test
    fun onlyAcceptsTheOfficialActionAndCaptchaOrigin() {
        assertNull(parseLoginForm(login.replace("/forum/index.php?act=auth", "https://example.org/"), forumLogin))
        assertNull(parseLoginForm(login.replace("/captcha/auth", "https://example.org/image"), forumLogin))
        assertNull(parseLoginForm(login.replace("captcha-sig", "bad"), forumLogin))
        val link = findAuthLink(Jsoup.parse("""<a href="/forum/index.php?act=auth&amp;k=public-form-link">Вход</a>""",
            forumHome.toString()))
        assertEquals("public-form-link", link?.queryParameter("k"))
    }

    @Test
    fun sendsForumCookiesToForumAndNeverToRedirectedFileHost() {
        val jar = ForumCookies()
        val valid = requireNotNull(Cookie.parse(forumHome, "member_id=42; Domain=4pda.to; Path=/forum/; Max-Age=60; HttpOnly"))
        val csrf = requireNotNull(Cookie.parse(forumHome, "temp_id=123; Path=/forum/; Secure"))
        jar.saveFromResponse(forumHome, listOf(valid, csrf))
        assertEquals("42", jar.memberId())
        assertEquals(listOf(valid), jar.snapshot())
        for (url in listOf("https://cs15f3b.4pda.ws/abc", "https://s.4pda.to/forum/abc", "http://4pda.to/forum/")) {
            assertTrue(jar.loadForRequest(url.toHttpUrl()).isEmpty())
        }
        assertTrue(jar.loadForRequest("https://4pda.to/".toHttpUrl()).isEmpty())
        jar.revoke()
        jar.saveFromResponse(forumHome, listOf(valid))
        assertNull(jar.memberId())
    }

    @Test
    fun checksAuthenticatedForumMarkupAndRejectsLogoutOnForeignHost() {
        val html = """<div class="user_home"><a href="/forum/index.php?showuser=42">Example</a>
            <a href="/forum/index.php?act=auth&amp;action=logout&amp;k=csrf-fixture">Выход</a></div>"""
        assertEquals("Example", parseIdentity(html, forumHome, "42")?.name)
        assertNotNull(parseIdentity(html, forumHome, "42")?.logout)
        assertNull(parseIdentity(html, forumHome, null))
        assertNull(parseIdentity(html.replace("href=\"/", "href=\"https://example.org/"), forumHome, "42"))
        assertNull(parseIdentity("<a href='/forum/index.php?act=auth'>Вход</a>", forumHome, "42"))
    }

    private val login = """
        <meta charset="windows-1251"><form id="auth" method="POST" action="/forum/index.php?act=auth">
        <input name="login"><input name="password" type="password">
        <div class="captcha">
          <input type="hidden" name="captcha-time" value="1700000000">
          <input type="hidden" name="captcha-sig" value="fixture-signature">
          <input type="hidden" name="nocaptcha" value="1">
          <img src="/captcha/auth?fixture=1">
        </div>
        <input name="captcha"><input name="remember" type="checkbox" value="1"></form>
    """.trimIndent()
}
