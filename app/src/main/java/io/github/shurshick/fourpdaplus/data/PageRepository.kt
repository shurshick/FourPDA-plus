package io.github.shurshick.fourpdaplus.data

import android.database.sqlite.SQLiteException
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.Dispatchers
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

    @Upsert
    suspend fun put(page: CachedPage)

    @Query("DELETE FROM page_cache WHERE rowid IN (SELECT rowid FROM page_cache ORDER BY storedAt DESC LIMIT -1 OFFSET 40)")
    suspend fun trim()
}

@Database(entities = [CachedPage::class], version = 1)
internal abstract class PublicDatabase : RoomDatabase() {
    abstract fun pages(): PageCache
}

internal data class RestoredPage(val value: Page, val storedAt: Long)

internal sealed interface RefreshResult {
    data class Content(val value: Page, val saved: Boolean, val responseMillis: Long) : RefreshResult
    data class Failed(val failure: LoadFailure) : RefreshResult
}

internal class PageRepository(
    private val cache: PageCache,
    private val http: SiteHttp = SiteHttp(),
    private val parser: PageParser = FourPdaParser(),
) {
    suspend fun cached(key: PageKey): RestoredPage? = withContext(Dispatchers.Default) {
        val cached = try {
            cache.get(key.kind.name, key.url)
        } catch (_: SQLiteException) {
            null
        } ?: return@withContext null
        parser.parse(key, HtmlPage(cached.finalUrl, cached.html, 0))?.let { RestoredPage(it, cached.storedAt) }
    }

    suspend fun refresh(key: PageKey): RefreshResult {
        return when (val result = http.get(key.url)) {
            is FetchResult.Failed -> RefreshResult.Failed(result.failure)
            is FetchResult.Ok -> withContext(Dispatchers.Default) {
                val source = result.page
                val page = parser.parse(key, source) ?: return@withContext RefreshResult.Failed(
                    LoadFailure(FailureReason.Unexpected, source.millis, 200),
                )
                val saved = try {
                    cache.put(CachedPage(key.kind.name, key.url, source.url, source.html, System.currentTimeMillis()))
                    cache.trim()
                    true
                } catch (_: SQLiteException) {
                    false
                }
                RefreshResult.Content(page, saved, source.millis)
            }
        }
    }
}
