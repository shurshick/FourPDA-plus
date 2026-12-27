package io.github.shurshick.fourpdaplus.data

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QmsTest {
    private val parser = FourPdaParser()

    @Test
    fun contactOpensThreadListWithUnreadCount() {
        val key = qmsPage()
        val html = """
            <div class="list-group"><a class="list-group-item" href="?act=qms&amp;mid=21">
            <time>Сегодня, 15:43</time><div class="bage">(2)</div><img src="/avatar.png" title="Собеседник"></a></div>
        """.trimIndent()
        val page = parser.parse(key, HtmlPage(key.url, html, 0)) as Page.Listing
        val contact = page.entries.single()
        assertEquals(qmsPage("21"), contact.key)
        assertEquals("Собеседник", contact.title)
        assertEquals("https://4pda.to/avatar.png", contact.image)
        val external = html.replace("/avatar.png", "https://example.org/avatar.png")
        assertNull((parser.parse(key, HtmlPage(key.url, external, 0)) as Page.Listing).entries.single().image)
        assertTrue(contact.unread)
        assertEquals(2, contact.unreadCount)
        assertEquals("Сегодня, 15:43", contact.metadata)
    }

    @Test
    fun chatUsesServerMessageIdWithoutLoadingOffsiteImages() {
        val key = qmsPage("21", "9")
        val html = """
            <form method="POST"><div id="thread-inside-top"></div>
              <div class="date"><div class="text">Вчера</div></div>
              <div class="list-group-item our-message">
                <label><input name="message-id[18]" type="checkbox"></label>
                <div class="time">12:15</div><strong>Я</strong><div class="msg-content">
                 <b>Привет</b><img src="https://example.com/pixel"><script>alert(1)</script>
                </div>
              </div><div id="thread-inside-bottom"></div>
              <textarea name="message"></textarea>
            </form>
        """.trimIndent()
        val chat = parser.parse(key, HtmlPage(key.url, html, 0)) as Page.QmsChat
        assertEquals(QmsMessage("18", "Привет", true), chat.messages.single())
        assertTrue(chat.canReply)
        assertEquals("1", chat.reader.target)
        val rendered = org.jsoup.Jsoup.parseBodyFragment(chat.reader.html)
        assertEquals("12:15", rendered.selectFirst(".qms-message.qms-sent header small")?.text())
        assertEquals("Вчера", rendered.selectFirst(".qms-date")?.text())
        assertFalse(chat.reader.html.contains("<script"))
        assertFalse(chat.reader.html.contains("img src=\"https://example.com"))
        assertTrue(chat.reader.html.contains("Открыть изображение"))
    }

    @Test
    fun privateDeepLinkAllowsOnlyReadParameters() {
        val url = "https://4pda.to/forum/index.php?act=qms&mid=21&t=9&do=1&action=delete".toHttpUrl()
        assertEquals(qmsPage("21", "9"), Site.destination(url))
        val missingPartner = "https://4pda.to/forum/index.php?act=qms&t=9".toHttpUrl()
        assertNull(Site.destination(missingPartner))
    }
}
