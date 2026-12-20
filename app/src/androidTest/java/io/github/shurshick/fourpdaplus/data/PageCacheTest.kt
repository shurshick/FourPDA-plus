package io.github.shurshick.fourpdaplus.data

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PageCacheTest {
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
                val restored = PageRepository(reopened.pages()).cached(Site.allNews)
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
