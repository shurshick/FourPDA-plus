package io.github.shurshick.fourpdaplus.data

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class CommunityTest {
    private val source = "https://4pda.to/2026/12/31/464996/".toHttpUrl()
    private val file = PublishedFile("123", "test.zip")
    private val target = ComposerTarget(PostMode.Edit, "1", "2", "3")
    private val listing = "add_current_item('123', 'test.zip', 'a', 'b');iframe_on_un_load();"
    private val form = """<form method="post" action="/forum/index.php?showuser=45">
        <input type=hidden name=action value=save><input name=city value="Old">
        <input disabled name=email value=private><textarea name=signature>hello</textarea>
        <select name=gender><option value=0>No</option><option value=1 selected>Yes</option></select></form>"""
    private val article = """<article><h1>Title</h1></article>
        <form id=commentform method=post action="/wp-comments-post.php">
        <input name=comment_post_ID value=464996><textarea name=comment></textarea><button name=submit>Комментировать</button></form>
        <script>ModKarma({"464996":{"0":[0,0,0,9],"17":[0,0,0,2]}},6)</script>
        <div class=comment-box><ul class=comment-list>
        <li><div id=comment-17><a class=nickname data-callfn=commentform_move data-comment=17>Anna</a>
        <div class=content>Hello</div></div></li></ul></div>"""
    private suspend fun mock(vararg replies: String, test: suspend (SiteHttp, MockWebServer) -> Unit) {
        MockWebServer().use { server ->
            server.start()
            for (html in replies) server.enqueue(MockResponse.Builder()
                .addHeader("Content-Type", "text/html; charset=UTF-8").body(html).build())
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                val local = server.url(request.url.encodedPath).newBuilder().encodedQuery(request.url.encodedQuery).build()
                chain.proceed(request.newBuilder().url(local).build()).newBuilder().request(request).build()
            }.build()
            test(SiteHttp(client), server)
            assertEquals(replies.size, server.requestCount)
        }
    }

    @Test fun authenticatedArticleCacheOmitsPrivateControls() {
        val key = PageKey(PageKind.Article, source.toString())
        val content = FourPdaParser("45").parse(key, HtmlPage(key.url, article, 1)) as Page.Reader
        assertTrue(content.canComment && content.canLike && "17" in content.likeTargets)
        val snapshot = content.offlineArticle()
        assertFalse("fp_like" in snapshot || "ModKarma" in snapshot || "commentform" in snapshot)
        val cached = FourPdaParser().parse(key, HtmlPage(key.url, snapshot, 1)) as Page.Reader
        assertEquals(content.title, cached.title)
        assertFalse(cached.canComment || cached.canLike)
    }

    @Test fun ownProfileRequiresFreshValuesAndVerifiedSave() = runBlocking {
        val original = parseProfileForm(Jsoup.parse(form, profileEditUrl.toString()), "45")!!
        assertEquals("1", original.values["gender"])
        assertFalse("email" in original.values)
        assertNull(parseProfileForm(Jsoup.parse(form, profileEditUrl.toString()), "46"))
        val changed = original.values + ("city" to "New")
        mock(form, "ok", form.replace("Old", "New")) { http, server ->
            assertTrue(Community(http, "45") { true }.saveProfile(original, changed))
            server.takeRequest()
            val write = server.takeRequest()
            assertEquals("POST", write.method)
            assertEquals("45", write.url.queryParameter("showuser"))
            val body = write.body!!.utf8()
            assertTrue("city=New" in body && "signature=hello" in body && "email" !in body)
        }
        mock(form.replace("Old", "Elsewhere")) { http, _ ->
            assertFalse(Community(http, "45") { true }.saveProfile(original, changed))
        }
        mock(form, "ok", form) { http, _ ->
            assertFalse(Community(http, "45") { true }.saveProfile(original, changed))
        }
    }

    @Test fun commentChecksOwnerParentAndReadback() = runBlocking {
        val response = article.replace("</ul>", """<li><div id=comment-19>
            <a class=comment-avatar href="/forum/index.php?showuser=45"></a><div class=content>Ответ</div></div></li></ul>""")
        mock(article, "ok", response) { http, server ->
            assertTrue(Community(http, "45") { true }.comment(source, "17", "Ответ"))
            server.takeRequest()
            val write = server.takeRequest()
            assertEquals("/wp-comments-post.php", write.url.encodedPath)
            val body = write.body!!.utf8()
            assertTrue("comment_reply_ID=17" in body && "comment_reply_dp=1" in body && "%D0%9E" in body)
        }
        mock(article) { http, _ -> assertFalse(Community(http, "45") { true }.comment(source, "42", "Ответ")) }
        mock(article, "ok", response) { http, _ -> assertFalse(Community(http, "46") { true }.comment(source, "0", "Ответ")) }
        mock(article.replace("/wp-comments-post.php","https://example.org/wp-comments-post.php")) { http, _ ->
            assertFalse(Community(http, "45") { true }.comment(source, "0", "Ответ"))
        }
    }

    @Test fun noRetryOnServiceUnavailableOrSessionChange() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(503).addHeader("Retry-After", "0").build())
            server.enqueue(MockResponse.Builder().code(200).build())
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(server.url("/pages/karma")).build())
            }.build()
            val http = SiteHttp(client)
            assertFalse(http.sendChange("https://4pda.to/pages/karma?p=1&c=0&v=1".toHttpUrl(), source))
            assertEquals(1, server.requestCount)
        }
        mock(article) { http, _ ->
            var first = true
            val api = Community(http, "45") { first.also { first = false } }
            assertFalse(api.comment(source, "0", "Пример"))
        }
    }

    @Test fun ratingsAreCheckedBeforeAndAfterVoting() = runBlocking {
        val voted = article.replace("[0,0,0,", "[1,0,0,")
        for (id in listOf("0", "17")) {
            mock(article, "ok", voted) { http, server ->
                assertTrue(Community(http, "45") { true }.like(source, id))
                server.takeRequest()
                assertEquals("/pages/karma?p=464996&c=$id&v=1", server.takeRequest().url.let { it.encodedPath + "?" + it.encodedQuery })
            }
        }
        mock(voted) { http, _ -> assertFalse(Community(http, "45") { true }.like(source, "17")) }
        mock(article, "ok", article) { http, _ -> assertFalse(Community(http, "45") { true }.like(source, "17")) }
    }

    @Test fun removalOnlyAfterMatchingFileAndWithConfirmedAbsence() = runBlocking {
        mock(listing, "ok", "iframe_on_un_load();") { http, server ->
            assertEquals(emptyList<PublishedFile>(), PostComposer(http).removePublished(target, file) { true })
            server.takeRequest()
            val remove = server.takeRequest().url
            assertEquals("attach_upload_remove", remove.queryParameter("code"))
            assertEquals("123", remove.queryParameter("attach_id"))
            assertEquals("3", remove.queryParameter("attach_rel_id"))
        }
        for (after in listOf(listing, "<html>error</html>", "<form id=auth></form>")) {
            mock(listing, "ok", after) { http, _ -> assertNull(PostComposer(http).removePublished(target, file) { true }) }
        }
        mock(listing) { http, _ -> assertNull(PostComposer(http).removePublished(target, file.copy(id = "2")) { true }) }
        mock { http, _ ->
            assertNull(PostComposer(http).removePublished(target.copy(mode = PostMode.Reply), file) { true })
            assertNull(PostComposer(http).removePublished(target, file) { false })
        }
    }
}
