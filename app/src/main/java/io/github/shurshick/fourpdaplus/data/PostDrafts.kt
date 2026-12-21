package io.github.shurshick.fourpdaplus.data

import android.content.ContentResolver
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Entity(tableName = "post_drafts", primaryKeys = ["owner", "target"])
internal data class PostDraft(
    val owner: String,
    val target: String,
    val body: String,
    val title: String,
    val reason: String,
    val signature: Boolean? = null,
    val emoticons: Boolean? = null,
    val attachmentUri: String? = null,
)

@Dao
internal interface PostDrafts {
    @Query("SELECT * FROM post_drafts WHERE owner = :owner AND target = :target")
    suspend fun get(owner: String, target: String): PostDraft?

    @Upsert
    suspend fun put(draft: PostDraft)

    @Query("DELETE FROM post_drafts WHERE owner = :owner AND target = :target")
    suspend fun remove(owner: String, target: String)

    @Query("SELECT EXISTS(SELECT 1 FROM post_drafts WHERE attachmentUri = :uri)")
    suspend fun usesAttachment(uri: String): Boolean
}

internal class PostDraftStore(private val dao: PostDrafts, private val resolver: ContentResolver) {
    private val changes = Mutex()

    suspend fun get(owner: String, target: String): PostDraft? = dao.get(owner, target)

    suspend fun save(draft: PostDraft) = changes.withLock { replace(draft) }

    suspend fun attach(draft: PostDraft, uri: Uri): Boolean = changes.withLock {
        withContext(Dispatchers.IO + NonCancellable) {
            val granted = try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            } catch (_: SecurityException) {
                false
            }
            val path = uri.toString()
            try {
                replace(draft.copy(attachmentUri = path.takeIf { granted }))
            } catch (error: SQLiteException) {
                if (granted) releaseUnused(path)
                throw error
            }
            granted
        }
    }

    suspend fun remove(owner: String, target: String) = changes.withLock {
        val old = dao.get(owner, target)
        dao.remove(owner, target)
        old?.attachmentUri?.let { releaseUnused(it) }
    }

    private suspend fun replace(draft: PostDraft) {
        val old = dao.get(draft.owner, draft.target)
        dao.put(draft)
        old?.attachmentUri?.takeUnless { it == draft.attachmentUri }?.let { releaseUnused(it) }
    }

    private suspend fun releaseUnused(uri: String) {
        if (dao.usesAttachment(uri)) return
        withContext(Dispatchers.IO) {
            try {
                resolver.releasePersistableUriPermission(uri.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // The document grant may already have been revoked.
            }
        }
    }

    suspend fun openAttachment(uri: Uri): PostFile? = withContext(Dispatchers.IO) {
        try {
            resolver.openInputStream(uri)?.use { } ?: return@withContext null
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { row ->
                    if (!row.moveToFirst()) null else PostFile(
                        uri, row.getString(0) ?: "Вложение", resolver.getType(uri) ?: "application/octet-stream",
                        if (row.isNull(1)) null else row.getLong(1),
                    )
                }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
