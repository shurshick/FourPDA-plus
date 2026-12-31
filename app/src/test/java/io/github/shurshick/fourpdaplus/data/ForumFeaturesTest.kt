package io.github.shurshick.fourpdaplus.data

import io.github.shurshick.fourpdaplus.ui.canPollChat
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForumFeaturesTest {
    @Test
    fun chatPollingResumesOnlyForTemporaryFailures() {
        assertTrue(LoadFailure(FailureReason.Timeout, 1).canPollChat())
        assertTrue(LoadFailure(FailureReason.Http, 1, 503).canPollChat())
        assertFalse(LoadFailure(FailureReason.Http, 1, 429).canPollChat())
        assertFalse(LoadFailure(FailureReason.Challenge, 1, 403).canPollChat())
        assertFalse(LoadFailure(FailureReason.Forbidden, 1).canPollChat())
    }

    @Test
    fun favoritesRejectResponseIfSessionEndedInFlight() = runBlocking {
        var signedIn = true
        val repository = FavoritesRepository({
            signedIn = false
            FetchResult.Ok(HtmlPage(favoritesUrl.toString(), "Нет подписок", 0))
        }, { signedIn })
        val error = runCatching { repository.load(favoritesUrl) }.exceptionOrNull()
        assertEquals(FailureReason.Forbidden, (error as? FavoritesFailure)?.failure?.reason)
    }

    @Test
    fun editRequestRoundTripsAllFieldsWithOneEncoding() {
        val fields = listOf("p" to "42", "t" to "12", "Post" to "[b]Текст + 15% & строка[/b]\n№2",
            "post_edit_reason" to "Правка", "attachments[]" to "1", "attachments[]" to "2")
        fun verify(input: List<Pair<String, String>>, encoding: String) {
            val request = encodePostFields(input)
            val decoded = (0 until request.size).map {
                request.name(it) to java.net.URLDecoder.decode(request.encodedValue(it), encoding)
            }
            assertEquals(input, decoded)
        }
        verify(fields, "windows-1251")
        verify(fields.map { if (it.first == "Post") "Post" to (it.second + " 🚀 É 中文") else it }, "UTF-8")
        verify(fields + ("TopicTitle" to "Wi‑Fi"), "UTF-8")
    }

    @Test
    fun favoriteUsesSubscriptionIdAndServerSuppliedPages() {
        val url = ListingOptions(order = TopicOrder.Title).apply(favoritesUrl)
        val html = """
            <div data-item-fid="71" data-item-track="daily" data-item-pin="1">
                <a href="?showuser=21">Автор</a><a href="?showforum=17"><img alt="Подфорум"></a><a href="?showtopic=42">Форумная тема</a>
                <span class="topic_desc">Описание</span>
                <a href="?showforum=16">Раздел</a>
                <a href="?showtopic=42&amp;view=getnewpost">Новое</a>
                <a href="?showtopic=42&amp;view=getlastpost">Последнее</a>
            </div>
            <a href="?act=fav&amp;type=topics&amp;st=20">»</a>
        """.trimIndent()
        val page = requireNotNull(parseFavorites(HtmlPage(url.toString(), html, 0)))
        val saved = page.items.single()
        assertEquals("71", saved.id)
        assertEquals("Форумная тема", saved.entry.title)
        assertEquals("42", topicId(saved.entry.key.url))
        assertTrue(saved.entry.unread)
        assertTrue(saved.pinned)
        assertEquals(Subscription.Daily, saved.subscription)
        assertTrue(saved.firstUnread?.url?.contains("getnewpost") == true)
        assertTrue(saved.last?.url?.contains("getlastpost") == true)
        assertEquals("20", page.next?.queryParameter("st"))
        assertEquals("title", page.next?.queryParameter("sort_key"))
        assertNull(parseFavorites(HtmlPage(url.toString(), """<form><input name="selectedtids"><input name="tact"></form>""", 0)))
        assertEquals(emptyList<Favorite>(), parseFavorites(HtmlPage(url.toString(), "Список избранного пуст", 0))?.items)
        assertNull(parseFavorites(HtmlPage(url.toString(), """<form id="auth"><input name="login"></form>""", 0)))
    }

    @Test
    fun subscriptionRechecksTheServerInsteadOfTrustingTheActionResponse() = runBlocking {
        val calls = mutableListOf<String>()
        var subscription = "none"
        val repository = FavoritesRepository({ request ->
            calls += request
            val url = request.toHttpUrl()
            if (url.queryParameter("selectedtids") == "19") subscription = url.queryParameter("tact").orEmpty()
            FetchResult.Ok(HtmlPage(favoritesUrl.toString(),
                """<div data-item-fid="19" data-item-track="$subscription" data-item-pin="0"><a href="?showtopic=42">Тема</a></div>""",
                0))
        }, { true })
        repository.change(FavoriteChange.Subscribe("42", Subscription.Weekly))
        assertEquals(3, calls.size)
        assertEquals("19", calls[1].toHttpUrl().queryParameter("selectedtids"))
        assertEquals("weekly", calls[1].toHttpUrl().queryParameter("tact"))
        assertEquals(Subscription.Weekly, repository.topic("42")?.subscription)
    }

    @Test
    fun favoritesAddPinAndRemoveUseDistinctTopicAndFavoriteIds() = runBlocking {
        var added = false
        var pinned = false
        val repository = FavoritesRepository({ request ->
            val url = request.toHttpUrl()
            when {
                url.queryParameter("type") == "add" -> {
                    assertEquals("42", url.queryParameter("t"))
                    assertEquals("immediate", url.queryParameter("track_type"))
                    added = true
                }
                url.queryParameter("tact") != null -> {
                    assertEquals("19", url.queryParameter("selectedtids"))
                    when (url.queryParameter("tact")) {
                        "pin" -> pinned = true
                        "unpin" -> pinned = false
                        "delete" -> added = false
                        else -> error("Unexpected action")
                    }
                }
            }
            val html = if (added) {
                """<div data-item-fid="19" data-item-track="immediate" data-item-pin="${if (pinned) 1 else 0}"><a href="?showtopic=42">Тема</a></div>"""
            } else "<p>Нет избранных тем</p>"
            FetchResult.Ok(HtmlPage(favoritesUrl.toString(), html, 0))
        }, { true })

        repository.change(FavoriteChange.Subscribe("42", Subscription.Immediate))
        repository.change(FavoriteChange.Pin(requireNotNull(repository.topic("42"))))
        assertTrue(repository.topic("42")?.pinned == true)
        repository.change(FavoriteChange.Pin(requireNotNull(repository.topic("42"))))
        assertFalse(requireNotNull(repository.topic("42")).pinned)
        repository.change(FavoriteChange.Remove(requireNotNull(repository.topic("42"))))
        assertNull(repository.topic("42"))
    }

    @Test
    fun publicTopicPreservesPostAnchorAndSpoilerWithoutSiteScripts() {
        val url = "https://4pda.to/forum/index.php?showtopic=42&st=20#entry500"
        val html = """
            <title>Тема - 4PDA</title>
            <div id="navstrip"><a href="?showforum=9">Раздел</a></div>
            <div class="pagination">52 страницы <span class="pagecurrent">2</span>
                <a href="?showtopic=42">1</a>
                <a href="?showtopic=42&amp;st=40">3</a>
                <a href="?showtopic=42&amp;st=1020">»</a>
            </div>
            <div class="post"><span class="post_nick"><a href="?showuser=9">Автор</a></span>
              <span class="post_date">Вчера</span>
              <div class="post_body" id="post-main-500">
                <div class="post-block spoil"><div class="block-title">Фото</div><div class="block-body">Текст</div></div>
                <script>location.href = 'https://example.org/'</script>
              </div>
            </div>
        """.trimIndent()
        val result = FourPdaParser().parse(PageKey(PageKind.Topic, url), HtmlPage(url, html, 0)) as Page.Reader
        assertEquals("500", result.target)
        assertTrue(result.html.contains("""id="entry500""""))
        assertTrue(result.html.contains("<summary>Фото</summary>"))
        assertFalse(result.html.contains("<script"))
        assertTrue(result.html.contains("Автор"))
        assertEquals(52, result.pager?.count)
        assertEquals("https://4pda.to/forum/index.php?showtopic=42&st=80", result.pager?.key(5)?.url)
        assertEquals("https://4pda.to/forum/index.php?showforum=9", result.forum?.url)
    }

    @Test
    fun profileSearchUsesMemberIdAndManualSearchKeepsName() {
        val query = SearchQuery("", "Author", null, null, true, "pst", "dd", true, "123")
        assertEquals("123", query.url().queryParameter("username-id"))
        assertEquals(null, query.url().queryParameter("username"))
        val manual = query.copy(authorId = null).url()
        assertEquals("Author", manual.queryParameter("username"))
        assertEquals(null, manual.queryParameter("username-id"))
    }

    @Test
    fun searchUsesCyrillicEncodingAndForumAndTopicParameters() {
        val query = SearchQuery("Тест", "", "4", "42", true, "pst", "dd", true).url()
        assertTrue(query.encodedQuery.orEmpty().contains("query=%D2%E5%F1%F2"))
        assertEquals("4", query.queryParameter("forums[]"))
        assertEquals("42", query.queryParameter("topics[]"))
        val html = """
            <table><tr><th>Название темы</th></tr>
            <tr><td><a href="/forum/index.php?showtopic=42">Тема</a></td></tr></table>
            <div class="pagination"><a href="?act=search&amp;st=20">2</a></div>
        """.trimIndent()
        val results = requireNotNull(parseSearch(HtmlPage(query.toString(), html, 0)))
        assertEquals("42", topicId(results.entries.single().key.url))
        assertEquals("20", results.next?.queryParameter("st"))
    }

    @Test
    fun editorAcceptsOnlyForumFormAndPreviewEscapesRawTags() {
        val html = """
            <form id="postingform" method="post" action="/forum/index.php">
            <input type="hidden" name="auth_key" value="example">
            <input type="hidden" name="act" value="Post"><input type="hidden" name="CODE" value="03">
            <textarea name="Post">Первая строка
            Вторая строка</textarea>
            </form>
        """.trimIndent()
        val url = "https://4pda.to/forum/index.php?act=post&do=reply_post&f=9&t=42"
        val parsed = parsePostForm(HtmlPage(url, html, 0))
        assertNotNull(parsed)
        assertEquals("Post", parsed?.textField)
        assertTrue(parsed?.text?.contains("\n") == true)
        assertNull(parsePostForm(HtmlPage(url, html.replace("action=\"/forum/index.php\"", "action=\"https://example.org/\""), 0)))
        val preview = bbCodePreview("[b]Текст[/b][spoiler=Фото]<img src=x onerror=1>[/spoiler]")
        assertTrue(preview.contains("<strong>Текст</strong>"))
        assertTrue(preview.contains("<summary>Фото</summary>"))
        assertFalse(preview.contains("<img"))
    }
}
