package io.github.shurshick.fourpdaplus.data

import android.content.Context
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import io.github.shurshick.fourpdaplus.ui.FavoritesModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForumDatabaseTest {
    @Test
    fun retryKeepsEarlierFavoritesAndReturnKeepsNextPage(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, PublicDatabase::class.java).build()
        try {
            var requests = 0
            val repository = FavoritesRepository({ url ->
                requests++
                val second = "st=20" in url
                val id = if (second) 72 else 71
                val html = """<div data-item-fid="$id"><a href="?showtopic=$id">Тема $id</a></div>""" +
                    if (second) "" else """<a href="?act=fav&amp;type=topics&amp;st=20">Дальше</a>"""
                if (requests == 2) FetchResult.Failed(LoadFailure(FailureReason.Timeout, 1))
                else FetchResult.Ok(HtmlPage(url, html, 1))
            }, { true })
            val model = FavoritesModel(repository, db.favorites(), "test")
            suspend fun settled() = withTimeout(15_000) { model.state.first { !it.loading } }
            withContext(Dispatchers.Main) { model.open() }
            assertEquals(listOf("71"), settled().items.map { it.id })
            withContext(Dispatchers.Main) { model.more() }
            assertEquals(FailureReason.Timeout, settled().failure?.reason)
            withContext(Dispatchers.Main) { model.retry() }
            assertEquals(listOf("71", "72"), settled().items.map { it.id })
            withContext(Dispatchers.Main) { model.open() }
            assertEquals(2, settled().items.size)
            assertEquals(3, requests)
        } finally {
            db.close()
        }
    }

    @Test
    fun migratesPreviousCacheAndKeepsForumDataScopedToAccount(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "forum-db-migration-test.db"
        context.deleteDatabase(name)
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { legacy ->
            legacy.execSQL("CREATE TABLE page_cache (kind TEXT NOT NULL, url TEXT NOT NULL, finalUrl TEXT NOT NULL, html TEXT NOT NULL, storedAt INTEGER NOT NULL, PRIMARY KEY(kind, url))")
            legacy.execSQL("INSERT INTO page_cache VALUES ('Feed', 'https://4pda.to/', 'https://4pda.to/', 'cached', 1)")
            legacy.version = 1
        }
        val db = Room.databaseBuilder(context, PublicDatabase::class.java, name).addMigrations(historyMigration).build()
        try {
            assertEquals("cached", db.pages().get("Feed", Site.HOME)?.html)
            val topic = PageKey(PageKind.Topic, Site.HOME + "forum/index.php?showtopic=313")
            val page = FavoritesPage(listOf(Favorite("72", Entry(topic, "Тема"), null, null, null, true, Subscription.Daily)), null)
            val options = ListingOptions(order = TopicOrder.Title)
            db.favorites().save(favoriteSnapshot("account-a", options, page))
            assertEquals(options to page, parseFavoriteSnapshot(requireNotNull(db.favorites().get("account-a"))))
            assertNull(db.favorites().get("account-b"))
            db.drafts().put(PostDraft("account-a", "Reply", "Текст", "", ""))
            assertNull(db.drafts().get("account-b", "Reply"))
            assertEquals("Текст", db.drafts().get("account-a", "Reply")?.body)
            db.history().put(TopicVisit("account-a", "313", "Тема", topic.url, 4))
            assertNull(db.history().get("account-b", "313"))
            assertEquals(topic.url, db.history().get("account-a", "313")?.url)
            db.notes().insert(LocalNote(title = "Заметка после обновления", topicId = "313"))
            assertEquals("Заметка после обновления", db.notes().all().single().title)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
