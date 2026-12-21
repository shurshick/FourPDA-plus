package io.github.shurshick.fourpdaplus.data

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull

import org.junit.Test

class TopicReaderTest {
    @Test fun keepsPostLinksAndSpoilersInCompactPostMarkup() {
        val key = PageKey(PageKind.Topic, Site.HOME + "forum/index.php?showtopic=17&view=findpost&p=5")
        val html = """
            <title>Тема - 4PDA</title>
            <div id="navstrip"><a href="?showforum=11">Раздел</a></div>
            <div><div class="post_nick"><div class="dropdown"><a href="#" title="Вставить ник">Участник</a>
              <a href="#"><i>›</i></a><ul><li><a href="?showuser=22">Профиль</a></li></ul>
            </div></div><div class="post_date">Вчера</div>
              <div class="post_body" id="post-main-5"><div class="post-block spoil">
                <div class="block-title">Подробности</div><div class="block-body">Текст</div>
              </div><a href="/forum/dl/post/8/file.zip">Вложение</a></div>
              <a href="?act=Post&amp;CODE=08&amp;f=11&amp;t=17&amp;p=5">Редактировать</a>
            </div>
            <div><div class="post_date">Сегодня</div><div class="post_body" id="post-main-6">Ответ</div></div>
        """.trimIndent()
        val topic = FourPdaParser().parse(key, HtmlPage(key.url, html, 0)) as Page.Reader
        assertEquals("5", topic.target)
        assertEquals(Site.forum("11"), topic.forum)
        assertEquals(listOf("https://4pda.to/forum/dl/post/8/file.zip"), topic.pageFiles)
        val render = Jsoup.parseBodyFragment(topic.html)
        assertEquals("Вчера", render.selectFirst("#entry5 .post-meta small")?.text())
        assertEquals("Участник", render.selectFirst("#entry5 .post-meta a[href$=showuser=22]")?.text())
        assertEquals("Действия с сообщением", render.selectFirst("#entry5 a.post-menu")?.attr("aria-label"))
        assertEquals(setOf("5"), topic.editablePosts)
        assertEquals("Подробности", render.selectFirst("#entry5 .post-text details summary")?.text())
        assertNotNull(render.selectFirst("#entry6 a.post-menu[href$=fp_post=6]"))
    }
}
