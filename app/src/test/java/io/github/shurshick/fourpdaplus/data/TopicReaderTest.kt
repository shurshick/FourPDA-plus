package io.github.shurshick.fourpdaplus.data

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue

import org.junit.Test

class TopicReaderTest {
    @Test fun addressedReplyPreservesDraftAndAvoidsRepeatedSalutation() {
        val message = addressedReply("Черновик", "Вася")
        assertEquals("Черновик\n[b]Вася[/b], ", message)
        assertEquals(message, addressedReply(message, "Вася"))
        assertEquals("[b]ab[/b], ", addressedReply("", "a[]\nb"))
        assertEquals("Черновик", addressedReply("Черновик", "[]"))
    }

    @Test fun acceptsOnlyExplicitVoteConfirmationInExpectedDirection() {
        assertEquals(VoteResult.Accepted, parsePostVote("ok: +1", true))
        assertEquals(VoteResult.Accepted, parsePostVote("ok:-1\n", false))
        assertEquals(VoteResult.AlreadyVoted, parsePostVote("ok: 0", false))
        for (invalid in listOf("ok: -1", "ok: 10", "error", "<html>ok: 1</html>")) {
            assertEquals(VoteResult.Unknown, parsePostVote(invalid, true))
        }
    }

    @Test fun limitsVotesToOtherAuthorsOutsideRestrictedForum() {
        val key = PageKey(PageKind.Topic, Site.HOME + "forum/index.php?showtopic=17")
        fun page(viewer: String?, forum: String = "12"): Page.Reader {
            val html = """
                <title>Тема</title><div id="navstrip"><a href="?showforum=$forum">Форум</a></div>
                <div data-post="9"><div class="post_nick"><a href="?showuser=22">Участник</a></div>
                <div class="post_body">Пост</div></div>
            """
            return FourPdaParser(viewer).parse(key, HtmlPage(key.url, html, 0)) as Page.Reader
        }
        val other = page("21")
        assertEquals(setOf("9"), other.votable)
        assertEquals("Участник", other.authors["9"])
        assertEquals(listOf("Ник", "Плохо", "Хорошо", "Цитировать"), Jsoup.parse(other.html).select(".post-actions a").eachText())
        for (blocked in listOf(page(null), page("22"), page("21", "10"))) {
            assertTrue(blocked.votable.isEmpty())
            assertEquals(listOf("Ник", "Цитировать"), Jsoup.parse(blocked.html).select(".post-actions a").eachText())
        }
    }


    @Test fun exportsReadableTopicWithoutAppMenusOrAutomaticNetworkRequests() {
        val key = PageKey(PageKind.Topic, Site.HOME + "forum/index.php?showtopic=17&st=20&view=findpost&p=5")
        val html = """
            <title>Тема &amp; ответы - 4PDA</title>
            <div><div class="post_date">Вчера</div>
              <div class="post_body" id="post-main-5">
                <p>Текст сообщения</p>
                <div class="post-block spoil"><div class="block-title">Спойлер</div>
                  <div class="block-body">Подробности</div></div>
                <img src="https://cdn.example/image.png" alt="Скриншот">
                <a href="/forum/dl/post/8/file.zip">Архив</a>
                <img src="https://cdn.example/banner.png" alt="Схема" onload="alert(1)">
              </div>
            </div>
        """.trimIndent()
        val topic = FourPdaParser().parse(key, HtmlPage(key.url, html, 0)) as Page.Reader
        val exported = readerExportHtml(key, topic)
        val document = Jsoup.parse(exported)
        assertTrue(exported.startsWith("<!doctype html>", ignoreCase = true))
        assertEquals("Тема & ответы", document.selectFirst("h1")?.text())
        assertEquals("Вчера", document.selectFirst("#entry5 header")?.text())
        assertEquals("Спойлер", document.selectFirst("#entry5 summary")?.text())
        assertTrue(document.selectFirst("#entry5 details")!!.text().contains("Подробности"))
        assertEquals("https://cdn.example/image.png", document.selectFirst("a:containsOwn(Скриншот)")?.attr("href"))
        assertEquals("https://4pda.to/forum/dl/post/8/file.zip", document.selectFirst("a:containsOwn(Архив)")?.attr("href"))
        assertEquals("https://4pda.to/forum/index.php?showtopic=17&st=20#entry5", document.selectFirst("nav a")?.attr("href"))
        assertTrue(document.select("img, script, iframe, .post-menu, [onload]").isEmpty())
        assertTrue(document.selectFirst("meta[http-equiv=Content-Security-Policy]")!!.attr("content").contains("default-src 'none'"))
        assertEquals("Страница 4PDA - стр. 2.html", readerFileName(Page.Reader(" / : ", "", pageNumber = "2")))
    }

    @Test fun keepsPostLinksAndSpoilersInCompactPostMarkup() {
        val key = PageKey(PageKind.Topic, Site.HOME + "forum/index.php?showtopic=17&view=findpost&p=5")
        val html = """
            <title>Тема - 4PDA</title>
            <div id="navstrip"><a href="?showforum=11">Раздел</a></div>
            <div data-post="5"><div class="post_header"><div class="post_nick"><div class="dropdown"><a href="#" data-av="60/22-123.jpg" title="Вставить ник">Участник</a>
              <a href="#"><i>›</i></a><ul><li><a href="?showuser=22">Профиль</a></li></ul>
            </div></div><span class="post_date">Вчера&nbsp;| <a class="makepost_link" href="#entry5">#34</a></span>
              <span class="post_user_info"><span>Постоянный</span>
                <a href="?act=rep&amp;view=history&amp;mid=9">900</a>
                <a href="?act=rep&amp;view=win_add&amp;mid=22">+</a>
                <a href="?act=rep&amp;view=history&amp;mid=22">−12</a>
              </span></div>
              <div class="post_body" id="post-main-5"><div class="post-block spoil">
                <div class="block-title">Подробности</div><div class="block-body"><div class="post-block quote">
                  <div class="block-title"><a href="?showuser=22">Источник цитаты</a></div><div class="block-body">Текст</div>
                </div></div>
              </div><span style="font-size:18pt; color:#fff">Подзаголовок</span>
              <div class="post-block code"><div class="block-body">первая строка<br>  вторая строка</div></div>
              <span class="edit">Изменено вчера</span>
              <a href="/forum/dl/post/8/file.zip">Вложение</a></div>
              <div class="signature"><a href="?showuser=22">Подпись автора</a><script>ignored()</script></div>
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
        assertEquals("Постоянный", render.selectFirst("#entry5 .post-rank")?.text())
        assertEquals("Цитировать", render.selectFirst("#entry5 .post-actions a[href$=fp_quote=5]")?.text())
        assertTrue(Jsoup.parse(readerExportHtml(key, topic)).select(".post-actions").isEmpty())
        assertEquals("Участник", render.selectFirst("#entry5 .post-author-details > a[href$=showuser=22]")?.text())
        val avatar = requireNotNull(render.selectFirst("#entry5 a.post-avatar"))
        assertEquals("Аватар Участник", avatar.attr("aria-label"))
        assertEquals(Site.profile("22").url, avatar.attr("href"))
        assertEquals("https://s.4pda.to/forum/uploads/60/22-123.jpg", avatar.selectFirst("img")?.attr("src"))
        val reputation = requireNotNull(render.selectFirst("#entry5 a.post-reputation"))
        assertEquals("Реп. −12", reputation.text())
        assertEquals(reputationPage("22"), Site.link(key.url, reputation.attr("href"))?.let(Site::destination))
        assertEquals("Реп. −12 · История репутации · Участник", reputation.attr("aria-label"))
        val offlineAvatar = requireNotNull(Jsoup.parse(readerExportHtml(key, topic)).selectFirst("#entry5 a.post-avatar"))
        assertEquals("У", offlineAvatar.text())
        assertEquals(Site.profile("22").url, offlineAvatar.attr("href"))
        assertTrue(render.select("#entry6 .post-avatar, #entry6 .post-reputation").isEmpty())
        assertEquals("Действия с сообщением", render.selectFirst("#entry5 a.post-menu")?.attr("aria-label"))
        assertEquals(setOf("5"), topic.editablePosts)
        assertEquals("Подробности", render.selectFirst("#entry5 .post-text details summary")?.text())
        assertEquals("#34", render.selectFirst("#entry5 .post-byline span")?.text())
        assertEquals("Источник цитаты", render.selectFirst("#entry5 details blockquote > header a")?.text())
        assertEquals("Подзаголовок", render.selectFirst("#entry5 .post-size-heading")?.text())
        assertTrue(render.selectFirst("#entry5 pre code")!!.wholeText().contains("\n  вторая строка"))
        assertEquals("Изменено вчера", render.selectFirst("#entry5 .post-edit-note")?.text())
        assertEquals("Подпись автора", render.selectFirst("#entry5 > footer details summary")?.text())
        assertEquals(setOf("5"), topic.signaturePosts)
        assertEquals("Подпись автора", render.selectFirst("#entry5 > footer a")?.text())
        assertTrue(render.select("#entry5 .post-text .signature, #entry6 footer, [style], script").isEmpty())
        assertEquals("Подпись автора", Jsoup.parse(readerExportHtml(key, topic)).selectFirst("#entry5 > footer a")?.text())
        assertNotNull(render.selectFirst("#entry6 a.post-menu[href$=fp_post=6]"))
        val desktop = HtmlPage(key.url, """
            <table data-post="6"><tr><td><div class="signature"><a href="?showuser=6">Вторая подпись</a></div></td></tr></table>
            <table data-post="8"><tr><td><div class="signature">Другая страница</div></td></tr></table>
        """.trimIndent(), 0)
        val enriched = Jsoup.parseBodyFragment(mergeTopicSignatures(topic, desktop).html)
        assertEquals("Подпись автора", enriched.selectFirst("#entry5 footer a")?.text())
        assertEquals("Вторая подпись", enriched.selectFirst("#entry6 footer a")?.text())
        assertEquals(2, enriched.select("footer").size)
    }
}
