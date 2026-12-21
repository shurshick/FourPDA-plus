package io.github.shurshick.fourpdaplus.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AttachmentIndexTest {
    @Test
    fun parsesRowsAndLooseLinksWithDistinctFileIds() {
        val html = """
            <title>Список прикреплённых файлов</title>
            <table>
            <tr><td><a href="/forum/dl/post/88/a.zip">a.zip</a></td><td></td><td>120 МБ</td>
                <td><a href="?showtopic=55&amp;view=findpost&amp;p=120">Сообщение</a></td></tr>
            <tr><td><a href="/forum/dl/post/88/a.zip">повтор</a></td></tr>
            </table>
            <a href="/forum/dl/post/89/b.zip">b.zip</a>
        """.trimIndent()
        val files = requireNotNull(parseAttachments(html.reader(), attachmentIndex("55")))
        assertEquals(listOf("a.zip", "b.zip"), files.map(Attachment::name))
        assertEquals("120 МБ", files.first().size)
        assertEquals("120", postTarget(requireNotNull(files.first().post).url))
    }

    @Test
    fun unexpectedPageIsNotReportedAsAnEmptyIndex() {
        assertNull(parseAttachments("<title>Вход</title><form id=auth></form>".reader(), attachmentIndex("55")))
        assertEquals(emptyList<Attachment>(),
            parseAttachments("<title>Прикрепленные файлы</title><p>Нет файлов</p>".reader(), attachmentIndex("55")))
    }

    @Test
    fun exactAttachmentIsRecognizedAsAnInternalDeepLink() {
        val attachment = requireNotNull(Site.link(Site.HOME, "/forum/dl/post/7/test.zip"))
        assertEquals(PageKind.Attachment, Site.destination(attachment)?.kind)
    }
}
