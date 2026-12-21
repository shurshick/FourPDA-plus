package io.github.shurshick.fourpdaplus.data

import androidx.core.net.toUri
import androidx.test.platform.app.InstrumentationRegistry
import okio.Buffer
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PostMultipartTest {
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
                resolver = app.contentResolver, file = PostFile(file.toUri(), "draft.txt", "text/plain", file.length()))
            val bytes = Buffer().also(payload::writeTo).readUtf8()
            assertTrue(bytes.contains("name=\"FILE_UPLOAD[]\"; filename=\"draft.txt\""))
            assertTrue(bytes.contains("test-attachment-key"))
            assertTrue(bytes.contains(testBytes))
            assertTrue(bytes.contains("[b]Тест[/b]"))
        } finally {
            file.delete()
        }
    }
}
