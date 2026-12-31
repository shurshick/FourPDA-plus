package io.github.shurshick.fourpdaplus.data

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PageCacheTest {
    @Test
    fun restoresTheReadingPositionAfterClosingDatabase() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "topic-position-test.db"
        context.deleteDatabase(name)
        val page = Site.HOME + "forum/index.php?showtopic=313&st=20"
        val target = "$page#entry102"
        val visit = TopicVisit("guest", "313", "Тема", page, 10)
        try {
            val first = Room.databaseBuilder(context, PublicDatabase::class.java, name).build()
            try {
                val history = first.history()
                history.record(visit)
                history.record(visit.copy(owner = "account-b"))
                history.rememberPost("guest", "313", target, 20)
                history.rememberPost("guest", "313", "$page#entry101", 15)
                history.record(visit.copy(url = "$page#entry101", openedAt = 18))
                history.record(visit.copy(openedAt = 25))
                first.pages().put(CachedPage("Topic", page, page, """
                    <title>Тема - 4PDA</title>
                    <div class="post_body" id="post-main-101">Первое сообщение</div>
                    <div class="post_body" id="post-main-102">Последнее прочитанное сообщение</div>
                """.trimIndent(), 1))
            } finally {
                first.close()
            }
            val db = Room.databaseBuilder(context, PublicDatabase::class.java, name).build()
            try {
                assertEquals(target, db.history().get("guest", "313")?.url)
                assertEquals(page, db.history().get("account-b", "313")?.url)
                val alias = PageKey(PageKind.Topic, Site.HOME + "forum/index.php?st=20&showtopic=313#entry102")
                val restored = PageRepository(db.pages(), history = db.history()).cached(alias)
                assertEquals("102", (restored?.value as Page.Reader).target)
                assertEquals(target, db.history().get("guest", "313")?.url)
            } finally {
                db.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun restoresNewsAfterClosingDatabase() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "cache-test.db"
        context.deleteDatabase(name)
        try {
            val first = Room.databaseBuilder(context, PublicDatabase::class.java, name).build()
            try {
                first.pages().put(CachedPage(
                    "Feed", Site.HOME, Site.HOME,
                    """<article class="post"><a title="Проверка кеша" href="/2026/12/20/12345/">Новости</a><meta itemprop="datePublished" content="2026-12-20"></article>""",
                    1,
                ))
            } finally {
                first.close()
            }
            val reopened = Room.databaseBuilder(context, PublicDatabase::class.java, name).build()
            try {
                val repository = PageRepository(reopened.pages())
                val search = newsSearch("кеша").url
                reopened.pages().put(CachedPage("Feed", search, search,
                    """<ul class="search-list"><li><h1><a rel="bookmark" href="/2026/12/20/12345/test/">Проверка кеша</a></h1></li>
                       <li><h1><a rel="bookmark" href="/2026/12/21/12346/">История кеша</a></h1></li></ul>""", 2))
                assertEquals(listOf("Проверка кеша", "История кеша"), repository.localNews("КЕША").entries.map { it.title })
                val restored = repository.cached(Site.allNews)
                assertEquals("Проверка кеша", (restored?.value as Page.Listing).entries.single().title)
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }
}
