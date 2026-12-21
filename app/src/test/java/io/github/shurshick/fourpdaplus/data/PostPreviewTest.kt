package io.github.shurshick.fourpdaplus.data

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PostPreviewTest {
    @Test
    fun quotesTheRequestedPostWithItsVisibleAuthorAndLineBreaks() {
        val url = Site.HOME + "forum/index.php?showtopic=123"
        val page = HtmlPage(url, """
            <article><span class="post_nick"><div class="dropdown">
              <a href="#" title="Вставить ник">Автор</a><a href="#"><i>›</i></a>
              <ul><li><a href="?showuser=98">Профиль</a></li></ul>
            </div></span><span class="post_date">21.12.26, 12:30 | <a>#2</a></span>
            <div id="post-main-42" class="post_body">Первая строка<br>Вторая строка</div></article>
            <div id="post-main-43" class="post_body">Другой пост</div>
        """.trimIndent(), 0)
        val quote = requireNotNull(quoteForumPost(page, "42"))
        assertEquals("[quote name=\"Автор\" date=\"21.12.26, 12:30\" post=\"42\"]\nПервая строка\nВторая строка\n[/quote]\n\n", quote)
        assertEquals("Автор Первая строка Вторая строка", Jsoup.parseBodyFragment(bbCodePreview(quote)).selectFirst("blockquote")?.text())
        assertNull(quoteForumPost(page, "44"))
    }

    @Test
    fun rendersFormattingAndLinksWhileEscapingRawHtmlAndUnsafeUrls() {
        val preview = bbCodePreview("""
            [quote name="Автор" date="сегодня" post="12"]
            [b]Строка [i]в цитате[/i][/b]
            [/quote]
            [spoiler=Подробности]Первая
            Вторая[/spoiler][url=https://4pda.to/]Форум[/url]
            [url]javascript:alert(1)[/url][img]https://s.4pda.to/example.png[/img]
            [code][b]<script>не разметка</script>[/b][/code]
        """.trimIndent())
        val doc = Jsoup.parseBodyFragment(preview)
        assertEquals("в цитате", doc.selectFirst("blockquote strong em")?.text())
        assertEquals("Подробности", doc.selectFirst("details summary")?.text())
        assertTrue(preview.contains("Первая\nВторая"))
        assertEquals("https://4pda.to/", doc.select("a").single().attr("href"))
        assertNotNull(doc.selectFirst("img[src=https://s.4pda.to/example.png]"))
        assertEquals("[b]<script>не разметка</script>[/b]", doc.selectFirst("pre")?.text())
        assertFalse(doc.select("script").isNotEmpty())
    }
}
