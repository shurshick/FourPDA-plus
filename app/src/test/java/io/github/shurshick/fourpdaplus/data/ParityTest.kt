package io.github.shurshick.fourpdaplus.data

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class ParityTest {
    private val action = ReputationAction("17", "32", true)
    private val form = """
        <form action="index.php" method="post">
          <input type="hidden" name="act" value="rep">
          <input type="hidden" name="p" value="17">
          <input type="hidden" name="mid" value="32">
          <input type="hidden" name="type" value="add">
          <input type="hidden" name="c" value="0">
          <textarea name="message" maxlength="60"></textarea>
        </form>
    """.trimIndent()

    @Test fun reputationFormMustMatchPostAuthorAndDirection() {
        val page = HtmlPage(action.url, form, 0)
        val valid = requireNotNull(reputationForm(action, page))
        val body = valid.body("Спасибо")
        assertEquals(60, valid.maxLength)
        assertEquals("message", body.name(body.size - 1))
        assertEquals("%D1%EF%E0%F1%E8%E1%EE", body.encodedValue(body.size - 1))
        assertNull(reputationForm(action.copy(post = "9"), page))
        assertNull(reputationForm(action.copy(member = "7"), page))
        assertNull(reputationForm(action.copy(increase = false), page))
        assertNull(reputationForm(action, page.copy(html = form.replace("index.php", "https://example.org/forum/index.php"))))
        assertTrue(runCatching { valid.body(" ") }.isFailure)
        assertTrue(runCatching { valid.body("x".repeat(61)) }.isFailure)
    }

    @Test fun reputationRejectsGuestSelfAndUnrelatedPosts() {
        val header = org.jsoup.Jsoup.parse("""<a href="${action.url}">+</a>""")
        assertEquals(listOf(action), reputationActions(header, Site.HOME,"12","17","32"))
        assertTrue(reputationActions(header, Site.HOME,null,"17","32").isEmpty())
        assertTrue(reputationActions(header, Site.HOME,"32","17","32").isEmpty())
        assertTrue(reputationActions(header, Site.HOME,"2","16","32").isEmpty())
        assertEquals("Нет прав", reputationFeedback("<div class=errorwrap>Нет прав</div>"))
        assertTrue(reputationFeedback("<title>4PDA</title>").startsWith("Ответ не подтверждён"))
    }

    @Test fun qmsFileListUsesOnlyForumAttachmentsAndDeduplicates() {
        val key = qmsPage("21","9")
        val image = Site.HOME + "forum/dl/post/17/file.jpg"
        val html = """
            <div id="thread-inside-top"></div>
            <div class="list-group-item"><input name="message-id[30]"><div class="msg-content">
                <a href="$image"><img src="$image"></a>
                <a href="https://example.org/forum/dl/post/17/file.jpg">Test</a>
            </div></div><div id="thread-inside-bottom"></div>
        """.trimIndent()
        val chat = FourPdaParser().parse(key, HtmlPage(key.url,html,0)) as Page.QmsChat
        assertEquals(listOf(image),chat.reader.pageFiles)
        assertEquals("30",chat.removableItems().single().id)
        val disabled = FourPdaParser().parse(key, HtmlPage(key.url,html.replace("<input ","<input disabled "),0)) as Page.QmsChat
        assertTrue(disabled.removableItems().isEmpty())
    }

    @Test fun removalCannotCrossMessageAndThreadBoundaries() {
        val message = QmsRemoval("88", "text", false)
        val thread = QmsRemoval("9","name",true)
        val chat = qmsPage("21","9")
        val list = qmsPage("21")
        assertNull(qmsRemovalRequest(list,message))
        assertNull(qmsRemovalRequest(chat,thread))
        assertNull(qmsRemovalRequest(chat,message.copy(id="1]x")))
        assertNull(qmsRemovalRequest(qmsPage(),thread))
        val (url,body) = requireNotNull(qmsRemovalRequest(chat,message))
        assertEquals("21",url.toHttpUrl().queryParameter("mid"))
        assertEquals("9",url.toHttpUrl().queryParameter("t"))
        assertEquals("88", (0 until body.size).associate { body.name(it) to body.value(it) }["message-id[88]"])
        val (_,threads) = requireNotNull(qmsRemovalRequest(list,thread))
        assertEquals("delete-threads",threads.value(1))
        assertEquals("thread-id[9]",threads.name(2))
    }

    @Test fun selectedQuoteKeepsPostIdAndNeutralizesEmbeddedMarkup() {
        val quote = selectedQuote("178", "Автор", "Пример [/quote][img]скрытый[/img]")
        assertTrue(quote.startsWith("[quote name=\"Автор\" post=\"178\"]"))
        assertFalse(quote.contains("[img]"))
        assertEquals(1,quote.split("[/quote]").size - 1)
    }

    @Test fun titleDescriptionAndCategoryFiltersIgnoreCase() {
        val entry = Entry(Site.allNews, "Смартфон", "ОБЗОР", category = "Android")
        assertTrue(entry.matchesFilter("  СМАРТ "))
        assertTrue(entry.matchesFilter("обзор"))
        assertTrue(entry.matchesFilter("android"))
        assertFalse(entry.matchesFilter("планшет"))
    }
}
