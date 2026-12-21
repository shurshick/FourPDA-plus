package io.github.shurshick.fourpdaplus.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotesTest {
    @Test
    fun restoresDistinctLegacyRowsEvenWhenTheirContentsMatch() {
        val first = LocalNote(id = 3, title = "Совет", body = "Проверить настройку", date = "2026.01.02 09:10:11")
        val second = first.copy(id = 19)
        assertEquals(listOf(first.copy(id = 0), second.copy(id = 0)), missingNotes(emptyList(), listOf(first, second)))
        assertEquals(listOf(second.copy(id = 0)), missingNotes(listOf(first), listOf(first, second)))
        assertEquals(emptyList<LocalNote>(), missingNotes(listOf(first, second), listOf(first, second)))
    }

    @Test
    fun noteRetainsCanonicalTopicAndMessage() {
        val note = topicNote("55", "Обсуждение", "120")
        assertEquals("55", topicId(requireNotNull(note.topicPage()).url))
        assertEquals("120", postTarget(requireNotNull(note.postPage()).url))
        assertEquals(note.postPage()?.url, note.safeSource())
        assertNull(note.copy(source = "javascript:alert(1)").safeSource())
        assertNull(note.copy(source = "https://secret:password@example.com/file").safeSource())
    }
}
