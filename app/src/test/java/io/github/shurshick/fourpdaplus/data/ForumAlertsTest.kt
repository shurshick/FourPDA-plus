package io.github.shurshick.fourpdaplus.data

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForumAlertsTest {
    @Test
    fun onlyAnIncreaseNotifiesForQms() {
        val item = AlertEvent("3", qmsPage("7"))
        val current = mapOf("contact" to item)
        assertTrue(newAlertEvents(AlertSource.Qms, null, current).isEmpty())
        assertEquals(listOf(item), newAlertEvents(AlertSource.Qms, mapOf("contact" to "2"), current))
        assertTrue(newAlertEvents(AlertSource.Qms, mapOf("contact" to "3"), current).isEmpty())
        assertTrue(newAlertEvents(AlertSource.Qms, mapOf("contact" to "4"), current).isEmpty())
    }

    @Test
    fun quietHoursDeferNewCountsAndAcknowledgeItemsAlreadyRead() {
        val known = mapOf("new" to "1", "read" to "2")
        val event = AlertEvent("3", qmsPage("7"))
        val duringQuiet = mapOf("new" to event, "newPartner" to AlertEvent("1", qmsPage("8")))
        val carryOver = nextAlertSnapshot(AlertSource.Qms, known, duringQuiet, quiet = true)
        assertEquals(mapOf("new" to "1"), carryOver)
        assertEquals(2, newAlertEvents(AlertSource.Qms, carryOver, duringQuiet).size)
        val saved = nextAlertSnapshot(AlertSource.Qms, carryOver, duringQuiet, quiet = false)
        assertTrue(newAlertEvents(AlertSource.Qms, saved, duringQuiet).isEmpty())
    }

    @Test
    fun quietHoursCanCrossMidnight() {
        val plan = AlertSettings(quiet = true, quietStart = 22 * 60, quietEnd = 8 * 60)
        assertFalse(plan.quietAt(21 * 60 + 59))
        assertTrue(plan.quietAt(22 * 60))
        assertTrue(plan.quietAt(1))
        assertFalse(plan.quietAt(8 * 60))
    }

    @Test
    fun mentionsUseCounterWithoutOpeningReadPage() {
        val address = forumHome.toString()
        assertEquals(4, unreadMentions(Jsoup.parse("""<a href="?act=mentions" data-count="4">Упоминания</a>""", address)))
        assertEquals(0, unreadMentions(Jsoup.parse("""<a href="?act=mentions">Упоминания</a>""", address)))
        assertNull(unreadMentions(Jsoup.parse("""<form id="auth"></form>""", address)))
    }
}
