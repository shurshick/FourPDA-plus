package io.github.shurshick.fourpdaplus.data

import android.database.sqlite.SQLiteException
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import okhttp3.HttpUrl
import kotlinx.coroutines.withContext

@Entity(tableName = "page_cache", primaryKeys = ["kind", "url"])
internal data class CachedPage(
    val kind: String,
    val url: String,
    val finalUrl: String,
    val html: String,
    val storedAt: Long,
)

@Dao
internal interface PageCache {
    @Query("SELECT * FROM page_cache WHERE kind = :kind AND url = :url")
    suspend fun get(kind: String, url: String): CachedPage?

    @Query("SELECT url FROM page_cache WHERE kind = 'Feed' ORDER BY storedAt DESC LIMIT 40")
    suspend fun feedUrls(): List<String>

    @Upsert
    suspend fun put(page: CachedPage)

    @Query("DELETE FROM page_cache WHERE rowid IN (SELECT rowid FROM page_cache ORDER BY storedAt DESC LIMIT -1 OFFSET 40)")
    suspend fun trim()
}

@Database(
    entities = [
        CachedPage::class, TopicVisit::class, PostDraft::class, FavoriteSnapshot::class, LocalNote::class,
        NoteLink::class, NoteInsert::class,
    ],
    version = 5,
    autoMigrations = [AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5)],
)
internal abstract class PublicDatabase : RoomDatabase() {
    abstract fun pages(): PageCache
    abstract fun history(): TopicHistory
    abstract fun drafts(): PostDrafts
    abstract fun favorites(): FavoritesCache
    abstract fun notes(): NotesDao
    abstract fun noteSync(): NotesSyncDao
}

internal val historyMigration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS favorites_cache (owner TEXT NOT NULL PRIMARY KEY, data TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS post_drafts (owner TEXT NOT NULL, target TEXT NOT NULL, body TEXT NOT NULL, title TEXT NOT NULL, reason TEXT NOT NULL, PRIMARY KEY(owner, target))")
        db.execSQL("CREATE TABLE IF NOT EXISTS topic_history (owner TEXT NOT NULL, topic TEXT NOT NULL, title TEXT NOT NULL, url TEXT NOT NULL, openedAt INTEGER NOT NULL, PRIMARY KEY(owner, topic))")
    }
}

internal data class RestoredPage(val value: Page, val storedAt: Long, val url: String)

internal sealed interface RefreshResult {
    data class Content(val value: Page, val saved: Boolean, val responseMillis: Long, val url: String) : RefreshResult
    data class Failed(val failure: LoadFailure) : RefreshResult
}

internal class PageRepository(
    private val cache: PageCache,
    private val http: SiteHttp = SiteHttp(),
    private val parser: PageParser = FourPdaParser(),
    private val persist: Boolean = true,
    private val history: TopicHistory? = null,
    private val owner: String = "guest",
    private val authorized: () -> Boolean = { false },
) {
    val community = Community(http, owner, authorized)

    suspend fun cached(key: PageKey): RestoredPage? = withContext(Dispatchers.Default) {
        if (key.privatePage()) return@withContext null
        val openedAt = System.currentTimeMillis()
        val storageUrl = key.cacheUrl()
        val cached = try {
            cache.get(key.kind.name, storageUrl) ?: key.url.takeIf { it != storageUrl }?.let {
                cache.get(key.kind.name, it)
            }
        } catch (_: SQLiteException) {
            null
        } ?: return@withContext null
        parser.parse(key, HtmlPage(cached.finalUrl, cached.html, 0))?.let { page ->
            if (page is Page.Reader && key.kind == PageKind.Topic) {
                try { recordVisit(page, key, cached.finalUrl, openedAt) } catch (_: SQLiteException) { }
            }
            RestoredPage(page, cached.storedAt, cached.finalUrl)
        }
    }

    suspend fun localNews(query: String): Page.Listing = withContext(Dispatchers.Default) {
        val matches = linkedMapOf<String, Entry>()
        val urls = try { cache.feedUrls() } catch (_: SQLiteException) { emptyList() }
        for (url in urls) {
            val feed = cached(PageKey(PageKind.Feed, url))?.value as? Page.Listing ?: continue
            for (item in feed.entries) {
                // Search links can include a slug after the same numeric article ID.
                val id = Site.link(url, item.key.url)?.pathSegments?.getOrNull(3) ?: item.key.url
                if (id !in matches && item.matchesFilter(query)) matches[id] = item
            }
        }
        Page.Listing("В сохранённых лентах · $query", matches.values.toList(), null,
            emptyMessage = "В сохранённых лентах совпадений нет")
    }

    val refreshCached = !persist

    private suspend fun recordVisit(page: Page.Reader, key: PageKey, resolved: String, openedAt: Long) {
        val dao = history ?: return
        val url = key.topicLocation(resolved, page.target ?: postTarget(key.url)) ?: return
        if (!persist && !authorized()) return
        val topic = requireNotNull(url.queryParameter("showtopic"))
        dao.record(TopicVisit(owner, topic, page.title, url.toString(), openedAt))
    }

    suspend fun rememberPost(key: PageKey, resolved: String, post: String, viewedAt: Long) {
        if (key.kind != PageKind.Topic || (!persist && !authorized())) return
        val url = key.topicLocation(resolved, post)?.takeIf { it.fragment != null } ?: return
        try {
            history?.rememberPost(owner, requireNotNull(url.queryParameter("showtopic")), url.toString(), viewedAt)
        } catch (_: SQLiteException) { }
    }

    suspend fun moderation(topic: String, url: okhttp3.HttpUrl): ModerationForm? {
        if (!authorized() || !url.moderationFor(topic)) return null
        val html = (http.get(url.toString()) as? FetchResult.Ok)?.page ?: return null
        return withContext(Dispatchers.Default) { parseModeration(topic, html) }.takeIf { authorized() }
    }

    suspend fun moderate(form: ModerationForm, ids: Set<String>, destination: String?): Boolean {
        if (!authorized() || !form.action.moderationFor(form.topic)) return false
        val body = form.body(ids, destination)
        val result = http.submit(form.action.toString(), body, form.source.toString())
        return result is FetchResult.Ok && authorized() && withContext(Dispatchers.Default) {
            org.jsoup.Jsoup.parse(result.page.html).select(".errorwrap, .form-error, .msgbox.error, form#auth").isEmpty()
        }
    }

    suspend fun loadReputation(action: ReputationAction): ReputationForm? {
        if (!authorized() || owner == action.member) return null
        return http.loadReputationForm(action)?.takeIf { authorized() }
    }

    suspend fun changeReputation(form: ReputationForm, reason: String): String {
        if (!authorized() || owner == form.action.member) return "Нужен вход в 4PDA"
        val response = http.submit(forumHome.toString(), form.body(reason), form.action.url)
        if (!authorized()) return "Аккаунт изменился"
        return withContext(Dispatchers.Default) {
            if (response is FetchResult.Ok) reputationFeedback(response.page.html)
            else "Нет подтверждения от 4PDA. Проверьте историю репутации перед повтором."
        }
    }

    suspend fun vote(post: String, positive: Boolean): VoteResult {
        if (!authorized()) return VoteResult.Unknown
        return http.vote(post, positive)
    }

    suspend fun uploadMedia(key: PageKey, file: PostFile, resolver: android.content.ContentResolver, progress: (Int) -> Unit = {}): String? {
        if (key.kind != PageKind.Qms || file.size == 0L) return null
        for (check in listOf(true, false)) {
            if (!authorized()) return null
            val reply = http.uploadQms(qmsUploadBody(file, resolver, check, progress), key.url) as? FetchResult.Ok ?: return null
            val id = qmsUploadResult(reply.page.html) ?: return null
            if (id != "0") return id.takeIf { authorized() }
        }
        return null
    }

    suspend fun beginQms(key: PageKey, recipient: String, title: String, text: String, ids: List<String> = emptyList()): PageKey? {
        if (!authorized() || key.kind != PageKind.Qms) return null
        return withContext(Dispatchers.Default) {
            createQmsThread(http, key, recipient, title, text, ids)
        }?.takeIf { authorized() }
    }

    suspend fun removeQms(key: PageKey, item: QmsRemoval, current: Page): Page? {
        if (!authorized() || item !in current.removableItems()) return null
        val (url, body) = qmsRemovalRequest(key, item) ?: return null
        if (http.submit(url, body, key.url) !is FetchResult.Ok || !authorized()) return null
        val updated = (refresh(key) as? RefreshResult.Content)?.value ?: return null
        if (!authorized()) return null
        return when {
            updated is Page.QmsChat && !item.thread && updated.messages.none { it.id == item.id } -> updated
            updated is Page.Listing && item.thread && updated.entries.none { entry ->
                Site.link(entry.key.url, entry.key.url)?.queryParameter("t") == item.id
            } -> updated
            else -> null
        }
    }

    suspend fun sendQms(key: PageKey, previous: Page.QmsChat, text: String, ids: List<String> = emptyList()): Page.QmsChat? {
        if (!authorized() || key.kind != PageKind.Qms || !previous.canReply) return null
        val reply = sendQmsMessage(http, key, text, ids)
        if (reply is FetchResult.Failed && reply.failure.reason in setOf(FailureReason.Challenge, FailureReason.Forbidden)) return null
        val next = (refresh(key) as? RefreshResult.Content)?.value as? Page.QmsChat ?: return null
        val prior = previous.messages.map(QmsMessage::id).toSet()
        val normalized = text.trim().replace(Regex("""\s+"""), " ")
        return next.takeIf { chat -> authorized() && chat.messages.any {
            it.outgoing && it.id.isNotBlank() && it.id !in prior &&
                (if (ids.isEmpty()) it.text == normalized else it.fileIds.containsAll(ids))
        } }
    }

    suspend fun topicSignatures(key: PageKey, url: String, page: Page.Reader): Page.Reader {
        if (key.kind != PageKind.Topic || !authorized()) return page
        val source = if (postTarget(key.url) != null) key.url else url
        val desktop = (http.desktopTopic(source) as? FetchResult.Ok)?.page ?: return page
        if (!authorized()) return page
        return withContext(Dispatchers.Default) { mergeTopicSignatures(page, desktop) }
    }

    suspend fun refresh(key: PageKey): RefreshResult {
        if ((key.privatePage() || !persist && key.kind == PageKind.Article) && !authorized())
            return RefreshResult.Failed(LoadFailure(FailureReason.Forbidden, 0))
        val openedAt = System.currentTimeMillis()
        val url = if (key.kind == PageKind.Qms) Site.link(key.url, key.url) else null
        val response = if (url != null && url.queryParameter("t") != null) qmsChatPage(http, url) else http.get(key.url)
        if ((key.privatePage() || !persist && key.kind == PageKind.Article) && !authorized())
            return RefreshResult.Failed(LoadFailure(FailureReason.Forbidden, 0))
        return when (response) {
            is FetchResult.Failed -> RefreshResult.Failed(response.failure)
            is FetchResult.Ok -> withContext(Dispatchers.Default) {
                val source = response.page
                val page = parser.parse(key, source) ?: return@withContext RefreshResult.Failed(
                    LoadFailure(FailureReason.Unexpected, source.millis, 200),
                )
                if (page is Page.Reader && key.kind == PageKind.Topic) {
                    try { recordVisit(page, key, source.url, openedAt) } catch (_: SQLiteException) { }
                }
                val snapshot = when {
                    key.privatePage() -> null
                    persist -> source.html
                    key.kind == PageKind.Article && page is Page.Reader -> page.offlineArticle()
                    else -> null
                }
                val saved = if (snapshot == null) true else try {
                    val finalUrl = if (key.normalTopicPage()) source.url.substringBefore('#') else source.url
                    cache.put(CachedPage(key.kind.name, key.cacheUrl(), finalUrl, snapshot, System.currentTimeMillis()))
                    cache.trim()
                    true
                } catch (_: SQLiteException) {
                    false
                }
                RefreshResult.Content(page, saved, source.millis, source.url)
            }
        }
    }
}

private fun PageKey.privatePage() = kind == PageKind.Mentions || kind == PageKind.Qms

private fun PageKey.normalTopicPage() = kind == PageKind.Topic &&
    Site.link(url, url)?.queryParameterNames?.all { it == "showtopic" || it == "st" } == true

private fun PageKey.cacheUrl(): String =
    if (normalTopicPage()) topicLocation(url, null)?.toString() ?: url else url

private fun PageKey.topicLocation(resolved: String, post: String?): HttpUrl? {
    val topic = topicId(url) ?: return null
    val source = Site.link(resolved, resolved) ?: return null
    return forumHome.newBuilder().addQueryParameter("showtopic", topic).apply {
        source.queryParameter("st")?.toIntOrNull()?.takeIf { it > 0 }?.let { addQueryParameter("st", it.toString()) }
        post?.takeIf { it.matches(Regex("""\d{1,15}""")) }?.let { fragment("entry$it") }
    }.build()
}
