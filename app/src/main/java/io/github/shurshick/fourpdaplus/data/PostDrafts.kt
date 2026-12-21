package io.github.shurshick.fourpdaplus.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert

@Entity(tableName = "post_drafts", primaryKeys = ["owner", "target"])
internal data class PostDraft(
    val owner: String,
    val target: String,
    val body: String,
    val title: String,
    val reason: String,
)

@Dao
internal interface PostDrafts {
    @Query("SELECT * FROM post_drafts WHERE owner = :owner AND target = :target")
    suspend fun get(owner: String, target: String): PostDraft?

    @Upsert
    suspend fun put(draft: PostDraft)

    @Query("DELETE FROM post_drafts WHERE owner = :owner AND target = :target")
    suspend fun remove(owner: String, target: String)
}
