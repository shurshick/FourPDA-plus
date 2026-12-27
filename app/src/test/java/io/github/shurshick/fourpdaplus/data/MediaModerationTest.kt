package io.github.shurshick.fourpdaplus.data

import okhttp3.FormBody
import org.junit.Assert.*
import org.junit.Test

class MediaModerationTest {
    private val url = moderationUrl("22", 100, 0).toString()
    private val html = """
        <a href="?act=mmod&t=22&st=100">2</a>
        <form method="post" action="/forum/index.php?act=mmod&t=22">
        <input type=hidden name=auth_key value=test>
        <div id=anchor-p101><input type=checkbox name="postsel[]" value=101><a href="?showuser=5">John</a> hello</div>
        <div id=anchor-p102><input type=checkbox name="postsel[]" value=102><a href="?showuser=6">Mary</a> bye</div>
        <div id=anchor-p103><input disabled type=checkbox name="postsel[]" value=103><a href="?showuser=7">Joe</a></div>
        <select name=postact><option value=del>Удалить</option><option value=mov>Переместить</option></select>
        </form>
    """.trimIndent()
    private fun parse(text: String) = parseModeration("22", HtmlPage(url, text, 0))
    private fun FormBody.values() = (0 until size).associate { name(it) to value(it) }

    @Test fun moderatorSelectionIsScopedToCurrentPageAndAllowedActions() {
        val form = requireNotNull(parse(html))
        assertEquals(listOf("101", "102"), form.posts.map { it.id })
        assertEquals("2", form.pages.single().first)
        val fields = form.body(setOf("101","102"), "33").values()
        assertEquals("mov", fields["postact"])
        assertEquals("33", fields["postarg"])
        assertEquals("101,102", fields["postsel2"])
        assertEquals("test", fields["auth_key"])
        assertEquals("del", form.body(setOf("101"), null).values()["postact"])
        for (invalid in listOf("22", "0", "33&foo=1", "-1"))
            assertTrue(runCatching { form.body(setOf("101"), invalid) }.isFailure)
        assertTrue(runCatching { form.body(setOf("103"), null) }.isFailure)
        assertTrue(runCatching { form.body(emptySet(), null) }.isFailure)
        val limited = requireNotNull(parse(html.replace("value=del", "disabled value=del")))
        assertTrue(runCatching { limited.body(setOf("101"), null) }.isFailure)
    }

    @Test fun rejectWrongTopicHostOrMissingPermissions() {
        assertNull(parse(html.replace("t=22","t=23")))
        assertNull(parse(html.replace("/forum/", "https://example.org/forum/")))
        assertNull(parse("<div class=errorwrap>Нет доступа</div>"))
        assertNull(parse(html.replace("postsel[]", "other")))
    }

    @Test fun qmsUploadProtocolRequiresPositiveIdAndMetadata() {
        assertEquals("0", qmsUploadResult("\u00030\u0003"))
        assertEquals("91", qmsUploadResult("\u000391\u0002image\u0002jpg\u0003"))
        for (response in listOf("-1", "-2", "42", "0abc", "<html>error</html>", ""))
            assertNull(qmsUploadResult(response))
        assertEquals("1,2", FormBody.Builder().withMedia(listOf("1","2","1")).build().values()["attaches"])
        assertTrue(runCatching { FormBody.Builder().withMedia(listOf("-1")) }.isFailure)
        assertTrue(FormBody.Builder().withMedia(emptyList()).build().values().isEmpty())
    }

    @Test fun existingFilesCanBeReinsertedWithoutChangingTheServer() {
        val files = publishedFiles("""
            add_current_item( '514', 'img.png', 'image/png', '120' );
            add_current_item('514', 'img.png', '', '');
            add_current_item('515', 'x&#93;[url]', '', '');
        """)
        assertEquals("[attachment=514:img.png]", files.single().bbCode(false))
        assertEquals("[spoiler][attachment=514:img.png][/spoiler]", files.single().bbCode(true))
    }

    @Test fun oneOldDraftOrManyFilesRoundTripWithoutDuplicates() {
        val a = "content://documents/a"
        val b = "content://documents/b"
        assertEquals(a, listOf(a).draftValue())
        assertEquals(listOf(a,b), listOf(a,b,a).draftValue().draftPaths())
        assertNull(emptyList<String>().draftValue())
    }
}
