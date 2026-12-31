package io.github.shurshick.fourpdaplus.data

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicPagesTest {
    @Test fun searchesSavedNewsWithoutReplacingIt() = runBlocking {
        for (query in listOf("планшет & tv", "C++", "новости 📱")) assertEquals(query, newsSearch(query).newsQuery())
        assertNull(Site.allNews.newsQuery())
        assertNull(PageKey(PageKind.Feed, Site.HOME + "page/2/?s=phone").newsQuery())
        val cache = MemoryCache()
        cache.put(CachedPage("Feed", Site.HOME, Site.HOME, news, 1))
        val repository = PageRepository(cache)
        assertEquals("Заголовок", repository.localNews("ЗАГОЛ").entries.single().title)
        assertTrue(repository.localNews("несуществующее").entries.isEmpty())
        assertEquals(news, cache.page?.html)
    }

    @Test fun parsesActualNewsSearchLayoutAndZeroCount() {
        val key = newsSearch("тест")
        fun parse(body: String) = FourPdaParser().parse(key, HtmlPage(key.url, body, 1)) as? Page.Listing
        val summary = """<article class="search-box"><dl class="heading"><dd>тест</dd></dl>
            <dl class="s-count"><dd><strong>1</strong></dd></dl></article>"""
        val result = parse(summary + """<ul class="search-list"><li><div class="photo">
            <img src="/s/a.jpg"><em class="date">31.12.26</em></div>
            <div class="description"><h1><a rel="bookmark" href="/2026/12/31/123/title/">Тест</a></h1>
            <p>Описание</p></div></li><li><h1><a rel="bookmark" href="https://other.org/">bad</a></h1></li></ul>
            <ul class="page-nav"><li><a href="/page/2/">2</a></li></ul>""")!!
        assertEquals("Поиск · тест", result.title)
        assertEquals("Описание", result.entries.single().summary)
        assertEquals("https://4pda.to/s/a.jpg", result.entries.single().image)
        assertEquals("https://4pda.to/page/2/?s=%F2%E5%F1%F2", result.next?.url)
        assertNull(parse(summary))
        assertNull(FourPdaParser().parse(key, HtmlPage(Site.HOME, news, 1)))
        assertEquals("Ничего не найдено", parse(summary.replace(">1<", ">0<"))?.emptyMessage)
    }

    @Test fun newsPaginationKeepsEncodedQuery() {
        val key = newsSearch(" планшет & tv ")
        assertEquals("https://4pda.to/news/?s=%EF%EB%E0%ED%F8%E5%F2+%26+tv", key.url)
        val results = FourPdaParser().parse(key, HtmlPage(key.url, news, 1)) as Page.Listing
        assertEquals(key.url.replace("/news/?", "/page/2/?"), results.next?.url)
        assertEquals(key, Site.destination(requireNotNull(Site.link(key.url,key.url))))
        assertNull(FourPdaParser().parse(key, HtmlPage(key.url,"<title>Just a moment</title>",1)))
        val empty = FourPdaParser().parse(key, HtmlPage(key.url,"<p>Ничего не найдено</p>",1)) as Page.Listing
        assertTrue(empty.entries.isEmpty())
    }

    @Test
    fun readsNewsAndNextPage() {
        val url = "https://4pda.to/"
        val result = FourPdaParser().parse(Site.allNews, HtmlPage(url, news, 50)) as Page.Listing
        assertEquals("Заголовок", result.entries.single().title)
        assertEquals("https://4pda.to/2026/12/20/12345/", result.entries.single().key.url)
        assertEquals("https://4pda.to/page/2/", result.next?.url)
    }

    @Test
    fun refusesUnrelatedHtmlBeforeChangingCache() = runBlocking {
        withServer { server, http ->
            server.enqueue(html(news))
            server.enqueue(html("<title>Ошибка</title><p>Вход недоступен</p>"))
            val cache = MemoryCache()
            // Test transport stays on loopback. The PageParser still sees the public site origin.
            val parser = PageParser { key, page -> FourPdaParser().parse(key, page.copy(url = Site.HOME)) }
            val repo = PageRepository(cache, http, parser)
            val key = PageKey(PageKind.Feed, server.url("/").toString())
            assertTrue(repo.refresh(key) is RefreshResult.Content)
            val cached = cache.page
            val failed = repo.refresh(key) as RefreshResult.Failed
            assertEquals(FailureReason.Unexpected, failed.failure.reason)
            assertNotNull(cached)
            assertEquals(cached, cache.page)
            assertEquals("Заголовок", (repo.cached(key)?.value as Page.Listing).entries.single().title)
        }
    }

    @Test
    fun challengeIsSeparateFromForbidden() = runBlocking {
        withServer { server, http ->
            server.enqueue(MockResponse.Builder().code(403).addHeader("cf-mitigated", "challenge").build())
            server.enqueue(MockResponse.Builder().code(403).build())
            val url = server.url("/").toString()
            val challenge = http.get(url) as FetchResult.Failed
            val forbidden = http.get(url) as FetchResult.Failed
            assertEquals(FailureReason.Challenge, challenge.failure.reason)
            assertEquals(403, challenge.failure.httpCode)
            assertEquals(FailureReason.Forbidden, forbidden.failure.reason)
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun retryUsesNewResponseAfterChallenge() = runBlocking {
        withServer { server, http ->
            server.enqueue(MockResponse.Builder().code(403).addHeader("cf-mitigated", "challenge").build())
            server.enqueue(html(news))
            val url = server.url("/").toString()
            assertTrue(http.get(url) is FetchResult.Failed)
            assertTrue(http.get(url) is FetchResult.Ok)
        }
    }

    @Test
    fun responseDeadlineIncludesReadingBody() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/html").body(news)
                .bodyDelay(2, java.util.concurrent.TimeUnit.SECONDS).build())
            val client = okhttp3.OkHttpClient.Builder().callTimeout(250, java.util.concurrent.TimeUnit.MILLISECONDS).build()
            val failure = (SiteHttp(client).get(server.url("/").toString()) as FetchResult.Failed).failure
            assertEquals(FailureReason.Timeout, failure.reason)
        }
    }

    @Test
    fun forumPagesUseActualOffsetsAndReadState() {
        val url = "https://4pda.to/forum/index.php?showforum=26&st=40"
        val html = """
            <div class="maintitle">Устройства</div>
            <table>
              <tr><td><a href="?showtopic=20">Новая</a><a href="?showtopic=20&amp;view=getnewpost">Дальше</a></td></tr>
              <tr><td><a href="?showtopic=21">Старая</a></td></tr>
            </table>
            <div><div class="topic_title"><a href="?showtopic=22">Мобильная разметка</a></div>
            <div class="topic_body"><a href="?showtopic=22&amp;view=getnewpost">К новым сообщениям</a></div></div>
            <div class="pagination">
              <a href="?showforum=26&amp;st=80">3</a><a href="?showforum=26&amp;st=120">4</a>
            </div>
        """.trimIndent()
        val page = FourPdaParser().parse(PageKey(PageKind.Forum, url), HtmlPage(url, html, 0)) as Page.Listing
        assertEquals(listOf(true, false, true), page.entries.map { it.unread })
        assertEquals("https://4pda.to/forum/index.php?showforum=26&st=80", page.next?.url)
    }

    @Test
    fun readerKeepsAllowedMarkupAndStripsActiveContent() {
        val url = Site.HOME + "2026/12/20/12345/"
        val page = FourPdaParser().parse(
            PageKey(PageKind.Article, url),
            HtmlPage(
                url,
                """<div class="article"><div class="article-header"><h1>Статья</h1></div>
                    <p onclick="x()">Текст <b>важен</b></p><script>x()</script>
                    <img src="https://cdn.example.org/image.jpg"><a href="javascript:x()">ссылка</a></div>
                    <div class="comment-box"><ul class="comment-list"><li>Ответ</li></ul></div>""",
                0,
            ),
        ) as Page.Reader
        assertEquals("Статья", page.title)
        assertTrue(page.html.contains("<b>важен</b>"))
        assertTrue(page.html.contains("https://cdn.example.org/image.jpg"))
        assertTrue(page.html.contains("Ответ"))
        assertFalse(page.html.contains("onclick"))
        assertFalse(page.html.contains("<script"))
        assertFalse(page.html.contains("javascript:"))
    }

    @Test
    fun onlyRecognizesSiteLinks() {
        assertNull(Site.link(Site.HOME, "https://4pda.to.evil.example/forum/index.php?showtopic=1"))
        assertNull(Site.link(Site.HOME, "https://4pda.to:8443/forum/index.php?showtopic=1"))
        assertEquals("4pda.to", Site.link(Site.HOME, "http://4pda.ru/forum/index.php?showtopic=1")?.host)
    }

    private suspend fun withServer(block: suspend (MockWebServer, SiteHttp) -> Unit) {
        MockWebServer().use {
            it.start()
            block(it, SiteHttp(okhttp3.OkHttpClient()))
        }
    }

    private fun html(body: String) = MockResponse.Builder().addHeader("Content-Type", "text/html; charset=UTF-8")
        .body(body).build()

    private class MemoryCache : PageCache {
        var page: CachedPage? = null
        override suspend fun get(kind: String, url: String) = page?.takeIf { it.kind == kind && it.url == url }
        override suspend fun put(page: CachedPage) { this.page = page }
        override suspend fun feedUrls() = listOfNotNull(page?.url)
        override suspend fun trim() = Unit
    }

    private val news = """
        <article class="post"><a title="Заголовок" href="/2026/12/20/12345/">Выпуск</a>
        <meta itemprop="datePublished" content="2026-12-20T00:00:00">
        <div itemprop="description">Описание</div>
        </article><ul class="page-nav"><li><a href="/page/2/">2</a></li></ul>
    """.trimIndent()
}
