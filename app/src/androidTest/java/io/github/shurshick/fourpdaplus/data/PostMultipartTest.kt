package io.github.shurshick.fourpdaplus.data

import androidx.core.net.toUri
import androidx.test.platform.app.InstrumentationRegistry
import okio.Buffer
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PostMultipartTest {
    @Test fun mediaUploadAndReplyUseServerIdsWithoutExternalRequests(): Unit = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val cache = object : PageCache {
            override suspend fun get(kind: String, url: String): CachedPage? = error("private page")
            override suspend fun put(page: CachedPage) = error("private page")
            override suspend fun feedUrls(): List<String> = error("private page")
            override suspend fun trim() = error("private page")
        }
        val transcript = mutableListOf<String>()
        val client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val wire = Buffer().also(requireNotNull(request.body)::writeTo).readUtf8()
            val action = request.url.queryParameter("act")
            val result = when (action) {
                "attach" -> {
                    check("FILE_UPLOAD" in wire && "photo.jpg" in wire && "photo-content" in wire && "MSG" in wire)
                    if ("check" in wire) {
                        transcript.add("check")
                        "\u00030\u0003"
                    } else {
                        check("upload" in wire)
                        transcript.add("upload")
                        "\u000397\u0002photo\u0002jpg\u0003"
                    }
                }
                "qms-xhr" -> {
                    check("attaches=97" in wire && "action=send-message" in wire && "mid=21" in wire && "t=9" in wire)
                    transcript.add("send")
                    "<div>ok</div>"
                }
                "qms" -> {
                    transcript.add("refresh")
                    """<div id="thread-inside-top"></div><div class="list-group-item our-message">
                    <input name="message-id[30]"><div class="msg-content"><a href="/forum/dl/post/97/photo.jpg">photo.jpg</a></div>
                    </div><div id="thread-inside-bottom"></div><textarea name=message></textarea>"""
                }
                else -> error("unexpected request")
            }
            val mime = if (action == "attach") "text/plain" else "text/html"
            okhttp3.Response.Builder().request(request).code(200).message("OK")
                .protocol(okhttp3.Protocol.HTTP_1_1).body(result.toResponseBody(mime.toMediaType())).build()
        }.build()
        var signedIn = true
        val repo = PageRepository(cache, SiteHttp(client), persist = false, authorized = { signedIn })
        val key = qmsPage("21","9")
        val photo = File.createTempFile("photo", ".jpg", app.cacheDir)
        try {
            photo.writeText("photo-content")
            val file = PostFile(photo.toUri(),"photo.jpg","image/jpeg",photo.length())
            val progress = mutableListOf<Int>()
            val id = requireNotNull(repo.uploadMedia(key, file, app.contentResolver) { progress.add(it) })
            check(progress.last() == 100)
            val chat = Page.QmsChat(Page.Reader("title", ""), emptyList(), true)
            check(repo.sendQms(key, chat, "", listOf(id)) != null)
            signedIn = false
            check(repo.uploadMedia(key, file, app.contentResolver) == null)
            check(repo.sendQms(key, chat, "", listOf(id)) == null)
            check(transcript == listOf("check", "upload", "send", "refresh"))
        } finally { photo.delete() }
    }

    @Test fun preparesTheSelectedFileAndFormattedTextWithoutNetworking() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val url = Site.HOME + "forum/index.php?act=post&do=reply_post&f=9&t=42"
        val html = """
            <form id="postingform" method="post" action="/forum/index.php" enctype="multipart/form-data">
            <input type="hidden" name="auth_key" value="test-key">
            <input type="hidden" name="act" value="Post">
            <input type="hidden" name="attach_post_key" value="test-attachment-key">
            <textarea name="Post"></textarea>
            <input type="file" name="FILE_UPLOAD[]">
            </form>
        """.trimIndent()
        val form = requireNotNull(parsePostForm(HtmlPage(url, html, 0)))
        val file = File.createTempFile("editor-test", ".txt", app.cacheDir)
        try {
            val testBytes = "Содержимое файла"
            file.writeText(testBytes)
            val payload = postBody(form, "[b]Тест[/b]", "", "", signature = false, emoticons = false,
                resolver = app.contentResolver, files = listOf(PostFile(file.toUri(), "draft.txt", "text/plain", file.length()),
                    PostFile(file.toUri(), "second.txt", "text/plain", file.length())))
            val bytes = Buffer().also(payload::writeTo).readUtf8()
            assertTrue(bytes.contains("name=\"FILE_UPLOAD[]\"; filename=\"draft.txt\""))
            assertTrue(bytes.contains("second.txt"))
            assertTrue(bytes.contains("test-attachment-key"))
            assertTrue(bytes.contains(testBytes))
            assertTrue(bytes.contains("[b]Тест[/b]"))
        } finally {
            file.delete()
        }
    }
}
