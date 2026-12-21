package io.github.shurshick.fourpdaplus.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Entity(tableName = "notes", indices = [Index("topicId")])
internal data class LocalNote(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String = "",
    val body: String = "",
    val source: String = "",
    val topicId: String = "",
    val postId: String = "",
    val userId: String = "",
    val user: String = "",
    val topic: String = "",
    val date: String = "",
) {
    val label: String get() = title.ifBlank { topic.ifBlank { body.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty() } }
        .ifBlank { "Без названия" }.take(240)

    fun topicPage(): PageKey? = topicId.takeIf(::noteId)?.let {
        PageKey(PageKind.Topic, forumHome.newBuilder().addQueryParameter("showtopic", it).build().toString())
    }

    fun postPage(): PageKey? {
        if (!noteId(topicId) || !noteId(postId)) return null
        val url = forumHome.newBuilder().addQueryParameter("showtopic", topicId)
            .addQueryParameter("view", "findpost").addQueryParameter("p", postId).build()
        return PageKey(PageKind.Topic, url.toString())
    }

    fun safeSource(): String? {
        val url = source.toHttpUrlOrNull() ?: return null
        return source.takeIf { url.username.isEmpty() && url.password.isEmpty() }
    }
}

@Dao
internal abstract class NotesDao {
    @Query("SELECT * FROM notes WHERE (:topicId IS NULL OR topicId = :topicId) ORDER BY date DESC, id DESC")
    abstract fun observe(topicId: String?): Flow<List<LocalNote>>

    @Query("SELECT * FROM notes ORDER BY date DESC, id DESC")
    abstract suspend fun all(): List<LocalNote>

    @Insert
    abstract suspend fun insert(note: LocalNote): Long

    @Insert
    protected abstract suspend fun insertBatch(notes: List<LocalNote>)

    @Update
    abstract suspend fun update(note: LocalNote): Int

    @Query("DELETE FROM notes WHERE id = :id")
    abstract suspend fun delete(id: Long)

    @Transaction
    open suspend fun merge(notes: List<LocalNote>): Int {
        val additions = missingNotes(all(), notes)
        if (additions.isNotEmpty()) insertBatch(additions)
        return additions.size
    }
}

internal fun missingNotes(existing: List<LocalNote>, incoming: List<LocalNote>): List<LocalNote> {
    val available = existing.groupingBy { it.copy(id = 0) }.eachCount().toMutableMap()
    return incoming.map { it.copy(id = 0) }.filter { note ->
        val matches = available[note] ?: 0
        if (matches == 0) true else {
            available[note] = matches - 1
            false
        }
    }
}

internal fun topicNote(topic: String, title: String, post: String? = null): LocalNote {
    val note = LocalNote(title = title, topic = title, topicId = topic, postId = post.orEmpty())
    return note.copy(source = (note.postPage() ?: note.topicPage())?.url.orEmpty())
}

internal fun noteDate(date: Date = Date()): String =
    SimpleDateFormat("yyyy.MM.dd HH:mm:ss", Locale.ENGLISH).format(date)

internal fun noteId(value: String): Boolean = value.toLongOrNull()?.let { it > 0 } == true
