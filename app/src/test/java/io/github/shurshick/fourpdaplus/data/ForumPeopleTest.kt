package io.github.shurshick.fourpdaplus.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ForumPeopleTest {
    private val reply = """
        <div class="cat_name"><a href="?showtopic=5&amp;view=findpost&amp;p=8">Тема</a></div>
        <div><div class="post_header_container"><span class="post_nick">
        <a href="?showuser=22">Автор</a></span><span class="post_date">Сегодня</span></div>
        <div class="post_body" id="post-main-8"><b>Текст ответа</b></div></div>
    """.trimIndent()

    @Test
    fun postSearchPreservesExactTargetAndAdjacentBody() {
        val url = forumHome.newBuilder().addQueryParameter("act", "search").build()
        val found = requireNotNull(parseSearch(HtmlPage(url.toString(), reply, 0)))
        val entry = found.entries.single()
        assertEquals("8", postTarget(entry.key.url))
        assertEquals("Текст ответа", entry.summary)
        assertEquals("Автор · Сегодня", entry.metadata)
    }

    @Test
    fun mentionPreservesReadStateAndRejectsAuthResponse() {
        val key = Site.mentions
        val parser = FourPdaParser()
        val html = reply.replace("cat_name", "topic_title_post read")
        val page = parser.parse(key, HtmlPage(key.url, html, 0)) as Page.Listing
        assertEquals("8", postTarget(page.entries.single().key.url))
        assertFalse(page.entries.single().unread)
        assertNull(parser.parse(key, HtmlPage(key.url, """<form id="auth"><input name="login"></form>""", 0)))
    }

    @Test
    fun mentionsAcceptForumEmptyNoticeButRejectUnknownOrBrokenPages() {
        val key = Site.mentions
        fun parse(html: String) = FourPdaParser().parse(key, HtmlPage(key.url, html, 100)) as? Page.Listing
        val notice = "<div><b>У вас тут ничего нет.</b></div>"
        val empty = requireNotNull(parse(notice))
        assertEquals(0, empty.entries.size)
        assertEquals("Упоминаний пока нет", empty.emptyMessage)
        assertNull(parse("<div>Неизвестный ответ</div>"))
        assertNull(parse("<div class='topic_title_post'>Повреждённая строка</div>" + notice))
        assertNull(parse("<form id='auth'></form>" + notice))
        assertNull(parse("<div class='errorwrap'>Ошибка</div>" + notice))
    }

    @Test
    fun reputationPagerKeepsTheMemberAndDirection() {
        val key = reputationPage("22", outgoing = true)
        val html = """
            <div class="borderwrap"><div class="maintitle">Репутация пользователя</div>
                <table class="ipbtable"><tr><td><a href="?showuser=3">Автор</a></td>
                <td><a href="?showtopic=5&amp;view=findpost&amp;p=8">Тема</a></td><td>Причина</td>
                <td><img src="https://4pda.to/icon.gif" alt="Повышение репутации"></td><td>Вчера</td></tr></table>
            </div>
            <div class="pagination"><span class="pagecurrent">1</span>
                <a href="?act=rep&amp;view=history&amp;mid=22&amp;mode=from&amp;st=100">2</a>
                <a href="?act=rep&amp;view=history&amp;mid=22&amp;mode=to&amp;st=20">3</a>
                <a href="?act=rep&amp;view=history&amp;mid=23&amp;mode=from&amp;st=10">4</a>
            </div>
        """.trimIndent()
        val page = FourPdaParser().parse(key, HtmlPage(key.url, html, 0)) as Page.Reputation
        val event = page.items.single()
        assertEquals("Причина", event.reason)
        assertEquals("8", postTarget(requireNotNull(event.sourcePage).url))
        assertEquals("Повышение репутации", event.iconDescription)
        assertEquals(reputationPage("22", outgoing = true, offset = 100), page.pager?.next)
    }
}
